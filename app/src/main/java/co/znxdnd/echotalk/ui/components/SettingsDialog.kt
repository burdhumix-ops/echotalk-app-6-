package co.znxdnd.echotalk.ui.components

import androidx.compose.runtime.Composable
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.screens.SettingsScreen

/**
 * Compatibility wrapper forwarding to [SettingsScreen].
 */
@Composable
fun SettingsDialog(
    repository: EchoTalkRepository,
    onTriggerBackdoor: () -> Unit,
    onOpenVault: () -> Unit,
    onDismiss: () -> Unit,
    onOpenEditProfile: () -> Unit = {},
    onReplayOnboarding: () -> Unit = {},
    onOpenUserGuide: () -> Unit = {}
) {
    SettingsScreen(
        repository = repository,
        onTriggerBackdoor = onTriggerBackdoor,
        onOpenVault = onOpenVault,
        onDismiss = onDismiss,
        onOpenEditProfile = onOpenEditProfile,
        onReplayOnboarding = onReplayOnboarding,
        onOpenUserGuide = onOpenUserGuide
    )
}
