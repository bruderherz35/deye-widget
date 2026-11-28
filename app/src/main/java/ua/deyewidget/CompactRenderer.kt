package ua.deyewidget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Small widgets (1x1, 2x1, 3x1). Everything is laid out from the real widget size. */
object CompactRenderer {
    private val BG = Color.rgb(226, 234, 242)
    private val BEZEL = Color.rgb(28, 28, 30)
    private val BRIGHT_GREEN = Color.rgb(70, 205, 70)
    private val TILE = Color.argb(170, 255, 255, 255)
    private val INK = Color.rgb(28, 30, 34)
    private val GREY = Color.rgb(120, 128, 138)
    private val GREEN = Color.rgb(46, 155, 62)
    private val RED = Color.rgb(212, 48, 60)
    private val AMBER = Color.rgb(224, 138, 20)
    private val TRACK = Color.argb(38, 0, 0, 0)

    enum class Kind { MINI, WIDE2, WIDE3 }

    fun render(kind: Kind, s: Snapshot, refreshing: Boolean, w: Int, h: Int, gridSince: Long): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (kind == Kind.MINI) {
            // Many launchers clip small widgets with big round corners (a 1x1 becomes a pill).
            // Draw a square that stays fully visible even then, centred, transparent around it.
            val side = safeSquare(w.toFloat(), h.toFloat())
            c.translate((w - side) / 2f, (h - side) / 2f)
            drawFramed(c, kind, s, refreshing, side, side, gridSince)
        } else {
            drawFramed(c, kind, s, refreshing, w.toFloat(), h.toFloat(), gridSince)
        }
        return bmp
    }

    /** Largest square that fits inside a w x h box whose corners may be rounded by up to half the short side. */
    private fun safeSquare(w: Float, h: Float): Float {
        val r = min(w, h) / 2f
        val hw = w / 2f
        val hh = h / 2f
        fun fits(side: Float): Boolean {
            val d = side / 2f
            if (d > hw || d > hh) return false
            val ex = d - (hw - r)
            val ey = d - (hh - r)
            if (ex <= 0f || ey <= 0f) return true
            return ex * ex + ey * ey <= r * r
        }
        var lo = 0f
        var hi = min(w, h)
        repeat(30) {
            val mid = (lo + hi) / 2f
            if (fits(mid)) lo = mid else hi = mid
        }
        return lo * 0.97f
    }

    private fun drawFramed(c: Canvas, kind: Kind, s: Snapshot, refreshing: Boolean, wf: Float, hf: Float, gridSince: Long) {
        val m = min(wf, hf)
        val bezel = m * 0.035f + 1f
        c.drawRoundRect(0f, 0f, wf, hf, m * 0.08f, m * 0.08f, fill(BEZEL))
        c.drawRoundRect(bezel, bezel, wf - bezel, hf - bezel, m * 0.045f, m * 0.045f, fill(BG))
        when (kind) {
            Kind.MINI -> mini(c, s, wf, hf)
            Kind.WIDE2 -> tiles(c, s, wf, hf, gridSince, 2)
            Kind.WIDE3 -> tiles(c, s, wf, hf, gridSince, 4)
        }
        val r = m * 0.08f
        val pad = bezel + m * 0.03f
        refreshDot(c, wf - pad - r, pad + r, r, refreshing, isStale(s))
    }

    // ---------- 1x1 ----------

    private fun mini(c: Canvas, s: Snapshot, w: Float, h: Float) {
        val m = min(w, h)
        val inset = m * 0.035f + 1f + m * 0.04f
        val left = inset
        val right = w - inset
        val top = inset
        val bottom = h - inset
        val cw = right - left
        val ch = bottom - top
        val dotD = m * 0.16f + m * 0.03f
        val barH = ch * 0.25f
        val gap = ch * 0.05f
        val rest = ch - barH - gap
        val cx = (left + right) / 2

        // percentage (green, like on the inverter screen)
        val soc = if (s.hasData) s.soc else null
        val pct = soc?.let { "${it.toInt()}%" } ?: "--%"
        val ps = fitText(pct, cw - 2 * dotD, rest * 0.5f, true)
        val pctColor = if (soc == null) GREY else INK
        val pctBase = top + ps * 0.86f
        drawText(c, pct, cx, pctBase, ps, pctColor, true)

        // battery symbol, same as on the big widget
        val areaTop = pctBase + ps * 0.12f
        val areaH = top + rest - areaTop
        val iw = min(cw * 0.94f, areaH / 56f * 108f * 0.96f)
        batteryIcon(c, cx, areaTop + areaH / 2, iw, soc)

        // ON / OFF bar
        val (label, col) = gridLabel(s)
        val bar = RectF(left, bottom - barH, right, bottom)
        c.drawRoundRect(bar, barH * 0.14f, barH * 0.14f, fill(col))
        val ts = fitText(label, bar.width() * 0.86f, barH * 0.72f, true)
        drawText(c, label, bar.centerX(), bar.centerY() + ts * 0.36f, ts, Color.WHITE, true)
    }

    /**
     * Battery outline with a lightning bolt, as on the big widget. The inside is filled green
     * up to the charge level; the discharged part stays empty. [width] = whole icon width.
     */
    private fun batteryIcon(c: Canvas, cx: Float, cy: Float, width: Float, soc: Double? = null) {
        val k = width / 108f
        val ox = cx // icon spans -54..54
        val body = RectF(ox - 54f * k, cy - 28f * k, ox + 46f * k, cy + 28f * k)
        if (soc != null) {
            val inset = 7f * k
            val inner = RectF(body.left + inset, body.top + inset, body.right - inset, body.bottom - inset)
            inner.right = inner.left + inner.width() * (soc / 100.0).coerceIn(0.0, 1.0).toFloat()
            if (inner.width() > 0.5f) c.drawRoundRect(inner, 4f * k, 4f * k, fill(BRIGHT_GREEN))
        }
        c.drawRoundRect(body, 8f * k, 8f * k, stroke(INK, 6f * k))
        c.drawRect(ox + 46f * k, cy - 10f * k, ox + 54f * k, cy + 10f * k, fill(INK))
        val bolt = Path().apply {
            moveTo(ox - 34f * k, cy - 12f * k)
            lineTo(ox + 4f * k, cy - 2f * k)
            lineTo(ox - 2f * k, cy - 12f * k)
            lineTo(ox + 28f * k, cy + 12f * k)
            lineTo(ox - 10f * k, cy + 2f * k)
            lineTo(ox - 4f * k, cy + 12f * k)
            close()
        }
        // white outline keeps the bolt readable on top of the green fill
        c.drawPath(bolt, stroke(Color.WHITE, 4f * k))
        c.drawPath(bolt, fill(INK))
    }

    // ---------- 2x1 / 3x1 ----------

    private fun tiles(c: Canvas, s: Snapshot, w: Float, h: Float, gridSince: Long, count: Int) {
        val pad = min(w, h) * 0.035f + 1f + min(w, h) * 0.035f
        val gap = min(w, h) * 0.035f
        val tw = (w - 2 * pad - gap * (count - 1)) / count
        val th = h - 2 * pad
        for (i in 0 until count) {
            val x = pad + i * (tw + gap)
            val r = RectF(x, pad, x + tw, pad + th)
            c.drawRoundRect(r, min(tw, th) * 0.07f, min(tw, th) * 0.07f, fill(TILE))
            when (i) {
                0 -> gridTile(c, s, r, gridSince)
                1 -> batteryTile(c, s, r)
                2 -> powerTile(c, s, r, s.pv, "сонце") { cc, x0, y0, k ->
                    icon(cc, x0, y0, k) { WidgetRenderer.solar(it, 0f, 0f, INK, Color.WHITE) }
                }
                3 -> powerTile(c, s, r, s.load, "будинок") { cc, x0, y0, k ->
                    icon(cc, x0, y0, k) { WidgetRenderer.house(it, 0f, 0f, INK, Color.WHITE) }
                }
            }
        }
    }

    /** Lays out a tile: icon on top, big value, small caption. */
    private fun tileLayout(r: RectF): FloatArray {
        val iconSize = min(r.width() * 0.5f, r.height() * 0.36f)
        val iconCy = r.top + r.height() * 0.07f + iconSize / 2
        val valueY = r.top + r.height() * 0.70f
        val capY = r.top + r.height() * 0.91f
        return floatArrayOf(iconSize, iconCy, valueY, capY)
    }

    private fun gridTile(c: Canvas, s: Snapshot, r: RectF, since: Long) {
        val (iconSize, iconCy, valueY, capY) = tileLayout(r).let { arrayOf(it[0], it[1], it[2], it[3]) }
        val (label, col) = gridLabel(s)
        icon(c, r.centerX(), iconCy, iconSize / 140f) { WidgetRenderer.tower(it, 0f, 0f, col) }
        if (s.hasData && s.offGrid == true) {
            // small red cross over the tower
            val k = iconSize * 0.22f
            val x0 = r.centerX() + iconSize * 0.38f
            val y0 = iconCy - iconSize * 0.30f
            c.drawCircle(x0, y0, k, fill(Color.WHITE))
            val p = stroke(RED, k * 0.32f); p.strokeCap = Paint.Cap.ROUND
            c.drawLine(x0 - k * 0.5f, y0 - k * 0.5f, x0 + k * 0.5f, y0 + k * 0.5f, p)
            c.drawLine(x0 + k * 0.5f, y0 - k * 0.5f, x0 - k * 0.5f, y0 + k * 0.5f, p)
        }
        val vs = fitText(label, r.width() * 0.9f, r.height() * 0.2f, true)
        drawText(c, label, r.centerX(), valueY, vs, col, true)
        val cap = if (s.hasData && s.offGrid != null && since > 0)
            "вже " + Notifier.formatDuration(System.currentTimeMillis() - since) else "мережа"
        val cs = fitText(cap, r.width() * 0.9f, r.height() * 0.12f, false)
        drawText(c, cap, r.centerX(), capY, cs, GREY, false)
    }

    private fun batteryTile(c: Canvas, s: Snapshot, r: RectF) {
        val (iconSize, iconCy, valueY, capY) = tileLayout(r).let { arrayOf(it[0], it[1], it[2], it[3]) }
        val soc = if (s.hasData) s.soc else null
        batteryIcon(c, r.centerX(), iconCy, min(r.width() * 0.8f, iconSize * 1.45f), soc)
        val pct = soc?.let { "${it.toInt()}%" } ?: "--%"
        val vs = fitText(pct, r.width() * 0.9f, r.height() * 0.24f, true)
        drawText(c, pct, r.centerX(), valueY, vs, if (soc == null) GREY else INK, true)
        val (cap, cc) = flowText(s, long = true) ?: ("батарея" to GREY)
        val cs = fitText(cap, r.width() * 0.92f, r.height() * 0.12f, false)
        drawText(c, cap, r.centerX(), capY, cs, cc, false)
    }

    private fun powerTile(
        c: Canvas, s: Snapshot, r: RectF, watts: Double, caption: String,
        drawIcon: (Canvas, Float, Float, Float) -> Unit
    ) {
        val (iconSize, iconCy, valueY, capY) = tileLayout(r).let { arrayOf(it[0], it[1], it[2], it[3]) }
        drawIcon(c, r.centerX(), iconCy, iconSize / 140f)
        val v = if (s.hasData) String.format(Locale.US, "%.2f", abs(watts) / 1000.0) else "--"
        val vs = fitText("$v кВт", r.width() * 0.92f, r.height() * 0.2f, true)
        drawText(c, "$v кВт", r.centerX(), valueY, vs, if (s.hasData && abs(watts) > 10) GREEN else INK, true)
        val cs = fitText(caption, r.width() * 0.9f, r.height() * 0.12f, false)
        drawText(c, caption, r.centerX(), capY, cs, GREY, false)
    }

    // ---------- helpers ----------

    private fun isStale(s: Snapshot) =
        s.hasData && s.dataTime > 0 && System.currentTimeMillis() - s.dataTime > 30 * 60 * 1000L

    private fun socColor(soc: Double) = when {
        soc >= 50 -> GREEN
        soc >= 20 -> AMBER
        else -> RED
    }

    private fun gridLabel(s: Snapshot): Pair<String, Int> = when {
        !s.hasData || s.offGrid == null -> "?" to GREY
        s.offGrid == true -> "OFF" to RED
        else -> "ON" to GREEN
    }

    private fun flowText(s: Snapshot, long: Boolean = false): Pair<String, Int>? {
        if (!s.hasData) return null
        val kw = String.format(Locale.US, "%.2f", s.battery / 1000.0)
        return when {
            s.batDir == -1 && s.battery > 10 -> (if (long) "заряд $kw кВт" else "▲ $kw") to GREEN
            s.batDir == 1 && s.battery > 10 -> (if (long) "розряд $kw кВт" else "▼ $kw") to AMBER
            else -> if (long) "очікування" to GREY else null
        }
    }

    private inline fun icon(c: Canvas, cx: Float, cy: Float, k: Float, draw: (Canvas) -> Unit) {
        c.save()
        c.translate(cx, cy)
        c.scale(k, k)
        draw(c)
        c.restore()
    }

    private fun bolt(c: Canvas, cx: Float, cy: Float, size: Float) {
        val k = size / 100f
        val p = Path().apply {
            moveTo(cx + 8 * k, cy - 50 * k)
            lineTo(cx - 26 * k, cy + 6 * k)
            lineTo(cx - 2 * k, cy + 6 * k)
            lineTo(cx - 10 * k, cy + 50 * k)
            lineTo(cx + 26 * k, cy - 8 * k)
            lineTo(cx + 2 * k, cy - 8 * k)
            close()
        }
        c.drawPath(p, fill(Color.WHITE))
        c.drawPath(p, stroke(INK, 4 * k + 0.5f))
    }

    private fun refreshDot(c: Canvas, cx: Float, cy: Float, r: Float, active: Boolean, stale: Boolean) {
        c.drawCircle(cx, cy, r, fill(Color.argb(235, 255, 255, 255)))
        c.drawCircle(cx, cy, r, stroke(Color.argb(70, 0, 0, 0), r * 0.08f + 0.5f))
        val col = when {
            active -> GREEN
            stale -> AMBER
            else -> INK
        }
        val ar = r * 0.52f
        val p = stroke(col, r * 0.17f)
        p.strokeCap = Paint.Cap.ROUND
        c.drawArc(RectF(cx - ar, cy - ar, cx + ar, cy + ar), -60f, 290f, false, p)
        val a = Math.toRadians(230.0)
        val ex = cx + (cos(a) * ar).toFloat()
        val ey = cy + (sin(a) * ar).toFloat()
        val tx = -sin(a).toFloat(); val ty = cos(a).toFloat()
        val nx = cos(a).toFloat(); val ny = sin(a).toFloat()
        val hs = r * 0.3f
        val head = Path().apply {
            moveTo(ex + tx * hs, ey + ty * hs)
            lineTo(ex - nx * hs * 0.85f, ey - ny * hs * 0.85f)
            lineTo(ex + nx * hs * 0.85f, ey + ny * hs * 0.85f)
            close()
        }
        c.drawPath(head, fill(col))
    }

    private val measure = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Largest text size (up to [maxSize]) at which [t] fits into [maxW]. */
    private fun fitText(t: String, maxW: Float, maxSize: Float, bold: Boolean): Float {
        measure.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        measure.textSize = maxSize
        val wNow = measure.measureText(t)
        return if (wNow <= maxW || wNow == 0f) maxSize else maxSize * maxW / wNow
    }

    private fun drawText(c: Canvas, t: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; textAlign = Paint.Align.CENTER
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        c.drawText(t, x, y, p)
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.FILL
    }

    private fun stroke(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = w; strokeJoin = Paint.Join.ROUND
    }
}
