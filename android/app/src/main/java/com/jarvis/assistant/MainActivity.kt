package com.jarvis.assistant

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.tts.Voice
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var orbContainer: FrameLayout
    private lateinit var orbLabel: TextView
    private lateinit var wakeToggleButton: Button
    private lateinit var langSpinner: Spinner
    private lateinit var voiceSpinner: Spinner
    private lateinit var transcriptText: TextView
    private lateinit var replyText: TextView
    private lateinit var statusText: TextView
    private lateinit var commandInput: EditText
    private lateinit var sendButton: Button
    private lateinit var batteryButton: Button

    private var previewTts: MaleTtsManager? = null
    private lateinit var directApiClient: JarvisApiClient
    private var voices: List<Voice> = emptyList()
    private var ignoreLangEvent = true
    private var ignoreVoiceEvent = true
    private var pendingServiceAction: String? = null
    private var orbAnimator: ObjectAnimator? = null
    private var currentMode: OrbMode? = null

    private val langOptions = listOf(
        "en-IN" to "EN / Hinglish (en-IN)",
        "hi-IN" to "हिन्दी / Hinglish (hi-IN)",
        "en-US" to "English (en-US)"
    )

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micGranted) {
            val action = pendingServiceAction ?: JarvisVoiceService.ACTION_START_WAKE
            pendingServiceAction = null
            sendServiceAction(action)
        } else {
            pendingServiceAction = null
            statusText.text = "Microphone permission is required for voice wake word."
            statusText.setTextColor(ContextCompat.getColor(this, R.color.error_text))
        }
    }

    private val stateListener: (JarvisUiSnapshot) -> Unit = { snap ->
        renderSnapshot(snap)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        JarvisVoiceService.createChannels(this)

        orbContainer = findViewById(R.id.orbContainer)
        orbLabel = findViewById(R.id.orbLabel)
        wakeToggleButton = findViewById(R.id.wakeToggleButton)
        langSpinner = findViewById(R.id.langSpinner)
        voiceSpinner = findViewById(R.id.voiceSpinner)
        transcriptText = findViewById(R.id.transcriptText)
        replyText = findViewById(R.id.replyText)
        statusText = findViewById(R.id.statusText)
        commandInput = findViewById(R.id.commandInput)
        sendButton = findViewById(R.id.sendButton)
        batteryButton = findViewById(R.id.batteryButton)

        setupLanguageSpinner()
        setupVoiceSpinner()
        directApiClient = JarvisApiClient { JarvisPrefs.getApiUrl(this) }

        orbContainer.setOnClickListener {
            ensurePermissionsAndRun(JarvisVoiceService.ACTION_ASK_NOW)
        }

        wakeToggleButton.setOnClickListener {
            val running = JarvisState.snapshot.serviceRunning
            if (running) {
                sendServiceAction(JarvisVoiceService.ACTION_STOP)
            } else {
                ensurePermissionsAndRun(JarvisVoiceService.ACTION_START_WAKE)
            }
        }

        sendButton.setOnClickListener { submitTypedCommand() }
        commandInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitTypedCommand()
                true
            } else {
                false
            }
        }

        batteryButton.setOnClickListener { openBatteryOptimizationSettings() }

        if (intent?.getBooleanExtra("auto_resume_wake", false) == true) {
            ensurePermissionsAndRun(JarvisVoiceService.ACTION_START_WAKE)
        }
    }

    override fun onStart() {
        super.onStart()
        JarvisState.addListener(stateListener)
    }

    override fun onStop() {
        JarvisState.removeListener(stateListener)
        super.onStop()
    }

    override fun onDestroy() {
        orbAnimator?.cancel()
        directApiClient.shutdown()
        previewTts?.shutdown()
        previewTts = null
        super.onDestroy()
    }

    private fun setupLanguageSpinner() {
        val labels = langOptions.map { it.second }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        langSpinner.adapter = adapter
        val saved = JarvisPrefs.getLang(this)
        val idx = langOptions.indexOfFirst { it.first == saved }.coerceAtLeast(0)
        ignoreLangEvent = true
        langSpinner.setSelection(idx)
        langSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (ignoreLangEvent) {
                    ignoreLangEvent = false
                    return
                }
                val code = langOptions[position].first
                JarvisPrefs.setLang(this@MainActivity, code)
                if (JarvisState.snapshot.serviceRunning) {
                    sendServiceAction(JarvisVoiceService.ACTION_UPDATE_LANG)
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun setupVoiceSpinner() {
        voiceSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            listOf("Voice: Auto (Male)")
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

        previewTts = MaleTtsManager(this) {
            val mgr = previewTts ?: return@MaleTtsManager
            voices = mgr.getAvailableVoices()
            val labels = mutableListOf("Voice: Auto (Male)")
            labels.addAll(voices.map { mgr.formatVoiceLabel(it) })

            val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            ignoreVoiceEvent = true
            voiceSpinner.adapter = adapter

            val savedName = JarvisPrefs.getVoiceName(this)
            val savedIdx = if (savedName == JarvisPrefs.DEFAULT_VOICE) {
                0
            } else {
                val found = voices.indexOfFirst { it.name == savedName }
                if (found >= 0) found + 1 else 0
            }
            voiceSpinner.setSelection(savedIdx)
            voiceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (ignoreVoiceEvent) {
                        ignoreVoiceEvent = false
                        return
                    }
                    val chosen = if (position == 0) JarvisPrefs.DEFAULT_VOICE else voices[position - 1].name
                    JarvisPrefs.setVoiceName(this@MainActivity, chosen)
                    if (JarvisState.snapshot.serviceRunning) {
                        sendServiceAction(JarvisVoiceService.ACTION_TEST_VOICE)
                    } else {
                        val sample = if (JarvisPrefs.getLang(this@MainActivity) == "hi-IN") {
                            "जी सर, यह मेरी आवाज़ है।"
                        } else {
                            "Yes sir, this is my voice."
                        }
                        previewTts?.speak(sample)
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
    }

    private fun submitTypedCommand() {
        val text = commandInput.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        commandInput.setText("")

        if (JarvisState.snapshot.serviceRunning) {
            sendServiceAction(JarvisVoiceService.ACTION_SEND_TEXT, text)
            return
        }

        if (WakeWordMatcher.isStopCommand(text)) {
            previewTts?.stop()
            JarvisState.update { it.copy(mode = OrbMode.IDLE, transcript = text, reply = "", status = "Silenced.", isError = false) }
            return
        }

        JarvisState.update { it.copy(mode = OrbMode.THINKING, transcript = text, status = "Thinking...", isError = false) }
        directApiClient.send(
            message = text,
            onSuccess = { reply ->
                JarvisState.update { it.copy(mode = OrbMode.SPEAKING, transcript = text, reply = reply, status = "Ready.", isError = false) }
                previewTts?.speak(reply) {
                    if (!JarvisState.snapshot.serviceRunning) {
                        JarvisState.update { it.copy(mode = OrbMode.IDLE, status = "Ready.") }
                    }
                }
            },
            onError = { err ->
                JarvisState.update { it.copy(mode = OrbMode.IDLE, transcript = text, reply = "Error: $err", status = "Request failed.", isError = true) }
            }
        )
    }

    private fun ensurePermissionsAndRun(action: String, extraText: String? = null) {
        val needsMic = action == JarvisVoiceService.ACTION_START_WAKE ||
            action == JarvisVoiceService.ACTION_ASK_NOW

        val toRequest = mutableListOf<String>()
        if (needsMic && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toRequest.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            toRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (toRequest.isNotEmpty() && needsMic) {
            pendingServiceAction = action
            permissionLauncher.launch(toRequest.toTypedArray())
            return
        }

        if (toRequest.isNotEmpty() && action == JarvisVoiceService.ACTION_SEND_TEXT) {
            // Still send typed command immediately without blocking on notification permission
            sendServiceAction(action, extraText)
            return
        }

        sendServiceAction(action, extraText)
    }

    private fun sendServiceAction(action: String, extraText: String? = null) {
        val intent = Intent(this, JarvisVoiceService::class.java).setAction(action)
        if (extraText != null) {
            intent.putExtra(JarvisVoiceService.EXTRA_TEXT, extraText)
        }
        if (action == JarvisVoiceService.ACTION_STOP) {
            startService(intent)
        } else {
            ContextCompat.startForegroundService(this, intent)
        }
    }

    private fun openBatteryOptimizationSettings() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null && !pm.isIgnoringBatteryOptimizations(packageName)) {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } else {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: Exception) {}
        }
    }

    private fun renderSnapshot(snap: JarvisUiSnapshot) {
        transcriptText.text = snap.transcript
        replyText.text = snap.reply
        replyText.setTextColor(
            ContextCompat.getColor(
                this,
                if (snap.reply.startsWith("Error:")) R.color.error_text else R.color.cyan_reply
            )
        )
        statusText.text = snap.status
        statusText.setTextColor(
            ContextCompat.getColor(
                this,
                if (snap.isError) R.color.error_text else R.color.cyan_soft
            )
        )

        wakeToggleButton.text = if (snap.serviceRunning) {
            "Always-On Wake Word: ON"
        } else {
            "Always-On Wake Word: OFF"
        }
        wakeToggleButton.setTextColor(
            ContextCompat.getColor(this, if (snap.serviceRunning) R.color.cyan else R.color.cyan_soft)
        )

        if (currentMode != snap.mode) {
            currentMode = snap.mode
            updateOrbVisual(snap.mode)
        }
    }

    private fun updateOrbVisual(mode: OrbMode) {
        orbAnimator?.cancel()
        orbContainer.rotation = 0f
        orbContainer.scaleX = 1f
        orbContainer.scaleY = 1f

        when (mode) {
            OrbMode.IDLE -> {
                orbContainer.setBackgroundResource(R.drawable.bg_orb_idle)
                orbLabel.setText(R.string.orb_idle)
                orbAnimator = ObjectAnimator.ofFloat(orbContainer, "scaleX", 1f, 1.04f).apply {
                    duration = 1200
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    addUpdateListener { orbContainer.scaleY = it.animatedValue as Float }
                    start()
                }
            }
            OrbMode.WAITING -> {
                orbContainer.setBackgroundResource(R.drawable.bg_orb_waiting)
                orbLabel.setText(R.string.orb_waiting)
                orbAnimator = ObjectAnimator.ofFloat(orbContainer, "alpha", 0.85f, 1f).apply {
                    duration = 1600
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    start()
                }
            }
            OrbMode.LISTENING -> {
                orbContainer.setBackgroundResource(R.drawable.bg_orb_listening)
                orbLabel.setText(R.string.orb_listening)
                orbAnimator = ObjectAnimator.ofFloat(orbContainer, "scaleX", 0.96f, 1.08f).apply {
                    duration = 420
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    addUpdateListener { orbContainer.scaleY = it.animatedValue as Float }
                    start()
                }
            }
            OrbMode.THINKING -> {
                orbContainer.setBackgroundResource(R.drawable.bg_orb_idle)
                orbLabel.setText(R.string.orb_thinking)
                orbAnimator = ObjectAnimator.ofFloat(orbContainer, "rotation", 0f, 360f).apply {
                    duration = 900
                    repeatCount = ValueAnimator.INFINITE
                    start()
                }
            }
            OrbMode.SPEAKING -> {
                orbContainer.setBackgroundResource(R.drawable.bg_orb_speaking)
                orbLabel.setText(R.string.orb_speaking)
                orbAnimator = ObjectAnimator.ofFloat(orbContainer, "scaleX", 1.0f, 1.09f).apply {
                    duration = 500
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    addUpdateListener { orbContainer.scaleY = it.animatedValue as Float }
                    start()
                }
            }
        }
        orbContainer.alpha = 1f
    }
}
