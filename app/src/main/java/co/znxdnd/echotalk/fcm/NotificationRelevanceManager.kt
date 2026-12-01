package co.znxdnd.echotalk.fcm

import co.znxdnd.echotalk.data.experience.NotificationCategory
import co.znxdnd.echotalk.data.experience.NotificationDecision
import co.znxdnd.echotalk.data.experience.QuietHoursConfig
import co.znxdnd.echotalk.data.local.EchoSettings
import java.util.Calendar

/**
 * Evaluates incoming notification relevance against block lists, user category toggles,
 * muted rooms, currently open conversation state, and optional quiet hours.
 */
object NotificationRelevanceManager {

    fun classifyType(notificationType: String, roomId: String?): NotificationCategory {
        return when {
            notificationType == "incoming_call" -> NotificationCategory.INCOMING_CALL
            notificationType == "missed_call" -> NotificationCategory.MISSED_CALL
            notificationType == "room_invite" -> NotificationCategory.ROOM_INVITE
            notificationType == "room_mention" -> NotificationCategory.ROOM_MENTION
            !roomId.isNullOrBlank() -> NotificationCategory.ROOM_MENTION
            notificationType == "msg_req" -> NotificationCategory.MESSAGE_REQUEST
            notificationType == "conn_req" -> NotificationCategory.CONNECTION_REQUEST
            notificationType == "system" -> NotificationCategory.SYSTEM
            else -> NotificationCategory.DIRECT_MESSAGE
        }
    }

    fun evaluate(
        category: NotificationCategory,
        senderId: String?,
        roomId: String?,
        activePartnerId: String?,
        activeRoomId: String?,
        settings: EchoSettings,
        quietHours: QuietHoursConfig,
        hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    ): NotificationDecision {
        if (!senderId.isNullOrBlank() && senderId != "u-unknown" && settings.blockedUsers.contains(senderId)) {
            return NotificationDecision(shouldDeliver = false, suppressionReason = "blocked_sender")
        }

        val categoryEnabled = when (category) {
            NotificationCategory.DIRECT_MESSAGE -> settings.notifyDirectMessages
            NotificationCategory.MESSAGE_REQUEST -> settings.notifyMessageRequests
            NotificationCategory.CONNECTION_REQUEST -> settings.notifyConnectionRequests
            NotificationCategory.ROOM_INVITE -> settings.notifyRoomInvitations && settings.allowRoomInvitations
            NotificationCategory.ROOM_MENTION -> settings.notifyRoomMentions && !settings.muteRoomNotifications
            NotificationCategory.INCOMING_CALL -> settings.allowIncomingCalls && settings.notifyIncomingCalls
            NotificationCategory.MISSED_CALL -> settings.notifyMissedCalls
            NotificationCategory.SYSTEM -> settings.notifySystem
        }
        if (!categoryEnabled) {
            return NotificationDecision(shouldDeliver = false, suppressionReason = "category_muted")
        }

        if (!roomId.isNullOrBlank() && settings.muteRoomNotifications && category != NotificationCategory.INCOMING_CALL) {
            return NotificationDecision(shouldDeliver = false, suppressionReason = "rooms_muted")
        }

        if (quietHours.activeConversationSuppression) {
            val viewingSameDm = !senderId.isNullOrBlank() &&
                senderId != "u-unknown" &&
                senderId == activePartnerId &&
                (category == NotificationCategory.DIRECT_MESSAGE || category == NotificationCategory.MESSAGE_REQUEST)
            val viewingSameRoom = !roomId.isNullOrBlank() &&
                roomId == activeRoomId &&
                (category == NotificationCategory.ROOM_MENTION || category == NotificationCategory.ROOM_INVITE)
            if (viewingSameDm || viewingSameRoom) {
                return NotificationDecision(shouldDeliver = false, suppressionReason = "active_thread_open")
            }
        }

        val inQuietHours = quietHours.isQuietHour(hourOfDay)
        if (inQuietHours && category != NotificationCategory.INCOMING_CALL) {
            if (category == NotificationCategory.ROOM_INVITE || category == NotificationCategory.ROOM_MENTION) {
                return NotificationDecision(shouldDeliver = false, suppressionReason = "quiet_hours_deferred")
            }
            return NotificationDecision(shouldDeliver = true, silent = true, suppressionReason = "quiet_hours_silent")
        }

        val silentByPrefs = !settings.notificationSound && !settings.notificationVibration
        return NotificationDecision(shouldDeliver = true, silent = silentByPrefs, suppressionReason = "allowed")
    }
}
