package co.znxdnd.echotalk

import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.utils.MessageTimelineUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MessageTimelineUtilsTest {

    private val zone: ZoneId = ZoneId.of("UTC")
    private val nowMillis: Long = ZonedDateTime.of(2026, 6, 15, 14, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun msg(
        id: String,
        sender: String,
        offsetHoursFromNow: Long = 0L,
        offsetMinutesFromNow: Long = 0L
    ): ChatMessage {
        val ts = nowMillis + offsetHoursFromNow * 3_600_000L + offsetMinutesFromNow * 60_000L
        return ChatMessage(
            id = id,
            sender = sender,
            text = "msg-$id",
            timestamp = "12:00",
            timestampMillis = ts
        )
    }

    @Test
    fun formatDateDividerLabel_returnsTodayYesterdayAndCalendarDates() {
        assertEquals("Today", MessageTimelineUtils.formatDateDividerLabel(nowMillis, zone, nowMillis))

        val yesterdayMs = ZonedDateTime.of(2026, 6, 14, 23, 30, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("Yesterday", MessageTimelineUtils.formatDateDividerLabel(yesterdayMs, zone, nowMillis))

        val sameYearMs = ZonedDateTime.of(2026, 4, 5, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val sameYearLabel = MessageTimelineUtils.formatDateDividerLabel(sameYearMs, zone, nowMillis)
        assertTrue("Expected Apr 5 in '$sameYearLabel'", sameYearLabel.contains("Apr") && sameYearLabel.contains("5"))
        assertFalse(sameYearLabel.contains("2026"))

        val prevYearMs = ZonedDateTime.of(2025, 11, 20, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val prevYearLabel = MessageTimelineUtils.formatDateDividerLabel(prevYearMs, zone, nowMillis)
        assertTrue("Expected 2025 in '$prevYearLabel'", prevYearLabel.contains("2025"))
    }

    @Test
    fun computeTimelineItems_groupsConsecutiveSameSenderWithin5MinutesAndSplitsAcrossDays() {
        val messages = listOf(
            msg("1", "Alex", offsetHoursFromNow = -26, offsetMinutesFromNow = 0),
            msg("2", "Alex", offsetHoursFromNow = -26, offsetMinutesFromNow = 1),
            msg("3", "Alex", offsetMinutesFromNow = -20),
            msg("4", "Alex", offsetMinutesFromNow = -18),
            msg("5", "Alex", offsetMinutesFromNow = -5),
            msg("6", "Maya", offsetMinutesFromNow = -4)
        )

        val items = MessageTimelineUtils.computeTimelineItems(
            messages = messages,
            unreadDividerIndex = -1,
            zoneId = zone,
            nowMillis = nowMillis
        )

        assertEquals(6, items.size)

        // Day 1 (Yesterday)
        assertEquals("Yesterday", items[0].dateDividerLabel)
        assertTrue(items[0].isFirstInGroup)
        assertFalse(items[0].isLastInGroup)

        assertNull(items[1].dateDividerLabel)
        assertFalse(items[1].isFirstInGroup)
        assertTrue(items[1].isLastInGroup)

        // Day 2 (Today) splits at day boundary and again after >5m gap between msg 4 (-18m) and msg 5 (-5m)
        assertEquals("Today", items[2].dateDividerLabel)
        assertTrue(items[2].isFirstInGroup)
        assertFalse(items[2].isLastInGroup)

        assertNull(items[3].dateDividerLabel)
        assertFalse(items[3].isFirstInGroup)
        assertTrue(items[3].isLastInGroup)

        assertTrue(items[4].isFirstInGroup)
        assertTrue(items[4].isLastInGroup)

        assertTrue(items[5].isFirstInGroup)
        assertTrue(items[5].isLastInGroup)
    }

    @Test
    fun computeTimelineItems_breaksGroupAtUnreadDivider() {
        val messages = listOf(
            msg("1", "Alex", offsetMinutesFromNow = -3),
            msg("2", "Alex", offsetMinutesFromNow = -2)
        )

        val items = MessageTimelineUtils.computeTimelineItems(
            messages = messages,
            unreadDividerIndex = 1,
            zoneId = zone,
            nowMillis = nowMillis
        )

        assertTrue(items[0].isFirstInGroup)
        assertTrue(items[0].isLastInGroup)
        assertTrue(items[1].isFirstInGroup)
        assertTrue(items[1].isLastInGroup)
    }
}
