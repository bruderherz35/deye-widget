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
        Updater.cancel(ctx)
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
        val s = Updater.fetch(ctx)
        Updater.save(ctx, s)
        Updater.pushToWidgets(ctx, s)
        return Result.success()
    }
}
