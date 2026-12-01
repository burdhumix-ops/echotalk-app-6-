package co.znxdnd.echotalk.companion.homeostasis

import co.znxdnd.echotalk.companion.behaviour.PersonalityProfile
import co.znxdnd.echotalk.companion.neural.NeuralNodeId
import co.znxdnd.echotalk.companion.neural.NeuralState

data class InternalStateConfiguration(
    val energyDrainActivePerSec: Float = 0.018f,
    val energyRecoveryRestPerSec: Float = 0.055f,
    val energyRecoverySleepPerSec: Float = 0.11f,
    val curiosityBuildIdlePerSec: Float = 0.022f,
    val frustrationDecayPerSec: Float = 0.045f,
    val alertnessRecoveryPerSec: Float = 0.030f
)

/**
 * All 11 continuous interacting internal drives keeping the companion grounded,
 * expressive, and naturally alternating between exploration, play, caution, and rest.
 */
data class InternalState(
    val energy: Float = 0.82f,
    val alertness: Float = 0.74f,
    val curiosity: Float = 0.56f,
    val comfort: Float = 0.78f,
    val activityDesire: Float = 0.62f,
    val socialAttention: Float = 0.58f,
    val confidence: Float = 0.68f,
    val frustration: Float = 0.06f,
    val familiarity: Float = 0.45f,
    val restDesire: Float = 0.18f,
    val explorationDesire: Float = 0.58f
) {
    fun clamped(): InternalState = copy(
        energy = energy.coerceIn(0f, 1f),
        alertness = alertness.coerceIn(0f, 1f),
        curiosity = curiosity.coerceIn(0f, 1f),
        comfort = comfort.coerceIn(0f, 1f),
        activityDesire = activityDesire.coerceIn(0f, 1f),
        socialAttention = socialAttention.coerceIn(0f, 1f),
        confidence = confidence.coerceIn(0f, 1f),
        frustration = frustration.coerceIn(0f, 1f),
        familiarity = familiarity.coerceIn(0f, 1f),
        restDesire = restDesire.coerceIn(0f, 1f),
        explorationDesire = explorationDesire.coerceIn(0f, 1f)
    )
}

data class MotivationState(
    val exploreMotivation: Float = 0.5f,
    val restMotivation: Float = 0.2f,
    val playMotivation: Float = 0.5f,
    val interactMotivation: Float = 0.5f,
    val socialMotivation: Float = 0.5f,
    val cautionMotivation: Float = 0.2f,
    val boredomLevel: Float = 0.15f
)

class MotivationSystem {
    fun evaluate(
        internalState: InternalState,
        personality: PersonalityProfile,
        neural: NeuralState
    ): MotivationState {
        val restNeed = ((1f - internalState.energy) * 0.62f + internalState.restDesire * 0.55f - internalState.alertness * 0.15f)
            .coerceIn(0f, 1f)
        val boredom = ((1f - internalState.activityDesire) * 0.25f + internalState.familiarity * 0.35f + internalState.curiosity * 0.25f)
            .coerceIn(0f, 1f)
        val explore = ((internalState.curiosity * 0.44f + internalState.explorationDesire * 0.38f +
            neural.activationOf(NeuralNodeId.EXPLORE_TENDENCY) * 0.28f) * (0.65f + personality.curiosity * 0.55f) *
            (1f - restNeed * 0.65f)).coerceIn(0f, 1f)
        val play = ((internalState.energy * 0.35f + internalState.activityDesire * 0.38f +
            neural.activationOf(NeuralNodeId.PLAY_TENDENCY) * 0.32f) * (0.65f + personality.playfulness * 0.55f) *
            (1f - internalState.frustration * 0.45f) * (1f - restNeed * 0.70f)).coerceIn(0f, 1f)
        val interact = ((internalState.curiosity * 0.35f + internalState.confidence * 0.35f +
            neural.activationOf(NeuralNodeId.INTERACT_TENDENCY) * 0.30f) * (1f - restNeed * 0.55f)).coerceIn(0f, 1f)
        val social = ((internalState.socialAttention * 0.55f +
            neural.activationOf(NeuralNodeId.SOCIAL_APPROACH_TENDENCY) * 0.40f) *
            (0.65f + personality.socialResponsiveness * 0.55f)).coerceIn(0f, 1f)
        val caution = ((internalState.frustration * 0.40f + (1f - internalState.confidence) * 0.42f +
            neural.activationOf(NeuralNodeId.CAUTION_GATE) * 0.40f)).coerceIn(0f, 1f)

        return MotivationState(
            exploreMotivation = explore,
            restMotivation = restNeed,
            playMotivation = play,
            interactMotivation = interact,
            socialMotivation = social,
            cautionMotivation = caution,
            boredomLevel = boredom
        )
    }
}

/**
 * Regulates internal physiological & psychological drives smoothly over time and real outcomes.
 */
