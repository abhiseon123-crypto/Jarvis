package com.jarvis.assistant

import android.content.Context

object JarvisPrefs {
    private const val PREFS_NAME = "jarvis_prefs"
    private const val KEY_LANG = "lang"
    private const val KEY_VOICE = "voice"
    private const val KEY_WAKE_ENABLED = "wake_enabled"
    private const val KEY_API_URL = "api_url"

    const val DEFAULT_LANG = "en-IN"
    const val DEFAULT_VOICE = "auto"
    const val DEFAULT_API_URL = "https://jarvis-eight-flax.vercel.app/api/chat"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLang(context: Context): String =
        prefs(context).getString(KEY_LANG, DEFAULT_LANG) ?: DEFAULT_LANG

    fun setLang(context: Context, lang: String) {
        prefs(context).edit().putString(KEY_LANG, lang).apply()
    }

    fun getVoiceName(context: Context): String =
        prefs(context).getString(KEY_VOICE, DEFAULT_VOICE) ?: DEFAULT_VOICE

    fun setVoiceName(context: Context, voiceName: String) {
        prefs(context).edit().putString(KEY_VOICE, voiceName).apply()
    }

    fun isWakeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WAKE_ENABLED, false)

    fun setWakeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_WAKE_ENABLED, enabled).apply()
    }

    fun getApiUrl(context: Context): String =
        prefs(context).getString(KEY_API_URL, DEFAULT_API_URL) ?: DEFAULT_API_URL
}
