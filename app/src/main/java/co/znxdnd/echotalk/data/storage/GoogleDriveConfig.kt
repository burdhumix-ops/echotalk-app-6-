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
     * Builds the authenticated-by-key Drive v3 media fetch URL used to stream images/videos
     * shared via `anyone` / `reader` permission.
     */
    fun buildDriveMediaUrl(fileId: String, overrideApiKey: String? = null): String {
        val cleanId = fileId.trim()
        if (cleanId.isEmpty()) return ""
        val resolvedKey = (overrideApiKey ?: apiKey).trim()
        val encodedId = URLEncoder.encode(cleanId, "UTF-8")
        return if (resolvedKey.isNotBlank()) {
            val encodedKey = URLEncoder.encode(resolvedKey, "UTF-8")
            "https://www.googleapis.com/drive/v3/files/$encodedId?alt=media&key=$encodedKey"
        } else {
            "https://www.googleapis.com/drive/v3/files/$encodedId?alt=media"
        }
    }
}
