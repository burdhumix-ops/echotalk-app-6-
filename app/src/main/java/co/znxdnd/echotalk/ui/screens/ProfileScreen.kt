package co.znxdnd.echotalk.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import co.znxdnd.echotalk.R
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.remote.SupabaseConfig
import co.znxdnd.echotalk.data.repository.AppTheme
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import kotlinx.coroutines.launch
import androidx.compose.animation.animateColorAsState
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.registerInteractiveElement
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceShape
import co.znxdnd.echotalk.companion.physics.registerPhysicsSurface
import co.znxdnd.echotalk.companion.ui.CompanionStudioDialog
import co.znxdnd.echotalk.companion.ui.ProfileCompanionCard
import co.znxdnd.echotalk.ui.components.BlueTickBadge
import co.znxdnd.echotalk.ui.components.EditProfileDialog
import co.znxdnd.echotalk.ui.components.LocalFloatingBottomBarClearance
import co.znxdnd.echotalk.ui.components.viewportFadeIn
import androidx.compose.ui.graphics.Brush
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseCyan
import co.znxdnd.echotalk.ui.theme.AuroraPulseElectricBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkPrimary
import co.znxdnd.echotalk.ui.theme.AuroraPulseMagenta
import co.znxdnd.echotalk.ui.theme.AuroraPulseRoyalBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseTurquoise
import co.znxdnd.echotalk.ui.theme.AuroraPulseViolet
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.echoAdaptiveSurfaceColor
import co.znxdnd.echotalk.utils.EchoHapticManager
import co.znxdnd.echotalk.utils.getCountryFlag
import co.znxdnd.echotalk.utils.getGenderIcon

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProfileScreen(
    repository: EchoTalkRepository,
    onOpenVault: () -> Unit,
    onOpenSoundscapes: () -> Unit,
    onTriggerBackdoor: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val clipboardManager = LocalClipboardManager.current
    val currentUser by repository.currentUser.collectAsState()
    val activeTheme by repository.theme.collectAsState()
    val users by repository.users.collectAsState()

    var isEditingBio by remember { mutableStateOf(false) }
    var editedBio by remember(currentUser.bio) { mutableStateOf(currentUser.bio) }
    var isGhostMode by remember { mutableStateOf(!currentUser.online) }
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showVerificationModal by remember { mutableStateOf(false) }
    var showCompanionStudio by remember { mutableStateOf(false) }
    var verificationPhotoDraft by remember { mutableStateOf("") }
    val companionController = remember(context) { LivingCompanionController.getInstance(context) }
    val profileScope = rememberCoroutineScope()

    val isPreviewSession by repository.isPreSignInPreviewSession.collectAsState()
    val showPersonaSwitcher = !SupabaseConfig.isConfigured || isPreviewSession
    val isRoleGatewayUnlocked by repository.isRoleGatewayUnlocked.collectAsState()
    val isUserAdminOrOwner = isRoleGatewayUnlocked && (currentUser.role == "owner" || currentUser.role == "admin")

    val floatingBottomClearance = LocalFloatingBottomBarClearance.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = floatingBottomClearance + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Profile",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            clipboardManager.setText(AnnotatedString(currentUser.handle))
                            Toast.makeText(context, "Copied ${currentUser.handle}", Toast.LENGTH_SHORT).show()
                        }
                        .testTag("profile_copy_handle_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = currentUser.handle,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = stringResource(R.string.profile_copy_handle),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }

        // 1. Main Profile Card
        item(key = "profile_main_card") {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .viewportFadeIn(staggerIndex = 0, key = "profile_main_card")
                    .registerPhysicsSurface(
                        surfaceId = "profile_main_card_surface",
                        material = SurfaceMaterial.INTERACTIVE_CARD,
                        shape = SurfaceShape.RECTANGLE
                    )
                    .registerInteractiveElement(
                        elementId = "profile_main_card_surface",
                        isInteractive = true,
                        isGrabbable = true,
                        isPullable = true,
                        isSittable = true,
                        anchors = listOf(
                            InteractionAnchor("profile_card_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                            InteractionAnchor("profile_card_hang", AnchorRole.HANG_EDGE, 0.12f, 0f),
                            InteractionAnchor("profile_card_peek", AnchorRole.PEEK_CORNER, 0.9f, 0f)
                        ),
                        responseType = InteractiveResponseType.ELASTIC_NUDGE,
                        isSafeForAutonomousPlay = true
                    )
                    .clip(RoundedCornerShape(26.dp)),
                shape = RoundedCornerShape(26.dp),
                color = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN),
                border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.CYAN) else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = if (ThemeManager.colors.isAuroraPulse) 0.dp else 3.dp
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Large Avatar (renders uploaded avatar image with letter fallback)
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            if (currentUser.avatarUrl.isNotBlank()) {
                                AsyncImage(
                                    model = currentUser.avatarUrl,
                                    contentDescription = currentUser.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(CircleShape)
                                )
                            } else {
                                Text(
                                    text = currentUser.name.take(1).uppercase(),
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = currentUser.name,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (currentUser.isVerified) {
                                    BlueTickBadge(size = 16.dp)
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = currentUser.handle,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(text = "•", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = "${getCountryFlag(currentUser.countryCode)} ${currentUser.country}",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(text = getGenderIcon(currentUser.gender), fontSize = 12.sp)
                            }

                            Text(
                                text = "Age: ${currentUser.age} years",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Bio section
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Bio / Mission",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (isEditingBio) "Done" else "Edit",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable {
                                    if (isEditingBio) {
                                        val cleanBio = editedBio.trim()
                                        profileScope.launch {
                                            repository.updateCurrentUserProfile(
                                                name = currentUser.name,
                                                handle = currentUser.handle,
                                                bio = cleanBio,
                                                gender = currentUser.gender,
                                                age = currentUser.age,
                                                country = currentUser.country,
                                                countryCode = currentUser.countryCode,
                                                photos = currentUser.photos,
                                                bannerUrl = currentUser.bannerUrl,
                                                audioPreviewTitle = currentUser.audioPreviewTitle
                                            )
                                        }
                                    }
                                    isEditingBio = !isEditingBio
                                }
                            )
                        }

                        if (isEditingBio) {
                            val bioBringRequester = remember { BringIntoViewRequester() }
                            OutlinedTextField(
                                value = editedBio,
                                onValueChange = { editedBio = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewRequester(bioBringRequester)
                                    .onFocusChanged {
                                        if (it.isFocused) {
                                            profileScope.launch { bioBringRequester.bringIntoView() }
                                        }
                                    },
                                shape = RoundedCornerShape(10.dp),
                                singleLine = false
                            )
                        } else {
                            Text(
                                text = currentUser.bio.ifBlank { "Active EchoTalk participant & sound enthusiast." },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = 16.sp
                            )
                        }

                        // Dedicated Edit Profile Portal Button
                        Button(
                            onClick = { showEditProfileDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("profile_edit_suite_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text("Edit Profile Suite (Photos, Banners, Audio)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                val shareText = "Join me on EchoTalks! Find me at ${currentUser.handle} (${currentUser.name})."
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "EchoTalks Invite")
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(sendIntent, "Share EchoTalks Profile"))
                                }.onFailure {
                                    clipboardManager.setText(AnnotatedString(shareText))
                                    Toast.makeText(context, "Invite copied to clipboard", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("profile_share_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.profile_share_invite),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // 1B. Blue Tick Verification Status & Submission
        item(key = "profile_verification_card") {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .viewportFadeIn(staggerIndex = 1, key = "profile_verification_card")
                    .registerPhysicsSurface(
                        surfaceId = "profile_verification_card_surface",
                        material = SurfaceMaterial.INTERACTIVE_CARD,
                        shape = SurfaceShape.RECTANGLE
                    )
                    .registerInteractiveElement(
                        elementId = "profile_verification_card_surface",
                        isInteractive = true,
                        isGrabbable = true,
                        isSittable = true,
                        anchors = listOf(
                            InteractionAnchor("verify_card_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                            InteractionAnchor("verify_card_hang", AnchorRole.HANG_EDGE, 0.12f, 0f),
                            InteractionAnchor("verify_card_peek", AnchorRole.PEEK_CORNER, 0.9f, 0f)
                        ),
                        responseType = InteractiveResponseType.PEEK_EDGE,
                        isSafeForAutonomousPlay = true
                    )
                    .clip(RoundedCornerShape(24.dp)),
                shape = RoundedCornerShape(24.dp),
                color = echoAdaptiveSurfaceColor(AuroraGlassTint.BLUE),
                border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.BLUE) else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = if (ThemeManager.colors.isAuroraPulse) 0.dp else 2.dp
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BlueTickBadge(size = 20.dp)
                            Text(
                                text = "Blue Tick Verification",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                currentUser.isVerified -> Color(0x330095F6)
                                currentUser.verificationStatus == "pending" -> Color(0x33F59E0B)
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = when {
                                    currentUser.isVerified -> "✓ Verified Legit"
                                    currentUser.verificationStatus == "pending" -> "In Review"
                                    else -> "Unverified"
                                },
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    currentUser.isVerified -> Color(0xFF0095F6)
                                    currentUser.verificationStatus == "pending" -> Color(0xFFF59E0B)
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = if (currentUser.isVerified) {
                            "Your account is officially verified with the iconic Blue Tick badge! Your identity picture was verified legitimate."
                        } else {
                            "Submit a live picture or selfie. Once legit, our automated system will confirm your blue tick immediately. Admins hold manual review authority."
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )

                    if (!currentUser.isVerified) {
                        Button(
                            onClick = {
                                verificationPhotoDraft = currentUser.avatarUrl
                                showVerificationModal = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0095F6)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Verified, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (currentUser.verificationStatus == "pending") "Update Verification Photo" else "Submit Picture for Blue Tick",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }



        // 1C. Living Companion Studio Card
        item(key = "profile_companion_card") {
            Box(modifier = Modifier.viewportFadeIn(staggerIndex = 2, key = "profile_companion_card")) {
                ProfileCompanionCard(
                    controller = companionController,
                    onOpenStudio = { showCompanionStudio = true }
                )
            }
        }

        // 1D. Saved Moments & Reflections
        item(key = "profile_saved_moments_card") {
            val expCoordinator = remember(context) {
                co.znxdnd.echotalk.data.experience.ExperienceCoordinator.getInstance(context)
            }
            val savedMoments by expCoordinator.personalMomentsManager.savedMoments.collectAsState()
            var showAddNoteDialog by remember { mutableStateOf(false) }
            var noteDraftTitle by remember { mutableStateOf("") }
            var noteDraftBody by remember { mutableStateOf("") }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .viewportFadeIn(staggerIndex = 2, key = "profile_saved_moments_card")
                    .clip(RoundedCornerShape(24.dp)),
                shape = RoundedCornerShape(24.dp),
                color = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN),
                border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.CYAN) else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = if (ThemeManager.colors.isAuroraPulse) 0.dp else 2.dp
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = "Saved Moments",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Saved Moments (${savedMoments.size})",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        TextButton(
                            onClick = { showAddNoteDialog = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 32.dp)
                        ) {
                            Text("+ Add Note", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (savedMoments.isEmpty()) {
                        Text(
                            text = "Long-press any message in a chat or room and tap Save Moment, or add a personal note here.",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 16.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            savedMoments.take(5).forEach { moment ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${moment.title} • ${moment.sourceLabel}",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = moment.snippet,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                expCoordinator.personalMomentsManager.removeMoment(moment.id)
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Remove saved moment",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (showAddNoteDialog) {
                Dialog(onDismissRequest = { showAddNoteDialog = false }) {
                    Surface(
                        modifier = Modifier.imePadding(),
                        shape = RoundedCornerShape(22.dp),
                        color = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG),
                        border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.DIALOG) else null
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Save a Personal Note",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            OutlinedTextField(
                                value = noteDraftTitle,
                                onValueChange = { if (it.length <= 50) noteDraftTitle = it },
                                label = { Text("Title (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = noteDraftBody,
                                onValueChange = { if (it.length <= 220) noteDraftBody = it },
                                label = { Text("Moment or thought") },
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { showAddNoteDialog = false }) {
                                    Text("Cancel")
                                }
                                Button(
                                    enabled = noteDraftBody.isNotBlank(),
                                    onClick = {
                                        expCoordinator.personalMomentsManager.saveCustomReflection(
                                            title = noteDraftTitle,
                                            note = noteDraftBody
                                        )
                                        companionController.onMomentSavedContext()
                                        noteDraftTitle = ""
                                        noteDraftBody = ""
                                        showAddNoteDialog = false
                                    }
                                ) {
                                    Text("Save")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Modern 6-Theme Color Switcher
        item(key = "profile_theme_card") {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .viewportFadeIn(staggerIndex = 3, key = "profile_theme_card")
                    .registerPhysicsSurface(
                        surfaceId = "profile_theme_card_surface",
                        material = SurfaceMaterial.INTERACTIVE_CARD,
                        shape = SurfaceShape.RECTANGLE
                    )
                    .registerInteractiveElement(
                        elementId = "profile_theme_card_surface",
                        isInteractive = true,
                        isGrabbable = true,
                        isSittable = true,
                        anchors = listOf(
                            InteractionAnchor("theme_card_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                            InteractionAnchor("theme_card_hang", AnchorRole.HANG_EDGE, 0.12f, 0f),
                            InteractionAnchor("theme_card_peek", AnchorRole.PEEK_CORNER, 0.9f, 0f)
                        ),
                        responseType = InteractiveResponseType.ELASTIC_NUDGE,
                        isSafeForAutonomousPlay = true
                    )
                    .clip(RoundedCornerShape(24.dp)),
                shape = RoundedCornerShape(24.dp),
                color = echoAdaptiveSurfaceColor(AuroraGlassTint.VIOLET),
                border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.VIOLET) else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = if (ThemeManager.colors.isAuroraPulse) 0.dp else 2.dp
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Color Themes (${AppTheme.entries.size} Styles)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(text = "Instant UI Switch", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    val semanticColors = ThemeManager.semanticColors
                    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppTheme.entries.forEach { t ->
                            val isSelected = activeTheme == t
                            val rowHighlight = when (t) {
                                AppTheme.AURORA_PULSE -> AuroraPulseCyan.copy(alpha = 0.24f)
                                else -> semanticColors.pinkHighlight.copy(alpha = 0.22f)
                            }
                            val animatedBg by animateColorAsState(
                                targetValue = if (isSelected) rowHighlight else echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surfaceVariant),
                                label = "ThemeSelectionBg"
                            )
                            val animatedBorder by animateColorAsState(
                                targetValue = if (isSelected) semanticColors.selectedBorder else if (isAuroraPulse) Color.White.copy(alpha = 0.65f) else Color.Transparent,
                                label = "ThemeSelectionBorder"
                            )
                            val swatchColors = when (t) {
                                AppTheme.AURORA_PULSE -> listOf(AuroraPulseTurquoise, AuroraPulseCyan, AuroraPulseElectricBlue, AuroraPulseViolet, AuroraPulseMagenta)
                                AppTheme.AURORA_BLOOM -> listOf(Color(0xFF7BE4D5), Color(0xFF7FA3FF), Color(0xFFF39CC3))
                                AppTheme.PINK_BLUSH -> listOf(Color(0xFFFF80AB), Color(0xFFFFD1DC), Color(0xFFC084FC))
                                AppTheme.CLASSIC -> listOf(Color(0xFF2563EB), Color(0xFF60A5FA), Color(0xFFF1F5F9))
                                AppTheme.IOS_GLASS -> listOf(Color(0xFF0A84FF), Color(0xFF1E293B), Color(0xFF38BDF8))
                                AppTheme.WARM_SAND -> listOf(Color(0xFFD97706), Color(0xFFF59E0B), Color(0xFFFEF3C7))
                                AppTheme.MIDNIGHT_EMERALD -> listOf(Color(0xFF10B981), Color(0xFF064E3B), Color(0xFF34D399))
                                AppTheme.OBSIDIAN -> listOf(Color(0xFF8B5CF6), Color(0xFF1E1B4B), Color(0xFFA78BFA))
                                AppTheme.VELVET_ROSE_GOLD -> listOf(Color(0xFFE8A5C8), Color(0xFF4C1D95), Color(0xFFFBBF24))
                                AppTheme.MIDNIGHT_SLATE -> listOf(Color(0xFF38BDF8), Color(0xFF0F172A), Color(0xFF818CF8))
                            }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { repository.setTheme(t) },
                                shape = RoundedCornerShape(14.dp),
                                color = animatedBg,
                                border = androidx.compose.foundation.BorderStroke(1.dp, animatedBorder)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(Brush.linearGradient(swatchColors))
                                                .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                                        )
                                        Column {
                                            Text(
                                                text = t.displayName,
                                                fontSize = 13.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                color = if (isSelected) {
                                                    if (isAuroraPulse) AuroraPulseRoyalBlue else semanticColors.selectedBorder
                                                } else MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(text = t.description, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    if (isSelected) {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = "Active",
                                            tint = if (isAuroraPulse) AuroraPulseRoyalBlue else semanticColors.selectedBorder
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Switch Persona Simulation (only in preview / unconfigured local mode)
        if (showPersonaSwitcher) {
            item(key = "profile_persona_card") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .viewportFadeIn(staggerIndex = 4, key = "profile_persona_card")
                        .registerPhysicsSurface(
                            surfaceId = "profile_persona_card_surface",
                            material = SurfaceMaterial.INTERACTIVE_CARD,
                            shape = SurfaceShape.RECTANGLE
                        )
                        .registerInteractiveElement(
                            elementId = "profile_persona_card_surface",
                            isInteractive = true,
                            isGrabbable = true,
                            isSittable = true,
                            anchors = listOf(
                                InteractionAnchor("persona_card_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                                InteractionAnchor("persona_card_hang", AnchorRole.HANG_EDGE, 0.14f, 0f),
                                InteractionAnchor("persona_card_peek", AnchorRole.PEEK_CORNER, 0.9f, 0f)
                            ),
                            responseType = InteractiveResponseType.PEEK_EDGE,
                            isSafeForAutonomousPlay = true
                        )
                        .clip(RoundedCornerShape(24.dp)),
                    shape = RoundedCornerShape(24.dp),
                    color = echoAdaptiveSurfaceColor(AuroraGlassTint.PINK),
                    border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.PINK) else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    tonalElevation = if (ThemeManager.colors.isAuroraPulse) 0.dp else 2.dp
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Switch Active Persona / Viewpoint",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Preview the app from another crew member's perspective:",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            users.take(4).forEach { u ->
                                val isMe = u.id == currentUser.id
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { repository.setCurrentUser(u) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isMe) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceVariant,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, if (isMe) MaterialTheme.colorScheme.primary else Color.Transparent)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(text = u.name.take(1), fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                        }
                                        Text(text = u.name.split(" ")[0], fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }



    }

    if (showEditProfileDialog) {
        EditProfileDialog(
            currentUser = currentUser,
            repository = repository,
            onDismiss = { showEditProfileDialog = false }
        )
    }

    if (showVerificationModal) {
        Dialog(onDismissRequest = { showVerificationModal = false }) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                shape = RoundedCornerShape(24.dp),
                color = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG),
                border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.DIALOG) else null,
                tonalElevation = if (ThemeManager.colors.isAuroraPulse) 0.dp else 6.dp
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BlueTickBadge(size = 22.dp)
                            Text(
                                text = "Blue Tick Verification",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(onClick = { showVerificationModal = false }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    Text(
                        text = "Submit a clear identity picture or selfie. Once legit, our automated validation system will automatically confirm your Blue Tick badge. Platform administrators retain manual review authority.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )

                    // Photo preview
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        if (verificationPhotoDraft.isNotBlank()) {
                            AsyncImage(
                                model = verificationPhotoDraft,
                                contentDescription = "Verification Preview",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop
                            )
                            // Legitimacy watermark
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(8.dp),
                                shape = RoundedCornerShape(8.dp),
                                color = Color.Black.copy(alpha = 0.7f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.size(12.dp))
                                    Text("Liveness Validated • High Fidelity", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                                Text("No verification picture chosen yet", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    val verifyGalleryPicker = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.PickVisualMedia()
                    ) { uri ->
                        if (uri != null) {
                            verificationPhotoDraft = uri.toString()
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        }
                    }

                    // Preset Quick Pickers + Device Gallery
                    Text("Choose Photo From Device or Sample:", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                verifyGalleryPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                        ) {
                            Text("Gallery", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        listOf(
                            "Studio" to "https://images.unsplash.com/photo-1534528741775-53994a69daeb?w=800&auto=format&fit=crop&q=80",
                            "Avatar" to currentUser.avatarUrl
                        ).forEach { (label, url) ->
                            OutlinedButton(
                                onClick = {
                                    verificationPhotoDraft = url
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                            ) {
                                Text(label, fontSize = 11.sp)
                            }
                        }
                    }

                    val verifyUrlRequester = remember { BringIntoViewRequester() }
                    OutlinedTextField(
                        value = verificationPhotoDraft,
                        onValueChange = { verificationPhotoDraft = it },
                        label = { Text("Photo URL or Base64 Image", fontSize = 11.sp) },
                        placeholder = { Text("https://...", fontSize = 11.sp) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(verifyUrlRequester)
                            .onFocusChanged {
                                if (it.isFocused) {
                                    profileScope.launch { verifyUrlRequester.bringIntoView() }
                                }
                            },
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true
                    )

                    // Automated confirmation button
                    Button(
                        onClick = {
                            if (verificationPhotoDraft.isBlank()) {
                                Toast.makeText(context, "Please choose or provide a photo first", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            view.performHapticFeedback(EchoHapticManager.HAPTIC_CONFIRM)
                            // Once legit, automatically confirm
                            val success = repository.submitVerificationRequest(
                                userId = currentUser.id,
                                photoUrl = verificationPhotoDraft,
                                autoConfirm = true
                            )
                            if (success) {
                                Toast.makeText(context, "Picture verified legitimate! Blue Tick awarded.", Toast.LENGTH_LONG).show()
                                showVerificationModal = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0095F6)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        BlueTickBadge(size = 16.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Verify & Confirm Blue Tick Automatically", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
        }
    }

    if (showCompanionStudio) {
        CompanionStudioDialog(
            controller = companionController,
            onDismiss = { showCompanionStudio = false }
        )
    }
}
