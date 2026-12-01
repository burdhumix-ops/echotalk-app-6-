package co.znxdnd.echotalk

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import co.znxdnd.echotalk.data.experience.ContextResolver
import co.znxdnd.echotalk.data.experience.ExperienceCoordinator
import co.znxdnd.echotalk.data.experience.NotificationCategory
import co.znxdnd.echotalk.data.experience.QuietHoursConfig
import co.znxdnd.echotalk.data.experience.TimeBucket
import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.local.OfflineQueueManager
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.model.ChatRoom
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.personalization.AnimationLevel
import co.znxdnd.echotalk.data.personalization.PerformanceMode
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig
import co.znxdnd.echotalk.fcm.NotificationPreferenceRepository
import co.znxdnd.echotalk.fcm.NotificationRelevanceManager
import co.znxdnd.echotalk.ui.interaction.MotionConfiguration
import co.znxdnd.echotalk.utils.SmartReplyRanker
import co.znxdnd.echotalk.worker.BackgroundExperienceWorker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExperienceConversationAndBackgroundTest {

    private lateinit var context: Context
    private lateinit var coordinator: ExperienceCoordinator

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        coordinator = ExperienceCoordinator.getInstance(context)
        coordinator.personalizationRepository.clearAllPersonalizationSignals()
        coordinator.personalMomentsManager.clearAll()
        coordinator.personalizationManager.setPersonalizationEnabled(true)
    }

    @Test
    fun `conversation experience recovers and clears dm and room drafts and generates optional starters`() {
        val conv = coordinator.conversationManager
        val partner = User(
            id = "u-maya",
            name = "Maya Lin",
            handle = "@maya",
            country = "Canada",
            countryCode = "CA",
            gender = "Female",
            bio = "Loves Music and Design"
        )

        conv.onDmDraftChanged("u-maya", "Hey Maya, loved that synth loop!")
        conv.onRoomDraftChanged("r-main", "Joining the voice session soon")
        assertEquals("Hey Maya, loved that synth loop!", conv.loadDmDraft("u-maya"))
        assertEquals("Joining the voice session soon", conv.loadRoomDraft("r-main"))

        val state = conv.loadDmExperience(
            partner = partner,
            thread = emptyList(),
            currentUserName = "Zavier",
            config = PersonalizationConfig(selectedInterests = listOf("Music"))
        )
        assertEquals("Hey Maya, loved that synth loop!", state.restoredDraft)
        assertEquals("Shared interest: Music", state.sharedInterestLabel)
        assertTrue(state.optionalStarters.isNotEmpty())
        assertTrue(state.optionalStarters.any { it.contains("Music", ignoreCase = true) })

        val starters = SmartReplyRanker.suggestConversationStarters(partner, listOf("Design"))
        assertTrue(starters.size in 1..3)
        assertTrue(starters.first().contains("Design"))

        conv.onDmSent("u-maya")
        conv.onRoomSent("r-main")
        assertEquals("", conv.loadDmDraft("u-maya"))
        assertEquals("", conv.loadRoomDraft("r-main"))
    }

    @Test
    fun `saved moments persist across repository reload, deduplicate, and remove cleanly`() {
        val moments = coordinator.personalMomentsManager
        val msg = ChatMessage(
            id = "msg-42",
            sender = "Maya",
            text = "Acoustic session starts at 8 PM!",
            timestamp = "7:45 PM"
        )

        moments.saveMessageMoment(
            message = msg,
            sourceLabel = "DM • Maya",
            targetUserId = "u-maya"
        )
        // Duplicate snippet in same source is deduped cleanly, keeping latest entry
        val saved = moments.saveMessageMoment(
            message = msg.copy(id = "msg-43"),
            sourceLabel = "DM • Maya",
            targetUserId = "u-maya"
        )
        assertEquals(1, moments.savedMoments.value.size)

        val reflection = moments.saveCustomReflection("Friday Note", "Keep practicing chords")
        assertNotNull(reflection)
        assertNull(moments.saveCustomReflection("Empty", "   "))
        assertEquals(2, moments.savedMoments.value.size)

        // Reload from SharedPreferences verifies real persistence
        coordinator.savedExperiencesRepository.reloadForTesting()
        assertEquals(2, coordinator.savedExperiencesRepository.moments.value.size)

        moments.removeMoment(saved.id)
        assertEquals(1, moments.savedMoments.value.size)
        moments.clearAll()
        assertTrue(moments.savedMoments.value.isEmpty())
    }

    @Test
    fun `activity discovery provides low-pressure prompts and honors dismissal cooldown`() {
        val openRoom = ChatRoom(
            id = "r-music",
            name = "Music Makers",
            subtitle = "Share loops",
            description = "Music room",
            type = "voice",
            badge = "Music",
            memberCount = 8
        )
        val config = PersonalizationConfig(selectedInterests = listOf("Music"))
        val activities = coordinator.activityDiscoveryManager.getOptionalActivities(
            rooms = listOf(openRoom),
            config = config
        )
        assertTrue(activities.isNotEmpty())
        val firstId = activities.first().id

        val filtered = coordinator.activityDiscoveryManager.getOptionalActivities(
            rooms = listOf(openRoom),
            config = config,
            cooldownUntilMap = mapOf(firstId to System.currentTimeMillis() + 60_000L)
        )
        assertFalse(filtered.any { it.id == firstId })
    }

    @Test
    fun `notification relevance enforces blocked senders, active threads, quiet hours, and call priority`() {
        val baseSettings = EchoSettings(blockedUsers = setOf("u-bad"))
        val quiet = QuietHoursConfig(enabled = true, startHour = 23, endHour = 7, activeConversationSuppression = true)

        assertTrue(quiet.isQuietHour(23))
        assertTrue(quiet.isQuietHour(2))
        assertFalse(quiet.isQuietHour(14))

        // Blocked sender always suppressed
        val blockedDecision = NotificationRelevanceManager.evaluate(
            category = NotificationCategory.DIRECT_MESSAGE,
            senderId = "u-bad",
            roomId = null,
            activePartnerId = null,
            activeRoomId = null,
            settings = baseSettings,
            quietHours = quiet,
            hourOfDay = 14
        )
        assertFalse(blockedDecision.shouldDeliver)
        assertEquals("blocked_sender", blockedDecision.suppressionReason)

        // Viewing active DM thread suppresses duplicate DM notification
        val activeDmDecision = NotificationRelevanceManager.evaluate(
            category = NotificationCategory.DIRECT_MESSAGE,
            senderId = "u-maya",
            roomId = null,
            activePartnerId = "u-maya",
            activeRoomId = null,
            settings = baseSettings,
            quietHours = quiet,
            hourOfDay = 14
        )
        assertFalse(activeDmDecision.shouldDeliver)
        assertEquals("active_thread_open", activeDmDecision.suppressionReason)

        // Quiet hours defer room mentions and deliver DMs silently, while incoming calls still alert
        val quietRoomDecision = NotificationRelevanceManager.evaluate(
            category = NotificationCategory.ROOM_MENTION,
            senderId = "u-maya",
            roomId = "r-main",
            activePartnerId = null,
            activeRoomId = null,
            settings = baseSettings,
            quietHours = quiet,
            hourOfDay = 2
        )
        assertFalse(quietRoomDecision.shouldDeliver)
        assertEquals("quiet_hours_deferred", quietRoomDecision.suppressionReason)

        val quietDmDecision = NotificationRelevanceManager.evaluate(
            category = NotificationCategory.DIRECT_MESSAGE,
            senderId = "u-maya",
            roomId = null,
            activePartnerId = null,
            activeRoomId = null,
            settings = baseSettings,
            quietHours = quiet,
            hourOfDay = 2
        )
        assertTrue(quietDmDecision.shouldDeliver)
        assertTrue(quietDmDecision.silent)

        val callDecision = NotificationRelevanceManager.evaluate(
            category = NotificationCategory.INCOMING_CALL,
            senderId = "u-maya",
            roomId = null,
            activePartnerId = null,
            activeRoomId = null,
            settings = baseSettings,
            quietHours = quiet,
            hourOfDay = 2
        )
        assertTrue(callDecision.shouldDeliver)
        assertFalse(callDecision.silent)

        // Repository persistence round-trip
        val notifPrefs = NotificationPreferenceRepository.getInstance(context)
        notifPrefs.setQuietHoursEnabled(true)
        notifPrefs.setQuietHoursWindow(22, 6)
        notifPrefs.setActiveConversationSuppression(false)
        notifPrefs.reloadForTesting()
        assertTrue(notifPrefs.quietHours.value.enabled)
        assertEquals(22, notifPrefs.quietHours.value.startHour)
        assertEquals(6, notifPrefs.quietHours.value.endHour)
        assertFalse(notifPrefs.quietHours.value.activeConversationSuppression)
        notifPrefs.setQuietHoursEnabled(false)
        notifPrefs.setActiveConversationSuppression(true)
    }

    @Test
    fun `background experience pass prunes expired cooldowns, indexes interests, and falls back gracefully offline`() = runBlocking {
        coordinator.interestGraphRepository.toggleInterest("Music")
        coordinator.interestGraphRepository.toggleInterest("Tech")
        OfflineQueueManager.getInstance(context).setSimulatedConnected(false)

        val result = BackgroundExperienceWorker.runMaintenancePass(context)
        assertTrue(result.refreshedAtMillis > 0L)
        assertEquals(2, result.indexedInterestCount)
        assertTrue(result.usedFallback)
        assertEquals(result.refreshedAtMillis, coordinator.personalizationRepository.lastRefreshAtMillis.value)
        assertEquals(3, BackgroundExperienceWorker.MAX_RETRY_ATTEMPTS)
    }

    @Test
    fun `context resolver and motion configuration respect time buckets, reduced motion, and battery saver`() {
        assertEquals(TimeBucket.MORNING, ContextResolver.resolveTimeBucket(8))
        assertEquals(TimeBucket.AFTERNOON, ContextResolver.resolveTimeBucket(14))
        assertEquals(TimeBucket.EVENING, ContextResolver.resolveTimeBucket(19))
        assertEquals(TimeBucket.NIGHT, ContextResolver.resolveTimeBucket(2))

        val reduced = MotionConfiguration.resolve(
            personalizationConfig = PersonalizationConfig(animationLevel = AnimationLevel.NORMAL),
            settings = EchoSettings(reduceAnimations = true)
        )
        assertTrue(reduced.motionReduced)
        assertEquals(0f, reduced.durationScale)
        assertEquals(1.0f, reduced.pressScaleTarget)

        val battery = MotionConfiguration.resolve(
            personalizationConfig = PersonalizationConfig(performanceMode = PerformanceMode.BATTERY_SAVER),
            settings = EchoSettings(reduceAnimations = false)
        )
        assertFalse(battery.motionReduced)
        assertTrue(battery.batterySaver)
        assertEquals(0.5f, battery.durationScale)
    }
}
