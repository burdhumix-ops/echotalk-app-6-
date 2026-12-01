package co.znxdnd.echotalk.ui.interaction

import android.content.Context
import android.view.View
import co.znxdnd.echotalk.audio.SoundEffectManager
import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig
import co.znxdnd.echotalk.utils.EchoHapticManager

enum class InteractionEventType {
    TAP_LIGHT,
    CHIP_SELECTED,
    MESSAGE_SENT,
    MOMENT_SAVED,
    CONFIRM_ACTION,
    SOFT_ERROR
}

/**
 * Bridges Compose interactions cleanly to EchoHapticManager and SoundEffectManager
 * while respecting user haptic/sound mutes and battery-saver preferences.
 */
class InteractionFeedbackController(private val context: Context) {

    fun dispatch(
        type: InteractionEventType,
        view: View?,
        settings: EchoSettings,
        config: PersonalizationConfig
    ) {
        val hapticsAllowed = settings.notificationVibration && config.hapticFeedbackEnabled
        val soundsAllowed = settings.notificationSound && config.soundEffectsEnabled

        if (hapticsAllowed && view != null) {
            val haptics = EchoHapticManager.getInstance(context)
            when (type) {
                InteractionEventType.TAP_LIGHT -> haptics.performPixelTick(view)
                InteractionEventType.CHIP_SELECTED -> haptics.performPixelClick(view)
                InteractionEventType.MESSAGE_SENT -> haptics.performMessageSent(view)
                InteractionEventType.MOMENT_SAVED,
                InteractionEventType.CONFIRM_ACTION -> haptics.performPixelConfirm(view)
                InteractionEventType.SOFT_ERROR -> haptics.performAlertReceived(view)
            }
        }

        if (soundsAllowed) {
            val sfx = SoundEffectManager.getInstance(context)
            when (type) {
                InteractionEventType.MESSAGE_SENT -> sfx.playSendMessage()
                InteractionEventType.MOMENT_SAVED,
                InteractionEventType.CONFIRM_ACTION -> sfx.playReceiveMessage()
                InteractionEventType.CHIP_SELECTED -> sfx.playOpenDrawer()
                InteractionEventType.TAP_LIGHT,
                InteractionEventType.SOFT_ERROR -> Unit
            }
        }
    }
}
