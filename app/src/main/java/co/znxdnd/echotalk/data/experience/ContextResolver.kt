package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.personalization.AnimationLevel
import co.znxdnd.echotalk.data.personalization.PerformanceMode
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig
import java.util.Calendar

/**
 * Resolves safe, privacy-preserving session context for ranking, micro-interactions,
 * and background refresh coordination without reading private message contents or sensors.
 */
object ContextResolver {

    fun resolveTimeBucket(hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): TimeBucket {
        val h = ((hourOfDay % 24) + 24) % 24
        return when (h) {
            in 5..11 -> TimeBucket.MORNING
            in 12..16 -> TimeBucket.AFTERNOON
            in 17..21 -> TimeBucket.EVENING
            else -> TimeBucket.NIGHT
        }
    }

    fun resolve(
        activeTabId: String = "discover",
        activeRoomId: String? = null,
        activePartnerId: String? = null,
        isOffline: Boolean = false,
        personalizationConfig: PersonalizationConfig,
        settings: EchoSettings,
        hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    ): SessionContext {
        val reducedMotion = settings.reduceAnimations ||
            personalizationConfig.animationLevel == AnimationLevel.OFF
        val batterySaver = personalizationConfig.performanceMode == PerformanceMode.BATTERY_SAVER
        return SessionContext(
            activeTabId = activeTabId,
            activeRoomId = activeRoomId,
            activePartnerId = activePartnerId,
            timeBucket = resolveTimeBucket(hourOfDay),
            isOffline = isOffline,
            reducedMotion = reducedMotion,
            batterySaver = batterySaver,
            personalizationEnabled = personalizationConfig.personalizationEnabled
        )
    }
}
