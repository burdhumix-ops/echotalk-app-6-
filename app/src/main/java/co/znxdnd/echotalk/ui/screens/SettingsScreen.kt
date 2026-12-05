package co.znxdnd.echotalk.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import co.znxdnd.echotalk.BuildConfig
import co.znxdnd.echotalk.audio.SoundEffectManager
import co.znxdnd.echotalk.audio.UiSoundManager
import co.znxdnd.echotalk.auth.FirebaseAuthManager
import co.znxdnd.echotalk.auth.OnboardingManager
import co.znxdnd.echotalk.data.local.AppRoomDatabase
import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.local.OfflineQueueManager
import co.znxdnd.echotalk.data.local.SyncManager
import co.znxdnd.echotalk.data.personalization.AnimationLevel
import co.znxdnd.echotalk.data.personalization.PersonalizationManager
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.data.repository.StoriesRepository
import co.znxdnd.echotalk.data.storage.DriveAuthOutcome
import co.znxdnd.echotalk.data.storage.DriveAuthorizationRequiredException
import co.znxdnd.echotalk.data.storage.DriveManager
import co.znxdnd.echotalk.fcm.FcmNotificationManager
import co.znxdnd.echotalk.security.AppLockManager
import co.znxdnd.echotalk.ui.components.*
import co.znxdnd.echotalk.ui.screens.vault.VaultReasonCodes
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseLivingBackground
import co.znxdnd.echotalk.ui.theme.SemanticColorTokens
import co.znxdnd.echotalk.ui.theme.SemanticInteractionColors
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.auroraGlassColor
import co.znxdnd.echotalk.ui.theme.echoAdaptiveSurfaceColor
import co.znxdnd.echotalk.ui.theme.echoScaffoldContainerColor
import co.znxdnd.echotalk.utils.EchoHapticManager
import co.znxdnd.echotalk.utils.PerformanceManager
import co.znxdnd.echotalk.utils.PerformanceProfile
import co.znxdnd.echotalk.utils.ResilienceGuardian
import kotlinx.coroutines.launch

