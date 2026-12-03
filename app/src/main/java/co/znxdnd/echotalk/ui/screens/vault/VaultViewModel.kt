package co.znxdnd.echotalk.ui.screens.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.znxdnd.echotalk.data.remote.SupabaseSocialRepository
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VaultUiState(
    val reviewerRole: String? = null,
    val selectedTab: VaultQueueTab = VaultQueueTab.PENDING,
    val filterExpanded: Boolean = false,
    val selectedCategoryFilter: String? = null,
    val selectedStatusFilter: String? = null,
    val cases: List<VaultCaseSummary> = emptyList(),
    val pendingCount: Int = 0,
    val secondApprovalCount: Int = 0,
    val isLoadingQueue: Boolean = false,
    val queueError: String? = null,
    val activeCase: VaultCaseDetail? = null,
    val isLoadingCase: Boolean = false,
    val caseError: String? = null,
    val revealedItem: VaultRevealResult? = null,
    val isRevealingItem: Boolean = false,
    val isSubmittingDecision: Boolean = false,
    val decisionError: String? = null,
    val actionFeedbackMessage: String? = null
)

class VaultViewModel(
    private val socialRepo: SupabaseSocialRepository = SupabaseSocialRepository.getInstance(),
    private val appRepo: EchoTalkRepository = EchoTalkRepository.getInstance()
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        VaultUiState(reviewerRole = appRepo.safetyReviewerRole.value)
    )
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()

    fun loadInitial() {
        viewModelScope.launch {
            val role = socialRepo.fetchSafetyReviewerRole().getOrNull()
                ?: appRepo.safetyReviewerRole.value
            _uiState.update { it.copy(reviewerRole = role) }
            refreshQueue()
        }
    }

    fun selectTab(tab: VaultQueueTab) {
        _uiState.update {
            it.copy(
                selectedTab = tab,
                selectedStatusFilter = null,
                queueError = null
            )
        }
        refreshQueue()
    }

    fun toggleFilterBar() {
        _uiState.update { it.copy(filterExpanded = !it.filterExpanded) }
    }

    fun setCategoryFilter(category: String?) {
        _uiState.update { it.copy(selectedCategoryFilter = category) }
        refreshQueue()
    }

    fun setStatusFilter(status: String?) {
        _uiState.update { it.copy(selectedStatusFilter = status) }
        refreshQueue()
    }

    fun refreshQueue(page: Int = 0) {
        val state = _uiState.value
        val effectiveStatus = state.selectedStatusFilter ?: state.selectedTab.id
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingQueue = true, queueError = null) }
            val result = socialRepo.vaultListCases(
                status = effectiveStatus,
                category = state.selectedCategoryFilter,
                page = page
            )
            result.onSuccess { resp ->
                _uiState.update {
                    it.copy(
                        isLoadingQueue = false,
                        cases = VaultFormatters.sortCases(resp.cases),
                        pendingCount = resp.pendingCount,
                        secondApprovalCount = resp.secondApprovalCount,
                        queueError = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingQueue = false,
                        queueError = err.message ?: "Unable to load review queue."
                    )
                }
            }
        }
    }

    fun openCase(caseId: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingCase = true,
                    caseError = null,
                    revealedItem = null,
                    decisionError = null,
                    actionFeedbackMessage = null
                )
            }
            val result = socialRepo.vaultGetCase(caseId)
            result.onSuccess { detail ->
                _uiState.update {
                    it.copy(
                        activeCase = detail,
                        isLoadingCase = false,
                        caseError = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingCase = false,
                        caseError = err.message ?: "Unable to open case."
                    )
                }
            }
        }
    }

    fun closeCase() {
        _uiState.update {
            it.copy(
                activeCase = null,
                revealedItem = null,
                caseError = null,
                decisionError = null
            )
        }
    }

    fun revealCaseItem(caseId: String) {
        val current = _uiState.value.activeCase
        if (current?.isCsam == true) {
            // CSAM RULE 7: Never display or request reveal for CSAM
            _uiState.update {
                it.copy(caseError = "CSAM items are strictly blocked and cannot be displayed.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRevealingItem = true, caseError = null) }
            val result = socialRepo.vaultRevealItem(caseId)
            result.onSuccess { reveal ->
                _uiState.update {
                    it.copy(
                        isRevealingItem = false,
                        revealedItem = reveal
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isRevealingItem = false,
                        caseError = err.message ?: "Could not reveal item."
                    )
                }
            }
        }
    }

    fun executeAction(
        caseId: String,
        action: VaultPendingAction,
        reasonCode: String,
        note: String,
        onComplete: () -> Unit = {}
    ) {
        val cleanNote = note.trim()
        if (cleanNote.isEmpty() || cleanNote.length > 500) {
            _uiState.update {
                it.copy(decisionError = "A decision note (1-500 characters) is required.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingDecision = true, decisionError = null) }
            val res: Result<Unit> = when (action) {
                VaultPendingAction.DISMISS,
                VaultPendingAction.WARNING,
                VaultPendingAction.DISABLE_UNDER_REVIEW,
                VaultPendingAction.ESCALATE -> {
                    socialRepo.vaultDecide(
                        caseId = caseId,
                        action = action.rpcAction,
                        reasonCode = reasonCode,
                        note = cleanNote
                    )
                }
                VaultPendingAction.REQUEST_PERMANENT_BLOCK -> {
                    socialRepo.vaultRequestBlock(
                        caseId = caseId,
                        reasonCode = reasonCode,
                        note = cleanNote
                    )
                }
                VaultPendingAction.APPROVE_BLOCK -> {
                    socialRepo.vaultApproveBlock(
                        caseId = caseId,
                        note = cleanNote
                    )
                }
                VaultPendingAction.REVERSE_DISABLE -> {
                    socialRepo.vaultReverseDisable(
                        caseId = caseId,
                        note = cleanNote
                    )
                }
            }
            res.onSuccess {
                _uiState.update {
                    it.copy(
                        isSubmittingDecision = false,
                        decisionError = null,
                        actionFeedbackMessage = "Decision recorded."
                    )
                }
                openCase(caseId)
                refreshQueue()
                onComplete()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSubmittingDecision = false,
                        decisionError = err.message ?: "Action could not be completed."
                    )
                }
            }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(actionFeedbackMessage = null, decisionError = null) }
    }
}
