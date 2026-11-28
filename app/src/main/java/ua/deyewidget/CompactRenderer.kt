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
    private val EDGE = Color.rgb(184, 198, 212)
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
        val wf = w.toFloat()
        val hf = h.toFloat()
        val rad = min(wf, hf) * 0.18f
        c.drawRoundRect(1f, 1f, wf - 1f, hf - 1f, rad, rad, fill(BG))
        c.drawRoundRect(1f, 1f, wf - 1f, hf - 1f, rad, rad, stroke(EDGE, min(wf, hf) * 0.012f + 1f))
        when (kind) {
            Kind.MINI -> mini(c, s, wf, hf)
            Kind.WIDE2 -> tiles(c, s, wf, hf, gridSince, 2)
            Kind.WIDE3 -> tiles(c, s, wf, hf, gridSince, 4)
        }
        val r = min(wf, hf) * (if (kind == Kind.MINI) 0.095f else 0.085f)
        val pad = min(wf, hf) * 0.05f
        refreshDot(c, wf - pad - r, pad + r, r, refreshing, isStale(s))
        return bmp
    }

    // ---------- 1x1 ----------

    private fun mini(c: Canvas, s: Snapshot, w: Float, h: Float) {
        val pad = min(w, h) * 0.06f
        val pillH = h * 0.2f
        val boxW = w - 2 * pad
        val boxH = h - pillH - 3 * pad
        val d = min(boxW, boxH)
        val cx = w / 2
        val cy = pad + boxH / 2
        val sw = d * 0.11f
        val r = d / 2 - sw / 2
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        c.drawArc(rect, 0f, 360f, false, stroke(TRACK, sw))
        val soc = if (s.hasData) s.soc else null
        if (soc != null) {
            val p = stroke(socColor(soc), sw)
            p.strokeCap = Paint.Cap.ROUND
            c.drawArc(rect, -90f, (360f * (soc / 100.0).coerceIn(0.0, 1.0)).toFloat(), false, p)
        }
        val pct = soc?.let { "${it.toInt()}%" } ?: "--%"
        val size = fitText(pct, d * 0.62f, d * 0.30f, true)
        val col = if (isStale(s) || soc == null) GREY else INK
        drawText(c, pct, cx, cy + size * 0.30f, size, col, true)
        flowText(s)?.let { (t, fc) ->
            val fs = fitText(t, d * 0.6f, d * 0.12f, true)
            drawText(c, t, cx, cy + size * 0.30f + fs * 1.25f, fs, fc, true)
        }
        // grid pill
        val (label, pc) = gridLabel(s, short = true)
        val pr = RectF(pad, h - pad - pillH, w - pad, h - pad)
        c.drawRoundRect(pr, pillH / 2, pillH / 2, fill(pc))
        val ts = fitText(label, pr.width() - pillH * 0.6f, pillH * 0.58f, true)
        drawText(c, label, pr.centerX(), pr.centerY() + ts * 0.36f, ts, Color.WHITE, true)
    }

    // ---------- 2x1 / 3x1 ----------

    private fun tiles(c: Canvas, s: Snapshot, w: Float, h: Float, gridSince: Long, count: Int) {
        val pad = min(w, h) * 0.07f
        val gap = pad * 0.7f
        val tw = (w - 2 * pad - gap * (count - 1)) / count
        val th = h - 2 * pad
        for (i in 0 until count) {
            val x = pad + i * (tw + gap)
            val r = RectF(x, pad, x + tw, pad + th)
            c.drawRoundRect(r, min(tw, th) * 0.16f, min(tw, th) * 0.16f, fill(TILE))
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
        val (label, col) = gridLabel(s, short = false)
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
        // horizontal battery with fill level
        val bw = iconSize * 1.25f
        val bh = iconSize * 0.62f
        val body = RectF(r.centerX() - bw / 2, iconCy - bh / 2, r.centerX() + bw / 2 - bh * 0.18f, iconCy + bh / 2)
        val sw = bh * 0.1f
        c.drawRoundRect(body, bh * 0.16f, bh * 0.16f, stroke(INK, sw))
        c.drawRect(body.right, iconCy - bh * 0.2f, body.right + bh * 0.16f, iconCy + bh * 0.2f, fill(INK))
        if (soc != null) {
            val inner = RectF(body.left + sw * 1.4f, body.top + sw * 1.4f, body.right - sw * 1.4f, body.bottom - sw * 1.4f)
            inner.right = inner.left + inner.width() * (soc / 100.0).coerceIn(0.0, 1.0).toFloat()
            c.drawRoundRect(inner, bh * 0.08f, bh * 0.08f, fill(socColor(soc)))
        }
        if (s.hasData && s.batDir == -1 && s.battery > 10) bolt(c, body.centerX(), iconCy, bh * 0.75f)
        val pct = soc?.let { "${it.toInt()}%" } ?: "--%"
        val vs = fitText(pct, r.width() * 0.9f, r.height() * 0.24f, true)
        drawText(c, pct, r.centerX(), valueY, vs, if (soc == null || isStale(s)) GREY else INK, true)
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

    private fun gridLabel(s: Snapshot, short: Boolean): Pair<String, Int> = when {
        !s.hasData || s.offGrid == null -> (if (short) "Мережа ?" else "Невідомо") to GREY
        s.offGrid == true -> "Нема світла" to RED
        else -> "Світло є" to GREEN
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
