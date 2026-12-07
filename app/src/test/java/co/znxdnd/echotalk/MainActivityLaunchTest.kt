package co.znxdnd.echotalk

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Resources
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import co.znxdnd.echotalk.ai.GeminiChatService
import co.znxdnd.echotalk.ai.configureAppCheck
import co.znxdnd.echotalk.auth.FirebaseAuthManager
import co.znxdnd.echotalk.audio.SoundEffectManager
import co.znxdnd.echotalk.audio.UiSoundManager
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.data.local.AppRoomDatabase
import co.znxdnd.echotalk.data.model.GeminiModel
import co.znxdnd.echotalk.data.model.PRESET_AI_ROLES
import co.znxdnd.echotalk.data.remote.SupabaseAuthService
import co.znxdnd.echotalk.data.remote.SupabaseMappers
import co.znxdnd.echotalk.data.remote.SupabaseSocialRepository
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.di.DatabaseModule
import co.znxdnd.echotalk.fcm.FcmNotificationManager
import co.znxdnd.echotalk.security.AppLockManager
import co.znxdnd.echotalk.worker.BackgroundTaskCoordinator
import co.znxdnd.echotalk.worker.SyncWorker
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = EchoTalkApplication::class)
class MainActivityLaunchTest {

    @After
    fun tearDown() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        LivingCompanionController.getInstance(app).onAppBackgrounded()
        AppLockManager.getInstance(app).onAppBackgrounded()
        SupabaseSocialRepository.getInstance().stopAllRealtimeAndReset()
        EchoTalkRepository.getInstance().clearSessionOnLogout()
        DatabaseModule.resetForTesting()
        FirebaseAuthManager.resetForTesting()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun coldLaunch_echoTalkApplicationAndMainActivity_completesWithoutCrash() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertTrue(app is EchoTalkApplication)

        val controller = Robolectric.buildActivity(MainActivity::class.java)
        val activity = controller.setup().get()
        assertNotNull(activity)

        controller.pause().stop().destroy()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun missingFirebaseConfig_appCheckAndDatabaseModuleDegradeGracefully() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        FirebaseApp.clearInstancesForTest()
        DatabaseModule.resetForTesting()

        val baseRes = app.resources
        @Suppress("DEPRECATION")
        val noFirebaseRes = object : Resources(baseRes.assets, baseRes.displayMetrics, baseRes.configuration) {
            private val blockedFirebaseNames = setOf(
                "google_app_id",
                "google_api_key",
                "gcm_defaultSenderId",
                "project_id",
                "google_storage_bucket",
                "firebase_database_url",
                "default_web_client_id",
                "recaptcha_site_key"
            )

            @Deprecated("Overrides Resources.getIdentifier")
            override fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int {
                if (name != null && name in blockedFirebaseNames) {
                    return 0
                }
                return baseRes.getIdentifier(name, defType, defPackage)
            }
        }

