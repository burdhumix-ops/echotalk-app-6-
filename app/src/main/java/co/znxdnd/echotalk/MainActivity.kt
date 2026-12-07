package co.znxdnd.echotalk

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import co.znxdnd.echotalk.ai.GeminiChatService
import co.znxdnd.echotalk.ai.configureAppCheck
import co.znxdnd.echotalk.calling.CallState
import co.znxdnd.echotalk.companion.awareness.TouchEventData
import co.znxdnd.echotalk.companion.awareness.TouchInteractionType
import co.znxdnd.echotalk.companion.awareness.TouchPosition
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.companion.model.CompanionAppEvent
import co.znxdnd.echotalk.companion.ui.CompanionStudioDialog
import co.znxdnd.echotalk.companion.ui.FloatingLivingCompanionOverlay
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.remote.SupabaseAuthService
import co.znxdnd.echotalk.data.remote.SupabaseConfig
import co.znxdnd.echotalk.data.remote.SupabaseSocialRepository
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.data.repository.SessionMode
import co.znxdnd.echotalk.di.DatabaseModule
import co.znxdnd.echotalk.fcm.FcmNotificationManager
import androidx.lifecycle.viewmodel.compose.viewModel
import co.znxdnd.echotalk.ui.components.*
import co.znxdnd.echotalk.ui.screens.*
import co.znxdnd.echotalk.ui.screens.vault.VaultCaseScreen
import co.znxdnd.echotalk.ui.screens.vault.VaultQueueScreen
import co.znxdnd.echotalk.ui.screens.vault.VaultViewModel
import co.znxdnd.echotalk.ui.theme.AuroraPulseLivingBackground
import co.znxdnd.echotalk.ui.theme.EchoTalkTheme
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.echoScaffoldContainerColor
import co.znxdnd.echotalk.ui.theme.echoScreenBackground
import co.znxdnd.echotalk.ui.layout.AdaptiveNavigationMode
import co.znxdnd.echotalk.ui.layout.rememberAdaptiveLayoutState

class MainActivity : ComponentActivity() {

    private val repository = EchoTalkRepository.getInstance()
    private val aiService = GeminiChatService()
    private val soundscapePlayer = SoundscapePlayer()
    private var pendingNotificationPartnerId by mutableStateOf<String?>(null)
    private var pendingNotificationRoomId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Mandatory App Check configuration with launch Intent before UI or Firebase operations
        configureAppCheck(this, intent)

        // STEP 2: Initialize Firestore client via DatabaseModule for real-time chat data storage
        DatabaseModule.provideFirestore(this)

        // STEP 3: Initialize Room database for local chat message caching and offline queue
        val roomDb = co.znxdnd.echotalk.data.local.AppRoomDatabase.getInstance(this)
        repository.setRoomDatabase(roomDb)
        val queueMgr = co.znxdnd.echotalk.data.local.OfflineQueueManager.getInstance(this)
        repository.setOfflineQueueManager(queueMgr)
        co.znxdnd.echotalk.utils.ResilienceGuardian.runStartupSelfRepair(this, repository, queueMgr)
        repository.initSettings(this)
        co.znxdnd.echotalk.calling.CallController.initialize(this)
        co.znxdnd.echotalk.fcm.FcmNotificationManager.initialize(this)
        LivingCompanionController.getInstance(this)
        co.znxdnd.echotalk.audio.SoundEffectManager.getInstance(this)
        co.znxdnd.echotalk.audio.UiSoundManager.getInstance(this)
        co.znxdnd.echotalk.utils.PerformanceManager.getInstance(this)
        val hapticManager = co.znxdnd.echotalk.utils.EchoHapticManager.initialize(this)
        val personalizationManager = co.znxdnd.echotalk.data.personalization.PersonalizationManager.getInstance(this)
        val soundEffectMgr = co.znxdnd.echotalk.audio.SoundEffectManager.getInstance(this)
        val uiSoundMgr = co.znxdnd.echotalk.audio.UiSoundManager.getInstance(this)
        val chessSoundMgr = co.znxdnd.echotalk.audio.ChessSoundManager.getInstance(this)
        val chessHaptics = co.znxdnd.echotalk.audio.ChessHaptics.getInstance(this)

        co.znxdnd.echotalk.data.experience.ExperienceCoordinator.getInstance(this)

        fun applyFeedbackSettings(
            repoSettings: co.znxdnd.echotalk.data.local.EchoSettings,
            pConfig: co.znxdnd.echotalk.data.personalization.PersonalizationConfig
        ) {
            hapticManager.isVibrationEnabled = repoSettings.notificationVibration && pConfig.hapticFeedbackEnabled
            hapticManager.setIntensityLevel(
                if (pConfig.hapticIntensity == co.znxdnd.echotalk.data.personalization.HapticIntensity.FIRM_EXPRESSIVE) 1.35f else 0.9f
            )
            val muteAudio = !repoSettings.notificationSound || !pConfig.soundEffectsEnabled
            soundEffectMgr.setMuted(muteAudio)
            uiSoundMgr.setMuted(muteAudio)
            chessSoundMgr.setMuted(!repoSettings.chessSoundsEnabled || muteAudio)
            chessHaptics.enabled = repoSettings.chessHapticsEnabled && repoSettings.notificationVibration
            chessHaptics.intensity = repoSettings.chessHapticsIntensity
            co.znxdnd.echotalk.ui.interaction.MotionConfiguration.syncGlobalMotionState(
                personalizationConfig = pConfig,
                settings = repoSettings
            )
        }

