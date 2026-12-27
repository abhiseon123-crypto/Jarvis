package com.jarvis.assistant

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

enum class OrbMode {
    IDLE,
    WAITING,
    LISTENING,
    THINKING,
    SPEAKING
}

data class JarvisUiSnapshot(
    val mode: OrbMode = OrbMode.IDLE,
    val transcript: String = "",
    val reply: String = "",
    val status: String = "Ready.",
    val isError: Boolean = false,
    val serviceRunning: Boolean = false
)

object JarvisState {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(JarvisUiSnapshot) -> Unit>()

    @Volatile
    var snapshot: JarvisUiSnapshot = JarvisUiSnapshot()
        private set

    fun addListener(listener: (JarvisUiSnapshot) -> Unit) {
        listeners.add(listener)
        val current = snapshot
        mainHandler.post { listener(current) }
    }

    fun removeListener(listener: (JarvisUiSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    fun update(transform: (JarvisUiSnapshot) -> JarvisUiSnapshot) {
        val next = transform(snapshot)
        snapshot = next
        mainHandler.post {
            for (listener in listeners) {
                listener(next)
            }
        }
    }
}
