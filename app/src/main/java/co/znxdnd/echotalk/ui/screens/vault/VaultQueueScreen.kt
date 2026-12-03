package co.znxdnd.echotalk.ui.screens.vault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultQueueScreen(
    onOpenCase: (String) -> Unit,
    onClose: () -> Unit,
    vaultViewModel: VaultViewModel = viewModel()
) {
    val uiState by vaultViewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        vaultViewModel.loadInitial()
    }

    BackHandler(onBack = onClose)

    VaultQueueScreenContent(
        uiState = uiState,
        onSelectTab = vaultViewModel::selectTab,
        onToggleFilter = vaultViewModel::toggleFilterBar,
        onSelectCategory = vaultViewModel::setCategoryFilter,
        onSelectStatus = vaultViewModel::setStatusFilter,
        onRefresh = { vaultViewModel.refreshQueue() },
        onOpenCase = onOpenCase,
        onClose = onClose
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultQueueScreenContent(
    uiState: VaultUiState,
    onSelectTab: (VaultQueueTab) -> Unit,
    onToggleFilter: () -> Unit,
    onSelectCategory: (String?) -> Unit,
    onSelectStatus: (String?) -> Unit,
    onRefresh: () -> Unit,
    onOpenCase: (String) -> Unit,
    onClose: () -> Unit
) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .testTag("vault_queue_screen"),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Safety Review Vault",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                        val roleBadge = when (uiState.reviewerRole) {
                            "senior_reviewer" -> "Senior Reviewer"
                            "reviewer" -> "Reviewer"
                            else -> "Access Restricted"
                        }
                        Text(
                            text = roleBadge,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("vault_queue_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Owner Center"
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("vault_queue_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh review queue"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
            ) {
                val selectedTabIndex = VaultQueueTab.entries.indexOf(uiState.selectedTab).coerceAtLeast(0)
                PrimaryScrollableTabRow(
                    selectedTabIndex = selectedTabIndex,
                    edgePadding = 12.dp
                ) {
                    VaultQueueTab.entries.forEach { tab ->
                        val title = when (tab) {
                            VaultQueueTab.PENDING -> "${tab.label} (${uiState.pendingCount})"
                            VaultQueueTab.SECOND_APPROVAL -> "${tab.label} (${uiState.secondApprovalCount})"
                            else -> tab.label
                        }
                        Tab(
                            selected = uiState.selectedTab == tab,
                            onClick = { onSelectTab(tab) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("vault_tab_${tab.id}"),
                            text = {
                                Text(
                                    text = title,
                                    fontSize = 13.sp,
                                    fontWeight = if (uiState.selectedTab == tab) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        )
                    }
                }

                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    VaultCollapsedFilterBar(
                        pendingCount = uiState.pendingCount,
                        selectedCategory = uiState.selectedCategoryFilter,
                        selectedStatusFilter = uiState.selectedStatusFilter,
                        expanded = uiState.filterExpanded,
                        onToggleExpanded = onToggleFilter,
                        onSelectCategory = onSelectCategory,
                        onSelectStatus = onSelectStatus
                    )
                }

                if (!uiState.queueError.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = uiState.queueError,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                when {
                    uiState.isLoadingQueue && uiState.cases.isEmpty() -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    uiState.cases.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp)
                                .testTag("vault_empty_state"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircleOutline,
                                    contentDescription = "Empty review queue",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = "Nothing waiting. Nice work.",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = uiState.cases,
                                key = { it.id }
                            ) { item ->
                                VaultQueueRowCard(
                                    caseItem = item,
                                    onClick = { onOpenCase(item.id) }
                                )
                            }
                            item {
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
