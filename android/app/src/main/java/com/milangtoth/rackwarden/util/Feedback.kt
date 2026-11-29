package com.milangtoth.rackwarden.util

import android.os.Build
import com.milangtoth.rackwarden.BuildConfig
import java.net.URLEncoder

/**
 * Feedback goes to GitHub issues. Only the app version, system and device model are filled
 * in; nothing about the user's services leaves the device.
 */
object Feedback {
    enum class Kind(val template: String) {
        PROBLEM("problem.yml"),
        IDEA("idea.yml")
    }

    const val NEW_ISSUE_URL = "https://github.com/milangtoth/rackwarden/issues/new"

    /** Plain text for the issue's "App details" field, in English so reports read the same. */
    fun details(version: String, build: Int, system: String, device: String): String =
        "Rackwarden $version ($build)\n$system\n$device"

    fun url(kind: Kind, details: String): String =
        "$NEW_ISSUE_URL?template=${encode(kind.template)}&details=${encode(details)}"

    fun currentDetails(): String = details(
        version = BuildConfig.VERSION_NAME,
        build = BuildConfig.VERSION_CODE,
        system = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        device = listOf(Build.MANUFACTURER, Build.MODEL)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" ")
            .ifBlank { "?" }
    )

    // URLEncoder writes spaces as "+", which GitHub would keep; use %20 instead.
    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
