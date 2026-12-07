package co.znxdnd.echotalk.ui.screens

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import co.znxdnd.echotalk.BuildConfig
import co.znxdnd.echotalk.auth.OnboardingManager
import co.znxdnd.echotalk.auth.OnboardingStep
import co.znxdnd.echotalk.auth.UsernameValidator
import co.znxdnd.echotalk.data.remote.SupabaseAuthService
import co.znxdnd.echotalk.data.remote.SupabaseConfig
import co.znxdnd.echotalk.data.remote.SupabaseSocialRepository
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.components.countryNameForCode
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

enum class OnboardingFlowStep(
    val stepIndex: Int,
    val title: String,
    val mappedManagerStep: OnboardingStep
) {
    WELCOME(0, "Welcome to EchoTalks", OnboardingStep.WELCOME),
    USERNAME(1, "Choose Username", OnboardingStep.USERNAME),
    PROFILE_PICTURE(2, "Profile Picture", OnboardingStep.PROFILE_PICTURE),
    BASIC_PROFILE(3, "Personal Details", OnboardingStep.BASIC_PROFILE),
    AGE(4, "Your Age", OnboardingStep.BASIC_PROFILE),
    COUNTRY(5, "Your Country", OnboardingStep.BASIC_PROFILE),
    PRIVACY_DISCOVERABILITY(6, "Privacy & Discovery", OnboardingStep.PRIVACY_DISCOVERABILITY),
    INTRO_DISCOVER_DMS(7, "Explore EchoTalks", OnboardingStep.INTRO_DISCOVER_DMS),
    COMPLETED(8, "All Set!", OnboardingStep.COMPLETED);

    companion object {
        fun fromIndex(index: Int): OnboardingFlowStep {
            return entries.find { it.stepIndex == index } ?: WELCOME
        }

        fun fromManagerStep(step: OnboardingStep): OnboardingFlowStep {
            return when (step) {
                OnboardingStep.WELCOME -> WELCOME
                OnboardingStep.USERNAME -> USERNAME
                OnboardingStep.PROFILE_PICTURE -> PROFILE_PICTURE
                OnboardingStep.BASIC_PROFILE -> BASIC_PROFILE
                OnboardingStep.PRIVACY_DISCOVERABILITY -> PRIVACY_DISCOVERABILITY
                OnboardingStep.INTRO_DISCOVER_DMS -> INTRO_DISCOVER_DMS
                OnboardingStep.COMPLETED -> COMPLETED
            }
        }
    }
}

data class OnboardingUiState(
    val currentStep: OnboardingFlowStep = OnboardingFlowStep.WELCOME,
    val userId: String = "",
    val username: String = "",
    val isUsernameValid: Boolean = false,
    val isCheckingAvailability: Boolean = false,
    val isUsernameAvailable: Boolean? = null,
    val usernameError: String? = null,
    val displayName: String = "",
    val avatarUrl: String = "https://images.unsplash.com/photo-1534528741775-53994a69daeb?w=150",
    val bio: String = "",
    val age: Int? = null,
    val isUnder18Selected: Boolean = false,
    val ageError: String? = null,
    val gender: String = "Non-Binary",
    val country: String = "",
    val countryCode: String = "",
    val countrySearchQuery: String = "",
    val ghostMode: Boolean = false,
    val profileVisibility: Boolean = true,
    val onlineStatusVisible: Boolean = true,
    val readReceipts: Boolean = true,
    val isSaving: Boolean = false,
    val saveError: String? = null,
    val completionCelebration: Boolean = false
)

class OnboardingViewModel(application: Application) : AndroidViewModel(application) {

    private val onboardingManager = OnboardingManager.getInstance(application)
    private val repository = EchoTalkRepository.getInstance()
    private var availabilityJob: Job? = null

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    init {
        val uid = SupabaseAuthService.getInstance(application).getCurrentUserIdOrNull()
            ?: try {
                FirebaseAuth.getInstance().currentUser?.uid ?: "user_default"
            } catch (_: Throwable) {
                "user_default"
            }
        val currentStep = OnboardingFlowStep.fromManagerStep(onboardingManager.currentStep.value)
        val existingUser = repository.currentUser.value
        val seededHandle = UsernameValidator.normalize(existingUser.handle)
            .takeIf { UsernameValidator.isValid(it) }
            .orEmpty()
        val seededAvatar = existingUser.avatarUrl.takeIf { it.isNotBlank() }
            ?: _uiState.value.avatarUrl
        val seededName = existingUser.name.takeIf { it.isNotBlank() && it != "EchoTalker" }
            .orEmpty()
        val seededAge = existingUser.age.takeIf { existingUser.ageDeclared && it in 18..99 }
        val seededCode = existingUser.countryCode.uppercase(Locale.US)
            .takeIf { existingUser.countryDeclared && countryNameForCode(it) != null }
            .orEmpty()
        val seededCountry = countryNameForCode(seededCode).orEmpty()

        _uiState.value = _uiState.value.copy(
            userId = uid,
            currentStep = currentStep,
            username = seededHandle,
            isUsernameValid = UsernameValidator.isValid(seededHandle),
            isUsernameAvailable = if (seededHandle.isNotBlank()) true else null,
            displayName = seededName,
            avatarUrl = seededAvatar,
            age = seededAge,
            countryCode = seededCode,
            country = seededCountry
        )
    }

