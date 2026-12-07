package co.znxdnd.echotalk.ui.screens

import android.view.HapticFeedbackConstants
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import coil.compose.AsyncImage
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractionPriorityManager
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.registerInteractiveElement
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceShape
import co.znxdnd.echotalk.companion.physics.registerPhysicsSurface
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.echoScreenBackground
import co.znxdnd.echotalk.data.experience.ExperienceCoordinator
import co.znxdnd.echotalk.data.experience.InterestGraphRepository
import co.znxdnd.echotalk.data.experience.PeopleDiscoveryEngine
import co.znxdnd.echotalk.data.experience.RecommendationCandidate
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.personalization.PersonalizationManager
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import androidx.compose.runtime.saveable.rememberSaveable
import co.znxdnd.echotalk.ui.components.BlueTickBadge
import co.znxdnd.echotalk.utils.EchoHapticManager
import co.znxdnd.echotalk.ui.components.EchoAnimations
import co.znxdnd.echotalk.ui.components.EditProfileDialog
import co.znxdnd.echotalk.ui.components.LocalFloatingBottomBarClearance
import co.znxdnd.echotalk.ui.components.NavTab
import co.znxdnd.echotalk.ui.components.TrustBadgesChipRow
import co.znxdnd.echotalk.ui.components.viewportFadeIn
import co.znxdnd.echotalk.ui.components.visibleAgeText
import co.znxdnd.echotalk.ui.components.visibleCountryFlag
import co.znxdnd.echotalk.ui.components.visibleCountryName
import co.znxdnd.echotalk.ui.layout.rememberAdaptiveLayoutState
import co.znxdnd.echotalk.utils.ConversationSearchEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(
    repository: EchoTalkRepository,
    onStartDM: (User) -> Unit,
    onViewProfile: (User) -> Unit,
    onLaunchGameChallenge: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val experienceCoordinator = remember(context) { ExperienceCoordinator.getInstance(context) }
    val personalizationManager = remember { PersonalizationManager.getInstance(context) }
    val personalizationConfig by personalizationManager.config.collectAsState()
    val cooldowns by experienceCoordinator.personalizationRepository.cooldowns.collectAsState()
    val users by repository.users.collectAsState()
    val currentUser by repository.currentUser.collectAsState()
    val settings by repository.settings.collectAsState()
    val discoverScope = rememberCoroutineScope()
    var challengeTargetUser by remember { mutableStateOf<User?>(null) }
    var isSendingChallenge by remember { mutableStateOf(false) }
    var challengeErrorText by remember { mutableStateOf<String?>(null) }

    // Real-time Multi-filters (restored safely from local personalization when enabled)
    var selectedGender by remember {
        mutableStateOf(if (personalizationConfig.personalizationEnabled) personalizationConfig.lastDiscoverGender else "All")
    }
    var minAge by remember {
        mutableFloatStateOf(if (personalizationConfig.personalizationEnabled) personalizationConfig.lastDiscoverMinAge else 18f)
    }
    var maxAge by remember {
        mutableFloatStateOf(if (personalizationConfig.personalizationEnabled) personalizationConfig.lastDiscoverMaxAge else 35f)
    }
    var selectedCountry by remember {
        mutableStateOf(if (personalizationConfig.personalizationEnabled) personalizationConfig.lastDiscoverCountry else "All")
    }
    var searchQuery by remember {
        mutableStateOf(if (personalizationConfig.personalizationEnabled) personalizationConfig.lastDiscoverSearchQuery else "")
    }
    var showAgeFilterMenu by remember { mutableStateOf(false) }
    var showTopicsDrawer by remember { mutableStateOf(false) }
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var profileReminderDismissed by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(selectedGender, selectedCountry, minAge, maxAge) {
        personalizationManager.setLastDiscoverFilters(selectedGender, selectedCountry, minAge, maxAge)
    }

    LaunchedEffect(searchQuery) {
        personalizationManager.setLastDiscoverSearchQuery(searchQuery)
        if (searchQuery.trim().length >= 2) {
            delay(650L)
            personalizationManager.recordDiscoverSearch(searchQuery)
        }
    }

    // Distinct declared countries for filter
    val availableCountries = remember(users) {
        listOf("All") + users
            .filter { it.countryDeclared }
            .mapNotNull { visibleCountryName(it) }
            .distinct()
            .sorted()
    }

    // Privacy-safe Crew discovery with interest bridges & balanced variety (online always before offline)
    val rankedDiscovery = remember(
        users,
        selectedGender,
        minAge,
        maxAge,
        selectedCountry,
        searchQuery,
        currentUser,
        settings,
        personalizationConfig,
        cooldowns
    ) {
        val ageFilterAtDefault = minAge == 18f && maxAge == 35f
        val matching = users.filter { user ->
            val genderOk = selectedGender == "All" || user.gender.equals(selectedGender, ignoreCase = true)
            val ageOk = if (user.ageDeclared) {
                user.age in minAge.toInt()..maxAge.toInt()
            } else {
                ageFilterAtDefault
            }
            val countryOk = selectedCountry == "All" ||
                (user.countryDeclared && visibleCountryName(user).equals(selectedCountry, ignoreCase = true))
            genderOk && ageOk && countryOk
        }
        val discovered = PeopleDiscoveryEngine.discoverCrew(
            candidates = matching,
            currentUser = currentUser,
            settings = settings,
            config = personalizationConfig,
            cooldownUntilMap = cooldowns
        )
        if (searchQuery.isBlank()) {
            discovered
        } else {
            val searchedUsers = ConversationSearchEngine.searchUsers(
                discovered.map { it.item },
                searchQuery,
                onlineFirst = true
            )
            val hintLookup = discovered.associateBy({ it.item.id }, { it.subtleHint })
            searchedUsers.map { user ->
                RecommendationCandidate(
                    item = user,
                    score = if (user.online) 1.0 else 0.0,
                    diversityKey = user.country.ifBlank { "Global" },
                    subtleHint = hintLookup[user.id]
                )
            }
        }
    }
    val filteredUsers = remember(rankedDiscovery) { rankedDiscovery.map { it.item } }
    val hintByUserId = remember(rankedDiscovery) {
        rankedDiscovery.mapNotNull { cand -> cand.subtleHint?.let { cand.item.id to it } }.toMap()
    }

    val adaptiveLayout = rememberAdaptiveLayoutState()
    val initialGridPos = remember { repository.getScrollPosition("tab:discover") }
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = initialGridPos.first,
        initialFirstVisibleItemScrollOffset = initialGridPos.second
    )
    LaunchedEffect(Unit) {
        repository.scrollToTopEvents.collect { tabId ->
            if (tabId == NavTab.DISCOVER.id) {
                gridState.animateScrollToItem(0)
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            repository.saveScrollPosition(
                "tab:discover",
                gridState.firstVisibleItemIndex,
                gridState.firstVisibleItemScrollOffset
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .echoScreenBackground()
    ) {
        // Slim Borderless Discover Header & Search
        val focusManager = LocalFocusManager.current
        var isSearchFocused by remember { mutableStateOf(false) }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Single-line compact header with aligned online badge and reset action
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Discover",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false
                    )
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF10B981).copy(alpha = 0.16f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF10B981))
                            )
                            Text(
                                text = "${filteredUsers.count { it.online }} Online",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF10B981),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                if (selectedGender != "All" || selectedCountry != "All" || minAge > 18f || maxAge < 35f || searchQuery.isNotBlank()) {
                    TextButton(
                        onClick = {
                            selectedGender = "All"
                            selectedCountry = "All"
                            minAge = 18f
                            maxAge = 35f
                            searchQuery = ""
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 32.dp)
                    ) {
                        Text("Reset", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Slim Search Bar (vertically centered 14sp BasicTextField, 48dp touch targets)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isSearchFocused) {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.50f)
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSearchFocused) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                    } else {
                        Color.Transparent
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .registerPhysicsSurface(
                        surfaceId = "discover_search_bar_surface",
                        material = SurfaceMaterial.WALKABLE_BAR,
                        shape = SurfaceShape.ROUNDED_BAR
                    )
                    .registerInteractiveElement(
                        elementId = "discover_search_bar_surface",
                        isInteractive = true,
                        isSittable = true,
                        anchors = listOf(
                            InteractionAnchor("search_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                            InteractionAnchor("search_peek", AnchorRole.PEEK_CORNER, 0.9f, 0f)
                        ),
                        responseType = InteractiveResponseType.PEEK_EDGE,
                        isSafeForAutonomousPlay = true
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = if (isSearchFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { focusManager.clearFocus() }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { isSearchFocused = it.isFocused }
                            .testTag("discover_search_input"),
                        decorationBox = { innerTextField ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search name, handle, country...",
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Clear",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                }
            }

            // Local Recent Searches (when enabled and available)
            if (personalizationConfig.personalizationEnabled &&
                personalizationConfig.recentDiscoverSearches.isNotEmpty() &&
                searchQuery.isBlank()
            ) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(personalizationConfig.recentDiscoverSearches) { recentTerm ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { searchQuery = recentTerm }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.History,
                                    contentDescription = "Recent search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = recentTerm,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    item {
                        TextButton(
                            onClick = { personalizationManager.clearDiscoverRecentSearches() },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.height(24.dp)
                        ) {
                            Text("Clear", fontSize = 10.sp)
                        }
                    }
                }
            }
        }

        // Borderless Filter Strip with subtle bottom hairline
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
                // Filter FlowRow: wraps cleanly across narrow/flip screens and large font scales (2.0x)
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Gender Options: All, Male, Female, Non-Binary
                    val genderOptions = listOf("All", "Male", "Female", "Non-Binary")
                    genderOptions.forEach { gender ->
                        val isSelected = selectedGender == gender
                        Surface(
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { selectedGender = gender },
                            shape = RoundedCornerShape(18.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                            )
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = when (gender) {
                                        "Male" -> "\u2642\uFE0F Male"
                                        "Female" -> "\u2640\uFE0F Female"
                                        "Non-Binary" -> "\u2728 Non-Binary"
                                        else -> "All Genders"
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    // Age Range Picker Trigger Chip
                    Surface(
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                InteractionPriorityManager.instance.notifyUserTouchedElement("discover_age_filter_chip")
                                showAgeFilterMenu = !showAgeFilterMenu
                            }
                            .registerInteractiveElement(
                                elementId = "discover_age_filter_chip",
                                isInteractive = true,
                                isSittable = false,
                                anchors = listOf(InteractionAnchor("age_chip_peek", AnchorRole.PEEK_CORNER, 0.8f, 0f)),
                                responseType = InteractiveResponseType.PEEK_EDGE,
                                isSafeForAutonomousPlay = true
                            ),
                        shape = RoundedCornerShape(18.dp),
                        color = if (minAge > 18f || maxAge < 35f) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        border = BorderStroke(
                            1.dp,
                            if (minAge > 18f || maxAge < 35f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = "Age Range", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "Age: ${minAge.toInt()}–${maxAge.toInt()}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // Topics / Interests Trigger Chip
                    if (personalizationConfig.personalizationEnabled) {
                        val selectedTopicCount = personalizationConfig.selectedInterests.size
                        Surface(
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { showTopicsDrawer = !showTopicsDrawer },
                            shape = RoundedCornerShape(18.dp),
                            color = if (selectedTopicCount > 0) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            border = BorderStroke(
                                1.dp,
                                if (selectedTopicCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = "Topics", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = if (selectedTopicCount > 0) "Topics ($selectedTopicCount)" else "Topics",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                // Expandable Interests / Topics Selector
                AnimatedVisibility(visible = showTopicsDrawer && personalizationConfig.personalizationEnabled) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        tonalElevation = 2.dp
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Pick topics you enjoy",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (personalizationConfig.selectedInterests.isNotEmpty()) {
                                    TextButton(
                                        onClick = { personalizationManager.setSelectedInterests(emptyList()) },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        Text("Clear", fontSize = 10.sp)
                                    }
                                }
                            }
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                items(InterestGraphRepository.CURATED_TOPICS) { topic ->
                                    val active = personalizationConfig.selectedInterests.any { it.equals(topic, ignoreCase = true) }
                                    FilterChip(
                                        selected = active,
                                        onClick = {
                                            experienceCoordinator.interestGraphRepository.toggleInterest(topic)
                                            co.znxdnd.echotalk.companion.controller.LivingCompanionController
                                                .getInstance(context)
                                                .onInterestsUpdatedContext()
                                        },
                                        label = {
                                            Text(
                                                text = topic,
                                                fontSize = 11.sp,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Expandable Age Range Slider Drawer
                AnimatedVisibility(visible = showAgeFilterMenu) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .registerPhysicsSurface(
                                surfaceId = "discover_age_drawer",
                                material = SurfaceMaterial.INTERACTIVE_CARD,
                                shape = SurfaceShape.RECTANGLE
                            )
                            .registerInteractiveElement(
                                elementId = "discover_age_drawer",
                                isInteractive = true,
                                isExpandable = true,
                                isGrabbable = true,
                                isSittable = true,
                                anchors = listOf(
                                    InteractionAnchor("age_drawer_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                                    InteractionAnchor("age_drawer_peek", AnchorRole.PEEK_CORNER, 0.88f, 0f)
                                ),
                                responseType = InteractiveResponseType.PEEK_EDGE,
                                expansionProgress = 1f,
                                isSafeForAutonomousPlay = true
                            ),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        tonalElevation = 3.dp
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Target Age Range: ${minAge.toInt()} to ${maxAge.toInt()} years",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                TextButton(
                                    onClick = {
                                        minAge = 18f
                                        maxAge = 35f
                                    },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                ) {
                                    Text("Reset Age", fontSize = 10.sp)
                                }
                            }

                            RangeSlider(
                                value = minAge..maxAge,
                                onValueChange = { range ->
                                    minAge = range.start
                                    maxAge = range.endInclusive
                                },
                                valueRange = 18f..45f,
                                steps = 26,
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }
                }

                // Declared Country Chips Row
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(availableCountries) { country ->
                        val isSelected = selectedCountry == country
                        val flag = if (country == "All") {
                            "\uD83C\uDF10"
                        } else {
                            users.firstOrNull {
                                it.countryDeclared && visibleCountryName(it).equals(country, ignoreCase = true)
                            }?.let { visibleCountryFlag(it) }.orEmpty()
                        }
                        Surface(
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { selectedCountry = country },
                            shape = RoundedCornerShape(18.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (flag.isNotBlank()) {
                                    Text(text = flag, fontSize = 13.sp, maxLines = 1, softWrap = false)
                                }
                                Text(
                                    text = country,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f), thickness = 0.5.dp)
        }

        val showIdentityPrompt = !profileReminderDismissed &&
            currentUser.id.isNotBlank() &&
            (!currentUser.ageDeclared || !currentUser.countryDeclared)
        AnimatedVisibility(visible = showIdentityPrompt) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { showEditProfileDialog = true }
                    .testTag("discover_complete_identity_card"),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Set your age and country to complete your profile.",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    )
                    IconButton(
                        onClick = { profileReminderDismissed = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("discover_complete_identity_dismiss")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss profile reminder",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        val floatingBottomClearance = LocalFloatingBottomBarClearance.current

        // Dynamic Profile Cards Grid (Virtualised, responsive 3:4 borderless glassmorphic cards)
        if (filteredUsers.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 32.dp, end = 32.dp, top = 32.dp, bottom = floatingBottomClearance),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(text = "\uD83D\uDD0D", fontSize = 42.sp)
                    Text(
                        text = "No Profiles Match Filters",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Try adjusting your gender, country, or age sliders to discover more members.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(adaptiveLayout.gridColumns),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = floatingBottomClearance + 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(filteredUsers, key = { _, user -> user.id }) { index, user ->
                    Box(
                        modifier = Modifier
                            .animateItem()
                            .viewportFadeIn(staggerIndex = index % 6, key = user.id)
                    ) {
                        DiscoverProfileCard(
                            user = user,
                            subtleHint = hintByUserId[user.id],
                            onCardClick = { onViewProfile(user) },
                            onLikeClick = { repository.toggleLikeUser(user.id) },
                            onAddFriendClick = { repository.sendFriendRequest(user.id) },
                            onChallengeClick = {
                                challengeErrorText = null
                                challengeTargetUser = user
                            }
                        )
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

    val targetUser = challengeTargetUser
    if (targetUser != null) {
        co.znxdnd.echotalk.ui.components.ChessChallengeComposerDialog(
            targetTitle = "Challenge ${targetUser.name}",
            subtitle = "Casual 1v1 invite • Sent directly via DM & push",
            isSubmitting = isSendingChallenge,
            errorText = challengeErrorText,
            confirmLabel = "Send Challenge",
            onDismiss = { challengeTargetUser = null },
            onConfirm = { preset, colorPref ->
                isSendingChallenge = true
                challengeErrorText = null
                discoverScope.launch {
                    val onlineRepo = co.znxdnd.echotalk.data.remote.ChessOnlineRepository.getInstance()
                    val onlineReady = co.znxdnd.echotalk.data.remote.SupabaseConfig.isNetworkEnabled &&
                        !repository.isPreSignInPreviewSession.value &&
                        !repository.isOffline.value &&
                        onlineRepo.currentUserId() != null
                    val created = if (onlineReady) {
                        onlineRepo.createChallenge(
                            kind = "friend",
                            toUserId = targetUser.id,
                            baseSeconds = preset.baseSeconds,
                            incSeconds = preset.incrementSeconds,
                            colorPref = colorPref
                        ).getOrNull()
                    } else null

                    repository.sendDM(
                        recipientId = targetUser.id,
                        text = "Sent a ${preset.label} chess challenge!",
                        challengeData = co.znxdnd.echotalk.data.model.GameChallengeData(
                            gameId = "chess",
                            gameTitle = "Grandmaster Chess",
                            challenger = currentUser.name,
                            opponent = targetUser.name,
                            status = "pending",
                            challengeId = created?.id.orEmpty(),
                            challengeCode = created?.code.orEmpty(),
                            timeControlLabel = preset.label,
                            preferredColor = colorPref,
                            expiresAtMs = System.currentTimeMillis() + 5 * 60_000L,
                            kind = "friend"
                        )
                    )
                    if (created != null) {
                        onlineRepo.setPendingNavigation(
                            co.znxdnd.echotalk.data.remote.PendingChessNavigation(
                                challengeId = created.id,
                                opponentName = targetUser.name
                            )
                        )
                    }
                    isSendingChallenge = false
                    challengeTargetUser = null
                    onLaunchGameChallenge("chess", targetUser.name)
                }
            }
        )
    }
}

/**
 * High-production, borderless glassmorphic Discover profile card (3:4 aspect ratio).
 * Smooth scale down on press, full-bleed media, real trust badges, and instant interaction triggers.
 */
@Composable
fun DiscoverProfileCard(
    user: User,
    subtleHint: String? = null,
    onCardClick: () -> Unit,
    onLikeClick: () -> Unit,
    onAddFriendClick: () -> Unit,
    onChallengeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    var isPressed by remember { mutableStateOf(false) }
    val scaleAnim by animateFloatAsState(
        targetValue = if (isPressed && !EchoAnimations.isMotionReduced()) 0.97f else 1.0f,
        animationSpec = EchoAnimations.cardSelectionSpring,
        label = "CardPressScale"
    )

    // Heart spring pop animation
    var heartPop by remember { mutableStateOf(false) }
    val heartScale by animateFloatAsState(
        targetValue = if (heartPop && !EchoAnimations.isMotionReduced()) 1.35f else 1.0f,
        animationSpec = EchoAnimations.cardSelectionSpring,
        finishedListener = { heartPop = false },
        label = "HeartPop"
    )

    val coroutineScope = rememberCoroutineScope()
    val photoUrl = user.photos.firstOrNull() ?: user.avatarUrl

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(3f / 4f)
            .scale(scaleAnim)
            .registerPhysicsSurface(
                surfaceId = "discover_profile_card_${user.id}",
                material = SurfaceMaterial.INTERACTIVE_CARD,
                shape = SurfaceShape.RECTANGLE
            )
            .registerInteractiveElement(
                elementId = "discover_profile_card_${user.id}",
                isInteractive = true,
                isGrabbable = true,
                isPullable = true,
                isSittable = true,
                anchors = listOf(
                    InteractionAnchor("profile_${user.id}_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                    InteractionAnchor("profile_${user.id}_hang", AnchorRole.HANG_EDGE, 0.14f, 0f),
                    InteractionAnchor("profile_${user.id}_peek", AnchorRole.PEEK_CORNER, 0.9f, 0f),
                    InteractionAnchor("profile_${user.id}_pull", AnchorRole.PULL_HANDLE, 0.85f, 0.1f)
                ),
                responseType = InteractiveResponseType.ELASTIC_NUDGE,
                isSafeForAutonomousPlay = true
            )
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0x14FFFFFF))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        tryAwaitRelease()
                        isPressed = false
                    },
                    onTap = {
                        view.performHapticFeedback(EchoHapticManager.HAPTIC_CONFIRM)
                        onCardClick()
                    }
                )
            }
    ) {
        // Full-Bleed Media Thumbnail with smooth ContentScale.Crop
        if (photoUrl.isNotBlank()) {
            AsyncImage(
                model = photoUrl,
                contentDescription = "${user.name}'s profile photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Elegant fallback gradient with initials
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xFF6366F1),
                                Color(0xFF8B5CF6),
                                Color(0xFFEC4899)
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = user.name.take(2).uppercase(),
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White
                )
            }
        }

        val isAuroraPulse = ThemeManager.colors.isAuroraPulse
        // Scrim Gradient for maximum name legibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = if (isAuroraPulse) {
                            listOf(
                                Color.Transparent,
                                Color(0x181689FF),
                                Color(0x7A251B6B),
                                Color(0xC91A1252)
                            )
                        } else {
                            listOf(
                                Color.Transparent,
                                Color(0x10000000),
                                Color(0x80000000),
                                Color(0xD9000000)
                            )
                        },
                        startY = 140f
                    )
                )
        )

        // Top Right: Declared country flag (only when countryDeclared) + online dot in soft glass pill
        val cardFlag = visibleCountryFlag(user)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (isAuroraPulse) Color(0x99EEF9FF) else Color(0x66000000))
                .padding(horizontal = 6.dp, vertical = 3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (cardFlag.isNotBlank()) {
                    Text(text = cardFlag, fontSize = 12.sp)
                }
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (user.online) Color(0xFF10B981) else Color(0xFF9CA3AF))
                )
            }
        }

        // Top Left: Audio Preview indicator if user attached music/voice snippet
        if (user.audioPreviewTitle.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(if (isAuroraPulse) Color(0xA6394DFF) else Color(0x66000000))
                    .padding(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = "Has Audio Preview",
                    tint = Color.White,
                    modifier = Modifier.size(12.dp)
                )
            }
        }

        // Bottom Content Stack: Name, Declared Age, Trust Badges, and Instant Interaction Triggers
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Name & Declared Age with Blue Tick
            val ageText = visibleAgeText(user)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (ageText != null) "${user.name}, $ageText" else user.name,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (user.isVerified) {
                    BlueTickBadge(size = 14.dp)
                }
            }

            // Subtitle handle & declared country
            val declaredCountry = visibleCountryName(user)
            Text(
                text = if (declaredCountry != null) "${user.handle} • $declaredCountry" else user.handle,
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            TrustBadgesChipRow(
                user = user,
                compact = true
            )

            if (!subtleHint.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.White.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = subtleHint,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // Instant Interaction Triggers Bar: Heart Like, Quick Friend (+), 1v1 Challenge (🎮)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Heart Like Button with count and spring scale pop
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            heartPop = true
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onLikeClick()
                        },
                    shape = RoundedCornerShape(12.dp),
                    color = if (user.isLiked) Color(0x33EF4444) else Color(0x33000000)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (user.isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Like",
                            tint = if (user.isLiked) Color(0xFFEF4444) else Color.White,
                            modifier = Modifier
                                .size(14.dp)
                                .scale(heartScale)
                        )
                        Text(
                            text = "${user.likesCount}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Quick Game Challenge 1v1 (🎮)
                    Surface(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                onChallengeClick()
                            },
                        shape = CircleShape,
                        color = Color(0x336366F1)
                    ) {
                        Box(
                            modifier = Modifier.padding(6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.SportsEsports,
                                contentDescription = "1v1 Game Challenge",
                                tint = Color(0xFF818CF8),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    // Quick Friend Request (+) / Accepted
                    val isPending = user.friendStatus == "pending"
                    val isAccepted = user.friendStatus == "accepted" || user.isFriend
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                view.performHapticFeedback(EchoHapticManager.HAPTIC_CONFIRM)
                                onAddFriendClick()
                            },
                        shape = RoundedCornerShape(12.dp),
                        color = when {
                            isAccepted -> Color(0x3310B981)
                            isPending -> Color(0x33F59E0B)
                            else -> Color(0x33FFFFFF)
                        }
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when {
                                    isAccepted -> "✓ Friends"
                                    isPending -> "Pending"
                                    else -> "+ Add"
                                },
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    isAccepted -> Color(0xFF10B981)
                                    isPending -> Color(0xFFFBBF24)
                                    else -> Color.White
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
