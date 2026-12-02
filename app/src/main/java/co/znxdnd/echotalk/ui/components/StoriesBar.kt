package co.znxdnd.echotalk.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.model.UserStoryGroup
import co.znxdnd.echotalk.ui.motion.springOverscroll
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.EchoSpacing
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.echoAdaptiveSurfaceColor

/**
 * Compact horizontal Stories bar rendered at the top of the DM inbox.
 * Displays "Your story" (+ add action) first, followed by active friend story rings
 * (unseen first, seen muted). When no active friend stories exist, renders only "Your story".
 */
@Composable
fun StoriesBar(
    currentUser: User,
    storyGroups: List<UserStoryGroup>,
    pendingCleanupCount: Int,
    onCreateStory: () -> Unit,
    onOpenStoryGroup: (UserStoryGroup) -> Unit,
    onRetryPendingCleanup: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val ownGroup = storyGroups.firstOrNull { it.isCurrentUser }
    val friendGroups = storyGroups.filterNot { it.isCurrentUser }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("stories_bar_container"),
        verticalArrangement = Arrangement.spacedBy(EchoSpacing.xs)
    ) {
        if (pendingCleanupCount > 0) {
            Surface(
                onClick = onRetryPendingCleanup,
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier
                    .padding(horizontal = EchoSpacing.md)
                    .testTag("stories_cleanup_pending_notice")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "$pendingCleanupCount expired story cleanup queued (tap to retry)",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        val storiesRowState = rememberLazyListState()
        LazyRow(
            state = storiesRowState,
            modifier = Modifier
                .fillMaxWidth()
                .springOverscroll(
                    orientation = Orientation.Horizontal,
                    canScroll = { storiesRowState.canScrollForward || storiesRowState.canScrollBackward }
                ),
            contentPadding = PaddingValues(horizontal = EchoSpacing.md, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "your_story_tile") {
                YourStoryTile(
                    currentUser = currentUser,
                    hasActiveOwnStory = ownGroup != null && ownGroup.stories.isNotEmpty(),
                    onClickAvatar = {
                        if (ownGroup != null && ownGroup.stories.isNotEmpty()) {
                            onOpenStoryGroup(ownGroup)
                        } else {
                            onCreateStory()
                        }
                    },
                    onClickAddBadge = onCreateStory
                )
            }

            items(friendGroups, key = { it.owner.id }) { group ->
                FriendStoryTile(
                    group = group,
                    onClick = { onOpenStoryGroup(group) }
                )
            }
        }
    }
}

@Composable
private fun YourStoryTile(
    currentUser: User,
    hasActiveOwnStory: Boolean,
    onClickAvatar: () -> Unit,
    onClickAddBadge: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val ringBrush = if (hasActiveOwnStory) {
        Brush.sweepGradient(listOf(primary, tertiary, primary))
    } else {
        Brush.sweepGradient(
            listOf(
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
        )
    }

    Column(
        modifier = Modifier
            .width(66.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClickAvatar)
            .padding(vertical = 2.dp)
            .testTag("your_story_tile"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(60.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .border(
                        width = if (hasActiveOwnStory) 2.5.dp else 1.5.dp,
                        brush = ringBrush,
                        shape = CircleShape
                    )
                    .padding(3.5.dp)
            ) {
                StoryAvatarCircle(
                    name = currentUser.name,
                    avatarUrl = currentUser.avatarUrl,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Plus affordance button at bottom-end with generous tap padding
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(primary)
                    .clickable(onClick = onClickAddBadge)
                    .testTag("your_story_add_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Add story",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(13.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "Your story",
            fontSize = 11.sp,
            fontWeight = if (hasActiveOwnStory) FontWeight.SemiBold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FriendStoryTile(
    group: UserStoryGroup,
    onClick: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val ringBrush = if (group.hasUnseen) {
        Brush.linearGradient(listOf(primary, secondary))
    } else {
        Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            )
        )
    }

    Column(
        modifier = Modifier
            .width(66.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp)
            .testTag("story_tile_${group.owner.id}"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(60.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .border(
                        width = if (group.hasUnseen) 2.5.dp else 1.5.dp,
                        brush = ringBrush,
                        shape = CircleShape
                    )
                    .padding(3.5.dp)
            ) {
                StoryAvatarCircle(
                    name = group.owner.name,
                    avatarUrl = group.owner.avatarUrl,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = group.owner.name.substringBefore(" "),
            fontSize = 11.sp,
            fontWeight = if (group.hasUnseen) FontWeight.SemiBold else FontWeight.Normal,
            color = if (group.hasUnseen) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StoryAvatarCircle(
    name: String,
    avatarUrl: String,
    modifier: Modifier = Modifier
) {
    val fallbackBg = echoAdaptiveSurfaceColor(
        AuroraGlassTint.CYAN,
        MaterialTheme.colorScheme.primaryContainer
    )
    if (avatarUrl.isNotBlank()) {
        AsyncImage(
            model = avatarUrl,
            contentDescription = "$name story avatar",
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(CircleShape)
        )
    } else {
        Box(
            modifier = modifier
                .clip(CircleShape)
                .background(
                    if (ThemeManager.colors.isAuroraPulse) fallbackBg
                    else MaterialTheme.colorScheme.primaryContainer
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = name.take(1).uppercase(),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}
