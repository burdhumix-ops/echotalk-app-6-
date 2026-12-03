package co.znxdnd.echotalk.ui.screens.vault

import co.znxdnd.echotalk.data.model.ChatMessage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.Locale

@Serializable
data class VaultReasonCode(
    val code: String,
    val label: String,
    val category: String,
    val defaultSeverity: String
)

/**
 * Single source of truth for Safety Vault reason codes on Android.
 * Mirrored strictly by CHECK constraints in supabase/migrations/0009_safety_review_vault.sql.
 */
object VaultReasonCodes {
    val ALL: List<VaultReasonCode> = listOf(
        VaultReasonCode("harassment", "Harassment or Bullying", "harassment", "medium"),
        VaultReasonCode("hate_speech", "Hate Speech", "hate_speech", "high"),
        VaultReasonCode("threats_violence", "Threats or Violence", "threats_violence", "high"),
        VaultReasonCode("sexual_explicit", "Sexual or Explicit Content", "sexual_explicit", "high"),
        VaultReasonCode("graphic_violence", "Graphic Violence or Gore", "graphic_violence", "high"),
        VaultReasonCode("self_harm", "Self-Harm or Suicide", "self_harm", "high"),
        VaultReasonCode("scam_impersonation", "Scam or Impersonation", "scam_impersonation", "medium"),
        VaultReasonCode("spam_abuse", "Spam or Platform Abuse", "spam_abuse", "low"),
        VaultReasonCode("csam", "Child Sexual Abuse Material", "csam", "high"),
        VaultReasonCode("no_violation", "No Policy Violation", "no_violation", "low")
    )

    val REPORTABLE: List<VaultReasonCode> = ALL.filter { it.code != "no_violation" && it.code != "csam" }

    val VALID_CODES: Set<String> = ALL.map { it.code }.toSet()

    fun findByCode(code: String?): VaultReasonCode? = ALL.find { it.code == code }

    fun labelFor(code: String?): String = findByCode(code)?.label ?: code.orEmpty().ifBlank { "Unspecified" }
}

enum class VaultQueueTab(val id: String, val label: String) {
    PENDING("pending", "Pending"),
    SECOND_APPROVAL("second_approval", "Second approval"),
    APPEALS("appeals", "Appeals"),
    RECENTLY_DECIDED("recently_decided", "Recently decided")
}

enum class VaultSeverity(val wire: String, val label: String, val sortOrder: Int) {
    HIGH("high", "High", 0),
    MEDIUM("medium", "Medium", 1),
    LOW("low", "Low", 2);

    companion object {
        fun fromWire(value: String?): VaultSeverity = when (value?.lowercase(Locale.US)) {
            "high" -> HIGH
            "medium" -> MEDIUM
            else -> LOW
        }
    }
}

@Serializable
data class VaultCaseSummary(
    val id: String,
    val source: String = "report",
    val category: String = "",
    @SerialName("reason_code") val reasonCode: String = "",
    val status: String = "pending",
    val severity: String = "medium",
    @SerialName("subject_user_id") val subjectUserId: String = "",
    @SerialName("subject_username") val subjectUsername: String = "Unknown",
    @SerialName("item_kind") val itemKind: String = "text",
    @SerialName("is_csam") val isCsam: Boolean = false,
    @SerialName("needs_second_approval") val needsSecondApproval: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("decided_at") val decidedAt: String? = null,
    @SerialName("legal_hold") val legalHold: Boolean = false
)

@Serializable
data class VaultListResponse(
    val cases: List<VaultCaseSummary> = emptyList(),
    @SerialName("pending_count") val pendingCount: Int = 0,
    @SerialName("second_approval_count") val secondApprovalCount: Int = 0
)

@Serializable
data class VaultContextEntry(
    val sender: String = "",
    val text: String = "",
    @SerialName("created_at") val createdAt: String = ""
)

@Serializable
data class VaultSubjectSummary(
    val username: String = "Unknown",
    @SerialName("account_age_days") val accountAgeDays: Int = 0,
    @SerialName("prior_warnings") val priorWarnings: Int = 0,
    @SerialName("account_state") val accountState: String = "active"
)

@Serializable
data class VaultDecisionRecord(
    val id: String = "",
    @SerialName("reviewer_id") val reviewerId: String = "",
    val action: String = "",
    @SerialName("reason_code") val reasonCode: String = "",
    val note: String = "",
    @SerialName("approver_id") val approverId: String? = null,
    @SerialName("created_at") val createdAt: String = ""
)

