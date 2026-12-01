package co.znxdnd.echotalk.companion.neural

import kotlin.math.exp

enum class NeuralNodeId {
    // Sensory input layer
    STIMULUS_NOVELTY,
    STIMULUS_URGENCY,
    TOUCH_CONTACT,
    UI_ACTIVITY,
    OBSTACLE_HAZARD,
    FALL_RISK,

    // Homeostatic / drive inputs
    ENERGY_LEVEL,
    CURIOSITY_DRIVE,
    REST_NEED,
    SOCIAL_NEED,
    CONFIDENCE_LEVEL,
    FRUSTRATION_LEVEL,
    BOREDOM_LEVEL,
    FAMILIARITY_LEVEL,

    // Hidden integrative layer
    ATTENTION_FOCUS,
    CAUTION_GATE,
    AROUSAL_TONE,
    EXPLORATION_IMPULSE,
    PLAY_IMPULSE,
    RECOVERY_IMPULSE,

    // Action tendency output layer
    EXPLORE_TENDENCY,
    OBSERVE_TENDENCY,
    INTERACT_TENDENCY,
    PLAY_TENDENCY,
    CLIMB_TENDENCY,
    REST_TENDENCY,
    RETREAT_TENDENCY,
    SOCIAL_APPROACH_TENDENCY
}

data class NeuralConfiguration(
    val defaultDecayRatePerSec: Float = 0.85f,
    val firingThreshold: Float = 0.34f,
    val learningRate: Float = 0.085f,
    val refractoryPeriodSec: Float = 0.22f,
    val minWeight: Float = -1.35f,
    val maxWeight: Float = 1.35f,
    val tickIntervalSec: Float = 0.16f
)

data class NeuralSignal(
    val source: NeuralNodeId,
    val target: NeuralNodeId,
    val weight: Float,
    val isInhibitory: Boolean = weight < 0f
)

data class NeuralNode(
    val id: NeuralNodeId,
    val restingLevel: Float = 0.08f,
    val activation: Float = 0.08f,
    val threshold: Float = 0.34f,
    val decayRate: Float = 0.85f,
    val refractoryRemainingSec: Float = 0f,
    val firedThisStep: Boolean = false
)

data class NeuralState(
    val activations: Map<NeuralNodeId, Float> = emptyMap(),
    val firedNodes: Set<NeuralNodeId> = emptySet(),
    val totalUpdates: Long = 0L,
    val lastDeltaSec: Float = 0f,
    val learningUpdates: Int = 0
) {
    fun activationOf(id: NeuralNodeId): Float = activations[id] ?: 0f
}

/**
 * Weighted directed neural propagation graph supporting excitatory (+) and inhibitory (-) links,
 * bounded activations, refractory gating, natural decay, and real outcome-based synaptic adaptation.
 */
