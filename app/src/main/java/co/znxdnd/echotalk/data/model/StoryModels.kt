package co.znxdnd.echotalk.data.model

import kotlinx.serialization.Serializable

enum class StoryMediaType(val wireValue: String) {
    IMAGE("image"),
    VIDEO("video");

    companion object {
        fun fromWire(value: String?): StoryMediaType =
            if (value.equals("video", ignoreCase = true)) VIDEO else IMAGE
    }
}

data class StoryItem(
    val id: String,
    val ownerId: String,
    val driveFileId: String,
    val mediaType: StoryMediaType,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val durationMs: Int,
    val caption: String?,
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val hasViewed: Boolean = false,
    val viewCount: Int = 0
) {
    fun isExpired(nowMillis: Long = System.currentTimeMillis()): Boolean = expiresAtMillis <= nowMillis
}

data class UserStoryGroup(
    val owner: User,
    val stories: List<StoryItem>,
    val isCurrentUser: Boolean,
    val hasUnseen: Boolean,
    val latestCreatedAtMillis: Long
)

data class StoryViewerInfo(
    val viewerId: String,
    val name: String,
    val handle: String,
    val avatarUrl: String,
    val isVerified: Boolean,
    val viewedAtMillis: Long
)

@Serializable
data class PendingStoryCleanup(
    val storyId: String,
    val driveFileId: String,
    val permissionId: String? = null,
    val expiresAtMillis: Long,
    val attempts: Int = 0,
    val lastError: String? = null
)

@Serializable
data class TrackedOwnStory(
    val storyId: String,
    val driveFileId: String,
    val permissionId: String? = null,
    val expiresAtMillis: Long
)
