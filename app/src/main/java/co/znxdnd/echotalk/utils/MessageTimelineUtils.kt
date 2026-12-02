package co.znxdnd.echotalk.utils

import co.znxdnd.echotalk.data.model.ChatMessage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class MessageGroupingItem(
    val message: ChatMessage,
    val originalIndex: Int,
    val dateDividerLabel: String?,
    val isFirstInGroup: Boolean,
    val isLastInGroup: Boolean
)

/**
 * Pure timeline grouping & calendar date divider utilities shared by DM/PM and Public Room chats.
 */
object MessageTimelineUtils {

    const val GROUP_MAX_GAP_MS = 5L * 60L * 1000L

    fun formatDateDividerLabel(
        timestampMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        if (timestampMillis <= 0L) return "Today"
        val msgDate = Instant.ofEpochMilli(timestampMillis).atZone(zoneId).toLocalDate()
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        return when {
            msgDate == today -> "Today"
            msgDate == today.minusDays(1) -> "Yesterday"
            msgDate.year == today.year -> DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()).format(msgDate)
            else -> DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()).format(msgDate)
        }
    }

    private fun resolveLocalDate(timestampMillis: Long, zoneId: ZoneId, today: LocalDate): LocalDate {
        if (timestampMillis <= 0L) return today
        return Instant.ofEpochMilli(timestampMillis).atZone(zoneId).toLocalDate()
    }

    fun computeTimelineItems(
        messages: List<ChatMessage>,
        unreadDividerIndex: Int = -1,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<MessageGroupingItem> {
        if (messages.isEmpty()) return emptyList()
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val dates = messages.map { resolveLocalDate(it.timestampMillis, zoneId, today) }

        return messages.mapIndexed { index, msg ->
            val currDate = dates[index]
            val prevDate = if (index > 0) dates[index - 1] else null
            val nextDate = if (index < messages.lastIndex) dates[index + 1] else null

            val dateDividerLabel = if (index == 0 || currDate != prevDate) {
                formatDateDividerLabel(msg.timestampMillis, zoneId, nowMillis)
            } else {
                null
            }

            val prev = if (index > 0) messages[index - 1] else null
            val next = if (index < messages.lastIndex) messages[index + 1] else null

            val gapFromPrevExceeded = prev != null &&
                msg.timestampMillis > 0L &&
                prev.timestampMillis > 0L &&
                (msg.timestampMillis - prev.timestampMillis) > GROUP_MAX_GAP_MS

            val gapToNextExceeded = next != null &&
                next.timestampMillis > 0L &&
                msg.timestampMillis > 0L &&
                (next.timestampMillis - msg.timestampMillis) > GROUP_MAX_GAP_MS

            val isFirst = prev == null ||
                prev.sender != msg.sender ||
                dateDividerLabel != null ||
                index == unreadDividerIndex ||
                gapFromPrevExceeded

            val isLast = next == null ||
                next.sender != msg.sender ||
                currDate != nextDate ||
                (index + 1) == unreadDividerIndex ||
                gapToNextExceeded

            MessageGroupingItem(
                message = msg,
                originalIndex = index,
                dateDividerLabel = dateDividerLabel,
                isFirstInGroup = isFirst,
                isLastInGroup = isLast
            )
        }
    }
}