    fun setStep(step: OnboardingFlowStep) {
        _uiState.value = _uiState.value.copy(currentStep = step, saveError = null)
        onboardingManager.saveProgress(_uiState.value.userId, step.mappedManagerStep)
    }

    fun canContinueCurrentStep(): Boolean {
        val state = _uiState.value
        return when (state.currentStep) {
            OnboardingFlowStep.AGE -> !state.isUnder18Selected && state.age != null && state.age in 18..99
            OnboardingFlowStep.COUNTRY -> state.countryCode.length == 2 && countryNameForCode(state.countryCode) != null
            else -> true
        }
    }

    fun nextStep() {
        val state = _uiState.value
        if (state.currentStep == OnboardingFlowStep.AGE) {
            if (state.isUnder18Selected || (state.age != null && state.age < 18)) {
                _uiState.value = state.copy(
                    isUnder18Selected = true,
                    ageError = "EchoTalks is for adults 18 and over."
                )
                return
            }
            if (state.age == null || state.age !in 18..99) {
                return
            }
        }
        if (state.currentStep == OnboardingFlowStep.COUNTRY) {
            if (state.countryCode.length != 2 || countryNameForCode(state.countryCode) == null) {
                return
            }
        }
        val nextIndex = state.currentStep.stepIndex + 1
        if (nextIndex < OnboardingFlowStep.entries.size) {
            setStep(OnboardingFlowStep.fromIndex(nextIndex))
        } else {
            finishOnboarding()
        }
    }

    fun prevStep() {
        val state = _uiState.value
        val prevIndex = state.currentStep.stepIndex - 1
        if (prevIndex >= 0) {
            if (state.currentStep == OnboardingFlowStep.AGE && state.isUnder18Selected) {
                _uiState.value = state.copy(
                    isUnder18Selected = false,
                    age = null,
                    ageError = null
                )
            }
            setStep(OnboardingFlowStep.fromIndex(prevIndex))
        }
    }

    fun updateUsername(input: String) {
        val cleaned = UsernameValidator.normalize(input)
        val allowReserved = repository.currentUser.value.isOfficialOwner || repository.currentUser.value.role == "owner"
        val validationError = if (cleaned.isEmpty()) null else UsernameValidator.validationErrorOrNull(cleaned, allowReservedOwner = allowReserved)
        val isValid = UsernameValidator.isAllowedForCurrentUser(cleaned, isCurrentOfficialOwner = allowReserved)
        _uiState.value = _uiState.value.copy(
            username = cleaned,
            isUsernameValid = isValid,
            isUsernameAvailable = if (!isValid && UsernameValidator.isReserved(cleaned)) false else null,
            usernameError = validationError
        )

        availabilityJob?.cancel()
        if (isValid) {
            checkUsernameAvailability(cleaned)
        }
    }

    fun checkUsernameAvailability(username: String) {
        availabilityJob?.cancel()
        availabilityJob = viewModelScope.launch {
            delay(400L)
            _uiState.value = _uiState.value.copy(isCheckingAvailability = true)
            val result = withContext(Dispatchers.IO) {
                try {
                    if (SupabaseConfig.isNetworkEnabled) {
                        SupabaseSocialRepository.getInstance()
                            .checkUsernameAvailability(username, _uiState.value.userId)
                    } else {
                        Result.success(true)
                    }
                } catch (e: Exception) {
                    Log.w("OnboardingViewModel", "Availability check fallback: ${e.message}")
                    Result.failure(e)
                }
            }

            result.fold(
                onSuccess = { isAvailable ->
                    _uiState.value = _uiState.value.copy(
                        isCheckingAvailability = false,
                        isUsernameAvailable = isAvailable,
                        usernameError = if (isAvailable) null else "Username already taken"
                    )
                },
                onFailure = {
                    _uiState.value = _uiState.value.copy(
                        isCheckingAvailability = false,
                        isUsernameAvailable = null,
                        usernameError = null
                    )
                }
            )
        }
    }

    fun updateDisplayName(name: String) {
        _uiState.value = _uiState.value.copy(displayName = name)
    }

    fun updateAvatarUrl(url: String) {
        _uiState.value = _uiState.value.copy(avatarUrl = url)
    }

    fun updateBio(bio: String) {
        if (bio.length <= 150) {
            _uiState.value = _uiState.value.copy(bio = bio)
        }
    }

    fun selectUnder18() {
        selectAge(17)
    }

    fun selectAge(age: Int) {
        if (age < 18) {
            _uiState.value = _uiState.value.copy(
                age = age,
                isUnder18Selected = true,
                ageError = "EchoTalks is for adults 18 and over.",
                saveError = null
            )
        } else {
            val validAge = age.coerceIn(18, 99)
            _uiState.value = _uiState.value.copy(
                age = validAge,
                isUnder18Selected = false,
                ageError = null,
                saveError = null
            )
        }
    }

