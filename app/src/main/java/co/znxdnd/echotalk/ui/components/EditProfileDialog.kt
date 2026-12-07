package co.znxdnd.echotalk.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.remote.ProfileIdentityLimits
import co.znxdnd.echotalk.data.remote.SupabaseConfig
import co.znxdnd.echotalk.data.remote.SupabaseSocialRepository
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.screens.DiscoverProfileCard
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseLivingBackground
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.echoAdaptiveSurfaceColor
import co.znxdnd.echotalk.ui.theme.echoScaffoldContainerColor
import kotlinx.coroutines.launch

val PRESET_PHOTOS = listOf(
    "https://images.unsplash.com/photo-1534528741775-53994a69daeb?w=800&auto=format&fit=crop&q=80",
    "https://images.unsplash.com/photo-1507003211169-0a1dd7228f2d?w=800&auto=format&fit=crop&q=80",
    "https://images.unsplash.com/photo-1494790108377-be9c29b29330?w=800&auto=format&fit=crop&q=80",
    "https://images.unsplash.com/photo-1539571696357-5a69c17a67c6?w=800&auto=format&fit=crop&q=80",
    "https://images.unsplash.com/photo-1517841905240-472988babdf9?w=800&auto=format&fit=crop&q=80",
    "https://images.unsplash.com/photo-1524504388940-b1c1722653e1?w=800&auto=format&fit=crop&q=80",
    "https://images.unsplash.com/photo-1506794778202-cad84cf45f1d?w=800&auto=format&fit=crop&q=80"
)

val PRESET_BANNERS = listOf(
    "https://images.unsplash.com/photo-1518770660439-4636190af475?w=1200&auto=format&fit=crop&q=80",
    "https://images.unsplash.com/photo-1483728642387-6c3bdd6c93e5?w=1200&auto=format&fit=crop&q=80",
    "https://images.unsplash.com/photo-1502602898657-3e91760cbb34?w=1200&auto=format&fit=crop&q=80",
    "https://images.unsplash.com/photo-1516450360452-9312f5e86fc7?w=1200&auto=format&fit=crop&q=80",
    "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?w=1200&auto=format&fit=crop&q=80"
)

