package ua.deyewidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.abs

object Updater {
    const val ACTION_REFRESH = "ua.deyewidget.REFRESH"
    private const val TOKEN_MAX_AGE = 30L * 24 * 3600 * 1000

    fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences("deye", Context.MODE_PRIVATE)

    fun cached(ctx: Context): Snapshot = Snapshot.fromJson(prefs(ctx).getString("snap", null))

    fun save(ctx: Context, s: Snapshot) {
        prefs(ctx).edit().putString("snap", s.toJson().toString()).apply()
    }

    private data class Kind(val cls: Class<*>, val compact: CompactRenderer.Kind?, val defW: Int, val defH: Int, val layout: Int)

    private val KINDS = listOf(
        Kind(DeyeWidgetProvider::class.java, null, 0, 0, R.layout.widget),
        Kind(MiniWidgetProvider::class.java, CompactRenderer.Kind.MINI, 72, 92, R.layout.widget_mini),
        Kind(Wide2WidgetProvider::class.java, CompactRenderer.Kind.WIDE2, 160, 92, R.layout.widget_wide),
        Kind(Wide3WidgetProvider::class.java, CompactRenderer.Kind.WIDE3, 250, 92, R.layout.widget_wide),
    )

    // ---------- which app opens on tap ----------

    /** Launchable apps: package to label, sorted by label. */
    fun launchableApps(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    /** Finds the official Deye Cloud app, if installed. */
    fun detectDeyeApp(ctx: Context): String? =
        launchableApps(ctx).firstOrNull { (pkg, label) ->
            pkg != ctx.packageName && (label.contains("deye", true) || pkg.contains("deye", true))
        }?.first

    /** Package that opens on tap: chosen in settings, else Deye Cloud, else this app. */
    fun openPackage(ctx: Context): String {
        val chosen = prefs(ctx).getString("openPkg", "") ?: ""
        if (chosen.isNotEmpty()) return chosen
        return detectDeyeApp(ctx) ?: ctx.packageName
    }

    fun appLabel(ctx: Context, pkg: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun openPendingIntent(ctx: Context): PendingIntent {
        val pkg = openPackage(ctx)
        val launch = (if (pkg == ctx.packageName) null else ctx.packageManager.getLaunchIntentForPackage(pkg))
            ?: Intent(ctx, SettingsActivity::class.java)
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            ctx, 100, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun hasAnyWidget(ctx: Context): Boolean {
        val mgr = AppWidgetManager.getInstance(ctx)
        return KINDS.any { mgr.getAppWidgetIds(ComponentName(ctx, it.cls)).isNotEmpty() }
    }

    fun pushToWidgets(ctx: Context, s: Snapshot, refreshing: Boolean = false) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val gridSince = prefs(ctx).getLong("gridSince", 0L)
        val density = ctx.resources.displayMetrics.density
        val openPi = openPendingIntent(ctx)
        KINDS.forEachIndexed { index, kind ->
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, kind.cls))
            if (ids.isEmpty()) return@forEachIndexed
            val intent = Intent(ctx, kind.cls).setAction(ACTION_REFRESH)
            val pi = PendingIntent.getBroadcast(
                ctx, index, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            for (id in ids) {
                try {
                    val bmp = if (kind.compact == null) {
                        WidgetRenderer.render(s, refreshing)
                    } else {
                        val o = mgr.getAppWidgetOptions(id)
                        // Portrait size: min width x max height.
                        var wDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                        var hDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
                        if (wDp <= 0) wDp = kind.defW
                        if (hDp <= 0) hDp = kind.defH
                        var scale = density * 1.5f
                        val maxSide = maxOf(wDp, hDp) * scale
                        if (maxSide > 900f) scale *= 900f / maxSide
                        CompactRenderer.render(
                            kind.compact, s, refreshing,
                            (wDp * scale).toInt().coerceAtLeast(40), (hDp * scale).toInt().coerceAtLeast(40),
                            gridSince
                        )
                    }
                    val rv = RemoteViews(ctx.packageName, kind.layout)
                    rv.setImageViewBitmap(R.id.img, bmp)
                    rv.setOnClickPendingIntent(R.id.img, openPi)
                    rv.setOnClickPendingIntent(R.id.refresh, pi)
                    mgr.updateAppWidget(id, rv)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun netConstraints() =
        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedulePeriodic(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(15, TimeUnit.MINUTES)
            .setConstraints(netConstraints())
            .build()
        WorkManager.getInstance(ctx)
            .enqueueUniquePeriodicWork("deye_periodic", ExistingPeriodicWorkPolicy.KEEP, req)
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "deye_chain", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<UpdateWorker>()
                .setInitialDelay(intervalMin(ctx).toLong(), TimeUnit.MINUTES)
                .setConstraints(netConstraints()).build()
        )
    }

    fun refreshNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<UpdateWorker>().setConstraints(netConstraints()).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("deye_now", ExistingWorkPolicy.REPLACE, req)
    }

    /** Check interval in minutes chosen in settings (5, 10 or 15). */
    fun intervalMin(ctx: Context): Int = prefs(ctx).getInt("intervalMin", 5)

    /** Next check after the chosen interval; WorkManager's own periodic minimum is 15 min. */
    fun scheduleNext(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<UpdateWorker>()
            .setInitialDelay(intervalMin(ctx).toLong(), TimeUnit.MINUTES)
            .setConstraints(netConstraints())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("deye_chain", ExistingWorkPolicy.REPLACE, req)
    }

    fun cancel(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        wm.cancelUniqueWork("deye_periodic")
        wm.cancelUniqueWork("deye_chain")
    }

    /** Blocking: fetches fresh data from Deye Cloud. Never throws. */
    fun fetch(ctx: Context): Snapshot {
        val pr = prefs(ctx)
        val old = cached(ctx)
        val now = System.currentTimeMillis()
        if (pr.getString("appId", "").isNullOrEmpty() || pr.getString("pwHash", "").isNullOrEmpty()) {
            return old.copy(error = "Відкрийте додаток і введіть ключі", fetchTime = now)
        }
        return try {
            doFetch(pr, false)
        } catch (e: Exception) {
            try {
                doFetch(pr, true)
            } catch (e2: Exception) {
                old.copy(error = e2.message ?: e2.javaClass.simpleName, fetchTime = now)
            }
        }
    }

    private fun num(j: JSONObject, vararg keys: String): Double? {
        for (k in keys) {
            if (j.has(k) && !j.isNull(k)) {
                val v = j.optString(k).toDoubleOrNull()
                if (v != null) return v
            }
        }
        return null
    }

    private fun doFetch(pr: SharedPreferences, forceToken: Boolean): Snapshot {
        val now = System.currentTimeMillis()
        val base = (pr.getString("base", DeyeApi.DEFAULT_BASE) ?: DeyeApi.DEFAULT_BASE).trimEnd('/')
        var token = pr.getString("token", "") ?: ""
        if (forceToken || token.isEmpty() || now - pr.getLong("tokenTime", 0) > TOKEN_MAX_AGE) {
            token = DeyeApi.token(
                base,
                pr.getString("appId", "")!!.trim(),
                pr.getString("appSecret", "")!!.trim(),
                pr.getString("email", "")!!.trim(),
                pr.getString("pwHash", "")!!,
            )
            pr.edit().putString("token", token).putLong("tokenTime", now).apply()
        }
        var station = pr.getLong("stationId", 0L)
        if (station == 0L) {
            station = DeyeApi.firstStation(base, token)
            pr.edit().putLong("stationId", station).apply()
        }
        val d = DeyeApi.stationLatest(base, token, station)

        val pv = num(d, "generationPower") ?: 0.0
        val consumption = num(d, "consumptionPower") ?: 0.0
        val wire = num(d, "wirePower") ?: 0.0
        val purchase = num(d, "purchasePower") ?: 0.0
        val batteryP = num(d, "batteryPower") ?: 0.0
        val charge = num(d, "chargePower") ?: 0.0
        val discharge = num(d, "dischargePower") ?: 0.0
        val soc = num(d, "batterySOC", "batterySoc")
        var t = d.optLong("lastUpdateTime", 0L)
        if (t in 1..9_999_999_999L) t *= 1000

        val batDir = when {
            discharge > 1 -> 1
            charge > 1 -> -1
            batteryP > 1 -> 1
            batteryP < -1 -> -1
            else -> 0
        }
        val batAbs = maxOf(abs(batteryP), discharge, charge)
        val gridDir = when {
            purchase > 1 -> 1
            wire > 1 -> 1
            wire < -1 -> -1
            else -> 0
        }

        // Extra detail from the inverter itself: grid presence and UPS load.
        var offGrid: Boolean? = null
        var load = consumption
        var diag = ""
        try {
            var sn = pr.getString("inverterSn", "") ?: ""
            if (sn.isEmpty()) {
                sn = DeyeApi.findInverterSn(base, token, station) ?: ""
                if (sn.isNotEmpty()) pr.edit().putString("inverterSn", sn).apply()
            }
            if (sn.isEmpty()) {
                diag = "інвертор не знайдено у списку пристроїв"
            } else {
                val pts = DeyeApi.deviceLatest(base, token, sn)
                pr.edit().putString("lastPoints", JSONObject(pts as Map<*, *>).toString()).apply()
                val g = gridOff(pts)
                offGrid = g.first
                diag = if (pts.isEmpty()) "інвертор $sn не повернув даних" else g.second
                for ((k, v) in pts) {
                    val kl = k.lowercase()
                    val value = v.toDoubleOrNull() ?: continue
                    if ((kl.contains("ups") && kl.contains("power")) ||
                        (kl.contains("total") && kl.contains("load") && kl.contains("power"))
                    ) {
                        if (value > load) load = value
                    }
                }
            }
        } catch (e: Exception) {
            diag = "помилка даних інвертора: ${e.message}"
        }
        // Fallback: power flowing from/to the grid means the grid is definitely there.
        if (offGrid == null && (purchase > 20 || abs(wire) > 20)) {
            offGrid = false
            diag += "; за потоком мережі: світло є"
        }
        pr.edit().putString("gridDiag", diag).apply()

        return Snapshot(
            hasData = true,
            pv = pv,
            grid = maxOf(abs(wire), purchase),
            gridDir = if (offGrid == true) 0 else gridDir,
            battery = batAbs,
            batDir = batDir,
            soc = soc,
            load = load,
            offGrid = offGrid,
            dataTime = t,
            fetchTime = now,
            error = null,
        )
    }

    /** Looks at grid status / frequency / voltage measure points. Returns state (null if unknown) and a description. */
    private fun gridOff(pts: Map<String, String>): Pair<Boolean?, String> {
        val skip = listOf("gen", "ups", "load", "pv", "dc", "inverter", "out", "meter", "ct")
        fun ok(k: String) = skip.none { k.contains(it) }
        val entries = pts.entries.map { it.key.lowercase() to it }
        // 2) grid frequency
        val freqs = entries.filter { (k, _) -> k.contains("grid") && k.contains("freq") && ok(k) }
            .mapNotNull { (_, e) -> e.value.toDoubleOrNull()?.let { e.key to it } }
        if (freqs.isNotEmpty()) {
            val off = freqs.all { it.second < 5 }
            return off to freqs.joinToString { "${it.first}=${it.second}" }
        }
        // 3) grid voltage
        val volts = entries.filter { (k, _) -> k.contains("grid") && k.contains("volt") && ok(k) }
            .mapNotNull { (_, e) -> e.value.toDoubleOrNull()?.let { e.key to it } }
        if (volts.isNotEmpty()) {
            val off = volts.all { it.second < 50 }
            return off to volts.joinToString { "${it.first}=${it.second}" }
        }
        // 4) explicit status text (last resort)
        entries.firstOrNull { (k, _) -> k.contains("grid") && (k.contains("status") || k.contains("state")) && ok(k) }
            ?.let { (_, e) ->
                val v = e.value.lowercase()
                if (v.contains("off") || v.contains("disconnect") || v.contains("abnormal") || v == "0")
                    return true to "${e.key}=${e.value}"
                if (v.contains("on") || v.contains("connect") || v.contains("normal") || v == "1")
                    return false to "${e.key}=${e.value}"
            }
        val gridKeys = pts.keys.filter { it.lowercase().contains("grid") }
        return null to "немає частоти/напруги мережі серед ${pts.size} показників" +
            if (gridKeys.isNotEmpty()) " (є: ${gridKeys.take(6).joinToString()})" else ""
    }

    // ---------- journal ----------

    fun log(ctx: Context, msg: String) {
        val pr = prefs(ctx)
        val arr = try { org.json.JSONArray(pr.getString("journal", "[]")) } catch (e: Exception) { org.json.JSONArray() }
        val line = java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.US).format(java.util.Date()) + "  " + msg
        val out = org.json.JSONArray().put(line)
        for (i in 0 until minOf(arr.length(), 59)) out.put(arr.optString(i))
        pr.edit().putString("journal", out.toString()).apply()
    }

    fun journal(ctx: Context): String {
        val arr = try { org.json.JSONArray(prefs(ctx).getString("journal", "[]")) } catch (e: Exception) { org.json.JSONArray() }
        if (arr.length() == 0) return "Записів поки немає."
        return (0 until arr.length()).joinToString("\n") { arr.optString(it) }
    }
}
