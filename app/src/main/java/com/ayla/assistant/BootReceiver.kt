package com.ayla.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

// Android will not let a microphone foreground service start from boot,
// so after a restart we remind sir with one tap to turn Hey AYLA back on.
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val wakeOn = context.getSharedPreferences("ayla", Context.MODE_PRIVATE)
            .getBoolean("wake_on", false)
        if (!wakeOn) return
        val channelId = "ayla_wake"
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(channelId, "AYLA Hey AYLA", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            context, 73,
            Intent(context, MainActivity::class.java)
                .putExtra("start_wake", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(context, channelId)
            .setContentTitle(Lang.pick(context, "Hey AYLA আবার চালু করো sir", "Turn Hey AYLA back on, sir"))
            .setContentText(Lang.pick(context, "Phone restart হয়েছে, চালু করতে tap করো", "Phone restarted, tap to start"))
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try { manager.notify(89, n) } catch (e: Exception) { }
    }
}