val AUDIO_PRESET_SNIPPETS = listOf(
    "Ambient Sunset Cafe (5s)",
    "Analog Modular Synth Pulse (5s)",
    "Rain On Glass & Vinyl Lo-Fi (5s)",
    "Tokyo Neon Bass Beat (5s)",
    "Acoustic Guitar Reverie (5s)"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun EditProfileDialog(
    currentUser: User,
    repository: EchoTalkRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val supabaseRepo = remember { SupabaseSocialRepository.getInstance() }
    val settings by repository.settings.collectAsState()

    var serverUser by remember { mutableStateOf(currentUser) }
    var name by remember { mutableStateOf(currentUser.name) }
    var handle by remember { mutableStateOf(currentUser.handle.removePrefix("@")) }
    var bio by remember { mutableStateOf(currentUser.bio) }
    var gender by remember { mutableStateOf(currentUser.gender) }
    var selectedAge by remember { mutableIntStateOf(currentUser.age.coerceIn(18, 99)) }
    var selectedCountryCode by remember {
        mutableStateOf(
            currentUser.countryCode.uppercase().takeIf { countryNameForCode(it) != null }.orEmpty()
        )
    }
    var bannerUrl by remember { mutableStateOf(currentUser.bannerUrl) }
    var audioPreviewTitle by remember { mutableStateOf(currentUser.audioPreviewTitle) }

    var ageChanged by remember { mutableStateOf(false) }
    var countryChanged by remember { mutableStateOf(false) }
    var identityLimits by remember { mutableStateOf<ProfileIdentityLimits?>(null) }
    var limitsReadSucceeded by remember { mutableStateOf(false) }
    var isRefreshingServer by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var saveErrorMessage by remember { mutableStateOf<String?>(null) }
    var postCountryChangeNotice by remember { mutableStateOf<String?>(null) }

    var showAgeConfirmDialog by remember { mutableStateOf(false) }
    var showAgePickerDialog by remember { mutableStateOf(false) }
    var showCountryConfirmDialog by remember { mutableStateOf(false) }
    var showCountryPickerDialog by remember { mutableStateOf(false) }

    // Photos list (up to 6)
    val photos = remember {
        mutableStateListOf<String>().apply {
            if (currentUser.photos.isNotEmpty()) {
                addAll(currentUser.photos)
            } else if (currentUser.avatarUrl.isNotBlank()) {
                add(currentUser.avatarUrl)
            }
        }
    }
    var isUploadingPhoto by remember { mutableStateOf(false) }

    // Refresh profile & identity limits from server before editing so values are authoritative.
    LaunchedEffect(currentUser.id) {
        val canQueryCloud = SupabaseConfig.isNetworkEnabled && supabaseRepo.currentUid() != null
        if (!canQueryCloud) return@LaunchedEffect
        isRefreshingServer = true
        val refreshedProfile = supabaseRepo.fetchCurrentProfile().getOrNull()
        val limitsResult = supabaseRepo.fetchProfileIdentityLimits()
        if (refreshedProfile != null) {
            serverUser = refreshedProfile
            repository.setAuthoritativeCurrentUser(refreshedProfile)
            name = refreshedProfile.name
            handle = refreshedProfile.handle.removePrefix("@")
            bio = refreshedProfile.bio
            gender = refreshedProfile.gender
            bannerUrl = refreshedProfile.bannerUrl
            audioPreviewTitle = refreshedProfile.audioPreviewTitle
            photos.clear()
            if (refreshedProfile.photos.isNotEmpty()) {
                photos.addAll(refreshedProfile.photos)
            } else if (refreshedProfile.avatarUrl.isNotBlank()) {
                photos.add(refreshedProfile.avatarUrl)
            }
            if (!ageChanged) {
                selectedAge = refreshedProfile.age.coerceIn(18, 99)
            }
            if (!countryChanged) {
                selectedCountryCode = refreshedProfile.countryCode.uppercase()
                    .takeIf { countryNameForCode(it) != null }
                    .orEmpty()
            }
        }
        limitsResult.onSuccess { limits ->
            identityLimits = limits
            limitsReadSucceeded = limits != null
        }.onFailure {
            limitsReadSucceeded = false
        }
        isRefreshingServer = false
    }

    val isAgeSetOnServer = identityLimits?.isAgeSet ?: serverUser.ageDeclared
    val remainingAgeChanges = identityLimits?.remainingAgeChanges
    val isCountrySetOnServer = identityLimits?.isCountrySet ?: serverUser.countryDeclared
    val remainingCountryChanges = identityLimits?.remainingCountryChanges

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null && photos.size < 6) {
            isUploadingPhoto = true
            scope.launch {
                val res = supabaseRepo.uploadCompressedProfileImage(
                    context = context,
                    uri = uri,
                    folderTag = "carousel_${photos.size}"
                )
                isUploadingPhoto = false
                res.onSuccess { publicUrl ->
                    photos.add(publicUrl)
                    Toast.makeText(context, "Photo compressed & uploaded!", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "Photo upload failed.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // Live 'View as Public' Toggle
    var isPublicPreviewOn by remember { mutableStateOf(false) }

    val derivedCountryName = countryNameForCode(selectedCountryCode) ?: ""
    val previewUser = remember(
        serverUser,
        name,
        handle,
        bio,
        gender,
        selectedAge,
        selectedCountryCode,
        derivedCountryName,
        isAgeSetOnServer,
        isCountrySetOnServer,
        ageChanged,
        countryChanged,
        photos.toList(),
        bannerUrl,
        audioPreviewTitle
    ) {
        serverUser.copy(
            name = name.ifBlank { "You" },
            handle = "@$handle",
            bio = bio,
            gender = gender,
            age = selectedAge,
            ageDeclared = isAgeSetOnServer || ageChanged,
            country = derivedCountryName.ifBlank { "Global" },
            countryCode = selectedCountryCode.ifBlank { "GL" },
            countryDeclared = isCountrySetOnServer || countryChanged,
            countryVerification = if (countryChanged) "none" else serverUser.countryVerification,
            avatarUrl = photos.firstOrNull() ?: serverUser.avatarUrl,
            photos = photos.toList(),
            bannerUrl = bannerUrl,
            audioPreviewTitle = audioPreviewTitle
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val isAuroraPulse = ThemeManager.colors.isAuroraPulse
        Box(modifier = Modifier.fillMaxSize()) {
            if (isAuroraPulse) {
                AuroraPulseLivingBackground(modifier = Modifier.matchParentSize())
            }
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = echoScaffoldContainerColor()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .imePadding()
                ) {
                    // Header Bar with Live Preview & Save Buttons
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surface),
                        border = if (isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.CYAN) else null,
                        tonalElevation = if (isAuroraPulse) 0.dp else 4.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("edit_profile_close_button")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Close")
                            }

                            Text(
                                text = if (isPublicPreviewOn) "Public Preview" else "Edit Profile",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // View as Public Toggle Button
                                IconButton(
                                    onClick = { isPublicPreviewOn = !isPublicPreviewOn },
                                    colors = IconButtonDefaults.iconButtonColors(
                                        containerColor = if (isPublicPreviewOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                ) {
                                    Icon(
                                        imageVector = if (isPublicPreviewOn) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "View as Public",
                                        tint = if (isPublicPreviewOn) Color.White else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                Button(
                                    onClick = {
                                        if (isSaving) return@Button
                                        saveErrorMessage = null
                                        val didChangeCountry = countryChanged && selectedCountryCode.isNotBlank()
                                        val didChangeAge = ageChanged
                                        val draftUser = serverUser.copy(
                                            name = name.trim().ifBlank { serverUser.name },
                                            handle = "@" + handle.trim().removePrefix("@").ifBlank { serverUser.handle.removePrefix("@") },
                                            bio = bio.trim(),
                                            gender = gender,
                                            age = if (didChangeAge) selectedAge else serverUser.age,
                                            ageDeclared = serverUser.ageDeclared || didChangeAge,
                                            country = if (didChangeCountry) (countryNameForCode(selectedCountryCode) ?: serverUser.country) else serverUser.country,
                                            countryCode = if (didChangeCountry) selectedCountryCode else serverUser.countryCode,
                                            countryDeclared = serverUser.countryDeclared || didChangeCountry,
                                            countryVerification = if (didChangeCountry) "none" else serverUser.countryVerification,
                                            photos = if (photos.isNotEmpty()) photos.toList() else listOf(serverUser.avatarUrl).filter { it.isNotBlank() },
                                            avatarUrl = photos.firstOrNull() ?: serverUser.avatarUrl,
                                            bannerUrl = bannerUrl,
                                            audioPreviewTitle = audioPreviewTitle
                                        )

                                        val canSaveCloud = SupabaseConfig.isNetworkEnabled &&
                                            supabaseRepo.currentUid() != null &&
                                            !repository.isPreSignInPreviewSession.value
                                        if (!canSaveCloud) {
                                            if (didChangeAge && selectedAge !in 18..120) {
                                                saveErrorMessage = SupabaseSocialRepository.mapIdentitySaveErrorMessage("Age must be between 18 and 120")
                                                return@Button
                                            }
                                            if (didChangeCountry && countryNameForCode(selectedCountryCode) == null) {
                                                saveErrorMessage = SupabaseSocialRepository.mapIdentitySaveErrorMessage("Country code must be two letters")
                                                return@Button
                                            }
                                            repository.setAuthoritativeCurrentUser(draftUser)
                                            serverUser = draftUser
                                            ageChanged = false
                                            countryChanged = false
                                            if (didChangeCountry) {
                                                postCountryChangeNotice = "Verification starts again for your new country."
                                            } else {
                                                Toast.makeText(context, "Profile updated.", Toast.LENGTH_SHORT).show()
                                                onDismiss()
                                            }
                                            return@Button
                                        }

                                        isSaving = true
                                        scope.launch {
                                            val result = supabaseRepo.saveProfileEdits(
                                                user = draftUser,
                                                settings = settings,
                                                changedAge = if (didChangeAge) selectedAge else null,
                                                changedCountryCode = if (didChangeCountry) selectedCountryCode else null
                                            )
                                            result.onSuccess { savedFromServer ->
                                                val resolvedUser = (savedFromServer ?: draftUser).copy(
                                                    photos = savedFromServer?.photos?.ifEmpty { draftUser.photos } ?: draftUser.photos,
                                                    avatarUrl = savedFromServer?.avatarUrl?.ifBlank { draftUser.avatarUrl } ?: draftUser.avatarUrl
                                                )
                                                repository.setAuthoritativeCurrentUser(resolvedUser)
                                                serverUser = resolvedUser
                                                ageChanged = false
                                                countryChanged = false
                                                // Refresh limits silently after saving
                                                supabaseRepo.fetchProfileIdentityLimits().onSuccess { updatedLimits ->
                                                    identityLimits = updatedLimits
                                                    limitsReadSucceeded = updatedLimits != null
                                                }
                                                isSaving = false
                                                if (didChangeCountry) {
                                                    postCountryChangeNotice = "Verification starts again for your new country."
                                                } else {
                                                    Toast.makeText(context, "Profile updated.", Toast.LENGTH_SHORT).show()
                                                    onDismiss()
                                                }
                                            }.onFailure { err ->
                                                isSaving = false
                                                saveErrorMessage = SupabaseSocialRepository.mapIdentitySaveError(err)
                                            }
                                        }
                                    },
                                    enabled = !isSaving && !isRefreshingServer,
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    modifier = Modifier.testTag("edit_profile_save_button")
                                ) {
                                    Text(
                                        text = if (isSaving) "Saving..." else "Save",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    if (!postCountryChangeNotice.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .testTag("edit_profile_country_verification_notice"),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = postCountryChangeNotice!!,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onDismiss) {
                                    Text("Done", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    if (!saveErrorMessage.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .testTag("edit_profile_error_banner"),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = saveErrorMessage!!,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }

                    if (isPublicPreviewOn) {
                        // Live 'View as Public' Discover & Profile Card Preview
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.widthIn(max = 280.dp)
                            ) {
                                Text(
                                    text = "How your card appears in Discover:",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )

                                DiscoverProfileCard(
                                    user = previewUser,
                                    onCardClick = {},
                                    onLikeClick = {},
                                    onAddFriendClick = {},
                                    onChallengeClick = {}
                                )

                                Button(
                                    onClick = { isPublicPreviewOn = false },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Back to Edit Mode")
                                }
                            }
                        }
                    } else {
                        // Form Editor
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            contentPadding = PaddingValues(vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            // 1. Photo Carousel Manager (up to 6 photos, reorder/set thumbnail)
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "PHOTO CAROUSEL (${photos.size}/6)",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            letterSpacing = 1.sp
                                        )
                                        Text(
                                            text = "First photo is primary thumbnail",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        itemsIndexed(photos) { index, photoUrl ->
                                            Box(
                                                modifier = Modifier
                                                    .size(90.dp, 120.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                            ) {
                                                AsyncImage(
                                                    model = photoUrl,
                                                    contentDescription = "Photo $index",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )

                                                // Primary Badge on First Item
                                                if (index == 0) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.BottomStart)
                                                            .padding(4.dp)
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(MaterialTheme.colorScheme.primary)
                                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                                    ) {
                                                        Text("Primary", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                                    }
                                                }

                                                // Remove Photo Button
                                                IconButton(
                                                    onClick = {
                                                        if (photos.size > 1) {
                                                            photos.removeAt(index)
                                                        } else {
                                                            Toast.makeText(context, "Must keep at least 1 photo", Toast.LENGTH_SHORT).show()
                                                        }
                                                    },
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .size(26.dp)
                                                        .padding(2.dp)
                                                        .background(Color(0x99000000), CircleShape)
                                                ) {
                                                    Icon(Icons.Default.Close, contentDescription = "Delete", tint = Color.White, modifier = Modifier.size(14.dp))
                                                }
                                            }
                                        }

                                        // Add Photo from Gallery (Photo Picker) & Presets
                                        if (photos.size < 6) {
                                            item {
                                                Surface(
                                                    modifier = Modifier
                                                        .size(90.dp, 120.dp)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .clickable(enabled = !isUploadingPhoto) {
                                                            galleryPicker.launch(
                                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                            )
                                                        },
                                                    shape = RoundedCornerShape(14.dp),
                                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                                                ) {
                                                    Column(
                                                        modifier = Modifier.fillMaxSize(),
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.Center
                                                    ) {
                                                        if (isUploadingPhoto) {
                                                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                                        } else {
                                                            Icon(Icons.Default.PhotoLibrary, contentDescription = "Gallery", tint = MaterialTheme.colorScheme.primary)
                                                        }
                                                        Spacer(modifier = Modifier.height(4.dp))
                                                        Text(if (isUploadingPhoto) "Uploading" else "Gallery", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                                    }
                                                }
                                            }
                                            item {
                                                Surface(
                                                    modifier = Modifier
                                                        .size(90.dp, 120.dp)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .clickable {
                                                            val nextPhoto = PRESET_PHOTOS.firstOrNull { it !in photos } ?: PRESET_PHOTOS.random()
                                                            photos.add(nextPhoto)
                                                        },
                                                    shape = RoundedCornerShape(14.dp),
                                                    color = echoAdaptiveSurfaceColor(AuroraGlassTint.BLUE, MaterialTheme.colorScheme.surfaceVariant),
                                                    border = if (isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.BLUE) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                                ) {
                                                    Column(
                                                        modifier = Modifier.fillMaxSize(),
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.Center
                                                    ) {
                                                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Add Preset", tint = MaterialTheme.colorScheme.primary)
                                                        Spacer(modifier = Modifier.height(4.dp))
                                                        Text("+ Preset", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 2. Banner Customization
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "PROFILE BANNER HEADER",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        letterSpacing = 1.sp
                                    )

                                    if (bannerUrl.isNotBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(110.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                        ) {
                                            AsyncImage(
                                                model = bannerUrl,
                                                contentDescription = "Active Banner",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }

                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(PRESET_BANNERS) { banner ->
                                            Box(
                                                modifier = Modifier
                                                    .size(80.dp, 50.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { bannerUrl = banner }
                                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                            ) {
                                                AsyncImage(
                                                    model = banner,
                                                    contentDescription = "Preset banner",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 3. Audio Preview Snippet (5-Second voice / music teaser)
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "5-SECOND AUDIO PREVIEW SNIPPET",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        letterSpacing = 1.sp
                                    )
                                    Text(
                                        text = "Visitors can tap play when viewing your profile carousel.",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(AUDIO_PRESET_SNIPPETS) { snippet ->
                                            val isSelected = audioPreviewTitle == snippet
                                            Surface(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .clickable { audioPreviewTitle = snippet },
                                                shape = RoundedCornerShape(12.dp),
                                                color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                                else echoAdaptiveSurfaceColor(AuroraGlassTint.VIOLET, MaterialTheme.colorScheme.surfaceVariant),
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                                                )
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                                    Text(
                                                        text = snippet,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 4. Personal Information Stack
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(
                                        text = "PERSONAL INFORMATION",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        letterSpacing = 1.sp
                                    )

                                    val nameRequester = remember { BringIntoViewRequester() }
                                    val handleRequester = remember { BringIntoViewRequester() }
                                    val bioRequester = remember { BringIntoViewRequester() }

                                    OutlinedTextField(
                                        value = name,
                                        onValueChange = { name = it },
                                        label = { Text("Display Name") },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .bringIntoViewRequester(nameRequester)
                                            .onFocusChanged { if (it.isFocused) scope.launch { nameRequester.bringIntoView() } },
                                        shape = RoundedCornerShape(14.dp),
                                        singleLine = true
                                    )

                                    OutlinedTextField(
                                        value = handle,
                                        onValueChange = { handle = it },
                                        label = { Text("Username (@handle)") },
                                        prefix = { Text("@") },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .bringIntoViewRequester(handleRequester)
                                            .onFocusChanged { if (it.isFocused) scope.launch { handleRequester.bringIntoView() } },
                                        shape = RoundedCornerShape(14.dp),
                                        singleLine = true
                                    )

                                    OutlinedTextField(
                                        value = bio,
                                        onValueChange = { bio = it },
                                        label = { Text("Bio (Describe your audio passions & vibe)") },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .bringIntoViewRequester(bioRequester)
                                            .onFocusChanged { if (it.isFocused) scope.launch { bioRequester.bringIntoView() } },
                                        shape = RoundedCornerShape(14.dp),
                                        maxLines = 4
                                    )

                                    // Gender Selector
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("Gender", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            listOf("Male", "Female", "Non-Binary").forEach { g ->
                                                val isSelected = gender.equals(g, ignoreCase = true)
                                                FilterChip(
                                                    selected = isSelected,
                                                    onClick = { gender = g },
                                                    label = { Text(g, fontSize = 11.sp) }
                                                )
                                            }
                                        }
                                    }

                                    // Age Row (server-verified limits & 18-99 picker)
                                    IdentityFieldRow(
                                        title = if (!isAgeSetOnServer && !ageChanged) {
                                            "Set your age"
                                        } else {
                                            "Age $selectedAge"
                                        },
                                        subtitle = when {
                                            isRefreshingServer -> "Syncing profile..."
                                            isAgeSetOnServer && limitsReadSucceeded && remainingAgeChanges == 0 ->
                                                "Locked. Contact support to correct it."
                                            isAgeSetOnServer && limitsReadSucceeded && remainingAgeChanges != null ->
                                                formatChangesLeftLabel(remainingAgeChanges)
                                            !isAgeSetOnServer && ageChanged ->
                                                "Will be saved when you tap Save"
                                            else -> null
                                        },
                                        actionLabel = when {
                                            isRefreshingServer -> null
                                            !isAgeSetOnServer && !ageChanged -> "Set your age"
                                            isAgeSetOnServer && limitsReadSucceeded && remainingAgeChanges == 0 -> null
                                            else -> "Change"
                                        },
                                        onActionClick = {
                                            if (isAgeSetOnServer) {
                                                showAgeConfirmDialog = true
                                            } else {
                                                showAgePickerDialog = true
                                            }
                                        },
                                        rowTag = "edit_profile_age_row",
                                        actionTag = "edit_profile_age_action"
                                    )

                                    // Country Row (server-verified limits & searchable list)
                                    val displayCountryFlag = countryFlagForCode(selectedCountryCode)
                                    val displayCountryName = countryNameForCode(selectedCountryCode)
                                    IdentityFieldRow(
                                        title = if (!isCountrySetOnServer && !countryChanged) {
                                            "Set your country"
                                        } else if (displayCountryName != null) {
                                            listOf(displayCountryFlag, displayCountryName)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" ")
                                        } else {
                                            "Set your country"
                                        },
                                        subtitle = when {
                                            isRefreshingServer -> "Syncing profile..."
                                            isCountrySetOnServer && limitsReadSucceeded && remainingCountryChanges == 0 ->
                                                "Locked. Contact support to correct it."
                                            isCountrySetOnServer && limitsReadSucceeded && remainingCountryChanges != null ->
                                                formatChangesLeftLabel(remainingCountryChanges)
                                            !isCountrySetOnServer && countryChanged ->
                                                "Will be saved when you tap Save"
                                            else -> null
                                        },
                                        actionLabel = when {
                                            isRefreshingServer -> null
                                            !isCountrySetOnServer && !countryChanged -> "Set your country"
                                            isCountrySetOnServer && limitsReadSucceeded && remainingCountryChanges == 0 -> null
                                            else -> "Change"
                                        },
                                        onActionClick = {
                                            if (isCountrySetOnServer) {
                                                showCountryConfirmDialog = true
                                            } else {
                                                showCountryPickerDialog = true
                                            }
                                        },
                                        rowTag = "edit_profile_country_row",
                                        actionTag = "edit_profile_country_action"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAgeConfirmDialog) {
        val countForPrompt = remainingAgeChanges ?: 2
        val timesLabel = if (countForPrompt == 1) "1 more time" else "$countForPrompt more times"
        AlertDialog(
            onDismissRequest = { showAgeConfirmDialog = false },
            title = { Text("Change age", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "You can change your age $timesLabel. Every change is recorded.",
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAgeConfirmDialog = false
                        showAgePickerDialog = true
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("age_change_confirm_button")
                ) {
                    Text("Confirm")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAgeConfirmDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAgePickerDialog) {
        AgePickerDialog(
            initialAge = selectedAge,
            onSelectAge = { picked ->
                selectedAge = picked
                ageChanged = true
                saveErrorMessage = null
                showAgePickerDialog = false
            },
            onDismiss = { showAgePickerDialog = false }
        )
    }

    if (showCountryConfirmDialog) {
        val countForPrompt = remainingCountryChanges ?: 2
        val timesLabel = if (countForPrompt == 1) "1 more time" else "$countForPrompt more times"
        AlertDialog(
            onDismissRequest = { showCountryConfirmDialog = false },
            title = { Text("Change country", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "You can change your country $timesLabel. Every change is recorded.",
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCountryConfirmDialog = false
                        showCountryPickerDialog = true
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("country_change_confirm_button")
                ) {
                    Text("Confirm")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCountryConfirmDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showCountryPickerDialog) {
        SearchableCountryPickerDialog(
            selectedCode = selectedCountryCode,
            onSelectCountry = { option ->
                selectedCountryCode = option.code
                countryChanged = true
                saveErrorMessage = null
                postCountryChangeNotice = null
                showCountryPickerDialog = false
            },
            onDismiss = { showCountryPickerDialog = false }
        )
    }
}

private fun formatChangesLeftLabel(remaining: Int): String {
    return if (remaining == 1) "1 change left" else "$remaining changes left"
}

@Composable
private fun IdentityFieldRow(
    title: String,
    subtitle: String?,
    actionLabel: String?,
    onActionClick: () -> Unit,
    rowTag: String,
    actionTag: String
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(rowTag),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!actionLabel.isNullOrBlank()) {
                OutlinedButton(
                    onClick = onActionClick,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(actionTag)
                ) {
                    Text(actionLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun AgePickerDialog(
    initialAge: Int,
    onSelectAge: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val ages = remember { (18..99).toList() }
    var currentSelection by remember { mutableIntStateOf(initialAge.coerceIn(18, 99)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select your age", fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .testTag("age_picker_list"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(ages) { option ->
                    val isSelected = option == currentSelection
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { currentSelection = option },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$option",
                                fontSize = 15.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSelectAge(currentSelection) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Select")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun SearchableCountryPickerDialog(
    selectedCode: String,
    onSelectCountry: (CountryOption) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val matches = remember(query) { searchCountries(query) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select your country", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search country...") },
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("country_picker_search_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .testTag("country_picker_list"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(matches, key = { it.code }) { option ->
                        val isSelected = option.code.equals(selectedCode, ignoreCase = true)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectCountry(option) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${option.flag}  ${option.name}",
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = option.code,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel")
            }
        }
    )
}