class NeuralNetworkGraph(
    private val config: NeuralConfiguration = NeuralConfiguration()
) {
    private val nodes = LinkedHashMap<NeuralNodeId, NeuralNode>()
    private val synapses = ArrayList<NeuralSynapse>()

    data class NeuralSynapse(
        val from: NeuralNodeId,
        val to: NeuralNodeId,
        var weight: Float
    )

    init {
        for (id in NeuralNodeId.entries) {
            val rest = when (id) {
                NeuralNodeId.ENERGY_LEVEL, NeuralNodeId.CONFIDENCE_LEVEL -> 0.55f
                NeuralNodeId.CURIOSITY_DRIVE -> 0.35f
                else -> 0.08f
            }
            nodes[id] = NeuralNode(
                id = id,
                restingLevel = rest,
                activation = rest,
                threshold = config.firingThreshold,
                decayRate = config.defaultDecayRatePerSec
            )
        }
        installDefaultTopology()
    }

    private fun link(from: NeuralNodeId, to: NeuralNodeId, weight: Float) {
        synapses.add(NeuralSynapse(from, to, weight.coerceIn(config.minWeight, config.maxWeight)))
    }

    private fun installDefaultTopology() {
        // Sensory -> Hidden
        link(NeuralNodeId.STIMULUS_NOVELTY, NeuralNodeId.ATTENTION_FOCUS, 0.72f)
        link(NeuralNodeId.STIMULUS_NOVELTY, NeuralNodeId.EXPLORATION_IMPULSE, 0.68f)
        link(NeuralNodeId.STIMULUS_URGENCY, NeuralNodeId.ATTENTION_FOCUS, 0.85f)
        link(NeuralNodeId.STIMULUS_URGENCY, NeuralNodeId.AROUSAL_TONE, 0.78f)
        link(NeuralNodeId.TOUCH_CONTACT, NeuralNodeId.SOCIAL_APPROACH_TENDENCY, 0.72f)
        link(NeuralNodeId.TOUCH_CONTACT, NeuralNodeId.AROUSAL_TONE, 0.45f)
        link(NeuralNodeId.UI_ACTIVITY, NeuralNodeId.ATTENTION_FOCUS, 0.52f)
        link(NeuralNodeId.UI_ACTIVITY, NeuralNodeId.EXPLORATION_IMPULSE, 0.42f)
        link(NeuralNodeId.OBSTACLE_HAZARD, NeuralNodeId.CAUTION_GATE, 0.76f)
        link(NeuralNodeId.OBSTACLE_HAZARD, NeuralNodeId.PLAY_IMPULSE, -0.45f)
        link(NeuralNodeId.FALL_RISK, NeuralNodeId.CAUTION_GATE, 0.95f)
        link(NeuralNodeId.FALL_RISK, NeuralNodeId.EXPLORATION_IMPULSE, -0.58f)

        // Internal Drives -> Hidden
        link(NeuralNodeId.CURIOSITY_DRIVE, NeuralNodeId.EXPLORATION_IMPULSE, 0.78f)
        link(NeuralNodeId.BOREDOM_LEVEL, NeuralNodeId.EXPLORATION_IMPULSE, 0.55f)
        link(NeuralNodeId.BOREDOM_LEVEL, NeuralNodeId.PLAY_IMPULSE, 0.58f)
        link(NeuralNodeId.ENERGY_LEVEL, NeuralNodeId.PLAY_IMPULSE, 0.62f)
        link(NeuralNodeId.ENERGY_LEVEL, NeuralNodeId.RECOVERY_IMPULSE, -0.64f)
        link(NeuralNodeId.REST_NEED, NeuralNodeId.RECOVERY_IMPULSE, 0.92f)
        link(NeuralNodeId.REST_NEED, NeuralNodeId.EXPLORATION_IMPULSE, -0.62f)
        link(NeuralNodeId.REST_NEED, NeuralNodeId.PLAY_IMPULSE, -0.75f)
        link(NeuralNodeId.CONFIDENCE_LEVEL, NeuralNodeId.EXPLORATION_IMPULSE, 0.44f)
        link(NeuralNodeId.CONFIDENCE_LEVEL, NeuralNodeId.CLIMB_TENDENCY, 0.56f)
        link(NeuralNodeId.CONFIDENCE_LEVEL, NeuralNodeId.CAUTION_GATE, -0.34f)
        link(NeuralNodeId.FRUSTRATION_LEVEL, NeuralNodeId.CAUTION_GATE, 0.52f)
        link(NeuralNodeId.FRUSTRATION_LEVEL, NeuralNodeId.PLAY_IMPULSE, -0.48f)
        link(NeuralNodeId.SOCIAL_NEED, NeuralNodeId.SOCIAL_APPROACH_TENDENCY, 0.75f)
        link(NeuralNodeId.FAMILIARITY_LEVEL, NeuralNodeId.CAUTION_GATE, -0.30f)
        link(NeuralNodeId.FAMILIARITY_LEVEL, NeuralNodeId.STIMULUS_NOVELTY, -0.25f)

        // Hidden -> Action Outputs (with mutual excitation/inhibition)
        link(NeuralNodeId.EXPLORATION_IMPULSE, NeuralNodeId.EXPLORE_TENDENCY, 0.98f)
        link(NeuralNodeId.ATTENTION_FOCUS, NeuralNodeId.EXPLORE_TENDENCY, 0.44f)
        link(NeuralNodeId.EXPLORATION_IMPULSE, NeuralNodeId.INTERACT_TENDENCY, 0.58f)
        link(NeuralNodeId.EXPLORATION_IMPULSE, NeuralNodeId.CLIMB_TENDENCY, 0.46f)
        link(NeuralNodeId.ATTENTION_FOCUS, NeuralNodeId.OBSERVE_TENDENCY, 0.76f)
        link(NeuralNodeId.ATTENTION_FOCUS, NeuralNodeId.INTERACT_TENDENCY, 0.45f)
        link(NeuralNodeId.PLAY_IMPULSE, NeuralNodeId.PLAY_TENDENCY, 0.88f)
        link(NeuralNodeId.PLAY_IMPULSE, NeuralNodeId.REST_TENDENCY, -0.45f)
        link(NeuralNodeId.RECOVERY_IMPULSE, NeuralNodeId.REST_TENDENCY, 0.94f)
        link(NeuralNodeId.RECOVERY_IMPULSE, NeuralNodeId.PLAY_TENDENCY, -0.68f)
        link(NeuralNodeId.RECOVERY_IMPULSE, NeuralNodeId.CLIMB_TENDENCY, -0.75f)
        link(NeuralNodeId.CAUTION_GATE, NeuralNodeId.RETREAT_TENDENCY, 0.82f)
        link(NeuralNodeId.CAUTION_GATE, NeuralNodeId.OBSERVE_TENDENCY, 0.46f)
        link(NeuralNodeId.CAUTION_GATE, NeuralNodeId.CLIMB_TENDENCY, -0.62f)
        link(NeuralNodeId.CAUTION_GATE, NeuralNodeId.PLAY_TENDENCY, -0.40f)
        link(NeuralNodeId.AROUSAL_TONE, NeuralNodeId.PLAY_TENDENCY, 0.38f)
        link(NeuralNodeId.AROUSAL_TONE, NeuralNodeId.REST_TENDENCY, -0.42f)
    }

    fun setInputActivation(id: NeuralNodeId, value: Float) {
        val current = nodes[id] ?: return
        nodes[id] = current.copy(activation = value.coerceIn(0f, 1f))
    }

    fun injectSignal(id: NeuralNodeId, delta: Float) {
        val current = nodes[id] ?: return
        nodes[id] = current.copy(activation = (current.activation + delta).coerceIn(0f, 1f))
    }

    fun weightBetween(from: NeuralNodeId, to: NeuralNodeId): Float? =
        synapses.firstOrNull { it.from == from && it.to == to }?.weight

    /**
     * Outcome-based reinforcement/depression adjusting active synapses leading into [outputNode].
     */
    fun adaptWeightsForOutcome(
        outputNode: NeuralNodeId,
        reward: Float // -1f failure .. +1f success
    ): Int {
        val clampedReward = reward.coerceIn(-1f, 1f)
        var modified = 0
        for (s in synapses) {
            if (s.to == outputNode) {
                val preAct = nodes[s.from]?.activation ?: 0f
                if (preAct >= 0.18f) {
                    val dw = config.learningRate * clampedReward * preAct
                    s.weight = (s.weight + dw).coerceIn(config.minWeight, config.maxWeight)
                    modified++
                }
            }
        }
        return modified
    }

    fun stepPropagation(dtSec: Float): Map<NeuralNodeId, Float> {
        val safeDt = dtSec.coerceIn(0.01f, 0.5f)
        val inputSums = FloatArray(NeuralNodeId.entries.size)

        for (s in synapses) {
            val fromNode = nodes[s.from] ?: continue
            val eff = if (fromNode.activation >= fromNode.threshold * 0.30f) {
                fromNode.activation
            } else {
                fromNode.activation * 0.45f
            }
            inputSums[s.to.ordinal] += eff * s.weight
        }

        val decayMix = (1f - exp(-config.defaultDecayRatePerSec * safeDt)).coerceIn(0f, 0.85f)
        val result = LinkedHashMap<NeuralNodeId, Float>(NeuralNodeId.entries.size)

        for (id in NeuralNodeId.entries) {
            val node = nodes[id] ?: continue
            val remRefractory = (node.refractoryRemainingSec - safeDt).coerceAtLeast(0f)
            val isInputOnly = id.ordinal <= NeuralNodeId.FAMILIARITY_LEVEL.ordinal
            if (isInputOnly) {
                val decayed = (node.activation + (node.restingLevel - node.activation) * (decayMix * 0.30f)).coerceIn(0f, 1f)
                nodes[id] = node.copy(activation = decayed, refractoryRemainingSec = remRefractory, firedThisStep = decayed >= node.threshold)
                result[id] = decayed
                continue
            }

            val rawDrive = (node.restingLevel + inputSums[id.ordinal] * 0.90f).coerceIn(0f, 1f)
            val stepBlend = if (rawDrive > node.activation) {
                val r = if (remRefractory > 0f) 1.55f else 2.25f
                (decayMix * r).coerceIn(0.24f, 0.92f)
            } else {
                (decayMix * 0.95f).coerceIn(0.12f, 0.88f)
            }
            val integrated = (node.activation + (rawDrive - node.activation) * stepBlend).coerceIn(0f, 1f)

            val fired = integrated >= node.threshold && remRefractory <= 0f
            val nextRefractory = if (fired) config.refractoryPeriodSec else remRefractory
            nodes[id] = node.copy(
                activation = integrated,
                refractoryRemainingSec = nextRefractory,
                firedThisStep = fired
            )
            result[id] = integrated
        }
        return result
    }

    fun firedNodeIds(): Set<NeuralNodeId> =
        nodes.values.filter { it.firedThisStep }.map { it.id }.toSet()
}

