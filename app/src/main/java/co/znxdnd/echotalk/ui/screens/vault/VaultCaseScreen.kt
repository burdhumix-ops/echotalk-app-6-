package co.znxdnd.echotalk.ui.screens.vault

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultCaseScreen(
    caseId: String,
    currentUserId: String,
    onBack: () -> Unit,
    vaultViewModel: VaultViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by vaultViewModel.uiState.collectAsStateWithLifecycle()

    // Prevent screenshots and screen recording while viewing a Safety Vault case
    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        val hadSecureFlag = if (window != null) {
            (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        } else {
            false
        }
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            if (!hadSecureFlag) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    LaunchedEffect(caseId) {
        vaultViewModel.openCase(caseId)
    }

    BackHandler {
        vaultViewModel.closeCase()
        onBack()
    }

    VaultCaseScreenContent(
        uiState = uiState,
        currentUserId = currentUserId,
        onBack = {
            vaultViewModel.closeCase()
            onBack()
        },
        onRevealItem = { vaultViewModel.revealCaseItem(caseId) },
        onExecuteDecision = { action, reasonCode, note ->
            vaultViewModel.executeAction(
                caseId = caseId,
                action = action,
                reasonCode = reasonCode,
                note = note
            )
        },
        onClearError = vaultViewModel::clearFeedback
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultCaseScreenContent(
    uiState: VaultUiState,
    currentUserId: String,
    onBack: () -> Unit,
    onRevealItem: () -> Unit,
    onExecuteDecision: (VaultPendingAction, String, String) -> Unit,
    onClearError: () -> Unit = {}
) {
    var pendingDialogAction by remember { mutableStateOf<VaultPendingAction?>(null) }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .testTag("vault_case_screen"),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Safety Case Review",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("vault_case_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to queue"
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
            val detail = uiState.activeCase
            when {
                uiState.isLoadingCase && detail == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                detail == null -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = uiState.caseError ?: "Case unavailable.",
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp)
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Header: category, severity, age
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            VaultSeverityChip(severityWire = detail.severity)
                                            Text(
                                                text = VaultFormatters.formatRelativeAge(detail.createdAt),
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = VaultReasonCodes.labelFor(detail.reasonCode.ifBlank { detail.category }),
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Status: ${VaultFormatters.formatStatusLabel(detail.status)} • Source: ${detail.source}",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            if (!uiState.caseError.isNullOrBlank()) {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.errorContainer
                                    ) {
                                        Text(
                                            text = uiState.caseError,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                            }

                            // Flagged item (NO copy/share/export; CSAM NEVER displayed)
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = "Flagged Item",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )

                                        when {
                                            detail.isCsam -> {
                                                // CSAM RULE 7: NEVER display CSAM to anyone, including reviewers and owner
                                                Surface(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .testTag("vault_csam_blocked_banner"),
                                                    shape = RoundedCornerShape(12.dp),
                                                    color = MaterialTheme.colorScheme.errorContainer
                                                ) {
                                                    Column(
                                                        modifier = Modifier.padding(14.dp),
                                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.Block,
                                                                contentDescription = "CSAM media strictly blocked",
                                                                tint = MaterialTheme.colorScheme.onErrorContainer
                                                            )
                                                            Text(
                                                                text = "CSAM strictly blocked — never stored or displayed",
                                                                fontWeight = FontWeight.Bold,
                                                                fontSize = 13.sp,
                                                                color = MaterialTheme.colorScheme.onErrorContainer
                                                            )
                                                        }
                                                        Text(
                                                            text = "SHA-256: ${detail.itemSha256 ?: "Recorded"}",
                                                            fontSize = 11.sp,
                                                            color = MaterialTheme.colorScheme.onErrorContainer
                                                        )
                                                        Text(
                                                            text = "Status: ${VaultFormatters.formatStatusLabel(detail.status)}",
                                                            fontSize = 11.sp,
                                                            color = MaterialTheme.colorScheme.onErrorContainer
                                                        )
                                                    }
                                                }
                                            }

                                            detail.itemKind == "image" -> {
                                                val revealed = uiState.revealedItem?.takeIf { it.caseId == detail.id }
                                                val mediaModel = revealed?.signedMediaUrl ?: revealed?.itemRef
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(220.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if (revealed != null && !mediaModel.isNullOrBlank()) {
                                                        AsyncImage(
                                                            model = mediaModel,
                                                            contentDescription = "Revealed flagged image",
                                                            contentScale = ContentScale.Fit,
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .testTag("vault_revealed_image")
                                                        )
                                                    } else {
                                                        // Blurred shield behind "Tap to review" button calling vault_reveal_item
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .blur(20.dp)
                                                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                                        )
                                                        Column(
                                                            horizontalAlignment = Alignment.CenterHorizontally,
                                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                                        ) {
                                                            Text(
                                                                text = "Image hidden for reviewer safety",
                                                                fontSize = 12.sp,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                            Button(
                                                                onClick = onRevealItem,
                                                                enabled = !uiState.isRevealingItem,
                                                                modifier = Modifier
                                                                    .heightIn(min = 48.dp)
                                                                    .testTag("vault_tap_to_review_button")
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Default.Visibility,
                                                                    contentDescription = null,
                                                                    modifier = Modifier.size(16.dp)
                                                                )
                                                                Spacer(modifier = Modifier.size(6.dp))
                                                                Text(if (uiState.isRevealingItem) "Revealing..." else "Tap to review")
                                                            }
                                                        }
                                                    }
                                                }
                                            }

                                            else -> {
                                                // Text shown strictly as plain non-selectable text (no copy)
                                                Text(
                                                    text = detail.itemTextPreview?.ifBlank { "[No text body]" } ?: "[No text body]",
                                                    fontSize = 14.sp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.testTag("vault_flagged_text")
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Surrounding context in plain grey text
                            if (!detail.isCsam) {
                                item {
                                    VaultContextTimelineCard(entries = detail.context)
                                }
                            }

                            // Subject summary
                            item {
                                VaultSubjectSummaryCard(summary = detail.subjectSummary)
                            }

                            // Decision audit trail if present
                            if (detail.decisions.isNotEmpty()) {
                                item {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "Recorded Decisions",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            detail.decisions.forEach { d ->
                                                Text(
                                                    text = "${d.action} (${VaultReasonCodes.labelFor(d.reasonCode)}) — ${d.note}",
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Bottom Action Sheet (fixed bottom panel)
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            tonalElevation = 3.dp,
                            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val canApproveSecondReview = detail.pendingBlockRequesterId != null &&
                                    detail.status != "permanently_blocked" &&
                                    detail.pendingBlockRequesterId != currentUserId
                                val canReverseDisable = detail.subjectSummary.accountState in setOf("disabled_under_review", "permanently_blocked")
                                val isSenior = uiState.reviewerRole == "senior_reviewer"

                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                onClearError()
                                                pendingDialogAction = VaultPendingAction.DISMISS
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("vault_action_dismiss")
                                        ) {
                                            Text("Dismiss")
                                        }

                                        OutlinedButton(
                                            onClick = {
                                                onClearError()
                                                pendingDialogAction = VaultPendingAction.WARNING
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("vault_action_warning")
                                        ) {
                                            Text("Warning")
                                        }

                                        OutlinedButton(
                                            onClick = {
                                                onClearError()
                                                pendingDialogAction = VaultPendingAction.DISABLE_UNDER_REVIEW
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("vault_action_disable")
                                        ) {
                                            Text("Disable under review")
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                onClearError()
                                                pendingDialogAction = VaultPendingAction.ESCALATE
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("vault_action_escalate")
                                        ) {
                                            Text("Escalate")
                                        }

                                        if (isSenior && !canApproveSecondReview) {
                                            Button(
                                                onClick = {
                                                    onClearError()
                                                    pendingDialogAction = VaultPendingAction.REQUEST_PERMANENT_BLOCK
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("vault_action_permanent_block")
                                            ) {
                                                Text("Permanent block • Needs a second reviewer")
                                            }
                                        }

                                        if (canApproveSecondReview) {
                                            Button(
                                                onClick = {
                                                    onClearError()
                                                    pendingDialogAction = VaultPendingAction.APPROVE_BLOCK
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("vault_action_approve_block")
                                            ) {
                                                Text("Approve permanent block")
                                            }
                                        }

                                        if (canReverseDisable) {
                                            OutlinedButton(
                                                onClick = {
                                                    onClearError()
                                                    pendingDialogAction = VaultPendingAction.REVERSE_DISABLE
                                                },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("vault_action_reverse_disable")
                                            ) {
                                                Text("Reverse disable")
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = "Viewing is logged.",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("vault_viewing_logged_footer")
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val activeAction = pendingDialogAction
    val detail = uiState.activeCase
    if (activeAction != null && detail != null) {
        VaultDecisionConfirmDialog(
            action = activeAction,
            initialReasonCode = detail.reasonCode,
            isSubmitting = uiState.isSubmittingDecision,
            errorMessage = uiState.decisionError,
            onDismiss = { pendingDialogAction = null },
            onConfirm = { reasonCode, note ->
                onExecuteDecision(activeAction, reasonCode, note)
                if (note.trim().isNotEmpty()) {
                    pendingDialogAction = null
                }
            }
        )
    }
}
