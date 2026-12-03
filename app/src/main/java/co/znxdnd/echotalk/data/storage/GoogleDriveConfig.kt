package co.znxdnd.echotalk.data.storage

import java.net.URLEncoder

/**
 * Reads the optional Google Drive API key from BuildConfig (populated via Secrets / .env / .env.example)
 * without ever hardcoding credentials in source files.
 */
object GoogleDriveConfig {

    private fun readBuildConfigField(fieldName: String): String {
        return try {
            val clazz = Class.forName("co.znxdnd.echotalk.BuildConfig")
            val value = clazz.getField(fieldName).get(null) as? String ?: ""
            val trimmed = value.trim()
            if (trimmed.equals("null", ignoreCase = true) ||
                trimmed == "GOOGLE_DRIVE_API_KEY_DEFAULT_VALUE"
            ) "" else trimmed
        } catch (_: Throwable) {
            ""
        }
    }

    val apiKey: String
        get() = readBuildConfigField("GOOGLE_DRIVE_API_KEY")

    val hasApiKey: Boolean
        get() = apiKey.isNotBlank()

    /**
     * Builds the Drive media fetch URL used to stream images/videos shared via `anyone` / `reader`.
     * Uses the authenticated/keyed Drive v3 `alt=media` endpoint whenever an API key or owner Bearer
     * token is used, and optionally falls back to Drive's public download URL for friends' stories
     * when `GOOGLE_DRIVE_API_KEY` is unset.
     */
    fun buildDriveMediaUrl(
        fileId: String,
        overrideApiKey: String? = null,
        usePublicExportFallback: Boolean = false
    ): String {
        val cleanId = fileId.trim()
        if (cleanId.isEmpty()) return ""
        val resolvedKey = (overrideApiKey ?: apiKey).trim()
        val encodedId = URLEncoder.encode(cleanId, "UTF-8")
        return when {
            resolvedKey.isNotBlank() -> {
                val encodedKey = URLEncoder.encode(resolvedKey, "UTF-8")
                "https://www.googleapis.com/drive/v3/files/$encodedId?alt=media&key=$encodedKey"
            }
            usePublicExportFallback -> {
                "https://drive.google.com/uc?export=download&id=$encodedId"
            }
            else -> {
                "https://www.googleapis.com/drive/v3/files/$encodedId?alt=media"
            }
        }
    }
}
