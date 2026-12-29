package com.example.data

import android.content.Context
import com.example.R

/**
 * Stores an optional user-provided HTTPS download link (for example, a Google Play
 * Internal Testing link or a Google Drive APK link) so invite messages include a
 * real clickable install link for family members.
 */
object AppInviteLinkStore {
    private const val PREFS_NAME = "sepetrota_app_prefs"
    private const val KEY_INSTALL_LINK = "app_install_link"

    fun loadLink(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_INSTALL_LINK, "").orEmpty()
    }

    fun saveLink(context: Context, rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isNotEmpty() && !isValidHttpsUrl(trimmed)) {
            return Result.failure(IllegalArgumentException("Link https:// ile başlamalıdır."))
        }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_INSTALL_LINK, trimmed).apply()
        return Result.success(trimmed)
    }

    fun isValidHttpsUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        return trimmed.startsWith("https://", ignoreCase = true) &&
            trimmed.length > "https://a.b".length &&
            !trimmed.contains(" ")
    }

    fun buildInviteMessage(context: Context, listName: String, overrideLink: String? = null): String {
        val base = context.getString(R.string.share_app_invite_text, listName)
        val link = (overrideLink ?: loadLink(context)).trim()
        return if (link.isNotEmpty() && isValidHttpsUrl(link)) {
            "$base\n\n${context.getString(R.string.share_install_link_prefix, link)}"
        } else {
            base
        }
    }
}