        val unconfiguredContext = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getResources(): Resources = noFirebaseRes
        }

        // Must skip App Check cleanly (even with debug token extra) when Firebase is missing
        val debugIntent = Intent().putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", "test-debug-token-123")
        configureAppCheck(unconfiguredContext, debugIntent)
        assertTrue(FirebaseApp.getApps(unconfiguredContext).isEmpty())

        // Must return null cleanly instead of throwing IllegalStateException on launch
        val firestore = DatabaseModule.provideFirestore(unconfiguredContext)
        assertNull(firestore)
        assertNull(DatabaseModule.getInstanceOrNull())
        assertNull(DatabaseModule.provideFirestore("custom-db-id"))
    }

    @Test
    fun appCheckHelper_whenFirebaseConfigured_persistsDebugTokenWhenProvided() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        FirebaseApp.clearInstancesForTest()
        // CI intentionally has no google-services.json. Supply explicit non-secret test options
        // so this test validates App Check behavior rather than depending on a local Firebase file.
        val testOptions = FirebaseOptions.Builder()
            .setApplicationId("1:1234567890:android:1234567890abcdef")
            .setApiKey("test-api-key")
            .setProjectId("echotalk-test")
            .build()
        val firebaseApp = FirebaseApp.initializeApp(app, testOptions)
        assertNotNull(firebaseApp)

        val debugToken = "verified-debug-secret-999"
        val intent = Intent().putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", debugToken)
        configureAppCheck(app, intent)

        val prefs = app.getSharedPreferences(
            "com.google.firebase.appcheck.debug.store.${firebaseApp!!.persistenceKey}",
            Context.MODE_PRIVATE
        )
        assertEquals(
            debugToken,
            prefs.getString("com.google.firebase.appcheck.debug.DEBUG_SECRET", null)
        )
    }

    @Test
    fun databaseModule_preservesAuthSecurityChecksOnFirestoreWrites() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        DatabaseModule.resetForTesting()
        DatabaseModule.provideFirestore(app)

        var failure: Exception? = null
        DatabaseModule.saveUserProfile(
            userId = "unauthenticated-user",
            displayName = "Test",
            username = "test_user",
            onFailure = { failure = it }
        )
        assertNotNull(failure)
        assertTrue(failure is SecurityException)
    }

    @Test
    fun firebaseAuthManager_whenFirebaseUninitialized_initializesSafelyWithoutCrash() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        FirebaseApp.clearInstancesForTest()
        FirebaseAuthManager.resetForTesting()

        val manager = FirebaseAuthManager.getInstance(app)
        assertNotNull(manager)
    }

    @Test
    fun roomDatabase_nonDestructivelyMigratesLegacyV3SchemaToV6PreservingUserRows() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dbFile = File(app.cacheDir, "legacy_v3_migration_test_${System.nanoTime()}.db")
        if (dbFile.exists()) dbFile.delete()

        // Create a pre-existing v3 database with user rows
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL(
            """
            CREATE TABLE `chat_messages` (
                `id` TEXT NOT NULL PRIMARY KEY,
                `conversationId` TEXT NOT NULL,
                `sender` TEXT NOT NULL,
                `text` TEXT NOT NULL,
                `timestamp` TEXT NOT NULL,
                `timestampMillis` INTEGER NOT NULL DEFAULT 0,
                `status` TEXT NOT NULL DEFAULT 'seen',
                `isViewOnce` INTEGER NOT NULL DEFAULT 0,
                `viewed` INTEGER NOT NULL DEFAULT 0,
                `isDoodle` INTEGER NOT NULL DEFAULT 0,
                `mediaUrl` TEXT,
                `isAudio` INTEGER NOT NULL DEFAULT 0,
                `audioDuration` TEXT,
                `audioWaveformCsv` TEXT NOT NULL DEFAULT '',
                `isChallenge` INTEGER NOT NULL DEFAULT 0,
                `challengeGameId` TEXT,
                `challengeGameTitle` TEXT,
                `challengeChallenger` TEXT,
                `challengeOpponent` TEXT,
                `challengeStatus` TEXT,
                `challengeId` TEXT,
                `challengeCode` TEXT,
                `reactionsRaw` TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        sqlite.execSQL(
            """
            INSERT INTO `chat_messages` (`id`, `conversationId`, `sender`, `text`, `timestamp`, `timestampMillis`)
            VALUES ('legacy-msg-1', 'partner-42', 'Alex', 'Preserved across v3->v6 upgrade', '10:15 AM', 1700000000000)
            """.trimIndent()
        )
        sqlite.execSQL(
            """
            CREATE TABLE `pending_queue` (
                `id` TEXT NOT NULL PRIMARY KEY,
                `recipientId` TEXT NOT NULL,
                `senderName` TEXT NOT NULL,
                `text` TEXT NOT NULL,
                `timestamp` INTEGER NOT NULL DEFAULT 0,
                `isViewOnce` INTEGER NOT NULL DEFAULT 0,
                `isDoodle` INTEGER NOT NULL DEFAULT 0,
                `mediaUrl` TEXT,
                `isAudio` INTEGER NOT NULL DEFAULT 0,
                `audioDuration` TEXT
            )
            """.trimIndent()
        )
        sqlite.execSQL(
            """
            INSERT INTO `pending_queue` (`id`, `recipientId`, `senderName`, `text`, `timestamp`)
            VALUES ('legacy-q-1', 'partner-42', 'Me', 'Queued before upgrade', 1700000001000)
            """.trimIndent()
        )
        sqlite.version = 3
        sqlite.close()

        val roomDb = Room.databaseBuilder(app, AppRoomDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*AppRoomDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            val migratedMessages = roomDb.chatMessageDao()
                .getMessagesForConversation(AppRoomDatabase.LEGACY_UNASSIGNED_OWNER, "partner-42", 0L)
            assertEquals(1, migratedMessages.size)
            assertEquals("Preserved across v3->v6 upgrade", migratedMessages.first().text)

            val pendingItems = roomDb.pendingQueueDao()
                .getPendingForOwnerList(AppRoomDatabase.LEGACY_UNASSIGNED_OWNER)
            assertEquals(1, pendingItems.size)
            assertEquals("Queued before upgrade", pendingItems.first().text)
        } finally {
            roomDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun workManagerAndSoundManagers_tolerateRepeatedOrEarlyLifecycleCalls() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SyncWorker.schedulePeriodicSync(app)
        BackgroundTaskCoordinator.initializeBackgroundSchedules(app)
        UiSoundManager.getInstance(app).release()
        SoundEffectManager.getInstance(app).release()
        assertNotNull(SupabaseAuthService.getInstance(app))
    }

    @Test
    fun geminiChatService_whenFirebaseUninitialized_emitsErrorAndFallbackWithoutThrowing() = runBlocking {
        FirebaseApp.clearInstancesForTest()
        val service = GeminiChatService()
        val chunks = service.sendMessageStream(
            role = PRESET_AI_ROLES.first(),
            model = GeminiModel.FLASH,
            history = emptyList(),
            userMessage = "Hello"
        ).toList()
        assertTrue(chunks.isNotEmpty())
        assertTrue(chunks.first().contains("Gemini Error"))

        val quick = service.generateQuickReply("Ping")
        assertEquals("Got it!", quick)
    }

    @Test
    fun fcmNotificationManager_whenFirebaseUninitialized_initializesSafelyWithoutCrash() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        FirebaseApp.clearInstancesForTest()
        FcmNotificationManager.initialize(app)
        assertTrue(FirebaseApp.getApps(app).isEmpty())
    }

    @Test
    fun supabaseMappers_formatDisplayTime_isThreadSafeUnderConcurrentCalls() = runBlocking {
        val jobs = (0 until 64).map { idx ->
            async(Dispatchers.Default) {
                val formatted = SupabaseMappers.formatDisplayTime("2026-12-01T14:30:00Z")
                assertTrue("Expected formatted time for $idx, got '$formatted'", formatted.isNotBlank())
                formatted
            }
        }
        val results = jobs.awaitAll()
        assertEquals(64, results.size)
    }
}