    fun updateAge(age: Int) {
        selectAge(age)
    }

    fun updateGender(gender: String) {
        _uiState.value = _uiState.value.copy(gender = gender)
    }

    fun updateCountrySearchQuery(query: String) {
        _uiState.value = _uiState.value.copy(countrySearchQuery = query)
    }

    fun selectCountry(code: String) {
        val normalizedCode = code.trim().uppercase(Locale.US)
        val derivedName = countryNameForCode(normalizedCode) ?: return
        _uiState.value = _uiState.value.copy(
            countryCode = normalizedCode,
            country = derivedName,
            saveError = null
        )
    }

    fun updateGhostMode(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(ghostMode = enabled)
    }

    fun updateProfileVisibility(visible: Boolean) {
        _uiState.value = _uiState.value.copy(profileVisibility = visible)
    }

    fun updateOnlineStatusVisible(visible: Boolean) {
        _uiState.value = _uiState.value.copy(onlineStatusVisible = visible)
    }

    fun updateReadReceipts(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(readReceipts = enabled)
    }

    fun finishOnboarding(onComplete: (() -> Unit)? = null) {
        val state = _uiState.value
        if (state.isSaving) return // Guard against repeated presses
        if (state.isUnder18Selected || (state.age != null && state.age < 18)) {
            _uiState.value = state.copy(
                isUnder18Selected = true,
                ageError = "EchoTalks is for adults 18 and over."
            )
            return
        }

        val validAgeToSave = state.age?.takeIf { it in 18..99 }
        val validCountryCodeToSave = state.countryCode.trim().uppercase(Locale.US)
            .takeIf { it.length == 2 && countryNameForCode(it) != null }
        val derivedCountryName = validCountryCodeToSave?.let { countryNameForCode(it) }

        viewModelScope.launch {
            _uiState.value = state.copy(isSaving = true, saveError = null)

            val current = repository.currentUser.value
            val updatedUser = current.copy(
                name = if (state.displayName.isNotBlank()) state.displayName else current.name,
                handle = if (state.username.isNotBlank()) "@${state.username}" else current.handle,
                avatarUrl = state.avatarUrl,
                bio = state.bio,
                age = validAgeToSave ?: current.age,
                ageDeclared = current.ageDeclared || (validAgeToSave != null),
                gender = state.gender,
                country = derivedCountryName ?: current.country,
                countryCode = validCountryCodeToSave ?: current.countryCode,
                countryDeclared = current.countryDeclared || (validCountryCodeToSave != null),
                onboardingCompleted = true,
                profileCompleted = true
            )

            val supabaseRepo = SupabaseSocialRepository.getInstance()
            val canSaveCloud = SupabaseConfig.isNetworkEnabled &&
                supabaseRepo.currentUid() != null &&
                !repository.isPreSignInPreviewSession.value

            if (canSaveCloud) {
                val saveRes = supabaseRepo.saveProfileEdits(
                    user = updatedUser,
                    settings = repository.settings.value,
                    changedAge = validAgeToSave?.takeIf { !current.ageDeclared || it != current.age },
                    changedCountryCode = validCountryCodeToSave?.takeIf {
                        !current.countryDeclared || !it.equals(current.countryCode, ignoreCase = true)
                    }
                )
                if (saveRes.isFailure) {
                    val mapped = SupabaseSocialRepository.mapIdentitySaveError(
                        saveRes.exceptionOrNull() ?: IllegalStateException("Save failed")
                    )
                    _uiState.value = _uiState.value.copy(
                        isSaving = false,
                        saveError = mapped
                    )
                    return@launch
                }
                val authoritativeUser = saveRes.getOrNull() ?: updatedUser
                repository.setAuthoritativeCurrentUser(authoritativeUser)
            } else {
                repository.setCurrentUser(updatedUser)
            }

            val profileData = hashMapOf<String, Any>(
                "username" to if (state.username.isNotBlank()) state.username else "user_${state.userId.take(6)}",
                "displayName" to if (state.displayName.isNotBlank()) state.displayName else "EchoTalker",
                "photoURL" to state.avatarUrl,
                "bio" to state.bio,
                "gender" to state.gender,
                "ghostMode" to state.ghostMode,
                "profileVisibility" to state.profileVisibility,
                "onlineStatusVisible" to state.onlineStatusVisible,
                "readReceipts" to state.readReceipts,
                "onboardingCompleted" to true,
                "profileCompleted" to true
            )
            if (validAgeToSave != null) {
                profileData["age"] = validAgeToSave
            }
            if (validCountryCodeToSave != null && derivedCountryName != null) {
                profileData["countryCode"] = validCountryCodeToSave
                profileData["country"] = derivedCountryName
            }

            onboardingManager.completeOnboarding(state.userId, profileData)
            _uiState.value = _uiState.value.copy(isSaving = false, completionCelebration = true)
            onComplete?.invoke()
        }
    }

    fun emergencyEnter(onComplete: () -> Unit) {
        if (!BuildConfig.DEBUG) return
        onboardingManager.emergencyEnterApp(_uiState.value.userId)
        onComplete()
    }
}

