package co.znxdnd.echotalk.ui.screens.vault

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun VaultSeverityChip(
    severityWire: String,
    modifier: Modifier = Modifier
) {
    val severity = VaultSeverity.fromWire(severityWire)
    val containerColor = when (severity) {
        VaultSeverity.HIGH -> MaterialTheme.colorScheme.errorContainer
        VaultSeverity.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer
        VaultSeverity.LOW -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when (severity) {
        VaultSeverity.HIGH -> MaterialTheme.colorScheme.onErrorContainer
        VaultSeverity.MEDIUM -> MaterialTheme.colorScheme.onTertiaryContainer
        VaultSeverity.LOW -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val icon = when (severity) {
        VaultSeverity.HIGH -> Icons.Default.ErrorOutline
        VaultSeverity.MEDIUM -> Icons.Default.WarningAmber
        VaultSeverity.LOW -> Icons.Default.Info
    }

    Surface(
        modifier = modifier.testTag("vault_severity_chip_${severity.wire}"),
        shape = RoundedCornerShape(10.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = severity.label,
                tint = contentColor,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = severity.label,
                color = contentColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun VaultCollapsedFilterBar(
    pendingCount: Int,
    selectedCategory: String?,
    selectedStatusFilter: String?,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectCategory: (String?) -> Unit,
    onSelectStatus: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val hasActiveFilter = selectedCategory != null || selectedStatusFilter != null
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleExpanded)
                    .testTag("vault_filter_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FilterList,
                        contentDescription = "Toggle filters",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "$pendingCount pending",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("vault_pending_count_label")
                    )
                    if (hasActiveFilter) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "Filtered",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (expanded) "Hide filters" else "Filters",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Collapse filters" else "Expand filters",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Category",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { onSelectCategory(null) },
                            label = { Text("All", fontSize = 11.sp) }
                        )
                        VaultReasonCodes.ALL.filter { it.code != "no_violation" }.forEach { rc ->
                            FilterChip(
                                selected = selectedCategory == rc.category,
                                onClick = {
                                    onSelectCategory(if (selectedCategory == rc.category) null else rc.category)
                                },
                                label = { Text(rc.label, fontSize = 11.sp) }
                            )
                        }
                    }

                    Text(
                        text = "Status",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val statuses = listOf(
                        null to "All",
                        "pending" to "Pending",
                        "legal_report_pending" to "Legal pending",
                        "warned" to "Warned",
                        "disabled_under_review" to "Disabled",
                        "permanently_blocked" to "Blocked",
                        "dismissed" to "Dismissed",
                        "appealed" to "Appealed"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        statuses.forEach { (wire, label) ->
                            FilterChip(
                                selected = selectedStatusFilter == wire,
                                onClick = { onSelectStatus(wire) },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VaultQueueRowCard(
    caseItem: VaultCaseSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("vault_case_row_${caseItem.id}"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (caseItem.isCsam) MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                VaultSeverityChip(severityWire = caseItem.severity)
                Text(
                    text = VaultFormatters.formatRelativeAge(caseItem.createdAt),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = VaultReasonCodes.labelFor(caseItem.reasonCode.ifBlank { caseItem.category }),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "@${caseItem.subjectUsername.removePrefix("@")}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = if (caseItem.needsSecondApproval) "Needs second approval"
                        else VaultFormatters.formatStatusLabel(caseItem.status),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun VaultSubjectSummaryCard(
    summary: VaultSubjectSummary,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = "Subject summary",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Subject Summary",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Username", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("@${summary.username.removePrefix("@")}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Account age", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${summary.accountAgeDays}d", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Prior warnings", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${summary.priorWarnings}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Account state", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = VaultFormatters.formatAccountStateLabel(summary.accountState),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (summary.accountState == "active") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
fun VaultContextTimelineCard(
    entries: List<VaultContextEntry>,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Surrounding Context",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (entries.isEmpty()) {
                Text(
                    text = "No surrounding messages recorded.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                entries.forEach { entry ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "${entry.sender}: ${entry.text}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

enum class VaultPendingAction(
    val title: String,
    val subtitle: String,
    val rpcAction: String,
    val needsReasonCode: Boolean = true,
    val isDestructive: Boolean = false
) {
    DISMISS(
        title = "Dismiss case",
        subtitle = "Unblur any delivered media and close without sanction.",
        rpcAction = "dismiss",
        needsReasonCode = true,
        isDestructive = false
    ),
    WARNING(
        title = "Issue warning",
        subtitle = "Record warning on account and remove flagged media.",
        rpcAction = "warning",
        needsReasonCode = true,
        isDestructive = false
    ),
    DISABLE_UNDER_REVIEW(
        title = "Disable under review",
        subtitle = "Suspend account pending investigation and remove flagged media.",
        rpcAction = "disable_under_review",
        needsReasonCode = true,
        isDestructive = true
    ),
    REQUEST_PERMANENT_BLOCK(
        title = "Permanent block (Needs a second reviewer)",
        subtitle = "Only a second reviewer can finalize permanent block.",
        rpcAction = "permanent_block",
        needsReasonCode = true,
        isDestructive = true
    ),
    ESCALATE(
        title = "Escalate case",
        subtitle = "Elevate severity to High and place case under legal hold.",
        rpcAction = "escalate",
        needsReasonCode = true,
        isDestructive = false
    ),
    APPROVE_BLOCK(
        title = "Approve permanent block",
        subtitle = "Confirm second-reviewer approval to permanently block account.",
        rpcAction = "approve_block",
        needsReasonCode = false,
        isDestructive = true
    ),
    REVERSE_DISABLE(
        title = "Reverse disable",
        subtitle = "Restore account_state to active without changing other profile data.",
        rpcAction = "reverse_disable",
        needsReasonCode = false,
        isDestructive = false
    )
}

@Composable
fun VaultDecisionConfirmDialog(
    action: VaultPendingAction,
    initialReasonCode: String,
    isSubmitting: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onConfirm: (reasonCode: String, note: String) -> Unit
) {
    var selectedReason by remember(initialReasonCode, action) {
        mutableStateOf(
            when {
                action == VaultPendingAction.DISMISS -> "no_violation"
                VaultReasonCodes.VALID_CODES.contains(initialReasonCode) -> initialReasonCode
                else -> VaultReasonCodes.ALL.first().code
            }
        )
    }
    var note by remember(action) { mutableStateOf("") }
    val trimmedNote = note.trim()
    val canConfirm = !isSubmitting && trimmedNote.isNotEmpty() && trimmedNote.length <= 500

    Dialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 520.dp),
            shape = AlertDialogDefaults.shape,
            color = AlertDialogDefaults.containerColor,
            tonalElevation = AlertDialogDefaults.TonalElevation
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = action.title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = AlertDialogDefaults.titleContentColor
                )

                Text(
                    text = action.subtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (action.needsReasonCode) {
                    Text(
                        text = "Reason code",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AlertDialogDefaults.textContentColor
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VaultReasonCodes.ALL.forEach { rc ->
                            FilterChip(
                                selected = selectedReason == rc.code,
                                onClick = { selectedReason = rc.code },
                                label = { Text(rc.label, fontSize = 11.sp) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { if (it.length <= 500) note = it },
                    label = { Text("Decision note (required, max 500 chars)") },
                    minLines = 3,
                    maxLines = 5,
                    supportingText = { Text("${note.length}/500") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_decision_note_input")
                )

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSubmitting,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { onConfirm(selectedReason, trimmedNote) },
                        enabled = canConfirm,
                        colors = if (action.isDestructive) {
                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("vault_decision_confirm_button")
                    ) {
                        Text(if (isSubmitting) "Saving..." else "Confirm")
                    }
                }
            }
        }
    }
}
