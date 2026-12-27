package com.jarvis.assistant

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        if (!JarvisPrefs.isWakeEnabled(context)) return

        JarvisVoiceService.createChannels(context)

        // Android 14+ (API 34+) blocks starting a microphone foreground service directly from BOOT_COMPLETED.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val openIntent = PendingIntent.getActivity(
                context,
                10,
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra("auto_resume_wake", true)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, JarvisVoiceService.REPLY_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_jarvis_notif)
                .setContentTitle("Resume J.A.R.V.I.S.")
                .setContentText("Tap to reactivate hands-free \"Jarvis\" wake word after reboot.")
                .setContentIntent(openIntent)
                .setAutoCancel(true)
                .build()
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.notify(2001, notif)
        } else {
            val serviceIntent = Intent(context, JarvisVoiceService::class.java)
                .setAction(JarvisVoiceService.ACTION_START_WAKE)
            ContextCompat.startForegroundService(context, serviceIntent)
        }
    }
}
