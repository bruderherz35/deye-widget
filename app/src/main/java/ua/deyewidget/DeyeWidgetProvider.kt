package ua.deyewidget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.work.Worker
import androidx.work.WorkerParameters

class DeyeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        Updater.pushToWidgets(ctx, Updater.cached(ctx))
        Updater.schedulePeriodic(ctx)
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, options: Bundle) {
        Updater.pushToWidgets(ctx, Updater.cached(ctx))
    }

    override fun onDisabled(ctx: Context) {
        // Keep checking in the background if power notifications are on.
        if (!Updater.prefs(ctx).getBoolean("notifyEnabled", true)) Updater.cancel(ctx)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action == Updater.ACTION_REFRESH) {
            Updater.pushToWidgets(ctx, Updater.cached(ctx), refreshing = true)
            Updater.refreshNow(ctx)
        }
    }
}

class UpdateWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val ctx = applicationContext
        try {
            val s = Updater.fetch(ctx)
            Updater.save(ctx, s)
            Updater.pushToWidgets(ctx, s)
            if (s.error == null) {
                val st = when (s.offGrid) { true -> "світла немає"; false -> "світло є"; null -> "стан мережі невідомий" }
                Updater.log(ctx, "перевірка: $st (${Updater.prefs(ctx).getString("gridDiag", "")})")
                checkGrid(ctx, s)
            } else {
                Updater.log(ctx, "помилка: ${s.error}")
            }
        } finally {
            Updater.scheduleNext(ctx)
        }
        return Result.success()
    }

    /** Remembers the grid state and notifies when it changes. */
    private fun checkGrid(ctx: Context, s: Snapshot) {
        val off = s.offGrid ?: return
        val pr = Updater.prefs(ctx)
        val now = System.currentTimeMillis()
        val prev = pr.getString("gridState", "")
        val newState = if (off) "off" else "on"
        if (prev == newState) return
        val since = pr.getLong("gridSince", 0L)
        pr.edit().putString("gridState", newState).putLong("gridSince", now).apply()
        if (prev.isNullOrEmpty()) return  // first reading: just remember it
        Updater.log(ctx, if (off) "🔔 сповіщення: світло зникло" else "🔔 сповіщення: світло з'явилося")
        Notifier.gridChanged(ctx, off, s, if (since > 0) now - since else 0L)
    }
}
