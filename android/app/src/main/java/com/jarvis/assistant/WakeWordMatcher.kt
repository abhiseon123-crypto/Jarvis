package com.jarvis.assistant

import java.util.regex.Pattern

object WakeWordMatcher {
    private val DEVANAGARI_PATTERN = Pattern.compile("[\\u0900-\\u097F]")

    private val WAKE_PATTERN = Pattern.compile(
        "(?:^|[\\s,.;:!?।])(?:(?:hey|hi|ok(?:ay)?|hello|yo|हे|हाय|हेलो|हलो|ओके)\\s+)?(?:jarvis|jervis|jarvish|jarves|garvis|jarviss|जार्विस|जर्विस|जारविस|जाविस|जरविस|जारवीस)(?:[\\s,.;:!?।]+(.*))?$",
        Pattern.CASE_INSENSITIVE
    )

    private val STOP_PATTERN = Pattern.compile(
        "^(?:stop|silence|quiet|shut up|रुको|रुक जाओ|चुप|बंद करो|शांत हो जाओ)[.!।]?$",
        Pattern.CASE_INSENSITIVE
    )

    fun containsDevanagari(text: String): Boolean =
        DEVANAGARI_PATTERN.matcher(text).find()

    fun isStopCommand(text: String): Boolean =
        STOP_PATTERN.matcher(text.trim()).matches()

    /**
     * Returns null if no wake word is found.
     * If matched, returns the trailing command text (empty string if user only said "Jarvis").
     */
    fun matchWakeWord(text: String): String? {
        val matcher = WAKE_PATTERN.matcher(text.trim())
        if (!matcher.find()) return null
        return (matcher.group(1) ?: "").trim()
    }
}
