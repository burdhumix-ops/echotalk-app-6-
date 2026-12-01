package co.znxdnd.echotalk.data.experience

/**
 * Coarse time-of-day bucket derived solely from local device clock hour (no sensors/location).
 */
enum class TimeBucket {
    MORNING,
    AFTERNOON,
    EVENING,
    NIGHT
}

/**
 * Safe session/navigation context snapshot with zero private message content inspection.
 */
data class SessionContext(
    val activeTabId: String = "discover",
    val activeRoomId: String? = null,
    val activePartnerId: String? = null,
    val timeBucket: TimeBucket = TimeBucket.AFTERNOON,
    val isOffline: Boolean = false,
    val reducedMotion: Boolean = false,
    val batterySaver: Boolean = false,
    val personalizationEnabled: Boolean = true
)

data class ExperienceEligibility(
    val allowed: Boolean,
    val reasonCode: String
)

/**
 * Internal scoring component. Never surfaced directly in user-facing UI.
 */
data class RelevanceSignal(
    val source: String,
    val weight: Double,
    val subtleUserHint: String? = null
)

data class RecommendationCandidate<T>(
    val item: T,
    val score: Double,
    val diversityKey: String,
    val subtleHint: String? = null
)

enum class RoomActivityState(val displayLabel: String) {
    QUIET("Quiet"),
    ACTIVE("Active"),
    LIVELY("Lively")
}

data class RoomTopicMetadata(
    val roomId: String,
    val topics: List<String>,
    val activityState: RoomActivityState,
    val chapterHint: String
)

data class InterestBridge(
    val interest: String,
    val matchingUserCount: Int,
    val matchingRoomCount: Int
)

data class SavedMoment(
    val id: String,
    val title: String,
    val snippet: String,
    val sourceLabel: String,
    val category: String = "Highlight",
    val savedAtMillis: Long = System.currentTimeMillis(),
    val targetRoomId: String? = null,
    val targetUserId: String? = null
)

enum class SocialActivityAction {
    OPEN_ROOM,
    OPEN_GAME
}

data class SocialActivityPrompt(
    val id: String,
    val title: String,
    val subtitle: String,
    val actionType: SocialActivityAction,
    val targetId: String
)

data class QuietHoursConfig(
    val enabled: Boolean = false,
    val startHour: Int = 23,
    val endHour: Int = 7,
    val activeConversationSuppression: Boolean = true
) {
    fun isQuietHour(hourOfDay: Int): Boolean {
        if (!enabled) return false
        val h = ((hourOfDay % 24) + 24) % 24
        val start = ((startHour % 24) + 24) % 24
        val end = ((endHour % 24) + 24) % 24
        return if (start == end) {
            false
        } else if (start < end) {
            h in start until end
        } else {
            h >= start || h < end
        }
    }
}

enum class NotificationCategory {
    DIRECT_MESSAGE,
    MESSAGE_REQUEST,
    CONNECTION_REQUEST,
    ROOM_INVITE,
    ROOM_MENTION,
    INCOMING_CALL,
    MISSED_CALL,
    SYSTEM
}

data class NotificationDecision(
    val shouldDeliver: Boolean,
    val silent: Boolean = false,
    val suppressionReason: String = "allowed"
)

data class BackgroundRefreshResult(
    val refreshedAtMillis: Long,
    val cleanedCooldownCount: Int,
    val cleanedDraftCount: Int,
    val offlineFlushedCount: Int,
    val indexedInterestCount: Int,
    val usedFallback: Boolean
)