/**
 * Controls low-frequency neural update cadence to avoid excessive CPU churn.
 */
class NeuralScheduler(
    private val config: NeuralConfiguration = NeuralConfiguration()
) {
    private var accumulatorSec: Float = 0f

    fun shouldTick(dtSec: Float, lowPowerMode: Boolean = false): Float? {
        accumulatorSec += dtSec.coerceIn(0f, 0.25f)
        val interval = if (lowPowerMode) config.tickIntervalSec * 1.8f else config.tickIntervalSec
        return if (accumulatorSec >= interval) {
            val stepDt = accumulatorSec
            accumulatorSec = 0f
            stepDt
        } else null
    }

    fun reset() {
        accumulatorSec = 0f
    }
}

/**
 * Authoritative on-device adaptive neural processing unit bridging sensory salience and
 * internal drives into dynamic action tendencies and learning updates.
 */
class NeuralSystem(
    val config: NeuralConfiguration = NeuralConfiguration(),
    val graph: NeuralNetworkGraph = NeuralNetworkGraph(config),
    val scheduler: NeuralScheduler = NeuralScheduler(config)
) {
    var state: NeuralState = NeuralState(activations = graph.stepPropagation(0.05f))
        private set

    private var learningUpdatesCount: Int = 0
    private var stepCounter: Long = 0L

    fun feedSensoryInputs(
        novelty: Float,
        urgency: Float,
        touchContact: Float,
        uiActivity: Float,
        obstacleHazard: Float,
        fallRisk: Float
    ) {
        graph.setInputActivation(NeuralNodeId.STIMULUS_NOVELTY, novelty)
        graph.setInputActivation(NeuralNodeId.STIMULUS_URGENCY, urgency)
        graph.setInputActivation(NeuralNodeId.TOUCH_CONTACT, touchContact)
        graph.setInputActivation(NeuralNodeId.UI_ACTIVITY, uiActivity)
        graph.setInputActivation(NeuralNodeId.OBSTACLE_HAZARD, obstacleHazard)
        graph.setInputActivation(NeuralNodeId.FALL_RISK, fallRisk)
    }

    fun feedDriveInputs(
        energy: Float,
        curiosity: Float,
        restDesire: Float,
        socialAttention: Float,
        confidence: Float,
        frustration: Float,
        boredom: Float,
        familiarity: Float
    ) {
        graph.setInputActivation(NeuralNodeId.ENERGY_LEVEL, energy)
        graph.setInputActivation(NeuralNodeId.CURIOSITY_DRIVE, curiosity)
        graph.setInputActivation(NeuralNodeId.REST_NEED, restDesire)
        graph.setInputActivation(NeuralNodeId.SOCIAL_NEED, socialAttention)
        graph.setInputActivation(NeuralNodeId.CONFIDENCE_LEVEL, confidence)
        graph.setInputActivation(NeuralNodeId.FRUSTRATION_LEVEL, frustration)
        graph.setInputActivation(NeuralNodeId.BOREDOM_LEVEL, boredom)
        graph.setInputActivation(NeuralNodeId.FAMILIARITY_LEVEL, familiarity)
    }

    fun recordOutcome(outputNode: NeuralNodeId, reward: Float) {
        learningUpdatesCount += graph.adaptWeightsForOutcome(outputNode, reward)
    }

    fun step(dtSec: Float, forceImmediate: Boolean = false, lowPowerMode: Boolean = false): NeuralState {
        val tickDt = if (forceImmediate) dtSec.coerceIn(0.01f, 0.25f) else scheduler.shouldTick(dtSec, lowPowerMode)
        if (tickDt == null) return state

        val activations = graph.stepPropagation(tickDt)
        stepCounter++
        state = NeuralState(
            activations = activations,
            firedNodes = graph.firedNodeIds(),
            totalUpdates = stepCounter,
            lastDeltaSec = tickDt,
            learningUpdates = learningUpdatesCount
        )
        return state
    }

    fun tendency(id: NeuralNodeId): Float = state.activationOf(id)
}
