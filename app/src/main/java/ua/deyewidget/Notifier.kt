package ua.deyewidget

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color

/** Sends "power is off / power is back" notifications. */
object Notifier {
    private const val CHANNEL = "grid_status"

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        val ch = NotificationChannel(CHANNEL, "Світло (мережа)", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Сповіщення, коли світло зникає або з'являється"
            // The melody is played by the app itself so that it can be changed any time.
            setSound(null, null)
            enableVibration(true)
            enableLights(true)
            lightColor = Color.YELLOW
        }
        nm.createNotificationChannel(ch)
    }

    fun formatDuration(ms: Long): String {
        val min = ms / 60000
        val h = min / 60
        val m = min % 60
        return when {
            h > 0 && m > 0 -> "$h год $m хв"
            h > 0 -> "$h год"
            else -> "$m хв"
        }
    }

    fun gridChanged(ctx: Context, nowOff: Boolean, s: Snapshot, sinceMs: Long) {
        val pr = Updater.prefs(ctx)
        if (!pr.getBoolean("notifyEnabled", true)) return
        ensureChannel(ctx)
        val title: String
        val text: String
        if (nowOff) {
            title = "⚡ Світло зникло"
            val bat = s.soc?.let { "Будинок живиться від батареї, заряд ${it.toInt()}%." } ?: "Будинок живиться від батареї."
            text = if (sinceMs > 0) "$bat Світло було ${formatDuration(sinceMs)}." else bat
        } else {
            title = "💡 Світло з'явилося!"
            val bat = s.soc?.let { " Заряд батареї ${it.toInt()}%." } ?: ""
            text = (if (sinceMs > 0) "Світла не було ${formatDuration(sinceMs)}." else "Мережа знову є.") + bat
        }
        val open = PendingIntent.getActivity(
            ctx, 1, Intent(ctx, SettingsActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setColor(if (nowOff) Color.rgb(212, 48, 60) else Color.rgb(38, 140, 50))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            ctx.getSystemService(NotificationManager::class.java).notify(if (nowOff) 10 else 11, n)
        } catch (_: SecurityException) {
        }
        val key = if (nowOff) pr.getString("soundOff", Sounds.SAD[0].key)!! else pr.getString("soundOn", Sounds.HAPPY[0].key)!!
        Sounds.play(ctx, key, pr.getBoolean("soundLoud", false), block = true)
    }
}
