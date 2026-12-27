package com.jarvis.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

class JarvisVoiceService : Service() {

    companion object {
        const val CHANNEL_ID = "jarvis_voice_channel"
        const val REPLY_CHANNEL_ID = "jarvis_reply_channel"
        const val NOTIF_ID = 1001
        const val REPLY_NOTIF_ID = 1002

        const val ACTION_START_WAKE = "com.jarvis.assistant.ACTION_START_WAKE"
        const val ACTION_ASK_NOW = "com.jarvis.assistant.ACTION_ASK_NOW"
        const val ACTION_SEND_TEXT = "com.jarvis.assistant.ACTION_SEND_TEXT"
        const val ACTION_STOP = "com.jarvis.assistant.ACTION_STOP"
        const val ACTION_TEST_VOICE = "com.jarvis.assistant.ACTION_TEST_VOICE"
        const val ACTION_UPDATE_LANG = "com.jarvis.assistant.ACTION_UPDATE_LANG"
        const val EXTRA_TEXT = "extra_text"

        fun createChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val listenerChannel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.channel_desc)
                setShowBadge(false)
            }
            val replyChannel = NotificationChannel(
                REPLY_CHANNEL_ID,
                context.getString(R.string.reply_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.reply_channel_desc)
            }
            nm.createNotificationChannel(listenerChannel)
            nm.createNotificationChannel(replyChannel)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var apiClient: JarvisApiClient
    private lateinit var tts: MaleTtsManager
    private var speechRecognizer: SpeechRecognizer? = null
    private var toneGenerator: ToneGenerator? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var wakeLoopActive = false
    private var startedForeground = false
    private var awake = false
    private var listening = false
    private var thinking = false
    private var speaking = false
    private var networkErrors = 0
    private var lastHandledText = ""
    private var lastHandledTime = 0L

    private val restartRunnable = Runnable {
        if (wakeLoopActive && !thinking && !speaking && !listening) {
            startListeningInternal()
        }
    }

    private val awakeTimeoutRunnable = Runnable {
        awake = false
        if (wakeLoopActive && !thinking && !speaking) {
            setUi(OrbMode.WAITING, status = "Listening for \"Jarvis\"...")
            updateNotification("Listening for \"Jarvis\"...")
        } else if (!thinking && !speaking) {
            setUi(OrbMode.IDLE, status = "Ready.")
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannels(this)
        apiClient = JarvisApiClient { JarvisPrefs.getApiUrl(this) }
        tts = MaleTtsManager(this)
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 65)
        } catch (_: Exception) {
            toneGenerator = null
        }

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Jarvis::WakeWordLock")?.apply {
            setReferenceCounted(false)
        }

        val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (!hasMic) {
            JarvisPrefs.setWakeEnabled(this, false)
            JarvisState.update {
                it.copy(
                    mode = OrbMode.IDLE,
                    status = "Microphone permission required. Tap orb to allow.",
                    isError = true,
                    serviceRunning = false
                )
            }
            stopSelf()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                buildForegroundNotification("Starting JARVIS..."),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIF_ID, buildForegroundNotification("Starting JARVIS..."))
        }

        startedForeground = true
        JarvisState.update { it.copy(serviceRunning = true) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startedForeground) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> {
                stopServiceCleanly()
                return START_NOT_STICKY
            }
            ACTION_ASK_NOW -> {
                wakeLoopActive = JarvisPrefs.isWakeEnabled(this)
                if (speaking) {
                    tts.stop()
                    speaking = false
                }
                armAwake(10000L)
                restartListeningNow()
            }
            ACTION_SEND_TEXT -> {
                val text = intent.getStringExtra(EXTRA_TEXT).orEmpty().trim()
                if (text.isNotEmpty()) {
                    wakeLoopActive = JarvisPrefs.isWakeEnabled(this)
                    handleCommand(text)
                }
            }
            ACTION_TEST_VOICE -> {
                val sample = if (JarvisPrefs.getLang(this) == "hi-IN") {
                    "जी सर, यह मेरी आवाज़ है।"
                } else {
                    "Yes sir, this is my voice."
                }
                speakText(sample)
            }
            ACTION_UPDATE_LANG -> {
                if (wakeLoopActive || listening) {
                    restartListeningNow()
                }
            }
            else -> {
                wakeLoopActive = true
                JarvisPrefs.setWakeEnabled(this, true)
                acquireWakeLock()
                networkErrors = 0
                setUi(OrbMode.WAITING, status = "Listening for \"Jarvis\"...")
                updateNotification("Listening for \"Jarvis\"...")
                scheduleRestart(250L)
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(12 * 60 * 60 * 1000L)
            }
        } catch (_: Exception) {}
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {}
    }

    private fun setUi(
        mode: OrbMode,
        transcript: String? = null,
        reply: String? = null,
        status: String? = null,
        isError: Boolean = false
    ) {
        JarvisState.update { cur ->
            cur.copy(
                mode = mode,
                transcript = transcript ?: cur.transcript,
                reply = reply ?: cur.reply,
                status = status ?: cur.status,
                isError = isError,
                serviceRunning = wakeLoopActive
            )
        }
    }

    private fun armAwake(ms: Long) {
        mainHandler.removeCallbacks(awakeTimeoutRunnable)
        awake = true
        mainHandler.postDelayed(awakeTimeoutRunnable, ms)
    }

    private fun clearAwake() {
        mainHandler.removeCallbacks(awakeTimeoutRunnable)
        awake = false
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        if (!wakeLoopActive || thinking || speaking) return
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun restartListeningNow() {
        mainHandler.removeCallbacks(restartRunnable)
        destroyRecognizer()
        listening = false
        startListeningInternal()
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setUi(
                OrbMode.IDLE,
                status = "Speech recognition unavailable on this device (install Google app).",
                isError = true
            )
            return null
        }
        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(recognitionListener)
            }
        }
        return speechRecognizer
    }

    private fun destroyRecognizer() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {}
        speechRecognizer = null
        listening = false
    }

    private fun startListeningInternal() {
        mainHandler.post {
            if (thinking || speaking) return@post
            val sr = ensureRecognizer() ?: return@post
            val lang = JarvisPrefs.getLang(this)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            try {
                sr.startListening(intent)
                listening = true
                if (awake) {
                    setUi(OrbMode.LISTENING, status = "Listening for your command...")
                    updateNotification("Listening for your command...")
                } else {
                    setUi(OrbMode.WAITING, status = "Listening for \"Jarvis\"...")
                }
            } catch (e: Exception) {
                listening = false
                destroyRecognizer()
                if (wakeLoopActive) {
                    scheduleRestart(800L)
                } else {
                    setUi(OrbMode.IDLE, status = "Mic error: ${e.message}", isError = true)
                }
            }
        }
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            listening = true
            networkErrors = 0
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            listening = false
        }

        override fun onError(error: Int) {
            listening = false
            if (thinking || speaking) return

            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    wakeLoopActive = false
                    JarvisPrefs.setWakeEnabled(this@JarvisVoiceService, false)
                    setUi(
                        OrbMode.IDLE,
                        status = "Microphone permission denied. Allow mic access in Settings.",
                        isError = true
                    )
                    stopServiceCleanly()
                    return
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    destroyRecognizer()
                    scheduleRestart(900L)
                }
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                    networkErrors++
                    val backoff = (1500L * networkErrors.coerceAtMost(4))
                    if (wakeLoopActive) {
                        setUi(OrbMode.WAITING, status = "Network issue — retrying in ${backoff / 1000}s...")
                        scheduleRestart(backoff)
                    } else {
                        setUi(OrbMode.IDLE, status = "Network error during speech recognition.", isError = true)
                    }
                }
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    if (wakeLoopActive) scheduleRestart(300L)
                    else if (!awake) setUi(OrbMode.IDLE, status = "Ready.")
                }
                else -> {
                    if (wakeLoopActive) scheduleRestart(600L)
                    else setUi(OrbMode.IDLE, status = "Ready.")
                }
            }
        }

        override fun onResults(results: Bundle?) {
            listening = false
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val best = matches.firstOrNull { WakeWordMatcher.matchWakeWord(it) != null }
                ?: matches.firstOrNull().orEmpty()
            handleRecognizedText(best.trim())
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val text = matches.firstOrNull().orEmpty().trim()
            if (text.isEmpty()) return
            if (awake) {
                setUi(OrbMode.LISTENING, transcript = text)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun handleRecognizedText(text: String) {
        if (text.isEmpty()) {
            if (wakeLoopActive) scheduleRestart(300L)
            return
        }

        // Prevent duplicate processing on rapid recognizer callbacks
        val now = System.currentTimeMillis()
        if (text.equals(lastHandledText, ignoreCase = true) && now - lastHandledTime < 1200L) {
            if (wakeLoopActive) scheduleRestart(350L)
            return
        }
        lastHandledText = text
        lastHandledTime = now

        if (WakeWordMatcher.isStopCommand(text)) {
            clearAwake()
            tts.stop()
            speaking = false
            setUi(
                if (wakeLoopActive) OrbMode.WAITING else OrbMode.IDLE,
                reply = "",
                status = "Silenced."
            )
            if (wakeLoopActive) scheduleRestart(500L)
            return
        }

        val wakeCmd = WakeWordMatcher.matchWakeWord(text)
        if (wakeCmd != null) {
            playWakeChime()
            if (wakeCmd.isNotEmpty()) {
                clearAwake()
                handleCommand(wakeCmd)
            } else {
                val ack = if (JarvisPrefs.getLang(this) == "hi-IN") "जी सर?" else "Yes, sir?"
                armAwake(10000L)
                setUi(OrbMode.SPEAKING, transcript = text, reply = ack, status = "Listening for your command...")
                speakText(ack) {
                    if (awake) {
                        restartListeningNow()
                    } else if (wakeLoopActive) {
                        scheduleRestart(300L)
                    }
                }
            }
            return
        }

        if (awake) {
            clearAwake()
            handleCommand(text)
            return
        }

        // Passive wake-word mode: ignore speech without "Jarvis"
        if (wakeLoopActive) {
            scheduleRestart(280L)
        }
    }

    private fun playWakeChime() {
        try {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_ACK, 120)
        } catch (_: Exception) {}
    }

    private fun handleCommand(command: String) {
        val clean = command.trim()
        if (clean.isEmpty()) return

        if (WakeWordMatcher.isStopCommand(clean)) {
            clearAwake()
            tts.stop()
            speaking = false
            setUi(
                if (wakeLoopActive) OrbMode.WAITING else OrbMode.IDLE,
                transcript = clean,
                reply = "",
                status = "Silenced."
            )
            if (wakeLoopActive) scheduleRestart(400L)
            return
        }

        mainHandler.removeCallbacks(restartRunnable)
        destroyRecognizer()
        thinking = true
        setUi(OrbMode.THINKING, transcript = clean, status = "Thinking...")
        updateNotification("Thinking...")

        apiClient.send(
            message = clean,
            onSuccess = { reply ->
                mainHandler.post {
                    thinking = false
                    postReplyNotification(clean, reply)
                    setUi(
                        OrbMode.SPEAKING,
                        transcript = clean,
                        reply = reply,
                        status = if (wakeLoopActive) "Listening for \"Jarvis\"..." else "Ready."
                    )
                    updateNotification(if (wakeLoopActive) "Listening for \"Jarvis\"..." else "Ready.")
                    speakText(reply)
                }
            },
            onError = { err ->
                mainHandler.post {
                    thinking = false
                    setUi(
                        if (wakeLoopActive) OrbMode.WAITING else OrbMode.IDLE,
                        transcript = clean,
                        reply = "Error: $err",
                        status = "Request failed.",
                        isError = true
                    )
                    updateNotification(if (wakeLoopActive) "Listening for \"Jarvis\"..." else "Error: $err")
                    if (wakeLoopActive) scheduleRestart(1200L)
                }
            }
        )
    }

    private fun speakText(text: String, onDone: (() -> Unit)? = null) {
        mainHandler.removeCallbacks(restartRunnable)
        destroyRecognizer()
        speaking = true
        setUi(OrbMode.SPEAKING)
        tts.speak(text) {
            speaking = false
            if (onDone != null) {
                onDone()
            } else if (wakeLoopActive && !thinking) {
                setUi(OrbMode.WAITING, status = "Listening for \"Jarvis\"...")
                scheduleRestart(400L)
            } else if (!thinking) {
                setUi(OrbMode.IDLE, status = "Ready.")
            }
        }
    }

    private fun buildForegroundNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val askIntent = PendingIntent.getService(
            this, 1,
            Intent(this, JarvisVoiceService::class.java).setAction(ACTION_ASK_NOW),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 2,
            Intent(this, JarvisVoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_jarvis_notif)
            .setContentTitle("J.A.R.V.I.S.")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "Ask now", askIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, buildForegroundNotification(text))
    }

    private fun postReplyNotification(question: String, reply: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val openIntent = PendingIntent.getActivity(
            this, 3,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, REPLY_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_jarvis_notif)
            .setContentTitle(question.take(48))
            .setContentText(reply)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reply))
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .build()
        nm.notify(REPLY_NOTIF_ID, notif)
    }

    private fun stopServiceCleanly() {
        wakeLoopActive = false
        clearAwake()
        JarvisPrefs.setWakeEnabled(this, false)
        mainHandler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        tts.stop()
        releaseWakeLock()
        JarvisState.update {
            it.copy(mode = OrbMode.IDLE, status = "Always-on listener stopped.", isError = false, serviceRunning = false)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        tts.shutdown()
        apiClient.shutdown()
        toneGenerator?.release()
        toneGenerator = null
        releaseWakeLock()
        JarvisState.update { it.copy(serviceRunning = false, mode = OrbMode.IDLE) }
        super.onDestroy()
    }
}
