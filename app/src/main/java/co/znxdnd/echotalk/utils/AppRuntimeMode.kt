package co.znxdnd.echotalk.utils

/**
 * Runtime-only switches used to keep automated UI tests deterministic.
 * The property is injected into Gradle test workers only and is not present in installed builds.
 */
object AppRuntimeMode {
    fun isAutomatedTestRuntime(): Boolean =
        runCatching { System.getProperty("echotalk.testMode") == "true" }.getOrDefault(false)
}