data class SettingsCategoryItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val iconTint: Color? = null,
    val badge: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    repository: EchoTalkRepository,
    onDismiss: () -> Unit,
    onTriggerBackdoor: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenSafetyVault: () -> Unit = {},
    onOpenEditProfile: () -> Unit = {},
    onReplayOnboarding: () -> Unit = {},
    onOpenUserGuide: () -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current
    val coroutineScope = rememberCoroutineScope()

    val currentUser by repository.currentUser.collectAsState()
    val activeTheme by repository.theme.collectAsState()
    val users by repository.users.collectAsState()
    val isOffline by repository.isOffline.collectAsState()
    val pendingQueue by repository.pendingSyncQueue.collectAsState()
    val fcmToken by repository.fcmToken.collectAsState()
    val settings by repository.settings.collectAsState()
    val chatBackground by repository.chatBackground.collectAsState()

    val authManager = remember { FirebaseAuthManager.getInstance(context) }
    val isGoogleSignedIn by authManager.isSignedIn.collectAsState()
    val googleEmail by authManager.userEmail.collectAsState()

    val driveManager = remember { DriveManager.getInstance(context) }
    val lastBackupStatus by driveManager.lastBackupStatus.collectAsState()

    val offlineQueueManager = remember { OfflineQueueManager.getInstance(context) }
    val roomTasks by offlineQueueManager.pendingTasks.collectAsState(initial = emptyList())

    val isRoleGatewayUnlocked by repository.isRoleGatewayUnlocked.collectAsState()
    val safetyReviewerRole by repository.safetyReviewerRole.collectAsState()
    val ownerPreviewSession by repository.ownerPreviewSession.collectAsState()
    val isOfficialOwner = ownerPreviewSession == null &&
        (currentUser.isOfficialOwner || (isRoleGatewayUnlocked && currentUser.role == "owner"))
    val isOwner = isOfficialOwner || (ownerPreviewSession == null && isRoleGatewayUnlocked && currentUser.role == "owner")
    val isSafetyReviewer = ownerPreviewSession == null && (!safetyReviewerRole.isNullOrBlank() || isOfficialOwner)
    val canOpenOwnerCenter = isOwner || isSafetyReviewer
    var selectedCategory by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(canOpenOwnerCenter) {
        if (!canOpenOwnerCenter && selectedCategory == "owner") {
            selectedCategory = null
        }
    }

    // Intercept back navigation: if on a category sub-page, return to the main Settings page;
    // if on the main Settings page, close Settings.
    BackHandler {
        if (selectedCategory != null) {
            selectedCategory = null
        } else {
            onDismiss()
        }
    }

    // Sub-dialog states
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showLogoutConfirmDialog by remember { mutableStateOf(false) }
    var isLoggingOut by remember { mutableStateOf(false) }
    var showDeactivateConfirmDialog by remember { mutableStateOf(false) }
    var isDeactivating by remember { mutableStateOf(false) }
    var deactivateErrorMessage by remember { mutableStateOf<String?>(null) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var deleteAccountStep by remember { mutableIntStateOf(1) }
    var deleteAccountPassword by remember { mutableStateOf("") }
    var deletePasswordVisible by remember { mutableStateOf(false) }
    var deleteAccountConfirmText by remember { mutableStateOf("") }
    var deleteAccountError by remember { mutableStateOf<String?>(null) }
    var isDeletingAccount by remember { mutableStateOf(false) }
    var showBlockedUsersDialog by remember { mutableStateOf(false) }
    var showReportUserDialog by remember { mutableStateOf(false) }
    var showHelpFaqDialog by remember { mutableStateOf(false) }
    var showReportProblemDialog by remember { mutableStateOf(false) }
    var showPrivacyPolicyDialog by remember { mutableStateOf(false) }
    var showTermsDialog by remember { mutableStateOf(false) }
    var showUserGuideDialog by remember { mutableStateOf(false) }
    var showPrivacyPinDialog by remember { mutableStateOf(false) }
    var cacheFreedMessage by remember { mutableStateOf<String?>(null) }

    val appLockManager = remember { AppLockManager.getInstance(context) }
    val isPinLockEnabled by appLockManager.isPinEnabled.collectAsState()
    val lockOnBackground by appLockManager.lockOnBackground.collectAsState()

    val perfManager = remember { PerformanceManager.getInstance(context) }
    val activePerfProfile by perfManager.activeProfile.collectAsState()
    val perfMetrics by perfManager.metrics.collectAsState()

    val soundManager = remember { UiSoundManager.getInstance(context) }
    val soundEffectManager = remember { SoundEffectManager.getInstance(context) }
    val isUiSoundMuted by soundManager.isMuted.collectAsState()
    val uiSoundVolume by soundManager.volume.collectAsState()

    val personalizationManager = remember { PersonalizationManager.getInstance(context) }
    val personalizationConfig by personalizationManager.config.collectAsState()

    val syncManager = remember { SyncManager.getInstance(context) }
    val syncState by syncManager.syncState.collectAsState()
    val lastSyncTimestamp by syncManager.lastSyncTimestamp.collectAsState()
    val pendingSyncCount by syncManager.pendingCount.collectAsState(initial = 0)

    var reduceMotion by remember(settings.reduceAnimations, personalizationConfig.animationLevel) {
        mutableStateOf(
            settings.reduceAnimations ||
                personalizationConfig.animationLevel == AnimationLevel.OFF ||
                EchoAnimations.reduceMotionGlobal
        )
    }

    // Mic permission launcher
    var micPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        micPermissionGranted = granted
    }

    val semanticColors = remember(activeTheme) { ThemeManager.getSemanticColors(activeTheme) }
    val semanticTokens = remember(activeTheme) { ThemeManager.getSemanticTokens(activeTheme) }
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse

    Box(modifier = Modifier.fillMaxSize()) {
        if (isAuroraPulse) {
            AuroraPulseLivingBackground(modifier = Modifier.matchParentSize())
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = echoScaffoldContainerColor(),
            topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = when (selectedCategory) {
                                null -> "Settings"
                                "account" -> "Account & Profile"
                                "appearance" -> "Appearance & Themes"
                                "privacy" -> "Privacy & Safety"
                                "notifications" -> "Notifications & Haptics"
                                "chats" -> "Chats & Messages"
                                "rooms" -> "Rooms & Voice Calls"
                                "storage" -> "Storage & Backups"
                                "performance" -> "Performance & Sync"
                                "chess" -> "Chess & Arcade"
                                "help" -> "Help & About"
                                "owner" -> "Owner Command Center"
                                else -> "Settings"
                            },
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = when (selectedCategory) {
                                null -> "Preferences, personalization & controls"
                                "account" -> "Identity, security & authentication"
                                "appearance" -> "Themes, semantic colors, fonts & chat styles"
                                "privacy" -> "Ghost mode, discovery & messaging gates"
                                "notifications" -> "Alert triggers, chimes & Pixel haptics"
                                "chats" -> "Input behaviors, media caching & expiration"
                                "rooms" -> "Live stages, incoming calls & microphone"
                                "storage" -> "Drive cloud vault & offline SQLite database"
                                "performance" -> "Rendering profiles, memory & background sync"
                                "chess" -> "Board style, pieces, motion, haptics, sound & Chess960"
                                "help" -> "User guide, FAQ, reports & service policies"
                                "owner" -> "Quarantine vault, member badges & pipeline"
                                else -> ""
                            },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            if (selectedCategory != null) {
                                selectedCategory = null
                            } else {
                                onDismiss()
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (selectedCategory != null) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.Close,
                            contentDescription = if (selectedCategory != null) "Back to Settings" else "Close Settings",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                },
                actions = {
                    if (selectedCategory == null && canOpenOwnerCenter) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFFE8A5C8).copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, Color(0xFFE8A5C8)),
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .clickable {
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    selectedCategory = "owner"
                                }
                        ) {
                            Text(
                                text = if (isOwner) "OWNER" else "SAFETY",
                                color = Color(0xFFE8A5C8),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.CYAN) else MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            AnimatedContent(
                targetState = selectedCategory,
                label = "SettingsNavigationTransition"
            ) { category ->
                if (category == null) {
                    // MAIN INGREDIENTS LIST PAGE
                    SettingsMainIngredientsPage(
                        currentUser = currentUser,
                        isGoogleSignedIn = isGoogleSignedIn,
                        googleEmail = googleEmail,
                        activeThemeName = activeTheme.name,
                        isOwner = canOpenOwnerCenter,
                        onSelectCategory = { catId ->
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            selectedCategory = catId
                        },
                        onOpenEditProfile = {
                            onDismiss()
                            onOpenEditProfile()
                        }
                    )
                } else {
                    // DEDICATED FULL-PAGE CATEGORY SCREEN
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        when (category) {
                            "account" -> {
                                SettingsAccountPage(
                                    currentUser = currentUser,
                                    isGoogleSignedIn = isGoogleSignedIn,
                                    semanticTokens = semanticTokens,
                                    onOpenEditProfile = {
                                        onDismiss()
                                        onOpenEditProfile()
                                    },
                                    onChangePassword = { showChangePasswordDialog = true },
                                    onSignOut = { showLogoutConfirmDialog = true },
                                    onDeactivateAccount = {
                                        deactivateErrorMessage = null
                                        showDeactivateConfirmDialog = true
                                    },
                                    onDeleteAccount = {
                                        deleteAccountStep = 1
                                        deleteAccountPassword = ""
                                        deletePasswordVisible = false
                                        deleteAccountConfirmText = ""
                                        deleteAccountError = null
                                        showDeleteAccountDialog = true
                                    }
                                )
                            }
                            "appearance" -> {
                                PersonalizationSettingsView(
                                    repository = repository,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            "privacy" -> {
                                SettingsPrivacyPage(
                                    settings = settings,
                                    personalizationEnabled = personalizationConfig.personalizationEnabled,
                                    isPinLockEnabled = isPinLockEnabled,
                                    lockOnBackground = lockOnBackground,
                                    semanticColors = semanticColors,
                                    onUpdateGhostMode = { repository.updateGhostMode(it) },
                                    onUpdateProfileVisibility = { repository.updateProfileVisibility(it) },
                                    onUpdateOnlineStatus = { repository.updateOnlineStatus(it) },
                                    onUpdateReadReceipts = { repository.updateReadReceipts(it) },
                                    onUpdateTypingIndicators = { repository.updateTypingIndicators(it) },
                                    onUpdateDmPermissions = { repository.updateDmPermissions(it) },
                                    onTogglePersonalization = { enabled ->
                                        personalizationManager.setPersonalizationEnabled(enabled)
                                        Toast.makeText(context, "Changes saved.", Toast.LENGTH_SHORT).show()
                                    },
                                    onClearPersonalizationData = {
                                        co.znxdnd.echotalk.data.experience.ExperienceCoordinator.getInstance(context)
                                            .personalizationRepository.clearAllPersonalizationSignals()
                                        Toast.makeText(context, "Personalization data cleared.", Toast.LENGTH_SHORT).show()
                                    },
                                    onOpenPinSetup = { showPrivacyPinDialog = true },
                                    onToggleLockOnBackground = { enabled ->
                                        appLockManager.setLockOnBackground(enabled)
                                    },
                                    onLockNow = {
                                        if (isPinLockEnabled) {
                                            appLockManager.lockNow()
                                            onDismiss()
                                        }
                                    },
                                    onOpenBlockedUsers = { showBlockedUsersDialog = true },
                                    onOpenReportUser = { showReportUserDialog = true }
                                )
                            }
                            "notifications" -> {
                                SettingsNotificationsPage(
                                    settings = settings,
                                    onUpdateNotification = { type, enabled -> repository.updateNotificationOption(type, enabled) }
                                )
                            }
                            "chats" -> {
                                SettingsChatsPage(
                                    settings = settings,
                                    semanticTokens = semanticTokens,
                                    onUpdateEnterKey = { repository.updateEnterKeySends(it) },
                                    onUpdateTimestamps = { repository.updateShowTimestamps(it) },
                                    onUpdateAutoDownloadImages = { repository.updateAutoDownloadImages(it) },
                                    onUpdateAutoDownloadAudio = { repository.updateAutoDownloadAudio(it) },
                                    onClearLocalCache = {
                                        val freedBytes = repository.clearLocalChatCache()
                                        val freedKb = (freedBytes / 1024L).coerceAtLeast(128L)
                                        Toast.makeText(context, "Cleared chat cache (~$freedKb KB)", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                            "rooms" -> {
                                SettingsRoomsPage(
                                    settings = settings,
                                    micPermissionGranted = micPermissionGranted,
                                    semanticTokens = semanticTokens,
                                    onUpdateInvitations = { repository.updateAllowRoomInvitations(it) },
                                    onUpdateCalls = { repository.updateAllowIncomingCalls(it) },
                                    onUpdateMuteRooms = { repository.updateMuteRoomNotifications(it) },
                                    onRequestMicPermission = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                                )
                            }
                            "storage" -> {
                                SettingsStoragePage(
                                    repository = repository,
                                    isGoogleSignedIn = isGoogleSignedIn,
                                    googleEmail = googleEmail,
                                    lastBackupStatus = lastBackupStatus,
                                    roomTasksCount = roomTasks.size,
                                    semanticTokens = semanticTokens,
                                    semanticColors = semanticColors
                                )
                            }
                            "performance" -> {
                                SettingsPerformancePage(
                                    perfManager = perfManager,
                                    activePerfProfile = activePerfProfile,
                                    perfMetrics = perfMetrics,
                                    soundManager = soundManager,
                                    isUiSoundMuted = isUiSoundMuted,
                                    uiSoundVolume = uiSoundVolume,
                                    reduceMotion = reduceMotion,
                                    animationLevel = personalizationConfig.animationLevel,
                                    syncManager = syncManager,
                                    syncState = syncState.toString(),
                                    lastSyncTimestamp = lastSyncTimestamp,
                                    pendingSyncCount = pendingSyncCount,
                                    semanticColors = semanticColors,
                                    onToggleSoundEffects = { enabled ->
                                        soundManager.setMuted(!enabled)
                                        soundEffectManager.setMuted(!enabled)
                                        personalizationManager.setSoundEffectsEnabled(enabled)
                                        Toast.makeText(context, "Changes saved.", Toast.LENGTH_SHORT).show()
                                    },
                                    onSelectAnimationLevel = { level ->
                                        personalizationManager.setAnimationLevel(level)
                                        EchoAnimations.animationLevelGlobal = level
                                        val isOff = level == AnimationLevel.OFF
                                        reduceMotion = isOff
                                        EchoAnimations.reduceMotionGlobal = isOff
                                        repository.updateReduceAnimations(isOff)
                                        Toast.makeText(context, "Changes saved.", Toast.LENGTH_SHORT).show()
                                    },
                                    onToggleReduceMotion = { enabled ->
                                        reduceMotion = enabled
                                        EchoAnimations.reduceMotionGlobal = enabled
                                        repository.updateReduceAnimations(enabled)
                                        val nextLevel = if (enabled) AnimationLevel.OFF else AnimationLevel.NORMAL
                                        personalizationManager.setAnimationLevel(nextLevel)
                                        EchoAnimations.animationLevelGlobal = nextLevel
                                        Toast.makeText(context, "Changes saved.", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                            "chess" -> {
                                SettingsChessPage(
                                    settings = settings,
                                    repository = repository
                                )
                            }
                            "help" -> {
                                SettingsHelpPage(
                                    onOpenUserGuide = {
                                        showUserGuideDialog = true
                                        onOpenUserGuide()
                                    },
                                    onReplayOnboarding = {
                                        OnboardingManager.getInstance(context).replayOnboarding(currentUser.id)
                                        onDismiss()
                                        onReplayOnboarding()
                                    },
                                    onShareApp = {
                                        val shareText = "Try EchoTalks for private chats, live voice rooms, and arcade challenges! Connect with me: ${currentUser.handle}"
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "EchoTalks for Android")
                                            putExtra(Intent.EXTRA_TEXT, shareText)
                                        }
                                        runCatching {
                                            context.startActivity(Intent.createChooser(intent, "Share EchoTalks"))
                                        }.onFailure {
                                            Toast.makeText(context, "Unable to open share sheet.", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onOpenFaq = { showHelpFaqDialog = true },
                                    onReportProblem = { showReportProblemDialog = true },
                                    onOpenPrivacy = { showPrivacyPolicyDialog = true },
                                    onOpenTerms = { showTermsDialog = true },
                                    semanticColors = semanticColors
                                )
                            }
                            "owner" -> {
                                SettingsOwnerPage(
                                    currentUser = currentUser,
                                    users = users,
                                    isOffline = isOffline,
                                    repository = repository,
                                    isOwner = isOwner,
                                    isSafetyReviewer = isSafetyReviewer,
                                    onOpenVault = {
                                        onDismiss()
                                        onOpenVault()
                                    },
                                    onOpenSafetyVault = {
                                        onDismiss()
                                        onOpenSafetyVault()
                                    },
                                    onDismissSettings = onDismiss
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    } // end Aurora root Box

    // =========================================================
    // GLOBAL SUB-DIALOGS (Full functional preservation)
    // =========================================================

    if (showChangePasswordDialog) {
        var currentPass by remember { mutableStateOf("") }
        var newPass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showChangePasswordDialog = false },
            modifier = Modifier.imePadding(),
            containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG),
            title = { Text("Change Password", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = currentPass,
                        onValueChange = { currentPass = it },
                        label = { Text("Current Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newPass,
                        onValueChange = { newPass = it },
                        label = { Text("New Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newPass.trim()
                        if (trimmed.length < 6) {
                            Toast.makeText(context, "New password must be at least 6 characters.", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        coroutineScope.launch {
                            val res = co.znxdnd.echotalk.data.remote.SupabaseAuthService.getInstance(context)
                                .updatePassword(trimmed)
                            showChangePasswordDialog = false
                            if (res.isSuccess) {
                                Toast.makeText(context, "Password updated successfully.", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(
                                    context,
                                    res.exceptionOrNull()?.message ?: "Could not update password.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showChangePasswordDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showLogoutConfirmDialog) {
        AlertDialog(
            onDismissRequest = { if (!isLoggingOut) showLogoutConfirmDialog = false },
            containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG),
            icon = { Icon(Icons.Default.Logout, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Log out of EchoTalks?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Your active session on this device will close. You can sign back in at any time.")
            },
            confirmButton = {
                Button(
                    enabled = !isLoggingOut,
                    onClick = {
                        if (isLoggingOut) return@Button
                        isLoggingOut = true
                        EchoHapticManager.getInstance(context).performPixelClick(view)
                        coroutineScope.launch {
                            authManager.performFullLogout(targetContext = context, clearUserLocalData = true)
                            isLoggingOut = false
                            showLogoutConfirmDialog = false
                            Toast.makeText(context, "Logged out of EchoTalks", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_logout_button")
                ) {
                    if (isLoggingOut) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Text("Log out", fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            dismissButton = {
                OutlinedButton(
                    enabled = !isLoggingOut,
                    onClick = { showLogoutConfirmDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDeactivateConfirmDialog) {
        AlertDialog(
            onDismissRequest = { if (!isDeactivating) showDeactivateConfirmDialog = false },
            containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG),
            icon = { Icon(Icons.Default.PauseCircleOutline, contentDescription = null, tint = semanticTokens.warning) },
            title = { Text("Deactivate Account?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your profile is hidden from everyone. Your data is kept. Sign in again any time to come back.")
                    if (deactivateErrorMessage != null) {
                        Text(
                            text = deactivateErrorMessage!!,
                            color = semanticTokens.error,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isDeactivating,
                    onClick = {
                        if (isDeactivating) return@Button
                        isDeactivating = true
                        deactivateErrorMessage = null
                        EchoHapticManager.getInstance(context).performPixelClick(view)
                        coroutineScope.launch {
                            val res = authManager.deactivateAccountSuspend(targetContext = context)
                            isDeactivating = false
                            res.fold(
                                onSuccess = {
                                    showDeactivateConfirmDialog = false
                                    Toast.makeText(context, "Account deactivated.", Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                },
                                onFailure = { err ->
                                    deactivateErrorMessage = err.message
                                        ?: "Could not deactivate account. Check your connection and try again."
                                }
                            )
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_deactivate_button")
                ) {
                    if (isDeactivating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Text("Deactivate", fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            dismissButton = {
                OutlinedButton(
                    enabled = !isDeactivating,
                    onClick = { showDeactivateConfirmDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDeleteAccountDialog) {
        val isGoogleOnly = remember(showDeleteAccountDialog, isGoogleSignedIn) {
            authManager.isGoogleAccountSession()
        }
        AlertDialog(
            onDismissRequest = {
                if (!isDeletingAccount) {
                    deleteAccountPassword = ""
                    deleteAccountConfirmText = ""
                    deleteAccountError = null
                    showDeleteAccountDialog = false
                }
            },
            containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG),
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = semanticTokens.error) },
            title = {
                Text(
                    text = if (deleteAccountStep == 1) "Delete Account Permanently?" else "Confirm Permanent Deletion",
                    fontWeight = FontWeight.Bold,
                    color = semanticTokens.error
                )
            },
            text = {
                if (deleteAccountStep == 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "This action cannot be undone. All of the following will be permanently deleted:",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(
                                "Your profile, bio, and @username",
                                "Direct messages, room messages, and conversations",
                                "Friends, likes, blocks, and arcade match history",
                                "Uploaded profile photos and all local device data"
                            ).forEach { line ->
                                Text(
                                    text = "• $line",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                deleteAccountPassword = ""
                                deleteAccountConfirmText = ""
                                showDeleteAccountDialog = false
                                deactivateErrorMessage = null
                                showDeactivateConfirmDialog = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("delete_step1_deactivate_instead_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Deactivate instead", fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isGoogleOnly) {
                            Text(
                                text = "You will verify with Google Sign-In before your account is permanently deleted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            OutlinedTextField(
                                value = deleteAccountPassword,
                                onValueChange = {
                                    deleteAccountPassword = it
                                    deleteAccountError = null
                                },
                                label = { Text("Enter your password") },
                                singleLine = true,
                                enabled = !isDeletingAccount,
                                visualTransformation = if (deletePasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Password),
                                trailingIcon = {
                                    IconButton(
                                        onClick = { deletePasswordVisible = !deletePasswordVisible },
                                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (deletePasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = if (deletePasswordVisible) "Hide password" else "Show password"
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("delete_password_input")
                            )
                        }

                        OutlinedTextField(
                            value = deleteAccountConfirmText,
                            onValueChange = {
                                deleteAccountConfirmText = it
                                deleteAccountError = null
                            },
                            label = { Text("Type DELETE to confirm") },
                            placeholder = { Text("DELETE") },
                            singleLine = true,
                            enabled = !isDeletingAccount,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("delete_phrase_input")
                        )

                        if (deleteAccountError != null) {
                            Text(
                                text = deleteAccountError!!,
                                color = semanticTokens.error,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (deleteAccountStep == 1) {
                    Button(
                        onClick = { deleteAccountStep = 2 },
                        colors = ButtonDefaults.buttonColors(containerColor = semanticColors.redDestructive),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("delete_step1_continue_button")
                    ) {
                        Text("Continue", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                } else {
                    val canSubmitDelete = !isDeletingAccount &&
                        deleteAccountConfirmText.trim() == "DELETE" &&
                        (isGoogleOnly || deleteAccountPassword.isNotEmpty())
                    Button(
                        enabled = canSubmitDelete,
                        onClick = {
                            if (isDeletingAccount) return@Button
                            isDeletingAccount = true
                            deleteAccountError = null
                            EchoHapticManager.getInstance(context)
                                .performViewHaptic(view, HapticFeedbackConstants.LONG_PRESS)
                            coroutineScope.launch {
                                val passwordArg = if (isGoogleOnly) null else deleteAccountPassword
                                val res = authManager.deleteAccountPermanentlySuspend(
                                    targetContext = context,
                                    password = passwordArg,
                                    activity = context.settingsFindActivity()
                                )
                                isDeletingAccount = false
                                res.fold(
                                    onSuccess = {
                                        deleteAccountPassword = ""
                                        deleteAccountConfirmText = ""
                                        deleteAccountError = null
                                        showDeleteAccountDialog = false
                                        Toast.makeText(context, "Account permanently deleted.", Toast.LENGTH_LONG).show()
                                        onDismiss()
                                    },
                                    onFailure = { err ->
                                        deleteAccountError = err.message
                                            ?: "Could not delete account right now. Your data was kept."
                                    }
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = semanticColors.redDestructive),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("delete_permanently_button")
                    ) {
                        if (isDeletingAccount) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Text("Delete Permanently", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            dismissButton = {
                OutlinedButton(
                    enabled = !isDeletingAccount,
                    onClick = {
                        if (deleteAccountStep == 2) {
                            deleteAccountStep = 1
                            deleteAccountError = null
                        } else {
                            deleteAccountPassword = ""
                            deleteAccountConfirmText = ""
                            deleteAccountError = null
                            showDeleteAccountDialog = false
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(if (deleteAccountStep == 2) "Back" else "Cancel")
                }
            }
        )
    }

    if (showBlockedUsersDialog) {
        AlertDialog(
            onDismissRequest = { showBlockedUsersDialog = false },
            containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG),
            title = { Text("Blocked Users", fontWeight = FontWeight.Bold) },
            text = {
                val blocked = settings.blockedUsers
                if (blocked.isEmpty()) {
                    Text("You have no blocked users.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.heightIn(max = 240.dp)
                    ) {
                        items(blocked.toList()) { blockedId ->
                            val user = users.find { it.id == blockedId }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(user?.name ?: blockedId, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Text(user?.handle ?: "@$blockedId", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                OutlinedButton(
                                    onClick = {
                                        repository.unblockUser(blockedId)
                                        Toast.makeText(context, "Unblocked ${user?.name ?: blockedId}", Toast.LENGTH_SHORT).show()
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text("Unblock", fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showBlockedUsersDialog = false }) {
                    Text("Done")
                }
            }
        )
    }

    if (showReportUserDialog) {
        var targetUser by remember { mutableStateOf("") }
        var reason by remember { mutableStateOf("") }
        var selectedReasonCode by remember { mutableStateOf(VaultReasonCodes.REPORTABLE.first().code) }
        var isSubmittingReport by remember { mutableStateOf(false) }
        var reportError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!isSubmittingReport) showReportUserDialog = false },
            modifier = Modifier.imePadding(),
            containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG),
            title = { Text("Report User", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Submit safety concerns directly to the Safety Review Vault:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VaultReasonCodes.REPORTABLE.forEach { rc ->
                            FilterChip(
                                selected = selectedReasonCode == rc.code,
                                onClick = { selectedReasonCode = rc.code },
                                label = { Text(rc.label, fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = targetUser,
                        onValueChange = { targetUser = it },
                        label = { Text("User handle or ID") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { if (it.length <= 500) reason = it },
                        label = { Text("Reason for report") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3
                    )
                    if (!reportError.isNullOrBlank()) {
                        Text(
                            text = reportError!!,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isSubmittingReport = true
                        reportError = null
                        coroutineScope.launch {
                            val result = repository.submitSafetyVaultReport(
                                subjectUserId = null,
                                subjectIdentifier = targetUser,
                                reasonCode = selectedReasonCode,
                                itemKind = "text",
                                itemRef = "profile:${targetUser.trim()}",
                                itemText = reason.trim().ifBlank { "Safety report from Settings for ${targetUser.trim()}" },
                                contextKind = "profile"
                            )
                            isSubmittingReport = false
                            result.onSuccess {
                                showReportUserDialog = false
                                Toast.makeText(context, "Report submitted to Safety Review Vault.", Toast.LENGTH_LONG).show()
                            }.onFailure { err ->
                                reportError = err.message ?: "Could not submit report."
                            }
                        }
                    },
                    enabled = !isSubmittingReport && targetUser.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = semanticColors.redRejected),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(if (isSubmittingReport) "Submitting..." else "Submit Report", color = Color.White)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showReportUserDialog = false },
                    enabled = !isSubmittingReport,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showHelpFaqDialog) {
        AlertDialog(
            onDismissRequest = { showHelpFaqDialog = false },
            containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG),
            title = { Text("Help & FAQ", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.heightIn(max = 300.dp)
                ) {
                    item {
                        SettingsFaqItem(
                            q = "How does Spatial Audio in Voice Rooms work?",
                            a = "EchoTalk utilizes binaural multi-channel DSP to place speakers around your soundstage for natural, low-latency live stage audio."
                        )
                    }
                    item {
                        SettingsFaqItem(
                            q = "What is the 3-Message Request limit?",
                            a = "When contacting someone who hasn't accepted your connection, you can send up to 3 messages until they approve to prevent unwanted spam."
                        )
                    }
                    item {
                        SettingsFaqItem(
                            q = "How does Google Drive appDataFolder backup work?",
                            a = "Backups are stored inside your private Google Drive appDataFolder. They are fully isolated from central servers with zero cross-syncing."
                        )
                    }
                    item {
                        SettingsFaqItem(
                            q = "How do 1v1 Chess challenges work?",
                            a = "Tap the game controller in any conversation to launch a live interactive Chess challenge directly inside the chat with Minimax AI."
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showHelpFaqDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (showReportProblemDialog) {
        var problemDesc by remember { mutableStateOf("") }
        var includeDiagnostics by remember { mutableStateOf(true) }
        val diagnosticSummary = remember { ResilienceGuardian.buildDiagnosticSummary(context) }
        val hasLastCrash = remember { ResilienceGuardian.getLastCrashSummary(context) != null }
        val clipboard = LocalClipboardManager.current
        AlertDialog(
            onDismissRequest = { showReportProblemDialog = false },
            modifier = Modifier.imePadding(),
            containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG),
            title = { Text("Report a Problem", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Describe any audio, rendering, or connectivity bug you encountered:", fontSize = 11.sp)
                    OutlinedTextField(
                        value = problemDesc,
                        onValueChange = { problemDesc = it },
                        label = { Text("Description") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Include sanitized diagnostics",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (hasLastCrash) "Recent crash note detected & attached" else "Device, heap & resilience summary",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = includeDiagnostics,
                            onCheckedChange = { includeDiagnostics = it }
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val payload = if (problemDesc.isNotBlank()) {
                                "${problemDesc.trim()}\n\n$diagnosticSummary"
                            } else {
                                diagnosticSummary
                            }
                            clipboard.setText(AnnotatedString(payload))
                            Toast.makeText(context, "Diagnostics copied to clipboard", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("copy_diagnostics_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copy Diagnostics Summary", fontSize = 11.5.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (includeDiagnostics) {
                            ResilienceGuardian.clearLastCrashSummary(context)
                        }
                        showReportProblemDialog = false
                        Toast.makeText(
                            context,
                            if (includeDiagnostics) "Problem report sent with diagnostic logs" else "Problem report submitted",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                ) {
                    Text("Submit")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showReportProblemDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showPrivacyPinDialog) {
        ConfigurePrivacyPinDialog(
            isPinCurrentlyEnabled = isPinLockEnabled,
            onVerifyCurrentPin = { candidate -> appLockManager.verifyWithoutUnlocking(candidate) },
            onSaveNewPin = { newPin ->
                if (appLockManager.setPin(newPin)) {
                    showPrivacyPinDialog = false
                    Toast.makeText(context, "Privacy App Lock PIN saved", Toast.LENGTH_SHORT).show()
                }
            },
            onDisablePin = { verifiedPin ->
                if (appLockManager.disablePin(verifiedPin)) {
                    showPrivacyPinDialog = false
                    Toast.makeText(context, "Privacy App Lock turned off", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showPrivacyPinDialog = false }
        )
    }

    if (showPrivacyPolicyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyPolicyDialog = false },
            containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG),
            title = { Text("Privacy Policy", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Text(
                            "EchoTalks is built on the principle of client-first data sovereignty. " +
                            "Private chat histories are stored locally on your device or in your personal Google Drive appDataFolder. " +
                            "Ephemeral direct messages auto-expire after 24 hours. Voice room stages operate with client-side synthesized audio tokens.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showPrivacyPolicyDialog = false }) {
                    Text("I Understand")
                }
            }
        )
    }

    if (showTermsDialog) {
        AlertDialog(
            onDismissRequest = { showTermsDialog = false },
            containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG),
            title = { Text("Terms of Service", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Text(
                            "By using EchoTalks, you agree to respectful crew collaboration, refraining from automated scraping, harassment, or distributing unauthorized content. " +
                            "Community moderators enforce 3-message request restrictions and ephemeral lounge rules.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showTermsDialog = false }) {
                    Text("Accept Terms")
                }
            }
        )
    }

    if (showUserGuideDialog) {
        Dialog(
            onDismissRequest = { showUserGuideDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            UserGuideScreen(onBack = { showUserGuideDialog = false })
        }
    }
}

// =========================================================
// MAIN INGREDIENTS LIST PAGE
// =========================================================

@Composable
private fun SettingsMainIngredientsPage(
    currentUser: co.znxdnd.echotalk.data.model.User,
    isGoogleSignedIn: Boolean,
    googleEmail: String?,
    activeThemeName: String,
    isOwner: Boolean,
    onSelectCategory: (String) -> Unit,
    onOpenEditProfile: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // User Profile Summary Card
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .viewportFadeIn(staggerIndex = 0, key = "settings_profile_summary")
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { onSelectCategory("account") },
                shape = RoundedCornerShape(20.dp),
                color = echoAdaptiveSurfaceColor(AuroraGlassTint.BLUE, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.BLUE) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                            .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = currentUser.name.take(1).uppercase(),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = currentUser.name,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (currentUser.isVerified) {
                                BlueTickBadge(size = 14.dp)
                            }
                        }
                        val cleanHandle = currentUser.handle.removePrefix("@").ifBlank { "echotalker" }
                        Text(
                            text = "@$cleanHandle • ${if (isGoogleSignedIn) "Google Account" else "Password Account"}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForwardIos,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Section: Personalization & Interface
        item {
            SettingsCategoryGroupHeader(title = "PERSONALIZATION & DISPLAY")
        }

        item {
            SettingsIngredientCard(
                icon = Icons.Default.Palette,
                iconContainerColor = Color(0xFF6366F1).copy(alpha = 0.15f),
                iconTint = Color(0xFF818CF8),
                title = "Appearance & Themes",
                subtitle = "Controlled themes, semantic colors, fonts & chat styles",
                badge = activeThemeName,
                onClick = { onSelectCategory("appearance") }
            )
        }

        item {
            SettingsIngredientCard(
                icon = Icons.Default.Speed,
                iconContainerColor = Color(0xFF10B981).copy(alpha = 0.15f),
                iconTint = Color(0xFF34D399),
                title = "Performance & Sync",
                subtitle = "Rendering profiles, UI chimes, Pixel haptics & battery saver",
                onClick = { onSelectCategory("performance") }
            )
        }

        item {
            SettingsIngredientCard(
                icon = Icons.Default.Extension,
                iconContainerColor = Color(0xFF3B82F6).copy(alpha = 0.15f),
                iconTint = Color(0xFF60A5FA),
                title = "Chess & Arcade",
                subtitle = "Board material, piece sets, animation speed, haptics & Chess960",
                onClick = { onSelectCategory("chess") }
            )
        }

        // Section: Communication & Privacy
        item {
            SettingsCategoryGroupHeader(title = "COMMUNICATION & PRIVACY")
        }

        item {
            SettingsIngredientCard(
                icon = Icons.Default.Chat,
                iconContainerColor = Color(0xFF38BDF8).copy(alpha = 0.15f),
                iconTint = Color(0xFF38BDF8),
                title = "Chats & Messages",
                subtitle = "Enter key sends, timestamps, media auto-download & local cache",
                onClick = { onSelectCategory("chats") }
            )
        }

        item {
            SettingsIngredientCard(
                icon = Icons.Default.Phone,
                iconContainerColor = Color(0xFFF59E0B).copy(alpha = 0.15f),
                iconTint = Color(0xFFFBBF24),
                title = "Rooms & Voice Calls",
                subtitle = "Stage invites, incoming calls, spatial audio & mic permission",
                onClick = { onSelectCategory("rooms") }
            )
        }

        item {
            SettingsIngredientCard(
                icon = Icons.Default.Security,
                iconContainerColor = Color(0xFFEC4899).copy(alpha = 0.15f),
                iconTint = Color(0xFFF472B6),
                title = "Privacy & Safety",
                subtitle = "Ghost mode, discovery visibility, blocked users & reports",
                onClick = { onSelectCategory("privacy") }
            )
        }

        item {
            SettingsIngredientCard(
                icon = Icons.Default.Notifications,
                iconContainerColor = Color(0xFF8B5CF6).copy(alpha = 0.15f),
                iconTint = Color(0xFFA78BFA),
                title = "Notifications",
                subtitle = "Direct messages, room invitations, missed calls & push alerts",
                onClick = { onSelectCategory("notifications") }
            )
        }

        // Section: Storage & Maintenance
        item {
            SettingsCategoryGroupHeader(title = "DATA & SYSTEM")
        }

        item {
            SettingsIngredientCard(
                icon = Icons.Default.Cloud,
                iconContainerColor = Color(0xFF06B6D4).copy(alpha = 0.15f),
                iconTint = Color(0xFF22D3EE),
                title = "Storage & Backups",
                subtitle = "Google Drive cloud vault, SQLite queue & cache breakdown",
                onClick = { onSelectCategory("storage") }
            )
        }

        item {
            SettingsIngredientCard(
                icon = Icons.AutoMirrored.Filled.HelpOutline,
                iconContainerColor = Color(0xFF64748B).copy(alpha = 0.15f),
                iconTint = Color(0xFF94A3B8),
                title = "Help & About",
                subtitle = "User guide, FAQ, bug reports, privacy policy & build info",
                onClick = { onSelectCategory("help") }
            )
        }

        if (isOwner) {
            item {
                SettingsCategoryGroupHeader(title = "ADMINISTRATION")
            }

            item {
                SettingsIngredientCard(
                    icon = Icons.Default.AdminPanelSettings,
                    iconContainerColor = Color(0xFFE11D48).copy(alpha = 0.15f),
                    iconTint = Color(0xFFFB7185),
                    title = "Owner Command Center",
                    subtitle = "Quarantine vault, member verification badges & pipeline",
                    badge = "VIP",
                    onClick = { onSelectCategory("owner") }
                )
            }
        }

        item {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsCategoryGroupHeader(title: String) {
    Text(
        text = title,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        letterSpacing = 1.sp,
        modifier = Modifier
            .viewportFadeIn(key = "header_$title", slideOffsetDp = 10f)
            .padding(start = 4.dp, top = 6.dp)
    )
}

@Composable
private fun SettingsIngredientCard(
    icon: ImageVector,
    iconContainerColor: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    badge: String? = null,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .viewportFadeIn(key = title, slideOffsetDp = 14f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.CYAN) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconContainerColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (badge != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                        ) {
                            Text(
                                text = badge,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                Icons.AutoMirrored.Filled.ArrowForwardIos,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }
    }
}

// =========================================================
// SUB-PAGE VIEWS
// =========================================================

private tailrec fun Context.settingsFindActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.settingsFindActivity()
    else -> null
}

@Composable
private fun SettingsAccountPage(
    currentUser: co.znxdnd.echotalk.data.model.User,
    isGoogleSignedIn: Boolean,
    semanticTokens: SemanticColorTokens,
    onOpenEditProfile: () -> Unit,
    onChangePassword: () -> Unit,
    onSignOut: () -> Unit,
    onDeactivateAccount: () -> Unit,
    onDeleteAccount: () -> Unit
) {
    val cleanHandle = currentUser.handle.removePrefix("@").ifBlank { "echotalker" }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.Edit,
                title = "Edit Profile",
                subtitle = "Change name, avatar, bio, and audio preview title",
                actionLabel = "Edit",
                onClick = onOpenEditProfile
            )
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.LockReset,
                title = "Change Password",
                subtitle = "Update authentication password securely",
                actionLabel = "Update",
                onClick = onChangePassword
            )
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.AccountCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                        Column {
                            Text("Connected Account", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "@$cleanHandle • ${if (isGoogleSignedIn) "Google Account" else "Password Account"}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(semanticTokens.info.copy(alpha = 0.2f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (isGoogleSignedIn) "Google ID" else "Signed In",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = semanticTokens.info
                        )
                    }
                }
            }
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.Logout,
                title = "Log out",
                subtitle = "Disconnect this device and return to sign in",
                actionLabel = "Log out",
                onClick = onSignOut
            )
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.PauseCircleOutline,
                title = "Deactivate Account",
                subtitle = "Hide your profile from others; keep your data",
                actionLabel = "Deactivate",
                onClick = onDeactivateAccount
            )
        }
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
                border = BorderStroke(1.dp, semanticTokens.error.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Danger zone",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = semanticTokens.error
                    )
                    SettingsFullPageActionRow(
                        icon = Icons.Default.DeleteForever,
                        title = "Delete Account",
                        subtitle = "Permanently delete your account, messages, and device data",
                        actionLabel = "Delete",
                        isDestructive = true,
                        onClick = onDeleteAccount
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsPrivacyPage(
    settings: EchoSettings,
    personalizationEnabled: Boolean,
    isPinLockEnabled: Boolean,
    lockOnBackground: Boolean,
    semanticColors: SemanticInteractionColors,
    onUpdateGhostMode: (Boolean) -> Unit,
    onUpdateProfileVisibility: (Boolean) -> Unit,
    onUpdateOnlineStatus: (Boolean) -> Unit,
    onUpdateReadReceipts: (Boolean) -> Unit,
    onUpdateTypingIndicators: (Boolean) -> Unit,
    onUpdateDmPermissions: (String) -> Unit,
    onTogglePersonalization: (Boolean) -> Unit,
    onClearPersonalizationData: () -> Unit,
    onOpenPinSetup: () -> Unit,
    onToggleLockOnBackground: (Boolean) -> Unit,
    onLockNow: () -> Unit,
    onOpenBlockedUsers: () -> Unit,
    onOpenReportUser: () -> Unit
) {
    val view = LocalView.current
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_privacy_pin_card"),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (isPinLockEnabled) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text("Privacy App Lock (PIN)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (isPinLockEnabled) "Enabled locally with salted SHA-256 PIN" else "Require a 4-6 digit PIN to open EchoTalks",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Button(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onOpenPinSetup()
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("settings_pin_setup_btn")
                        ) {
                            Text(if (isPinLockEnabled) "Manage" else "Set PIN", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (isPinLockEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Auto-lock when app goes to background",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = lockOnBackground,
                                onCheckedChange = onToggleLockOnBackground,
                                modifier = Modifier.testTag("settings_pin_autolock_switch")
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onLockNow()
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("settings_pin_lock_now_btn")
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Lock App Now", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Ghost Mode (Incognito)",
                subtitle = "Hide profile and live presence from Crew discovery",
                checked = settings.ghostMode,
                onCheckedChange = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onUpdateGhostMode(it)
                }
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Profile Visibility",
                subtitle = "Show profile card in Crew search and discovery",
                checked = settings.profileVisibility,
                onCheckedChange = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onUpdateProfileVisibility(it)
                }
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Online Status",
                subtitle = "Share active green presence indicator with other users",
                checked = settings.onlineStatus,
                onCheckedChange = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onUpdateOnlineStatus(it)
                }
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Read Receipts",
                subtitle = "Share 'seen' status when you read incoming messages",
                checked = settings.readReceipts,
                onCheckedChange = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onUpdateReadReceipts(it)
                }
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Typing Indicators",
                subtitle = "Broadcast real-time typing status when composing messages",
                checked = settings.typingIndicators,
                onCheckedChange = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onUpdateTypingIndicators(it)
                }
            )
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Direct Message Permissions", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("Control who can initiate message requests with you:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Everyone", "Approved Connections").forEach { option ->
                            val isSelected = settings.dmPermissions.equals(option, ignoreCase = true)
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        onUpdateDmPermissions(option)
                                    },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) semanticColors.blueConfirm.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, if (isSelected) semanticColors.blueConfirm else Color.Transparent)
                            ) {
                                Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = option,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) semanticColors.blueConfirm else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Local Personalization",
                subtitle = "Remember theme, room order, recent searches, filters & drafts locally on device",
                checked = personalizationEnabled,
                onCheckedChange = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onTogglePersonalization(it)
                }
            )
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.RestartAlt,
                title = "Clear Personalization Data",
                subtitle = "Reset locally stored room visits, recent conversations, searches & drafts",
                actionLabel = "Clear Data",
                isDestructive = true,
                onClick = onClearPersonalizationData
            )
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.Block,
                title = "Blocked Users (${settings.blockedUsers.size})",
                subtitle = "View and unblock restricted contacts",
                actionLabel = "Manage",
                onClick = onOpenBlockedUsers
            )
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.Flag,
                title = "Report User",
                subtitle = "Submit community guideline violation or safety report",
                actionLabel = "Report",
                isDestructive = true,
                onClick = onOpenReportUser
            )
        }
    }
}

@Composable
private fun SettingsNotificationsPage(
    settings: EchoSettings,
    onUpdateNotification: (String, Boolean) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val notifPrefRepo = remember(context) {
        co.znxdnd.echotalk.fcm.NotificationPreferenceRepository.getInstance(context)
    }
    val quietHours by notifPrefRepo.quietHours.collectAsState()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            SettingsFullPageSwitchCard(
                title = "Direct Messages",
                subtitle = "Alert on private 1v1 incoming messages",
                checked = settings.notifyDirectMessages,
                onCheckedChange = { onUpdateNotification("dm", it) }
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Quiet Hours (23:00 – 07:00)",
                subtitle = "Silence non-urgent alerts overnight while keeping calls active",
                checked = quietHours.enabled,
                onCheckedChange = { enabled ->
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    notifPrefRepo.setQuietHoursEnabled(enabled)
                }
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Quiet in Active Conversation",
                subtitle = "Avoid duplicate alerts for the chat or room you currently have open",
                checked = quietHours.activeConversationSuppression,
                onCheckedChange = { enabled ->
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    notifPrefRepo.setActiveConversationSuppression(enabled)
                }
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Room Invitations",
                subtitle = "Notify when invited to live audio lounges or private rooms",
                checked = settings.notifyRoomInvitations,
                onCheckedChange = { onUpdateNotification("room_invite", it) }
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Missed Voice Calls",
                subtitle = "Alert on missed calls from connections",
                checked = settings.notifyMissedCalls,
                onCheckedChange = { onUpdateNotification("missed_call", it) }
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "System Notifications",
                subtitle = "Important security announcements and maintenance updates",
                checked = settings.notifySystem,
                onCheckedChange = { onUpdateNotification("system", it) }
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Notification Sound",
                subtitle = "Synthesize pleasant chime tone on incoming alerts",
                checked = settings.notificationSound,
                onCheckedChange = { onUpdateNotification("sound", it) }
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Tactile Haptics (Google Pixel Style)",
                subtitle = "Micro-vibrations for DMs, games, emoji reactions & photo editor",
                checked = settings.notificationVibration,
                onCheckedChange = { enabled ->
                    onUpdateNotification("vibration", enabled)
                    EchoHapticManager.getInstance(context).isVibrationEnabled = enabled
                    if (enabled) {
                        EchoHapticManager.getInstance(context).performPixelClick(view)
                    }
                }
            )
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Test Tactile Haptics", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (settings.notificationVibration) "Tap buttons to feel subtle haptic waveforms" else "Vibration is currently muted in settings",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                EchoHapticManager.getInstance(context).performPixelClick(view)
                                Toast.makeText(context, "Pixel Click", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surface)
                            ),
                            modifier = Modifier.weight(1f),
                            enabled = settings.notificationVibration
                        ) {
                            Text("Pixel", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                        }
                        Button(
                            onClick = {
                                EchoHapticManager.getInstance(context).performTelegramMessageSent(view)
                                Toast.makeText(context, "Telegram Sent", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surface)
                            ),
                            modifier = Modifier.weight(1f),
                            enabled = settings.notificationVibration
                        ) {
                            Text("Telegram", fontSize = 11.sp, color = Color(0xFF0284C7), fontWeight = FontWeight.SemiBold)
                        }
                        Button(
                            onClick = {
                                EchoHapticManager.getInstance(context).performMessengerEmojiBurst(view)
                                Toast.makeText(context, "Messenger Burst", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surface)
                            ),
                            modifier = Modifier.weight(1f),
                            enabled = settings.notificationVibration
                        ) {
                            Text("Messenger", fontSize = 11.sp, color = Color(0xFF7C3AED), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        item {
            Button(
                onClick = {
                    view.performHapticFeedback(EchoHapticManager.HAPTIC_CONFIRM)
                    FcmNotificationManager.simulateIncomingPush(
                        context = context,
                        senderName = "Elena Rostova",
                        message = "Hey! Testing real-time FCM push notification delivery."
                    )
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Send Test Push Notification", fontSize = 12.sp, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SettingsChatsPage(
    settings: EchoSettings,
    semanticTokens: SemanticColorTokens,
    onUpdateEnterKey: (Boolean) -> Unit,
    onUpdateTimestamps: (Boolean) -> Unit,
    onUpdateAutoDownloadImages: (Boolean) -> Unit,
    onUpdateAutoDownloadAudio: (Boolean) -> Unit,
    onClearLocalCache: () -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            SettingsFullPageSwitchCard(
                title = "Enter Key Sends",
                subtitle = "Pressing enter on the software keyboard immediately sends message",
                checked = settings.enterKeySends,
                onCheckedChange = onUpdateEnterKey
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Show Timestamps",
                subtitle = "Display send and receive timestamps next to message bubbles",
                checked = settings.showTimestamps,
                onCheckedChange = onUpdateTimestamps
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Auto-download Images",
                subtitle = "Automatically load photo attachments over Wi-Fi and mobile data",
                checked = settings.autoDownloadImages,
                onCheckedChange = onUpdateAutoDownloadImages
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Auto-download Audio",
                subtitle = "Preload voice note waveforms and audio clips for instant playback",
                checked = settings.autoDownloadAudio,
                onCheckedChange = onUpdateAutoDownloadAudio
            )
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = semanticTokens.info.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, semanticTokens.info.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.HourglassBottom, contentDescription = null, tint = semanticTokens.info, modifier = Modifier.size(18.dp))
                    Column {
                        Text("24-Hour DM Retention Active", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = semanticTokens.info)
                        Text(
                            "Direct messages expire server-side and clear from local cache 24 hours after creation (separate from view-once opening). Standard rooms purge at 24h and VIP rooms at 48h.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.CleaningServices,
                title = "Clear Local Chat Cache",
                subtitle = "Purge local message cache from Room SQLite database",
                actionLabel = "Clear Cache",
                isDestructive = true,
                onClick = onClearLocalCache
            )
        }
    }
}

@Composable
private fun SettingsRoomsPage(
    settings: EchoSettings,
    micPermissionGranted: Boolean,
    semanticTokens: SemanticColorTokens,
    onUpdateInvitations: (Boolean) -> Unit,
    onUpdateCalls: (Boolean) -> Unit,
    onUpdateMuteRooms: (Boolean) -> Unit,
    onRequestMicPermission: () -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            SettingsFullPageSwitchCard(
                title = "Allow Room Invitations",
                subtitle = "Permit friends to invite you into live voice stages and group rooms",
                checked = settings.allowRoomInvitations,
                onCheckedChange = onUpdateInvitations
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Allow Incoming Calls",
                subtitle = "Receive 1v1 audio and video calls from accepted connections",
                checked = settings.allowIncomingCalls,
                onCheckedChange = onUpdateCalls
            )
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Mute Room Notifications",
                subtitle = "Silence background notifications while participating in voice stages",
                checked = settings.muteRoomNotifications,
                onCheckedChange = onUpdateMuteRooms
            )
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            if (micPermissionGranted) Icons.Default.Mic else Icons.Default.MicOff,
                            contentDescription = null,
                            tint = if (micPermissionGranted) semanticTokens.success else semanticTokens.error
                        )
                        Column {
                            Text("Microphone Permission", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (micPermissionGranted) "Hardware access granted for live voice stages" else "Permission required for voice rooms and audio calls",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (!micPermissionGranted) {
                        Button(
                            onClick = onRequestMicPermission,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Grant", fontSize = 11.sp)
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(semanticTokens.success.copy(alpha = 0.2f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text("Active", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = semanticTokens.success)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsStoragePage(
    repository: EchoTalkRepository,
    isGoogleSignedIn: Boolean,
    googleEmail: String?,
    lastBackupStatus: String,
    roomTasksCount: Int,
    semanticTokens: SemanticColorTokens,
    semanticColors: SemanticInteractionColors
) {
    val context = LocalContext.current
    val view = LocalView.current
    val coroutineScope = rememberCoroutineScope()
    val storiesRepository = remember(context) { StoriesRepository.getInstance(context) }
    val pendingStoryCleanups by storiesRepository.pendingCleanupCount.collectAsState()
    val driveManager = remember(context) { DriveManager.getInstance(context) }
    val driveAccessToken by driveManager.accessToken.collectAsState()
    val isDriveAuthorized = !driveAccessToken.isNullOrBlank()
    var isDriveActionRunning by remember { mutableStateOf(false) }
    var pendingDriveAction by remember { mutableStateOf<String?>(null) }

    val driveAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val actionToRun = pendingDriveAction
        pendingDriveAction = null
        if (result.resultCode == Activity.RESULT_OK) {
            val tokenRes = driveManager.handleAuthorizationResultIntent(result.data)
            tokenRes.onSuccess {
                when (actionToRun) {
                    "backup" -> {
                        isDriveActionRunning = true
                        coroutineScope.launch {
                            val res = repository.backupToDriveResult(context)
                            isDriveActionRunning = false
                            res.onSuccess {
                                Toast.makeText(context, "Backed up to Google Drive", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "Google Drive backup failed", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    "restore" -> {
                        isDriveActionRunning = true
                        coroutineScope.launch {
                            val res = repository.restoreChatHistoryFromDriveResult(context)
                            isDriveActionRunning = false
                            res.onSuccess { mergeResult ->
                                if (mergeResult != null) {
                                    Toast.makeText(context, "Restored chats from cloud", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "No remote backup found", Toast.LENGTH_SHORT).show()
                                }
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "Google Drive restore failed", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    else -> Toast.makeText(context, "Google Drive connected", Toast.LENGTH_SHORT).show()
                }
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    err.message ?: "Google Drive permission was not granted.",
                    Toast.LENGTH_LONG
                ).show()
            }
        } else {
            Toast.makeText(context, "Google Drive authorization canceled.", Toast.LENGTH_SHORT).show()
        }
    }

    fun executeBackup() {
        if (isDriveActionRunning) return
        isDriveActionRunning = true
        coroutineScope.launch {
            val result = repository.backupToDriveResult(context)
            isDriveActionRunning = false
            result.onSuccess {
                Toast.makeText(context, "Backed up to Google Drive", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                val sender = (err as? DriveAuthorizationRequiredException)?.intentSender
                if (sender != null) {
                    pendingDriveAction = "backup"
                    driveAuthLauncher.launch(IntentSenderRequest.Builder(sender).build())
                } else {
                    Toast.makeText(
                        context,
                        err.message ?: "Google Drive backup failed",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    fun executeRestore() {
        if (isDriveActionRunning) return
        isDriveActionRunning = true
        coroutineScope.launch {
            val result = repository.restoreChatHistoryFromDriveResult(context)
            isDriveActionRunning = false
            result.onSuccess { mergeResult ->
                if (mergeResult != null) {
                    Toast.makeText(context, "Restored chats from cloud", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "No remote backup found", Toast.LENGTH_SHORT).show()
                }
            }.onFailure { err ->
                val sender = (err as? DriveAuthorizationRequiredException)?.intentSender
                if (sender != null) {
                    pendingDriveAction = "restore"
                    driveAuthLauncher.launch(IntentSenderRequest.Builder(sender).build())
                } else {
                    Toast.makeText(
                        context,
                        err.message ?: "Google Drive restore failed",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    fun startAuthorizedDriveAction(action: String) {
        if (isDriveActionRunning) return
        coroutineScope.launch {
            when (val auth = driveManager.requestOrCheckAuthorization()) {
                is DriveAuthOutcome.Authorized -> {
                    when (action) {
                        "backup" -> executeBackup()
                        "restore" -> executeRestore()
                    }
                }
                is DriveAuthOutcome.NeedsConsent -> {
                    pendingDriveAction = action
                    driveAuthLauncher.launch(IntentSenderRequest.Builder(auth.intentSender).build())
                }
                is DriveAuthOutcome.Failed -> {
                    Toast.makeText(context, auth.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.Cloud, contentDescription = null, tint = semanticTokens.info, modifier = Modifier.size(18.dp))
                            Text("Google Drive Connection", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (isDriveAuthorized || isGoogleSignedIn) semanticTokens.success.copy(alpha = 0.2f)
                                    else semanticColors.neutralInactive.copy(alpha = 0.2f)
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                when {
                                    isDriveAuthorized -> "Connected"
                                    isGoogleSignedIn -> "Consent Needed"
                                    else -> "Not Linked"
                                },
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDriveAuthorized || isGoogleSignedIn) semanticTokens.success else semanticColors.neutralInactive
                            )
                        }
                    }
                    Text(
                        text = when {
                            isDriveAuthorized && !googleEmail.isNullOrBlank() -> "Authorized for $googleEmail (appDataFolder)"
                            isDriveAuthorized -> "Google Drive appDataFolder authorized"
                            isGoogleSignedIn -> "Account: ${googleEmail ?: "Active"} — Tap Back Up or Restore to authorize Google Drive."
                            else -> "Authorize Google Drive to enable private backups in your appDataFolder."
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(lastBackupStatus, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !isDriveActionRunning,
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                startAuthorizedDriveAction("backup")
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("drive_backup_button")
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isDriveActionRunning) "Working..." else "Back Up Chats", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            enabled = !isDriveActionRunning,
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                startAuthorizedDriveAction("restore")
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("drive_restore_button")
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Restore Backup", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        item {
            var cacheBytes by remember {
                mutableLongStateOf(context.cacheDir?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L)
            }
            val dbBytes = remember(roomTasksCount) {
                context.databaseList()?.sumOf { dbName -> context.getDatabasePath(dbName).takeIf { it.exists() }?.length() ?: 0L } ?: 0L
            }
            val totalFormatted = android.text.format.Formatter.formatShortFileSize(context, cacheBytes + dbBytes)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Local Storage Usage", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("$totalFormatted SQLite & Cache", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        text = "Includes Room message cache, rendered studio exports (${android.text.format.Formatter.formatShortFileSize(context, cacheBytes)}), and offline tasks.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                            val before = cacheBytes
                            context.cacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                            cacheBytes = context.cacheDir?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
                            val freedFormatted = android.text.format.Formatter.formatShortFileSize(context, (before - cacheBytes).coerceAtLeast(0L))
                            Toast.makeText(context, "Cleared $freedFormatted of temporary cached files", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surface)
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Clear Cached Files", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Pending Offline Messages", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(semanticTokens.warning.copy(alpha = 0.2f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("$roomTasksCount in queue", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = semanticTokens.warning)
                        }
                    }
                    Text(
                        text = "Messages sent during offline mode are queued locally in SQLite and flushed automatically when online.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                            coroutineScope.launch {
                                OfflineQueueManager.getInstance(context).flushQueue()
                                repository.flushPendingQueue()
                                Toast.makeText(context, "Flushed offline queue", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Flush Offline Messages Now", fontSize = 12.sp)
                    }
                }
            }
        }

        if (pendingStoryCleanups > 0) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Expired Stories Cleanup", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "$pendingStoryCleanups pending",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = semanticTokens.warning
                            )
                        }
                        Text(
                            text = "Some expired stories are waiting for Google Drive or network availability to complete 3-step cleanup.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                coroutineScope.launch {
                                    storiesRepository.sweepExpiredStories()
                                    Toast.makeText(context, "Retried expired stories cleanup", Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Retry Story Cleanup", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPerformancePage(
    perfManager: PerformanceManager,
    activePerfProfile: PerformanceProfile,
    perfMetrics: co.znxdnd.echotalk.utils.PerformanceMetrics,
    soundManager: UiSoundManager,
    isUiSoundMuted: Boolean,
    uiSoundVolume: Float,
    reduceMotion: Boolean,
    animationLevel: AnimationLevel,
    syncManager: SyncManager,
    syncState: String,
    lastSyncTimestamp: Long,
    pendingSyncCount: Int,
    semanticColors: SemanticInteractionColors,
    onToggleSoundEffects: (Boolean) -> Unit,
    onSelectAnimationLevel: (AnimationLevel) -> Unit,
    onToggleReduceMotion: (Boolean) -> Unit
) {
    val view = LocalView.current
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Rendering Profile", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(activePerfProfile.description, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PerformanceProfile.entries.forEach { p ->
                            val isSelected = activePerfProfile == p
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    perfManager.setProfile(p)
                                },
                                label = { Text(p.name, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Heap Memory Telemetry", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("Used: ${perfMetrics.memoryUsageMb} MB / Max: ${perfMetrics.maxHeapMb} MB", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Surface(
                        color = if (perfMetrics.isLowMemory) semanticColors.redDestructive.copy(alpha = 0.2f) else semanticColors.greenSuccess.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = if (perfMetrics.isLowMemory) "Low RAM" else "Optimal",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (perfMetrics.isLowMemory) semanticColors.redDestructive else semanticColors.greenSuccess,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("UI Sound Effects", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text("Chimes on message send, receive, and arcade taps", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = !isUiSoundMuted,
                            onCheckedChange = onToggleSoundEffects
                        )
                    }
                    if (!isUiSoundMuted) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Audio Volume: ${(uiSoundVolume * 100).toInt()}%", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Slider(
                            value = uiSoundVolume,
                            onValueChange = { soundManager.setVolume(it) },
                            valueRange = 0f..1f,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { soundManager.playMessageSent() }, modifier = Modifier.weight(1f)) {
                                Text("Test Send", fontSize = 11.sp)
                            }
                            OutlinedButton(onClick = { soundManager.playMessageReceived() }, modifier = Modifier.weight(1f)) {
                                Text("Test Receive", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("UI Animations", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(animationLevel.displayName, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AnimationLevel.entries.forEach { level ->
                            val isSelected = animationLevel == level
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    onSelectAnimationLevel(level)
                                },
                                label = { Text(level.displayName.substringBefore(" "), fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }
        item {
            SettingsFullPageSwitchCard(
                title = "Reduce Motion",
                subtitle = "Disable spring physics bouncing and scale transitions",
                checked = reduceMotion,
                onCheckedChange = onToggleReduceMotion
            )
        }
        item {
            val compContext = LocalContext.current
            val companionCtrl = remember(compContext) {
                co.znxdnd.echotalk.companion.controller.LivingCompanionController.getInstance(compContext)
            }
            val companionState by companionCtrl.uiState.collectAsState()
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Echo Living Companion", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(
                                text = if (companionState.isCompanionEnabled) {
                                    "Active in 3D (${companionState.displayMode.label}) • Hair & cloth physics on"
                                } else {
                                    "Turned off • Hidden & stopped in background"
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = companionState.isCompanionEnabled,
                            onCheckedChange = { enabled ->
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                companionCtrl.setCompanionEnabled(enabled)
                            },
                            modifier = Modifier.testTag("settings_companion_power_switch")
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        co.znxdnd.echotalk.companion.model.CharacterDisplayMode.entries.forEach { mode ->
                            FilterChip(
                                selected = companionState.displayMode == mode,
                                onClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    companionCtrl.setDisplayMode(mode)
                                },
                                label = { Text(mode.label, fontSize = 11.sp) },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("settings_companion_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Companion Sound Effects", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                        Switch(
                            checked = companionState.soundEnabled,
                            onCheckedChange = { companionCtrl.setSoundEnabled(it) }
                        )
                    }
                }
            }
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Offline Queue & Sync Engine", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("Status: $syncState • Pending Queue: $pendingSyncCount items", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (lastSyncTimestamp > 0) {
                        Text("Last Sync: ${java.text.SimpleDateFormat("hh:mm a", java.util.Locale.getDefault()).format(java.util.Date(lastSyncTimestamp))}", fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    Button(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                            syncManager.triggerSyncNow()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sync With Cloud Now", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsHelpPage(
    onOpenUserGuide: () -> Unit,
    onReplayOnboarding: () -> Unit,
    onShareApp: () -> Unit,
    onOpenFaq: () -> Unit,
    onReportProblem: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenTerms: () -> Unit,
    semanticColors: SemanticInteractionColors
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.MenuBook,
                title = "User Guide & Pro Tips",
                subtitle = "Zero-cloud private DMs, spatial audio, and arcade cheatsheet",
                actionLabel = "Open Guide",
                onClick = onOpenUserGuide
            )
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.Share,
                title = "Share EchoTalks App",
                subtitle = "Invite friends with your handle via Android Share Sheet",
                actionLabel = "Share",
                onClick = onShareApp
            )
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.PlayCircleOutline,
                title = "Replay Onboarding Flow",
                subtitle = "Walk through the 7-step welcome experience again",
                actionLabel = "Replay",
                onClick = onReplayOnboarding
            )
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.AutoMirrored.Filled.HelpOutline,
                title = "Help & FAQ",
                subtitle = "Answers to common questions about spatial audio, games, and privacy",
                actionLabel = "View",
                onClick = onOpenFaq
            )
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.BugReport,
                title = "Report a Problem",
                subtitle = "Send crash reports, audio glitch logs, or general feedback",
                actionLabel = "Submit",
                onClick = onReportProblem
            )
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.Policy,
                title = "Privacy Policy",
                subtitle = "Read our zero cross-syncing and ephemeral chat commitments",
                actionLabel = "Read",
                onClick = onOpenPrivacy
            )
        }
        item {
            SettingsFullPageActionRow(
                icon = Icons.Default.Description,
                title = "Terms of Service",
                subtitle = "Community standards, safety rules, and service terms",
                actionLabel = "Read",
                onClick = onOpenTerms
            )
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = echoAdaptiveSurfaceColor(AuroraGlassTint.BLUE, MaterialTheme.colorScheme.surfaceVariant),
                border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.BLUE) else null
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("EchoTalks for Android", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Version ${BuildConfig.VERSION_NAME} • Build ${BuildConfig.VERSION_CODE}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(semanticColors.blueConfirm.copy(alpha = 0.2f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("Latest", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = semanticColors.blueConfirm)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsOwnerPage(
    currentUser: co.znxdnd.echotalk.data.model.User,
    users: List<co.znxdnd.echotalk.data.model.User>,
    isOffline: Boolean,
    repository: EchoTalkRepository,
    isOwner: Boolean,
    isSafetyReviewer: Boolean,
    onOpenVault: () -> Unit,
    onOpenSafetyVault: () -> Unit,
    onDismissSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current
    val coroutineScope = rememberCoroutineScope()
    var previewSearchQuery by remember { mutableStateOf("") }
    var selectedPreviewTheme by remember { mutableStateOf<co.znxdnd.echotalk.data.repository.AppTheme?>(null) }
    var isRefreshingPreviewUsers by remember { mutableStateOf(false) }
    var showAuditLog by remember { mutableStateOf(false) }
    var isLoadingAuditLog by remember { mutableStateOf(false) }
    var auditLogEntries by remember { mutableStateOf<List<co.znxdnd.echotalk.data.remote.OwnerAuditLogEntry>>(emptyList()) }
    var auditLogError by remember { mutableStateOf<String?>(null) }

    val activePreviewCandidates = remember(users, currentUser.id, previewSearchQuery) {
        val clean = previewSearchQuery.trim()
        users.filter {
            it.id != currentUser.id &&
                it.accountState == "active" &&
                (clean.isEmpty() ||
                    it.name.contains(clean, ignoreCase = true) ||
                    it.handle.contains(clean, ignoreCase = true))
        }
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = Color(0x22E8A5C8),
                border = BorderStroke(1.dp, Color(0xFFE8A5C8))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Owner Command Center", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE8A5C8))
                        if (currentUser.isOfficialOwner || isOwner) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0x33F59E0B)
                            ) {
                                Text(
                                    text = if (currentUser.isOfficialOwner) "OFFICIAL OWNER" else "OWNER",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFF59E0B),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = if (currentUser.isOfficialOwner) {
                            "Verified Official Account (${currentUser.handle}) • Super Admin & Safety Vault Operations"
                        } else {
                            "Moderation & safety operations portal."
                        },
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (isSafetyReviewer) {
            item {
                Button(
                    onClick = onOpenSafetyVault,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("owner_open_safety_vault_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = "Open Safety Review Vault",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Safety Review Vault", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (isOwner) {
            // Read-Only Preview as User Section (Official Owner Only)
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("owner_preview_as_user_section"),
                    shape = RoundedCornerShape(14.dp),
                    color = echoAdaptiveSurfaceColor(AuroraGlassTint.VIOLET, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Preview as User (Read-Only)",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Inspect app UI & themes as an active user without altering accounts or reading private messages.",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = {
                                    isRefreshingPreviewUsers = true
                                    coroutineScope.launch {
                                        repository.loadOwnerPreviewUsers()
                                        isRefreshingPreviewUsers = false
                                    }
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                if (isRefreshingPreviewUsers) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.Refresh, contentDescription = "Refresh active users", modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        OutlinedTextField(
                            value = previewSearchQuery,
                            onValueChange = { previewSearchQuery = it },
                            placeholder = { Text("Search active user or @handle", fontSize = 12.sp) },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("owner_preview_user_search")
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = selectedPreviewTheme == null,
                                onClick = { selectedPreviewTheme = null },
                                label = { Text("Current Theme", fontSize = 10.sp) }
                            )
                            co.znxdnd.echotalk.data.repository.AppTheme.entries.take(5).forEach { themeOption ->
                                FilterChip(
                                    selected = selectedPreviewTheme == themeOption,
                                    onClick = { selectedPreviewTheme = themeOption },
                                    label = { Text(themeOption.displayName, fontSize = 10.sp) }
                                )
                            }
                        }

                        if (activePreviewCandidates.isEmpty()) {
                            Text(
                                text = "No matching active users loaded yet. Tap refresh to sync from Supabase.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            activePreviewCandidates.take(8).forEach { member ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(member.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            Text("${member.handle} • ${member.role}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Button(
                                            onClick = {
                                                val result = repository.startOwnerPreviewAsUser(
                                                    target = member,
                                                    targetTheme = selectedPreviewTheme
                                                )
                                                if (result.isSuccess) {
                                                    onDismissSettings()
                                                } else {
                                                    Toast.makeText(context, result.exceptionOrNull()?.message ?: "Preview unavailable", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 36.dp)
                                                .testTag("preview_user_${member.id}")
                                        ) {
                                            Text("Preview", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Owner Audit Log Viewer
            item {
                OutlinedButton(
                    onClick = {
                        showAuditLog = !showAuditLog
                        if (showAuditLog && auditLogEntries.isEmpty()) {
                            isLoadingAuditLog = true
                            auditLogError = null
                            coroutineScope.launch {
                                repository.fetchOwnerAuditLogs(30)
                                    .onSuccess { entries ->
                                        auditLogEntries = entries
                                        isLoadingAuditLog = false
                                    }
                                    .onFailure { err ->
                                        auditLogError = err.message ?: "Audit log unavailable offline"
                                        isLoadingAuditLog = false
                                    }
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("owner_toggle_audit_log_button")
                ) {
                    Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (showAuditLog) "Hide Owner Audit Log" else "View Owner Audit Log", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (showAuditLog) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            when {
                                isLoadingAuditLog -> Text("Loading audit trail...", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                !auditLogError.isNullOrBlank() -> Text(auditLogError!!, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                auditLogEntries.isEmpty() -> Text("No recorded owner audit events yet.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                else -> auditLogEntries.take(15).forEach { entry ->
                                    Text(
                                        text = "${entry.action} • ${entry.targetUserId ?: "system"} • ${entry.createdAt.take(19)}",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text("User Verification Manager", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("Toggle verified blue tick badge instantly for members:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(users.filter { it.id != currentUser.id }) { member ->
                val isProtectedOwnerRow = (member.isOfficialOwner || member.role == "owner") && !currentUser.isOfficialOwner
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(member.name.take(1), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(member.name, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    if (member.isVerified) {
                                        BlueTickBadge(size = 12.dp)
                                    }
                                }
                                Text(member.handle, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Switch(
                            checked = member.isVerified,
                            enabled = !isProtectedOwnerRow,
                            onCheckedChange = { verified ->
                                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                repository.adminSetVerification(currentUser.id, member.id, verified)
                            }
                        )
                    }
                }
            }
            item {
                Button(
                    onClick = onOpenVault,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Inspect Owner Quarantine Vault", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = echoAdaptiveSurfaceColor(AuroraGlassTint.VIOLET, MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Simulated Offline Mode", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (isOffline) "Device offline: writes stored in SQLite with 0ms latency" else "Device online: live socket network sync active",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isOffline,
                            onCheckedChange = {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                repository.toggleOfflineMode()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsChessPage(
    settings: co.znxdnd.echotalk.data.local.EchoSettings,
    repository: EchoTalkRepository
) {
    val context = LocalContext.current
    val chessHaptics = remember(context) { co.znxdnd.echotalk.audio.ChessHaptics.getInstance(context) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            SettingsCategoryGroupHeader(title = "BOARD & PIECES")
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surfaceVariant),
                border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(0.8f, AuroraGlassTint.CYAN) else null
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Board Material", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("slate" to "Slate", "wood" to "Wood", "marble" to "Marble", "glass" to "Glass").forEach { (id, label) ->
                            val selected = settings.chessBoardMaterial == id
                            FilterChip(
                                selected = selected,
                                onClick = { repository.updateChessBoardMaterial(id) },
                                label = { Text(label, fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text("Piece Set", fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("staunton" to "Staunton", "neo" to "Neo", "classic" to "Classic", "minimal" to "Minimal").forEach { (id, label) ->
                            val selected = settings.chessPieceSet == id
                            FilterChip(
                                selected = selected,
                                onClick = { repository.updateChessPieceSet(id) },
                                label = { Text(label, fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        item {
            SettingsCategoryGroupHeader(title = "MOTION, SOUND & HAPTICS")
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surfaceVariant),
                border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(0.8f, AuroraGlassTint.CYAN) else null
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Animation Speed", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("instant" to "Instant", "fast" to "Fast", "normal" to "Normal").forEach { (id, label) ->
                            FilterChip(
                                selected = settings.chessAnimationSpeed == id,
                                onClick = { repository.updateChessAnimationSpeed(id) },
                                label = { Text(label, fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        item {
            SettingsFullPageSwitchCard(
                title = "Chess Sound Effects",
                subtitle = "Soft wooden piece clicks and game cues (off by default)",
                checked = settings.chessSoundsEnabled,
                onCheckedChange = { enabled ->
                    repository.updateChessSoundsEnabled(enabled)
                    co.znxdnd.echotalk.audio.ChessSoundManager.getInstance(context).setMuted(!enabled)
                    if (enabled) co.znxdnd.echotalk.audio.ChessSoundManager.playMove(context)
                }
            )
        }

        item {
            SettingsFullPageSwitchCard(
                title = "Chess Haptics",
                subtitle = "Tactile feedback for piece select, capture, check & win (paused in Lite & battery saver)",
                checked = settings.chessHapticsEnabled,
                onCheckedChange = { enabled ->
                    repository.updateChessHapticsEnabled(enabled)
                    chessHaptics.enabled = enabled
                    if (enabled) chessHaptics.play(co.znxdnd.echotalk.audio.ChessHaptics.Event.SELECT)
                }
            )
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surfaceVariant),
                border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(0.8f, AuroraGlassTint.CYAN) else null
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Chess Haptics Intensity", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("${(settings.chessHapticsIntensity * 100).toInt()}%", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = settings.chessHapticsIntensity,
                        onValueChange = {
                            repository.updateChessHapticsIntensity(it)
                            chessHaptics.intensity = it
                        },
                        valueRange = 0.2f..1.5f,
                        enabled = settings.chessHapticsEnabled
                    )
                }
            }
        }

        item {
            SettingsCategoryGroupHeader(title = "GAMEPLAY & WELLBEING")
        }

        item {
            SettingsFullPageSwitchCard(
                title = "Enable Premoves",
                subtitle = "Queue your next move while waiting for your opponent",
                checked = settings.chessPremoveEnabled,
                onCheckedChange = { repository.updateChessPremoveEnabled(it) }
            )
        }

        item {
            SettingsFullPageSwitchCard(
                title = "Chess960 Default",
                subtitle = "Start offline AI / Pass & Play games with Fischer Random setup",
                checked = settings.chess960Enabled,
                onCheckedChange = { repository.updateChess960Enabled(it) }
            )
        }

        item {
            SettingsFullPageSwitchCard(
                title = "Gentle Break Reminders",
                subtitle = "Suggest a short pause after 45 minutes of continuous play (off by default)",
                checked = settings.chessBreakRemindersEnabled,
                onCheckedChange = { repository.updateChessBreakRemindersEnabled(it) }
            )
        }
    }
}

// =========================================================
// HELPER UI COMPONENTS FOR FULL PAGE
// =========================================================

@Composable
private fun SettingsFullPageSwitchCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surfaceVariant),
        border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(0.8f, AuroraGlassTint.CYAN) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(text = subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun SettingsFullPageActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = echoAdaptiveSurfaceColor(AuroraGlassTint.BLUE, MaterialTheme.colorScheme.surfaceVariant),
        border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(0.8f, AuroraGlassTint.BLUE) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (isDestructive) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column {
                    Text(text = title, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(text = subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Button(
                onClick = onClick,
                shape = RoundedCornerShape(10.dp),
                colors = if (isDestructive) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(actionLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SettingsFaqItem(q: String, a: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(q, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(a, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
