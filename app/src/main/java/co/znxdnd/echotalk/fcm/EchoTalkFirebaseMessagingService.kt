package co.znxdnd.echotalk.fcm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import co.znxdnd.echotalk.MainActivity
import co.znxdnd.echotalk.R
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.launch

/**
 * EchoTalkFirebaseMessagingService: Handles Firebase Cloud Messaging (FCM) events
 * for incoming chat messages and token refreshes.
 */
class EchoTalkFirebaseMessagingService : FirebaseMessagingService() {

    companion object {
        const val TAG = "EchoTalkFCM"
        const val CHANNEL_ID = "echotalk_messages_channel"
        const val CHANNEL_NAME = "EchoTalk Chat Messages"
        const val CHANNEL_DESCRIPTION = "Real-time push notifications for incoming chat messages and 1v1 challenges"
        const val CHANNEL_CALLS_ID = "echotalk_calls_channel"
        const val CHANNEL_CALLS_NAME = "EchoTalks Voice & Video Calls"
        const val CHANNEL_CALLS_DESCRIPTION = "Incoming and missed 1-to-1 voice and video call alerts"

        fun createNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val notificationManager =
                    context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        ?: return

                val msgChannel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = CHANNEL_DESCRIPTION
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 150, 100, 200)
                    setShowBadge(true)
                }

                val callsChannel = NotificationChannel(
                    CHANNEL_CALLS_ID,
                    CHANNEL_CALLS_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = CHANNEL_CALLS_DESCRIPTION
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 400, 250, 400)
                    setShowBadge(true)
                }

                notificationManager.createNotificationChannel(msgChannel)
                notificationManager.createNotificationChannel(callsChannel)
                Log.d(TAG, "Notification channels created: $CHANNEL_ID, $CHANNEL_CALLS_ID")
            }
        }

        fun showNotification(
            context: Context,
            title: String,
            message: String,
            senderId: String? = null,
            roomId: String? = null,
            silent: Boolean = false
        ) {
            createNotificationChannel(context)
            val prefs = EchoTalkRepository.getInstance().settings.value

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (!senderId.isNullOrBlank() && senderId != "u-unknown") {
                    putExtra("ACTIVE_PARTNER_ID", senderId)
                }
                if (!roomId.isNullOrBlank()) {
                    putExtra("ROOM_ID", roomId)
                }
            }

            val pendingIntent = PendingIntent.getActivity(
                context,
                (System.currentTimeMillis() % 10000).toInt(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)

            if (silent || (!prefs.notificationSound && !prefs.notificationVibration)) {
                builder.setSilent(true)
            } else if (prefs.notificationVibration) {
                builder.setVibrate(longArrayOf(0, 150, 100, 200))
            }

            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val notificationId = (System.currentTimeMillis() % 100000).toInt()
            try {
                notificationManager?.notify(notificationId, builder.build())
                Log.d(TAG, "Notification posted (id=$notificationId)")
            } catch (e: SecurityException) {
                Log.w(TAG, "Notification skipped (POST_NOTIFICATIONS permission not granted): ${e.message}")
            } catch (e: Exception) {
                Log.w(TAG, "Notification display fallback: ${e.message}")
            }
        }

        fun showIncomingCallNotification(
            context: Context,
            title: String,
            message: String,
            callId: String,
            callType: String,
            callerId: String?,
            callerName: String?
        ) {
            createNotificationChannel(context)
            val prefs = EchoTalkRepository.getInstance().settings.value

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("CALL_ID", callId)
                putExtra("CALL_TYPE", callType)
                putExtra("CALLER_ID", callerId)
                putExtra("CALLER_NAME", callerName)
                putExtra("ACTIVE_PARTNER_ID", callerId)
            }

            val pendingIntent = PendingIntent.getActivity(
                context,
                callId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(context, CHANNEL_CALLS_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(message)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)

            if (!prefs.notificationSound && !prefs.notificationVibration) {
                builder.setSilent(true)
            } else if (prefs.notificationVibration) {
                builder.setVibrate(longArrayOf(0, 400, 250, 400))
            }

            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            try {
                notificationManager?.notify(callId.hashCode(), builder.build())
            } catch (e: SecurityException) {
                Log.w(TAG, "Call notification skipped (POST_NOTIFICATIONS not granted): ${e.message}")
            } catch (e: Exception) {
                Log.w(TAG, "Call notification fallback: ${e.message}")
            }
        }
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.i(TAG, "New FCM Registration Token received (len=${token.length})")
        EchoTalkRepository.getInstance().setFcmToken(token)
        if (co.znxdnd.echotalk.data.remote.SupabaseConfig.isConfigured) {
            kotlinx.coroutines.CoroutineScope(
                kotlinx.coroutines.SupervisorJob() +
                    kotlinx.coroutines.Dispatchers.IO +
                    co.znxdnd.echotalk.utils.ResilienceGuardian.safeScopeExceptionHandler(TAG)
            ).launch {
                co.znxdnd.echotalk.data.remote.SupabaseSocialRepository.getInstance().registerDeviceToken(token)
            }
        }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        Log.d(TAG, "FCM Message received")

        val prefs = EchoTalkRepository.getInstance().settings.value
        val notificationType = remoteMessage.data["notification_type"] ?: ""
        val callId = remoteMessage.data["call_id"]
        val callType = remoteMessage.data["call_type"] ?: "audio"
        val roomId = remoteMessage.data["room_id"]

        val title = remoteMessage.notification?.title
            ?: remoteMessage.data["title"]
            ?: remoteMessage.data["sender_name"]
            ?: "New Message on EchoTalk"

        val body = remoteMessage.notification?.body
            ?: remoteMessage.data["body"]
            ?: remoteMessage.data["text"]
            ?: "You have a new message waiting."

        val senderId = remoteMessage.data["sender_id"] ?: "u-unknown"
        val senderName = remoteMessage.data["sender_name"] ?: title

        if (notificationType == "incoming_call" && !callId.isNullOrBlank()) {
            if (!prefs.allowIncomingCalls || !prefs.notifyIncomingCalls) {
                return
            }
            co.znxdnd.echotalk.calling.CallController.initialize(applicationContext)
            co.znxdnd.echotalk.calling.CallController.getInstance().handleNotificationOrDeepLinkIntent(
                callId = callId,
                callTypeWire = callType,
                callerId = senderId.takeIf { it != "u-unknown" },
                callerName = senderName
            )
            showIncomingCallNotification(
                context = applicationContext,
                title = title,
                message = body,
                callId = callId,
                callType = callType,
                callerId = senderId.takeIf { it != "u-unknown" },
                callerName = senderName
            )
            return
        }

        if (notificationType == "missed_call") {
            if (!prefs.notifyMissedCalls) return
            if (prefs.notificationVibration) {
                co.znxdnd.echotalk.utils.EchoHapticManager.getInstance(applicationContext).performAlertReceived()
            }
            showIncomingCallNotification(
                context = applicationContext,
                title = title,
                message = body,
                callId = callId ?: "missed-${System.currentTimeMillis()}",
                callType = callType,
                callerId = senderId.takeIf { it != "u-unknown" },
                callerName = senderName
            )
            return
        }

        if (notificationType == "chess_challenge") {
            val challengeId = remoteMessage.data["challenge_id"]
            val challengeCode = remoteMessage.data["challenge_code"]
            val chessGameId = remoteMessage.data["chess_game_id"]
            val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (!challengeId.isNullOrBlank()) putExtra("CHESS_CHALLENGE_ID", challengeId)
                if (!challengeCode.isNullOrBlank()) putExtra("CHESS_CHALLENGE_CODE", challengeCode)
                if (!chessGameId.isNullOrBlank()) putExtra("CHESS_GAME_ID", chessGameId)
                putExtra("CHESS_OPPONENT_NAME", senderName)
            }
            createNotificationChannel(applicationContext)
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                ((challengeId ?: challengeCode ?: senderName).hashCode() and 0x7FFF),
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title.ifBlank { "Chess Challenge" })
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
            if (!prefs.notificationSound && !prefs.notificationVibration) {
                builder.setSilent(true)
            } else if (prefs.notificationVibration) {
                builder.setVibrate(longArrayOf(0, 120, 80, 160))
            }
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            runCatching { nm?.notify(((challengeId ?: "chess").hashCode() and 0x7FFFF), builder.build()) }
            return
        }

        val msgId = remoteMessage.data["message_id"] ?: "fcm-${System.currentTimeMillis()}"
        val chatMsg = co.znxdnd.echotalk.data.model.ChatMessage(
            id = msgId,
            sender = senderName,
            text = body,
            timestamp = "Just now",
            status = "delivered"
        )
        if (roomId.isNullOrBlank() && senderId.isNotBlank() && senderId != "u-unknown") {
            EchoTalkRepository.getInstance().cacheIncomingMessage(senderId, chatMsg)
        }

        val repo = EchoTalkRepository.getInstance()
        val quietHours = NotificationPreferenceRepository.getInstance(applicationContext).quietHours.value
        val category = NotificationRelevanceManager.classifyType(notificationType, roomId)
        val decision = NotificationRelevanceManager.evaluate(
            category = category,
            senderId = senderId,
            roomId = roomId,
            activePartnerId = repo.activePartnerId.value,
            activeRoomId = repo.activeRoomId.value,
            settings = prefs,
            quietHours = quietHours
        )
        if (!decision.shouldDeliver) {
            Log.d(TAG, "Notification suppressed: ${decision.suppressionReason}")
            return
        }

        if (!decision.silent && prefs.notificationVibration) {
            co.znxdnd.echotalk.utils.EchoHapticManager.getInstance(applicationContext).performAlertReceived()
        }
        showNotification(applicationContext, title, body, senderId, roomId, silent = decision.silent)
    }
}
