package com.jarvis.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

class MaleTtsManager(
    private val context: Context,
    private val onReady: () -> Unit = {}
) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val callbacks = ConcurrentHashMap<String, () -> Unit>()
    private var tts: TextToSpeech? = null
    private var ready = false
    private var focusRequest: AudioFocusRequest? = null

    private val femalePattern = Pattern.compile(
        "\\b(female|woman|girl|zira|hazel|susan|heera|kalpana|swara|neerja|priya|aditi|ananya|kavya|maya|veena|lekha|aria|jenny|sonia|libby|emma|amy|joanna|kimberly|kendra|ivy|salli|natasha|samantha|victoria|karen|moira|tessa|fiona|ava|allison|catherine|clara|elizabeth|emily|grace|hannah|kate|linda|maria|mary|melissa|michelle|nancy|nicole|olivia|rachel|rebecca|sarah|stephanie|tracy|siri)\\b",
        Pattern.CASE_INSENSITIVE
    )

    private val malePattern = Pattern.compile(
        "\\b(male|man|boy|david|mark|george|richard|james|daniel|oliver|arthur|thomas|alex|fred|aaron|gordon|lee|rishi|rohan|prabhat|madhur|ravi|hemant|kunal|amit|arjun|vikram|ryan|guy|chris|eric|brian|adam|matthew|joey|justin|kevin|russell|steven|andrew|steffan|roger|william|liam|connor)\\b",
        Pattern.CASE_INSENSITIVE
    )

    init {
        tts = TextToSpeech(context.applicationContext, this)
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        ready = true
        tts?.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = complete(utteranceId)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = complete(utteranceId)

            override fun onError(utteranceId: String?, errorCode: Int) = complete(utteranceId)
        })
        mainHandler.post(onReady)
    }

    private fun complete(utteranceId: String?) {
        abandonFocus()
        val cb = if (utteranceId != null) callbacks.remove(utteranceId) else null
        if (cb != null) {
            mainHandler.post(cb)
        }
    }

    private fun requestFocus() {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .build()
        focusRequest = req
        audioManager.requestAudioFocus(req)
    }

    private fun abandonFocus() {
        focusRequest?.let {
            audioManager.abandonAudioFocusRequest(it)
            focusRequest = null
        }
    }

    fun getAvailableVoices(): List<Voice> {
        if (!ready) return emptyList()
        val all = tts?.voices ?: return emptyList()
        return all.filter { v ->
            val lang = v.locale.language.lowercase(Locale.ROOT)
            lang == "en" || lang == "hi"
        }.sortedByDescending { v ->
            var score = 0
            val country = v.locale.country.uppercase(Locale.ROOT)
            if (v.locale.language == "hi" || country == "IN" || country == "GB") score += 2
            if (isMaleName(v.name)) score += 4
            if (isFemaleName(v.name)) score -= 4
            if (!v.isNetworkConnectionRequired) score += 1
            score
        }
    }

    fun formatVoiceLabel(voice: Voice): String {
        val tag = when {
            isFemaleName(voice.name) -> " (F)"
            isMaleName(voice.name) -> " (M)"
            else -> ""
        }
        val cleanName = voice.name.take(22)
        return "$cleanName [${voice.locale.toLanguageTag()}]$tag"
    }

    private fun isMaleName(name: String): Boolean =
        malePattern.matcher(name).find() && !femalePattern.matcher(name).find()

    private fun isFemaleName(name: String): Boolean =
        femalePattern.matcher(name).find()

    private fun pickMaleVoice(targetIsHindi: Boolean): Pair<Voice?, Boolean> {
        val voices = tts?.voices?.toList().orEmpty()
        if (voices.isEmpty()) return null to false

        val savedName = JarvisPrefs.getVoiceName(context)
        if (savedName != JarvisPrefs.DEFAULT_VOICE) {
            val saved = voices.find { it.name == savedName }
            if (saved != null) return saved to isMaleName(saved.name)
        }

        val langVoices = voices.filter { v ->
            if (targetIsHindi) v.locale.language == "hi"
            else v.locale.language == "en"
        }.sortedByDescending { v ->
            val country = v.locale.country.uppercase(Locale.ROOT)
            when {
                targetIsHindi && country == "IN" -> 4
                !targetIsHindi && country == "GB" -> 4
                !targetIsHindi && country == "IN" -> 3
                else -> 1
            }
        }

        val maleLang = langVoices.firstOrNull { isMaleName(it.name) }
        if (maleLang != null) return maleLang to true

        val nonFemaleLang = langVoices.firstOrNull { !isFemaleName(it.name) }
        if (nonFemaleLang != null) return nonFemaleLang to false

        if (langVoices.isNotEmpty()) return langVoices.first() to false

        val anyMale = voices.firstOrNull { isMaleName(it.name) }
        if (anyMale != null) return anyMale to true

        return voices.firstOrNull() to false
    }

    fun speak(text: String, onDone: () -> Unit = {}) {
        val engine = tts
        if (!ready || engine == null || text.isBlank()) {
            mainHandler.post(onDone)
            return
        }

        val isHindi = WakeWordMatcher.containsDevanagari(text)
        val (voice, confirmedMale) = pickMaleVoice(isHindi)

        if (voice != null) {
            engine.voice = voice
            engine.language = voice.locale
        } else {
            engine.language = if (isHindi) Locale("hi", "IN") else Locale("en", "IN")
        }

        engine.setSpeechRate(0.98f)
        // Lower pitch noticeably when falling back to an unlabeled/neutral voice so it sounds male
        engine.setPitch(if (confirmedMale) 0.90f else 0.72f)

        val id = UUID.randomUUID().toString()
        callbacks[id] = onDone
        requestFocus()
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        if (result == TextToSpeech.ERROR) {
            callbacks.remove(id)
            abandonFocus()
            mainHandler.post(onDone)
        }
    }

    fun stop() {
        tts?.stop()
        abandonFocus()
        callbacks.clear()
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
        ready = false
    }
}
