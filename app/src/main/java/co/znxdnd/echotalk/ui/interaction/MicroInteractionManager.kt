package co.znxdnd.echotalk.ui.interaction

import android.content.Context
import android.view.View
import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig

/**
 * Lightweight singleton coordinator for consistent tactile, acoustic, and motion responses.
 */
class MicroInteractionManager private constructor(context: Context) {

    companion object {
        @Volatile
        private var instance: MicroInteractionManager? = null

        fun getInstance(context: Context): MicroInteractionManager {
            return instance ?: synchronized(this) {
                instance ?: MicroInteractionManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val feedbackController = InteractionFeedbackController(context)

    fun currentMotionSpec(
        personalizationConfig: PersonalizationConfig,
        settings: EchoSettings
    ): MotionSpecSnapshot {
        return MotionConfiguration.resolve(personalizationConfig, settings)
    }

    fun trigger(
        type: InteractionEventType,
        view: View?,
        settings: EchoSettings,
        config: PersonalizationConfig
    ) {
        feedbackController.dispatch(type, view, settings, config)
    }
}
