package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig
import co.znxdnd.echotalk.data.personalization.SmartPersonalizationEngine

/**
 * Coordinates privacy-safe Crew discovery ranking with diversity balancing,
 * cooldown suppression, and subtle user-friendly hints.
 */
object PeopleDiscoveryEngine {

    fun discoverCrew(
        candidates: List<User>,
        currentUser: User,
        settings: EchoSettings,
        config: PersonalizationConfig,
        cooldownUntilMap: Map<String, Long> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<RecommendationCandidate<User>> {
        val eligible = candidates.filter { user ->
            ExperienceEligibilityGate.isUserDiscoverable(user, currentUser.id, settings).allowed
        }
        if (eligible.isEmpty()) return emptyList()

        if (!config.personalizationEnabled) {
            return SmartPersonalizationEngine.rankCrewUsers(eligible, currentUser, config)
                .map { user ->
                    RecommendationCandidate(
                        item = user,
                        score = if (user.online) 1.0 else 0.0,
                        diversityKey = user.country.ifBlank { "Global" },
                        subtleHint = null
                    )
                }
        }

        val onlinePool = eligible.filter { it.online }
        val offlinePool = eligible.filterNot { it.online }

        val rankedOnline = RecommendationEngine.rankAndDiversify(
            items = onlinePool,
            itemId = { "user:${it.id}" },
            diversityKey = { it.country.ifBlank { "Global" } },
            cooldownUntilMap = cooldownUntilMap,
            nowMillis = nowMillis,
            applyDiversity = false
        ) { user ->
            ConnectionRelevanceCalculator.computeSignals(user, currentUser, config)
        }

        val rankedOffline = RecommendationEngine.rankAndDiversify(
            items = offlinePool,
            itemId = { "user:${it.id}" },
            diversityKey = { it.country.ifBlank { "Global" } },
            cooldownUntilMap = cooldownUntilMap,
            nowMillis = nowMillis,
            applyDiversity = false
        ) { user ->
            ConnectionRelevanceCalculator.computeSignals(user, currentUser, config)
        }

        return DiscoveryDiversityManager.balanceCrew(
            onlineCandidates = rankedOnline,
            offlineCandidates = rankedOffline
        )
    }
}