@Serializable
data class VaultCaseDetail(
    val id: String,
    val source: String = "report",
    val category: String = "",
    @SerialName("reason_code") val reasonCode: String = "",
    val status: String = "pending",
    val severity: String = "medium",
    @SerialName("subject_user_id") val subjectUserId: String = "",
    @SerialName("item_kind") val itemKind: String = "text",
    @SerialName("item_ref") val itemRef: String = "",
    @SerialName("item_sha256") val itemSha256: String? = null,
    @SerialName("item_text_preview") val itemTextPreview: String? = null,
    val context: List<VaultContextEntry> = emptyList(),
    @SerialName("context_kind") val contextKind: String = "dm",
    @SerialName("is_csam") val isCsam: Boolean = false,
    @SerialName("has_vault_copy") val hasVaultCopy: Boolean = false,
    @SerialName("pending_block_requester_id") val pendingBlockRequesterId: String? = null,
    @SerialName("pending_block_reason_code") val pendingBlockReasonCode: String? = null,
    @SerialName("pending_block_note") val pendingBlockNote: String? = null,
    @SerialName("pending_block_requested_at") val pendingBlockRequestedAt: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("decided_at") val decidedAt: String? = null,
    @SerialName("purge_after") val purgeAfter: String? = null,
    @SerialName("legal_hold") val legalHold: Boolean = false,
    @SerialName("subject_summary") val subjectSummary: VaultSubjectSummary = VaultSubjectSummary(),
    val decisions: List<VaultDecisionRecord> = emptyList()
)

@Serializable
data class VaultRevealResult(
    @SerialName("case_id") val caseId: String = "",
    @SerialName("item_kind") val itemKind: String = "text",
    @SerialName("item_ref") val itemRef: String = "",
    @SerialName("item_text_preview") val itemTextPreview: String? = null,
    @SerialName("vault_media_path") val vaultMediaPath: String? = null,
    val signedMediaUrl: String? = null
)

@Serializable
data class ImageIntakeResult(
    val decision: String = "deliver_unblurred", // deliver_unblurred | deliver_blurred | block_csam | unconfigured
    val status: String = "",
    val blurred: Boolean = false,
    val blocked: Boolean = false,
    @SerialName("case_id") val caseId: String? = null,
    @SerialName("media_url") val mediaUrl: String? = null,
    @SerialName("storage_path") val storagePath: String? = null,
    val sha256: String? = null,
    val message: String? = null,
    val error: String? = null
)

object VaultFormatters {
    fun sortCases(cases: List<VaultCaseSummary>): List<VaultCaseSummary> {
        return cases.sortedWith(
            compareBy<VaultCaseSummary> { VaultSeverity.fromWire(it.severity).sortOrder }
                .thenBy { parseIsoEpochMillis(it.createdAt) ?: Long.MAX_VALUE }
        )
    }

    fun formatRelativeAge(isoTimestamp: String?, nowMillis: Long = System.currentTimeMillis()): String {
        val created = parseIsoEpochMillis(isoTimestamp) ?: return "just now"
        val diffSeconds = ((nowMillis - created) / 1000L).coerceAtLeast(0L)
        return when {
            diffSeconds < 60L -> "just now"
            diffSeconds < 3600L -> "${diffSeconds / 60L}m ago"
            diffSeconds < 86_400L -> "${diffSeconds / 3600L}h ago"
            else -> "${diffSeconds / 86_400L}d ago"
        }
    }

    fun formatStatusLabel(status: String): String = when (status.lowercase(Locale.US)) {
        "pending" -> "Pending"
        "warned" -> "Warned"
        "disabled_under_review" -> "Disabled under review"
        "permanently_blocked" -> "Permanently blocked"
        "dismissed" -> "Dismissed"
        "appealed" -> "Appealed"
        "legal_report_pending" -> "Legal report pending"
        else -> status.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    fun formatAccountStateLabel(state: String): String = when (state.lowercase(Locale.US)) {
        "active" -> "Active"
        "warned" -> "Warned"
        "disabled_under_review" -> "Disabled under review"
        "permanently_blocked" -> "Permanently blocked"
        else -> state
    }

    /**
     * Builds the plain text context window (max 10 entries: up to 5 before and 5 after targetIndex)
     * strictly for a reported message. Never includes images or messages outside the window.
     */
    fun buildContextWindow(messages: List<ChatMessage>, targetMessageId: String): List<VaultContextEntry> {
        val idx = messages.indexOfFirst { it.id == targetMessageId }
        if (idx < 0) return emptyList()
        val start = (idx - 5).coerceAtLeast(0)
        val endExclusive = (idx + 6).coerceAtMost(messages.size)
        val out = mutableListOf<VaultContextEntry>()
        for (i in start until endExclusive) {
            if (i == idx) continue
            val m = messages[i]
            val plainText = m.text.trim()
            if (plainText.isNotEmpty()) {
                out.add(
                    VaultContextEntry(
                        sender = m.sender.ifBlank { "Member" },
                        text = plainText.take(400),
                        createdAt = m.timestamp
                    )
                )
            }
        }
        return out.take(10)
    }

    fun parseIsoEpochMillis(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        return try {
            Instant.parse(iso).toEpochMilli()
        } catch (_: Exception) {
            try {
                val normalized = iso.replace(" ", "T").let {
                    if (!it.endsWith("Z") && !it.contains("+")) "${it}Z" else it
                }
                Instant.parse(normalized).toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
    }
}