class HomeostasisSystem(
    val config: InternalStateConfiguration = InternalStateConfiguration(),
    val motivationSystem: MotivationSystem = MotivationSystem()
) {
    var state: InternalState = InternalState()
        private set
    var motivation: MotivationState = MotivationState()
        private set

    fun setStateForTesting(overrideState: InternalState) {
        state = overrideState.clamped()
    }

    fun step(
        dtSec: Float,
        isVigorousMovement: Boolean,
        isResting: Boolean,
        isSleeping: Boolean,
        isPlayingOrInteracting: Boolean,
        stimulusNovelty: Float,
        stimulusUrgency: Float,
        personality: PersonalityProfile = PersonalityProfile(),
        neuralState: NeuralState = NeuralState()
    ): InternalState {
        val dt = dtSec.coerceIn(0.001f, 0.5f)
        val energyDelta = when {
            isSleeping -> config.energyRecoverySleepPerSec * dt
            isResting -> config.energyRecoveryRestPerSec * dt
            isVigorousMovement -> -config.energyDrainActivePerSec * 1.45f * dt
            isPlayingOrInteracting -> -config.energyDrainActivePerSec * dt
            else -> -config.energyDrainActivePerSec * 0.18f * dt
        }
        val nextEnergy = (state.energy + energyDelta).coerceIn(0f, 1f)

        val targetRestDesire = when {
            isSleeping && nextEnergy > 0.85f -> 0.10f
            nextEnergy < 0.30f -> (0.85f - nextEnergy).coerceIn(0f, 1f)
            else -> ((1f - nextEnergy) * 0.72f).coerceIn(0f, 1f)
        }
        val nextRestDesire = state.restDesire + (targetRestDesire - state.restDesire) * (dt * 0.65f).coerceIn(0f, 0.5f)

        val alertnessDelta = when {
            isSleeping -> -0.10f * dt
            stimulusUrgency > 0.45f -> stimulusUrgency * 0.25f * dt
            else -> (0.72f - state.alertness) * config.alertnessRecoveryPerSec * dt
        }
        val nextAlertness = (state.alertness + alertnessDelta).coerceIn(0f, 1f)

        val curiosityDelta = when {
            stimulusNovelty > 0.35f -> stimulusNovelty * 0.22f * dt
            isPlayingOrInteracting -> -0.028f * dt
            else -> config.curiosityBuildIdlePerSec * (0.6f + personality.curiosity * 0.8f) * dt
        }
        val nextCuriosity = (state.curiosity + curiosityDelta).coerceIn(0f, 1f)

        val nextFrustration = (state.frustration - config.frustrationDecayPerSec * dt * (if (isResting) 1.5f else 1f)).coerceIn(0f, 1f)
        val comfortTarget = (0.82f - nextFrustration * 0.55f - if (nextEnergy < 0.25f) 0.2f else 0f).coerceIn(0.15f, 1f)
        val nextComfort = state.comfort + (comfortTarget - state.comfort) * (dt * 0.35f).coerceIn(0f, 0.4f)

        val targetActivity = ((nextEnergy * 0.65f + (1f - nextRestDesire) * 0.35f) * (0.65f + personality.activityLevel * 0.5f)).coerceIn(0.1f, 1f)
        val nextActivity = state.activityDesire + (targetActivity - state.activityDesire) * (dt * 0.3f).coerceIn(0f, 0.4f)

        val nextExploration = ((nextCuriosity * 0.55f + state.familiarity * 0.20f + (1f - nextRestDesire) * 0.25f) *
            (0.65f + personality.explorationPreference * 0.5f)).coerceIn(0f, 1f)

        val nextFamiliarity = (state.familiarity + if (stimulusNovelty < 0.25f) 0.015f * dt else -stimulusNovelty * 0.05f * dt).coerceIn(0f, 1f)

        state = state.copy(
            energy = nextEnergy,
            alertness = nextAlertness,
            curiosity = nextCuriosity,
            comfort = nextComfort,
            activityDesire = nextActivity,
            frustration = nextFrustration,
            familiarity = nextFamiliarity,
            restDesire = nextRestDesire,
            explorationDesire = nextExploration
        ).clamped()

        motivation = motivationSystem.evaluate(state, personality, neuralState)
        return state
    }

    fun recordInteractionSuccess(boostAmount: Float = 0.14f) {
        state = state.copy(
            confidence = state.confidence + boostAmount,
            frustration = state.frustration - boostAmount * 1.4f,
            comfort = state.comfort + boostAmount * 0.8f,
            socialAttention = state.socialAttention + boostAmount * 0.5f
        ).clamped()
    }

    fun recordInteractionFailure(penaltyAmount: Float = 0.16f) {
        state = state.copy(
            confidence = state.confidence - penaltyAmount * 0.75f,
            frustration = state.frustration + penaltyAmount * 1.25f,
            comfort = state.comfort - penaltyAmount * 0.55f
        ).clamped()
    }

    fun recordSocialAttention(amount: Float = 0.22f) {
        state = state.copy(
            socialAttention = state.socialAttention + amount,
            alertness = state.alertness + amount * 0.6f,
            comfort = state.comfort + amount * 0.3f
        ).clamped()
    }
}