        applyFeedbackSettings(repository.settings.value, personalizationManager.config.value)
        lifecycleScope.launch {
            repository.settings.collect { s ->
                applyFeedbackSettings(s, personalizationManager.config.value)
            }
        }
        lifecycleScope.launch {
            personalizationManager.config.collect { cfg ->
                applyFeedbackSettings(repository.settings.value, cfg)
            }
        }
        co.znxdnd.echotalk.data.local.SyncManager.getInstance(this)

        enableEdgeToEdge()

        setContent {
            val activeTheme by repository.theme.collectAsState()
            val currentUser by repository.currentUser.collectAsState()
            val isRoleGatewayUnlocked by repository.isRoleGatewayUnlocked.collectAsState()
            val safetyReviewerRole by repository.safetyReviewerRole.collectAsState()
            val activeRoomId by repository.activeRoomId.collectAsState()
            val activePartnerId by repository.activePartnerId.collectAsState()
            val users by repository.users.collectAsState()
            val vaultEntries by repository.adminVault.collectAsState()
            val ownerPreviewSession by repository.ownerPreviewSession.collectAsState()
            val previewReadOnlyNotice by repository.previewReadOnlyNotice.collectAsState()
            val adaptiveLayout = rememberAdaptiveLayoutState()

            LaunchedEffect(previewReadOnlyNotice) {
                previewReadOnlyNotice?.let { notice ->
                    android.widget.Toast.makeText(this@MainActivity, notice, android.widget.Toast.LENGTH_SHORT).show()
                    repository.clearPreviewReadOnlyNotice()
                }
            }

            val personalizationConfig by personalizationManager.config.collectAsState()
            val navTabSaver = remember {
                Saver<NavTab, String>(
                    save = { it.name },
                    restore = { savedName ->
                        NavTab.entries.find { it.name == savedName } ?: NavTab.DISCOVER
                    }
                )
            }
            var currentTab by rememberSaveable(stateSaver = navTabSaver) {
                mutableStateOf(
                    if (personalizationConfig.personalizationEnabled) {
                        NavTab.entries.find { it.id == personalizationConfig.lastSelectedTabId } ?: NavTab.DISCOVER
                    } else {
                        NavTab.DISCOVER
                    }
                )
            }
            var showSettingsDialog by rememberSaveable { mutableStateOf(false) }
            var showSoundscapeDialog by rememberSaveable { mutableStateOf(false) }
            var showVaultDialog by rememberSaveable { mutableStateOf(false) }
            var showSafetyVaultScreen by rememberSaveable { mutableStateOf(false) }
            var activeSafetyCaseId by rememberSaveable { mutableStateOf<String?>(null) }
            val safetyVaultViewModel: VaultViewModel = viewModel()
            var showPasscodeDialog by rememberSaveable { mutableStateOf(false) }
            var showEditProfileDialog by rememberSaveable { mutableStateOf(false) }
            var showCompanionStudio by rememberSaveable { mutableStateOf(false) }
            var selectedProfileUser by remember { mutableStateOf<User?>(null) }
            val companionController = remember { LivingCompanionController.getInstance(this@MainActivity) }
            val companionUiState by companionController.uiState.collectAsState()
            val isHydratingRemote by repository.isHydratingRemote.collectAsState()

            // Challenge launcher state from DMs, Discover, deep link, or push notification to Arcade
            var challengeGameId by rememberSaveable { mutableStateOf<String?>(null) }
            var challengeOpponent by rememberSaveable { mutableStateOf<String?>(null) }
            val pendingChessNav by remember {
                co.znxdnd.echotalk.data.remote.ChessOnlineRepository.getInstance().pendingNavigation
            }.collectAsState()
            LaunchedEffect(pendingChessNav) {
                if (pendingChessNav != null) {
                    challengeGameId = "chess"
                    challengeOpponent = pendingChessNav?.opponentName
                    currentTab = NavTab.ARCADE
                }
            }

            // Hide bars only for full-screen rooms or single-pane DM chats; keep rail & inbox visible in 2-pane DM split
            val isImmersive = activeRoomId != null || (activePartnerId != null && !adaptiveLayout.isTwoPaneSplit)

            // DM Badge: count pending message requests
            val pendingCount = users.count { !it.isFriend }

            val onboardingManager = remember { co.znxdnd.echotalk.auth.OnboardingManager.getInstance(this) }
            val onboardingState by onboardingManager.state.collectAsState()
            val tourState by onboardingManager.tourState.collectAsState()
            val tourTabBounds = remember { mutableStateMapOf<NavTab, androidx.compose.ui.geometry.Rect>() }
            val authManager = remember { co.znxdnd.echotalk.auth.FirebaseAuthManager.getInstance(this@MainActivity) }
            val wasReactivatedOnSignIn by authManager.wasReactivatedOnSignIn.collectAsState()
            var showUserGuideScreen by rememberSaveable { mutableStateOf(false) }

            LaunchedEffect(wasReactivatedOnSignIn) {
                if (wasReactivatedOnSignIn) {
                    android.widget.Toast.makeText(
                        this@MainActivity,
                        "Welcome back! Your profile is active again.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    authManager.consumeReactivationNotice()
                }
            }

            val appLockManager = remember { co.znxdnd.echotalk.security.AppLockManager.getInstance(this) }
            val isAppLocked by appLockManager.isLocked.collectAsState()

            val hasRootOverlay = showUserGuideScreen ||
                showCompanionStudio ||
                selectedProfileUser != null ||
                showEditProfileDialog ||
                showSoundscapeDialog ||
                showSafetyVaultScreen ||
                showVaultDialog ||
                showPasscodeDialog

            BackHandler(
                enabled = hasRootOverlay || (!isImmersive && !showSettingsDialog && currentTab != NavTab.DISCOVER)
            ) {
                when {
                    activeSafetyCaseId != null -> activeSafetyCaseId = null
                    showSafetyVaultScreen -> showSafetyVaultScreen = false
                    showUserGuideScreen -> showUserGuideScreen = false
                    showCompanionStudio -> showCompanionStudio = false
                    selectedProfileUser != null -> selectedProfileUser = null
                    showEditProfileDialog -> showEditProfileDialog = false
                    showSoundscapeDialog -> showSoundscapeDialog = false
                    showVaultDialog -> showVaultDialog = false
                    showPasscodeDialog -> showPasscodeDialog = false
                    !isImmersive && !showSettingsDialog && currentTab != NavTab.DISCOVER -> {
                        currentTab = NavTab.DISCOVER
                        challengeGameId = null
                    }
                }
            }

            val callController = remember { co.znxdnd.echotalk.calling.CallController.getInstance() }
            val callUiState by callController.uiState.collectAsState()
            val pendingCallPermissions by callController.permissionPromptTrigger.collectAsState()
            val callRemoteTrack by callController.remoteVideoTrack.collectAsState()
            val callLocalTrack by callController.localVideoTrack.collectAsState()
            var hasRequestedNotifPerm by rememberSaveable { mutableStateOf(false) }

            val notificationPermLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { /* User decision respected gracefully */ }

            val callPermissionsLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { results ->
                val permanentlyDenied = results.mapValues { (perm, granted) ->
                    !granted && !ActivityCompat.shouldShowRequestPermissionRationale(this@MainActivity, perm)
                }
                callController.onPermissionsResult(results, permanentlyDenied)
            }

            LaunchedEffect(pendingCallPermissions) {
                val perms = pendingCallPermissions
                if (!perms.isNullOrEmpty()) {
                    callController.onPermissionPromptLaunched()
                    callPermissionsLauncher.launch(perms.toTypedArray())
                }
            }

            LaunchedEffect(currentUser.id) {
                if (currentUser.id.isNotBlank()) {
                    onboardingManager.evaluateOnboarding(currentUser.id)
                } else {
                    onboardingManager.evaluateOnboarding(null)
                }
            }

            LaunchedEffect(onboardingState) {
                when (onboardingState) {
                    is co.znxdnd.echotalk.auth.OnboardingState.AuthenticationRequired -> {
                        // Reset all active navigation tabs, dialogs, and overlays on logout / signed-out state
                        currentTab = NavTab.DISCOVER
                        showSettingsDialog = false
                        showSoundscapeDialog = false
                        showVaultDialog = false
                        showSafetyVaultScreen = false
                        activeSafetyCaseId = null
                        showPasscodeDialog = false
                        showEditProfileDialog = false
                        showCompanionStudio = false
                        selectedProfileUser = null
                        challengeGameId = null
                        challengeOpponent = null
                        showUserGuideScreen = false
                    }
                    is co.znxdnd.echotalk.auth.OnboardingState.Completed -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasRequestedNotifPerm) {
                            hasRequestedNotifPerm = true
                            val granted = ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) {
                                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        if (SupabaseConfig.isNetworkEnabled &&
                            !repository.isPreSignInPreviewSession.value &&
                            repository.sessionMode.value == SessionMode.AUTHENTICATED
                        ) {
                            repository.hydrateFromSupabase()
                            FcmNotificationManager.syncCurrentTokenToBackend()
                            SupabaseSocialRepository.getInstance().startGlobalPresence(
                                ghostMode = repository.settings.value.ghostMode,
                                showOnlineStatus = repository.settings.value.onlineStatus
                            )
                            callController.startIncomingCallListenerIfSignedIn()
                            co.znxdnd.echotalk.data.repository.StoriesRepository.getInstance(this@MainActivity)
                                .sweepExpiredStories()
                        }
                        handleLaunchIntentExtras(intent)
                        companionController.onAppEvent(CompanionAppEvent.AppOpened)
                    }
                    else -> Unit
                }
            }

            LaunchedEffect(pendingNotificationPartnerId, onboardingState) {
                val partnerId = pendingNotificationPartnerId
                if (!partnerId.isNullOrBlank() && onboardingState is co.znxdnd.echotalk.auth.OnboardingState.Completed) {
                    repository.setActiveRoom(null)
                    repository.setActivePartner(partnerId)
                    currentTab = NavTab.DMS
                    pendingNotificationPartnerId = null
                }
            }

            LaunchedEffect(pendingNotificationRoomId, onboardingState) {
                val roomId = pendingNotificationRoomId
                if (!roomId.isNullOrBlank() && onboardingState is co.znxdnd.echotalk.auth.OnboardingState.Completed) {
                    repository.setActivePartner(null)
                    repository.setActiveRoom(roomId)
                    currentTab = NavTab.ROOMS
                    pendingNotificationRoomId = null
                }
            }

            LaunchedEffect(currentTab) {
                if (!repository.isOwnerPreviewActive()) {
                    personalizationManager.setLastSelectedTab(currentTab.id)
                }
                if (onboardingState is co.znxdnd.echotalk.auth.OnboardingState.Completed) {
                    companionController.onAppEvent(CompanionAppEvent.ScreenChanged(currentTab.id))
                }
            }

            LaunchedEffect(activeRoomId) {
                if (!activeRoomId.isNullOrBlank()) {
                    companionController.onAppEvent(CompanionAppEvent.RoomJoined(activeRoomId!!))
                }
            }

            LaunchedEffect(callUiState.state) {
                if (callUiState.state == CallState.CONNECTED) {
                    companionController.onAppEvent(CompanionAppEvent.CallConnected)
                }
            }

            LaunchedEffect(isHydratingRemote) {
                companionController.onAppEvent(CompanionAppEvent.OperationLoading(isHydratingRemote))
            }

            LaunchedEffect(activePartnerId) {
                if (!repository.isOwnerPreviewActive()) {
                    activePartnerId?.let { partnerId ->
                        personalizationManager.recordConversationOpened(partnerId)
                    }
                }
            }

            EchoTalkTheme(theme = activeTheme) {
                val themeColors = ThemeManager.colors
                SideEffect {
                    val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                    insetsController.isAppearanceLightStatusBars = !themeColors.isDark
                    insetsController.isAppearanceLightNavigationBars = !themeColors.isDark
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    if (themeColors.isAuroraPulse) {
                        AuroraPulseLivingBackground(modifier = Modifier.fillMaxSize())
                    }
                    when {
                        showUserGuideScreen -> {
                            UserGuideScreen(onBack = { showUserGuideScreen = false })
                        }
                    onboardingState is co.znxdnd.echotalk.auth.OnboardingState.AuthenticationRequired -> {
                        AuthScreen(
                            onAuthSuccess = { uid ->
                                val sbUser = SupabaseAuthService.getInstance(this@MainActivity).currentUser.value
                                val fbUser = try { FirebaseAuth.getInstance().currentUser } catch (_: Throwable) { null }
                                val resolvedUid = sbUser?.id ?: fbUser?.uid ?: uid
                                val alreadyInitializedWithHandle =
                                    resolvedUid.isNotBlank() &&
                                        repository.resolveCanonicalAccountId() == resolvedUid &&
                                        repository.currentUser.value.handle.isNotBlank()
                                if (!alreadyInitializedWithHandle) {
                                    when {
                                        sbUser != null -> {
                                            repository.activateAuthenticatedSession(
                                                canonicalUid = sbUser.id,
                                                initialUser = User(
                                                    id = sbUser.id,
                                                    name = sbUser.displayName?.ifBlank { "EchoTalker" } ?: "EchoTalker",
                                                    role = "member"
                                                ),
                                                firebaseUid = fbUser?.uid
                                            )
                                            repository.hydrateFromSupabase()
                                        }
                                        fbUser != null -> {
                                            repository.activateAuthenticatedSession(
                                                canonicalUid = fbUser.uid,
                                                initialUser = User(
                                                    id = fbUser.uid,
                                                    name = fbUser.displayName?.ifBlank { "EchoTalker" } ?: "EchoTalker",
                                                    role = "member"
                                                ),
                                                firebaseUid = fbUser.uid
                                            )
                                        }
                                        uid.isNotBlank() -> {
                                            repository.activateAuthenticatedSession(canonicalUid = uid)
                                        }
                                    }
                                } else if (sbUser != null) {
                                    repository.hydrateFromSupabase()
                                }
                                onboardingManager.evaluateOnboarding(resolvedUid)
                            },
                            onPreSignInPreviewSuccess = { uid ->
                                if (BuildConfig.DEBUG) {
                                    onboardingManager.enterPreSignInPreview(uid)
                                }
                            }
                        )
                    }
                    onboardingState is co.znxdnd.echotalk.auth.OnboardingState.CheckingAccount ||
                    onboardingState is co.znxdnd.echotalk.auth.OnboardingState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .echoScreenBackground(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(44.dp)
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = "Connecting to EchoTalks...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    onboardingState is co.znxdnd.echotalk.auth.OnboardingState.ProfileSetup ||
                    onboardingState is co.znxdnd.echotalk.auth.OnboardingState.NeedsProfileSetup -> {
                        val targetUid = when (val s = onboardingState) {
                            is co.znxdnd.echotalk.auth.OnboardingState.ProfileSetup -> s.userId
                            is co.znxdnd.echotalk.auth.OnboardingState.NeedsProfileSetup -> s.userId
                            else -> currentUser.id
                        }
                        ProfileSetupScreen(
                            repository = repository,
                            onComplete = {
                                onboardingManager.setLocalProfileCompleted(targetUid, true)
                                onboardingManager.evaluateOnboarding(targetUid)
                            }
                        )
                    }
                    onboardingState is co.znxdnd.echotalk.auth.OnboardingState.Guide ||
                    onboardingState is co.znxdnd.echotalk.auth.OnboardingState.InProgress -> {
                        val targetUid = when (val s = onboardingState) {
                            is co.znxdnd.echotalk.auth.OnboardingState.Guide -> s.userId
                            is co.znxdnd.echotalk.auth.OnboardingState.InProgress -> s.userId
                            else -> currentUser.id
                        }
                        val onboardingViewModel: OnboardingViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
                        OnboardingScreen(
                            viewModel = onboardingViewModel,
                            onFinish = {
                                onboardingManager.evaluateOnboarding(targetUid)
                            }
                        )
                    }
                    onboardingState is co.znxdnd.echotalk.auth.OnboardingState.Completing -> {
                        val targetUid = (onboardingState as co.znxdnd.echotalk.auth.OnboardingState.Completing).userId
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .echoScreenBackground(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(24.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(44.dp)
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = "Finalizing your setup...",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                if (BuildConfig.DEBUG) {
                                    Spacer(modifier = Modifier.height(20.dp))
                                    TextButton(
                                        onClick = { onboardingManager.emergencyEnterApp(targetUid) }
                                    ) {
                                        Text(
                                            text = "Taking too long? Enter EchoTalks",
                                            color = MaterialTheme.colorScheme.primary,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                    onboardingState is co.znxdnd.echotalk.auth.OnboardingState.RecoverableError -> {
                        val errorState = onboardingState as co.znxdnd.echotalk.auth.OnboardingState.RecoverableError
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .echoScreenBackground(),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth(0.9f)
                                    .padding(16.dp),
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 6.dp,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        Icons.Default.WarningAmber,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(44.dp)
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = "Setup Notice",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = errorState.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(20.dp))
                                    Button(
                                        onClick = { onboardingManager.recoverFromStuckState(errorState.userId) },
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text("Resume Setup")
                                    }
                                    if (BuildConfig.DEBUG && errorState.canContinueToApp) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        OutlinedButton(
                                            onClick = { onboardingManager.emergencyEnterApp(errorState.userId) },
                                            modifier = Modifier.fillMaxWidth().height(48.dp),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Text("Enter EchoTalks")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        val navBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        val imeBottomPx = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)
                        val navBottomPx = WindowInsets.navigationBars.getBottom(androidx.compose.ui.platform.LocalDensity.current)
                        val isKeyboardOpen = imeBottomPx > navBottomPx + 8
                        val floatingBarClearance = if (isImmersive || isKeyboardOpen) 0.dp else (78.dp + navBarBottomInset)

                        CompositionLocalProvider(LocalFloatingBottomBarClearance provides floatingBarClearance) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .echoScreenBackground()
                                    .pointerInput(companionController, companionUiState.isCompanionEnabled) {
                                        if (!companionUiState.isCompanionEnabled) return@pointerInput
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                val primary = event.changes.firstOrNull() ?: continue
                                                val touchType = when (event.type) {
                                                    PointerEventType.Press -> TouchInteractionType.PRESS
                                                    PointerEventType.Move -> TouchInteractionType.DRAG_MOVE
                                                    PointerEventType.Release -> TouchInteractionType.RELEASE
                                                    else -> null
                                                }
                                                if (touchType != null) {
                                                    val delta = primary.position - primary.previousPosition
                                                    companionController.onUserPointerEvent(
                                                        TouchEventData(
                                                            type = touchType,
                                                            position = TouchPosition(primary.position.x, primary.position.y),
                                                            deltaX = delta.x,
                                                            deltaY = delta.y
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }
                            ) {
                                Scaffold(
                                    modifier = Modifier.fillMaxSize(),
                                    containerColor = echoScaffoldContainerColor(),
                                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                                    topBar = {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .windowInsetsPadding(
                                                    WindowInsets.statusBars
                                                        .union(WindowInsets.displayCutout)
                                                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                                                )
                                        ) {
                                            if (ownerPreviewSession != null) {
                                                OwnerPreviewBanner(
                                                    targetUser = currentUser,
                                                    onExit = { repository.exitOwnerPreview() }
                                                )
                                            }
                                            if (!isImmersive) {
                                                TopBar(
                                                    currentUser = currentUser,
                                                    onOpenSettings = { showSettingsDialog = true },
                                                    onOpenSoundscapes = { showSoundscapeDialog = true },
                                                    onOpenVault = { showVaultDialog = true },
                                                    onTriggerBackdoor = { showPasscodeDialog = true },
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }
                                ) { innerPadding ->
                                    val immersiveTopPad = if (isImmersive) {
                                        WindowInsets.statusBars
                                            .union(WindowInsets.displayCutout)
                                            .asPaddingValues()
                                            .calculateTopPadding()
                                    } else {
                                        innerPadding.calculateTopPadding()
                                    }
                                    val immersiveBottomPad = if (isImmersive) navBarBottomInset else 0.dp
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .windowInsetsPadding(
                                                WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                                            )
                                    ) {
                                        if (!isImmersive && adaptiveLayout.navigationMode != AdaptiveNavigationMode.BOTTOM_BAR) {
                                            AdaptiveNavigationRail(
                                                activeTab = currentTab,
                                                onTabSelected = { tab ->
                                                    currentTab = tab
                                                    challengeGameId = null
                                                },
                                                mode = adaptiveLayout.navigationMode,
                                                dmBadgeCount = pendingCount,
                                                currentUser = currentUser
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                                .padding(
                                                    top = immersiveTopPad,
                                                    bottom = immersiveBottomPad
                                                )
                                                .then(
                                                    if (isImmersive) {
                                                        Modifier.consumeWindowInsets(
                                                            WindowInsets.statusBars.union(WindowInsets(bottom = immersiveBottomPad))
                                                        )
                                                    } else Modifier
                                                )
                                        ) {
                                        AnimatedContent(
                                            targetState = currentTab,
                                            transitionSpec = {
                                                val fromIdx = NavTab.allTabs.indexOf(initialState)
                                                val toIdx = NavTab.allTabs.indexOf(targetState)
                                                EchoAnimations.smoothSwitchSpec<NavTab>(isForward = toIdx >= fromIdx).invoke(this)
                                            },
                                            label = "TabSwitch"
                                        ) { tab ->
                                            when (tab) {
                                                NavTab.DISCOVER -> {
                                                    DiscoverScreen(
                                                        repository = repository,
                                                        onStartDM = { user ->
                                                            repository.setActivePartner(user.id)
                                                            currentTab = NavTab.DMS
                                                        },
                                                        onViewProfile = { user ->
                                                            selectedProfileUser = user
                                                        },
                                                        onLaunchGameChallenge = { gameId, oppName ->
                                                            challengeGameId = gameId
                                                            challengeOpponent = oppName
                                                            currentTab = NavTab.ARCADE
                                                        }
                                                    )
                                                }
                                                NavTab.ROOMS -> {
                                                    RoomsScreen(
                                                        repository = repository
                                                    )
                                                }
                                                NavTab.DMS -> {
                                                    DMsScreen(
                                                        repository = repository,
                                                        onLaunchGameChallenge = { gameId, oppName ->
                                                            challengeGameId = gameId
                                                            challengeOpponent = oppName
                                                            currentTab = NavTab.ARCADE
                                                        },
                                                        onViewProfile = { user ->
                                                            selectedProfileUser = user
                                                        },
                                                        aiService = aiService
                                                    )
                                                }
                                                NavTab.AI -> {
                                                    GeminiChatScreen(
                                                        onNavigateToTab = { tab ->
                                                            currentTab = tab
                                                            challengeGameId = null
                                                        },
                                                        onStartDMWithDraft = { userId, draft ->
                                                            if (draft.isNotBlank()) {
                                                                personalizationManager.saveDmDraft(userId, draft)
                                                            }
                                                            repository.setActivePartner(userId)
                                                            currentTab = NavTab.DMS
                                                        },
                                                        onOpenSoundscapes = { showSoundscapeDialog = true },
                                                        onOpenVault = { showVaultDialog = true },
                                                        onLaunchGame = { gameId ->
                                                            challengeGameId = gameId
                                                            challengeOpponent = "Friend"
                                                            currentTab = NavTab.ARCADE
                                                        }
                                                    )
                                                }
                                                NavTab.ARCADE -> {
                                                    GamesScreen(
                                                        repository = repository,
                                                        initialGameId = challengeGameId,
                                                        opponentName = challengeOpponent
                                                    )
                                                }
                                                NavTab.PROFILE -> {
                                                    ProfileScreen(
                                                        repository = repository,
                                                        onOpenVault = { showVaultDialog = true },
                                                        onOpenSoundscapes = { showSoundscapeDialog = true },
                                                        onTriggerBackdoor = { showPasscodeDialog = true }
                                                    )
                                                }
                                            }
                                        }
                                        }
                                    }
                                }

                                // Overlapping frosted glass floating BottomNavBar (hidden cleanly when keyboard is open or side rail is used)
                                if (!isImmersive && !isKeyboardOpen && adaptiveLayout.navigationMode == AdaptiveNavigationMode.BOTTOM_BAR) {
                                    val activeTourTargetTab = if (tourState.isVisible && !tourState.showCelebration) {
                                        tourFocusTabForStep(tourState.stepIndex)
                                    } else {
                                        null
                                    }
                                    BottomNavBar(
                                        activeTab = currentTab,
                                        onTabSelected = { tab ->
                                            currentTab = tab
                                            challengeGameId = null
                                        },
                                        dmBadgeCount = pendingCount,
                                        currentUser = currentUser,
                                        tourFocusTab = activeTourTargetTab,
                                        onTabBoundsChanged = { tab, rect ->
                                            tourTabBounds[tab] = rect
                                        },
                                        modifier = Modifier.align(Alignment.BottomCenter)
                                    )
                                }

                                // Non-blocking draggable Living Companion Overlay
                                val hasBlockingOverlay = showSettingsDialog ||
                                    showSoundscapeDialog ||
                                    showSafetyVaultScreen ||
                                    showVaultDialog ||
                                    showPasscodeDialog ||
                                    showEditProfileDialog ||
                                    showCompanionStudio ||
                                    selectedProfileUser != null ||
                                    callUiState.isIncomingVisible ||
                                    callUiState.isModalVisible

                                if (companionUiState.isCompanionEnabled && !callUiState.isIncomingVisible && !callUiState.isModalVisible) {
                                    FloatingLivingCompanionOverlay(
                                        controller = companionController,
                                        isImmersiveScreen = isImmersive,
                                        isPaused = hasBlockingOverlay,
                                        onOpenStudio = { showCompanionStudio = true }
                                    )
                                }
                            }

                // Global Modals
                if (showPasscodeDialog) {
                    PasscodeDialog(
                        onDismiss = { showPasscodeDialog = false },
                        onRoleGranted = { _ -> },
                        repository = repository,
                        isCurrentlyUnlocked = isRoleGatewayUnlocked,
                        serverRole = currentUser.role
                    )
                }

                if (showVaultDialog && isRoleGatewayUnlocked && (currentUser.role == "owner" || currentUser.role == "admin")) {
                    SecretVaultDialog(
                        vaultEntries = vaultEntries,
                        onDeleteEntry = { id -> repository.deleteVaultEntry(id) },
                        onClearAll = { repository.clearVault() },
                        onDismiss = { showVaultDialog = false }
                    )
                }

                if (showSoundscapeDialog) {
                    SoundscapeDialog(
                        player = soundscapePlayer,
                        onDismiss = { showSoundscapeDialog = false }
                    )
                }

                if (showSettingsDialog) {
                    SettingsScreen(
                        repository = repository,
                        onTriggerBackdoor = { showPasscodeDialog = true },
                        onOpenVault = { showVaultDialog = true },
                        onOpenSafetyVault = { showSafetyVaultScreen = true },
                        onDismiss = { showSettingsDialog = false },
                        onOpenEditProfile = { showEditProfileDialog = true },
                        onReplayOnboarding = {
                            onboardingManager.replayOnboarding(currentUser.id)
                        },
                        onOpenUserGuide = {
                            showUserGuideScreen = true
                        }
                    )
                }

                if (showEditProfileDialog) {
                    EditProfileDialog(
                        currentUser = currentUser,
                        repository = repository,
                        onDismiss = { showEditProfileDialog = false }
                    )
                }

                if (selectedProfileUser != null) {
                    FullBleedProfileDialog(
                        user = selectedProfileUser!!,
                        onStartDM = { user ->
                            repository.setActivePartner(user.id)
                            currentTab = NavTab.DMS
                        },
                        onDismiss = { selectedProfileUser = null },
                        onLaunchGameChallenge = { gameId, oppName ->
                            challengeGameId = gameId
                            challengeOpponent = oppName
                            currentTab = NavTab.ARCADE
                        }
                    )
                }

                if (showCompanionStudio) {
                    CompanionStudioDialog(
                        controller = companionController,
                        onDismiss = { showCompanionStudio = false }
                    )
                }

                val canAccessSafetyVault = ownerPreviewSession == null &&
                    (!safetyReviewerRole.isNullOrBlank() ||
                        currentUser.isOfficialOwner ||
                        (isRoleGatewayUnlocked && currentUser.role == "owner"))
                if (showSafetyVaultScreen && canAccessSafetyVault) {
                    Surface(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                            )
                    ) {
                        val openCaseId = activeSafetyCaseId
                        if (adaptiveLayout.isTwoPaneSplit) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                Box(
                                    modifier = Modifier
                                        .weight(0.42f)
                                        .fillMaxHeight()
                                ) {
                                    VaultQueueScreen(
                                        onOpenCase = { caseId -> activeSafetyCaseId = caseId },
                                        onClose = {
                                            activeSafetyCaseId = null
                                            showSafetyVaultScreen = false
                                        },
                                        vaultViewModel = safetyVaultViewModel
                                    )
                                }
                                VerticalDivider(
                                    modifier = Modifier.fillMaxHeight(),
                                    thickness = 1.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(0.58f)
                                        .fillMaxHeight(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (openCaseId != null) {
                                        VaultCaseScreen(
                                            caseId = openCaseId,
                                            currentUserId = currentUser.id,
                                            onBack = { activeSafetyCaseId = null },
                                            vaultViewModel = safetyVaultViewModel
                                        )
                                    } else {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier
                                                .padding(24.dp)
                                                .testTag("vault_split_empty_detail")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.WarningAmber,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(40.dp)
                                            )
                                            Text(
                                                text = "Select a flagged case to review",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                textAlign = TextAlign.Center
                                            )
                                            Text(
                                                text = "Audit trail logs every view and action.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            }
                        } else if (openCaseId != null) {
                            VaultCaseScreen(
                                caseId = openCaseId,
                                currentUserId = currentUser.id,
                                onBack = { activeSafetyCaseId = null },
                                vaultViewModel = safetyVaultViewModel
                            )
                        } else {
                            VaultQueueScreen(
                                onOpenCase = { caseId -> activeSafetyCaseId = caseId },
                                onClose = { showSafetyVaultScreen = false },
                                vaultViewModel = safetyVaultViewModel
                            )
                        }
                    }
                }

                // Global 1-to-1 Voice & Video Calling Overlays (Phase 1)
                if (callUiState.isIncomingVisible && callUiState.incomingInvite != null) {
                    IncomingCallOverlay(
                        invite = callUiState.incomingInvite!!,
                        onAccept = { callController.acceptIncomingCall() },
                        onReject = { callController.rejectIncomingCall() }
                    )
                }

                if (callUiState.isModalVisible) {
                    CallModalDialog(
                        uiState = callUiState,
                        remoteVideoTrack = callRemoteTrack,
                        localVideoTrack = callLocalTrack,
                        onInitRenderer = { renderer -> callController.initVideoRenderer(renderer) },
                        onToggleMute = { callController.toggleMute() },
                        onToggleCamera = { callController.toggleCamera() },
                        onFlipCamera = { callController.flipCamera() },
                        onSelectAudioRoute = { route -> callController.selectAudioRoute(route) },
                        onRetryPermission = { callController.retryPendingPermissions() },
                        onDismissPermissionRationale = { callController.dismissPermissionRationale() },
                        onEndCall = { callController.endCall() },
                        onDismissTerminal = { callController.dismissModal() }
                    )
                }

                if (isAppLocked &&
                    onboardingState is co.znxdnd.echotalk.auth.OnboardingState.Completed &&
                    !callUiState.isIncomingVisible &&
                    !callUiState.isModalVisible
                ) {
                    AppLockScreenOverlay(
                        appLockManager = appLockManager,
                        userName = currentUser.name
                    )
                }

                val canShowFirstTimeTour = onboardingState is co.znxdnd.echotalk.auth.OnboardingState.Completed &&
                    tourState.isVisible &&
                    !isImmersive &&
                    !isAppLocked &&
                    !callUiState.isIncomingVisible &&
                    !callUiState.isModalVisible &&
                    !showSettingsDialog &&
                    !showUserGuideScreen &&
                    !showEditProfileDialog &&
                    !showSoundscapeDialog &&
                    !showSafetyVaultScreen &&
                    !showVaultDialog &&
                    !showPasscodeDialog &&
                    !showCompanionStudio &&
                    selectedProfileUser == null

                if (canShowFirstTimeTour) {
                    FirstTimeTourOverlay(
                        tourState = tourState,
                        tabBounds = tourTabBounds,
                        onNext = { onboardingManager.advanceTourStep() },
                        onBack = { onboardingManager.prevTourStep() },
                        onSkip = { onboardingManager.skipOrDismissTour() },
                        onFinishCelebration = { onboardingManager.skipOrDismissTour() }
                    )
                }
                        }
                    }
                }
            }
        }
    }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntentExtras(intent)
    }

    private fun handleLaunchIntentExtras(launchIntent: Intent?) {
        val dataUri = launchIntent?.data
        if (dataUri != null && dataUri.scheme == "echotalk" && dataUri.host == "chess") {
            val code = dataUri.getQueryParameter("code")
                ?: co.znxdnd.echotalk.data.remote.ChessOnlineRepository.parseChallengeCodeFromUri(dataUri.toString())
            val gameIdParam = dataUri.getQueryParameter("game_id")
            co.znxdnd.echotalk.data.remote.ChessOnlineRepository.getInstance().setPendingNavigation(
                co.znxdnd.echotalk.data.remote.PendingChessNavigation(
                    challengeCode = code,
                    gameId = gameIdParam
                )
            )
            launchIntent.data = null
        }

        val extras = launchIntent?.extras ?: return
        val chessChallengeId = extras.getString("CHESS_CHALLENGE_ID")
        val chessChallengeCode = extras.getString("CHESS_CHALLENGE_CODE")
        val chessGameId = extras.getString("CHESS_GAME_ID")
        if (!chessChallengeId.isNullOrBlank() || !chessChallengeCode.isNullOrBlank() || !chessGameId.isNullOrBlank()) {
            co.znxdnd.echotalk.data.remote.ChessOnlineRepository.getInstance().setPendingNavigation(
                co.znxdnd.echotalk.data.remote.PendingChessNavigation(
                    challengeId = chessChallengeId,
                    challengeCode = chessChallengeCode,
                    gameId = chessGameId,
                    opponentName = extras.getString("CHESS_OPPONENT_NAME")
                )
            )
            launchIntent.removeExtra("CHESS_CHALLENGE_ID")
            launchIntent.removeExtra("CHESS_CHALLENGE_CODE")
            launchIntent.removeExtra("CHESS_GAME_ID")
            launchIntent.removeExtra("CHESS_OPPONENT_NAME")
        }

        val callId = extras.getString("CALL_ID")
        if (!callId.isNullOrBlank()) {
            val callType = extras.getString("CALL_TYPE")
            val callerId = extras.getString("CALLER_ID")
            val callerName = extras.getString("CALLER_NAME")
            co.znxdnd.echotalk.calling.CallController.getInstance().handleNotificationOrDeepLinkIntent(
                callId = callId,
                callTypeWire = callType,
                callerId = callerId,
                callerName = callerName
            )
            launchIntent.removeExtra("CALL_ID")
        }
        val partnerId = extras.getString("ACTIVE_PARTNER_ID")
        if (!partnerId.isNullOrBlank()) {
            pendingNotificationPartnerId = partnerId
            launchIntent.removeExtra("ACTIVE_PARTNER_ID")
        }
        val roomId = extras.getString("ROOM_ID")
        if (!roomId.isNullOrBlank()) {
            pendingNotificationRoomId = roomId
            launchIntent.removeExtra("ROOM_ID")
        }
    }

    override fun onPause() {
        super.onPause()
        co.znxdnd.echotalk.audio.ChessHaptics.getInstance(this).isAppInForeground = false
        LivingCompanionController.getInstance(this).onAppBackgrounded()
        if (SupabaseConfig.isNetworkEnabled &&
            !repository.isPreSignInPreviewSession.value &&
            !repository.isOwnerPreviewActive() &&
            repository.sessionMode.value == SessionMode.AUTHENTICATED
        ) {
            lifecycleScope.launch {
                val repo = SupabaseSocialRepository.getInstance()
                repo.setPresenceSharingEnabled(false)
                repo.updatePresenceHeartbeat(
                    online = false,
                    ghostMode = repository.settings.value.ghostMode,
                    force = true
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        co.znxdnd.echotalk.security.AppLockManager.getInstance(this).onAppBackgrounded()
    }

    override fun onResume() {
        super.onResume()
        co.znxdnd.echotalk.audio.ChessHaptics.getInstance(this).isAppInForeground = true
        co.znxdnd.echotalk.security.AppLockManager.getInstance(this).onAppForegrounded()
        LivingCompanionController.getInstance(this).onAppForegrounded()
        val queueMgr = co.znxdnd.echotalk.data.local.OfflineQueueManager.getInstance(this)
        co.znxdnd.echotalk.utils.ResilienceGuardian.onAppForegrounded(this, repository, queueMgr)
        if (SupabaseConfig.isNetworkEnabled &&
            !repository.isPreSignInPreviewSession.value &&
            !repository.isOwnerPreviewActive() &&
            repository.sessionMode.value == SessionMode.AUTHENTICATED
        ) {
            lifecycleScope.launch {
                val repo = SupabaseSocialRepository.getInstance()
                val visibleOnline = repository.settings.value.onlineStatus && !repository.settings.value.ghostMode
                repo.setPresenceSharingEnabled(visibleOnline)
                repo.updatePresenceHeartbeat(
                    online = repository.settings.value.onlineStatus,
                    ghostMode = repository.settings.value.ghostMode,
                    force = true
                )
                co.znxdnd.echotalk.data.repository.StoriesRepository.getInstance(this@MainActivity)
                    .sweepExpiredStories()
            }
        }
    }

    override fun onDestroy() {
        co.znxdnd.echotalk.audio.ChessHaptics.getInstance(this).isAppInForeground = false
        LivingCompanionController.getInstance(this).onAppBackgrounded()
        co.znxdnd.echotalk.security.AppLockManager.getInstance(this).onAppBackgrounded()
        if (SupabaseConfig.isNetworkEnabled) {
            SupabaseSocialRepository.getInstance().stopGlobalPresence()
        }
        soundscapePlayer.stop()
        co.znxdnd.echotalk.audio.SoundEffectManager.getInstance(this).release()
        co.znxdnd.echotalk.audio.UiSoundManager.getInstance(this).release()
        super.onDestroy()
    }
}

@Composable
fun OwnerPreviewBanner(
    targetUser: User,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("owner_preview_banner"),
        color = Color(0xFFF59E0B),
        contentColor = Color.Black
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = "Preview Warning",
                    modifier = Modifier.size(20.dp),
                    tint = Color.Black
                )
                Text(
                    text = "PREVIEW MODE (Read-Only) • ${targetUser.name}",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = Color.Black
                    ),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onExit,
                modifier = Modifier.testTag("exit_owner_preview_button"),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = Color.Black
                )
            ) {
                Text(
                    text = "Exit Preview",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        }
    }
}
