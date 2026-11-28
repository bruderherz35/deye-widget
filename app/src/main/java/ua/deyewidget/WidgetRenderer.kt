package ua.deyewidget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Draws a copy of the Deye inverter's home screen. */
object WidgetRenderer {
    const val W = 1000
    const val H = 690

    private val BEZEL = Color.rgb(28, 28, 30)
    private val BG = Color.rgb(217, 228, 238)
    private val INK = Color.rgb(24, 24, 24)
    private val GREEN = Color.rgb(70, 205, 70)
    private val DGREEN = Color.rgb(38, 140, 50)
    private val GREY = Color.rgb(118, 126, 136)
    private val RED = Color.rgb(212, 48, 60)
    private val AMBER = Color.rgb(220, 140, 20)
    private val LINE = Color.rgb(40, 55, 80)

    private const val MAX_W = 12000.0
    private val DAYS = arrayOf("Нд", "Пн", "Вт", "Ср", "Чт", "Пт", "Сб")

    fun render(s: Snapshot, refreshing: Boolean = false): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = fill(BEZEL)
        c.drawRoundRect(0f, 0f, W.toFloat(), H.toFloat(), 46f, 46f, p)
        p.color = BG
        c.drawRoundRect(18f, 18f, W - 18f, H - 18f, 16f, 16f, p)

        val now = System.currentTimeMillis()
        val t = when {
            s.dataTime > 0 -> s.dataTime
            s.fetchTime > 0 -> s.fetchTime
            else -> now
        }
        val stale = s.hasData && s.dataTime > 0 && now - s.dataTime > 30 * 60 * 1000L

        // Header
        text(c, SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.US).format(Date(t)), 450f, 104f, 44f, INK, Paint.Align.CENTER, true)
        val dow = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.DAY_OF_WEEK)
        text(c, DAYS[dow - 1], 790f, 104f, 44f, INK, Paint.Align.CENTER, true)
        refreshIcon(c, 905f, 90f, refreshing)

        // Flow lines
        dotted(c, 307f, 235f, 361f, 235f, 361f, 352f, 430f, 352f)  // PV
        dotted(c, 307f, 505f, 361f, 505f, 361f, 393f, 430f, 393f)  // battery
        dotted(c, 570f, 352f, 634f, 352f, 634f, 235f, 693f, 235f)  // grid
        dotted(c, 570f, 393f, 634f, 393f, 634f, 505f, 693f, 505f)  // load

        val d = s.hasData
        if (d && s.pv > 10) {
            arrow(c, 436f, 352f, 1); dot(c, 361f, 300f)
        }
        if (d && s.batDir == 1 && s.battery > 10) {
            arrow(c, 436f, 393f, 1); dot(c, 361f, 470f)
        } else if (d && s.batDir == -1 && s.battery > 10) {
            arrow(c, 300f, 505f, -1); dot(c, 361f, 430f)
        }
        if (d && s.offGrid == true) {
            text(c, "Без мережі", 618f, 220f, 28f, RED, Paint.Align.CENTER, true)
            val xp = stroke(RED, 7f)
            c.drawLine(620f, 286f, 648f, 314f, xp)
            c.drawLine(648f, 286f, 620f, 314f, xp)
        } else if (d && s.gridDir == 1 && s.grid > 10) {
            arrow(c, 564f, 352f, -1); dot(c, 634f, 300f)
        } else if (d && s.gridDir == -1 && s.grid > 10) {
            arrow(c, 699f, 235f, 1); dot(c, 634f, 300f)
        }
        if (d && s.load > 10) {
            arrow(c, 699f, 505f, 1); dot(c, 634f, 440f)
        }

        // Inverter status
        val okColor = if (d && !stale) DGREEN else GREY
        c.drawCircle(500f, 372f, 64f, stroke(okColor, 9f))
        text(c, if (d) "ПРАЦЮЄ" else "--", 500f, 383f, if (d) 27f else 54f, okColor, Paint.Align.CENTER, true)

        // Gauges
        gauge(c, 191f, 244f, s.pv, d); solar(c, 191f, 244f)
        gauge(c, 809f, 244f, s.grid, d); tower(c, 809f, 244f)
        gauge(c, 191f, 513f, s.battery, d); battery(c, 191f, 513f, s.soc, d)
        gauge(c, 809f, 513f, s.load, d); house(c, 809f, 513f)

        // Status line
        val (msg, col) = when {
            refreshing -> "оновлення…" to GREY
            s.error != null -> ("⚠ " + s.error).take(34) to RED
            stale -> "дані застарілі" to AMBER
            s.fetchTime > 0 -> ("оновлено " + SimpleDateFormat("HH:mm", Locale.US).format(Date(s.fetchTime))) to GREY
            else -> "торкніться, щоб оновити" to GREY
        }
        text(c, msg, 500f, 650f, 24f, col, Paint.Align.CENTER, false)
        return bmp
    }

    // ---------- primitives ----------

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.FILL
    }

    private fun stroke(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = w
        strokeJoin = Paint.Join.ROUND
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align, bold: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; textAlign = align
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        c.drawText(s, x, y, p)
    }

    private fun dotted(c: Canvas, vararg pts: Float) {
        val path = Path()
        path.moveTo(pts[0], pts[1])
        var i = 2
        while (i < pts.size) {
            path.lineTo(pts[i], pts[i + 1]); i += 2
        }
        val p = stroke(LINE, 4f)
        p.strokeJoin = Paint.Join.MITER
        p.pathEffect = DashPathEffect(floatArrayOf(5f, 6f), 0f)
        c.drawPath(path, p)
    }

    /** Arrow head with its tip at (x, y), pointing right (dir=1) or left (dir=-1). */
    private fun arrow(c: Canvas, x: Float, y: Float, dir: Int) {
        val path = Path()
        path.moveTo(x, y)
        path.lineTo(x - dir * 30f, y - 14f)
        path.lineTo(x - dir * 20f, y)
        path.lineTo(x - dir * 30f, y + 14f)
        path.close()
        c.drawPath(path, fill(INK))
    }

    private fun dot(c: Canvas, x: Float, y: Float) {
        c.drawCircle(x, y, 9f, fill(GREEN))
    }

    private fun gauge(c: Canvas, cx: Float, cy: Float, w: Double, hasData: Boolean) {
        val r = 104f
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        val p = stroke(INK, 22f)
        p.strokeCap = Paint.Cap.BUTT
        c.drawArc(rect, 135f, 270f, false, p)
        val frac = (abs(w) / MAX_W).coerceIn(0.0, 1.0).toFloat()
        if (hasData && frac > 0.004f) {
            p.color = GREEN
            c.drawArc(rect, 135f, 270f * frac, false, p)
        }
        val v = if (hasData) String.format(Locale.US, "%.2f", abs(w) / 1000.0) else "--"
        text(c, "0", cx - 96f, cy + 118f, 36f, GREY, Paint.Align.CENTER, false)
        text(c, v, cx, cy + 118f, 46f, GREEN, Paint.Align.CENTER, true)
        text(c, "12.0", cx + 100f, cy + 118f, 36f, GREY, Paint.Align.CENTER, false)
        text(c, "кВт", cx, cy + 147f, 26f, GREY, Paint.Align.CENTER, true)
    }

    /** Round "refresh" button: a circular arrow on a light disc. Green while refreshing. */
    private fun refreshIcon(c: Canvas, cx: Float, cy: Float, active: Boolean) {
        val col = if (active) DGREEN else INK
        c.drawCircle(cx, cy, 46f, fill(Color.argb(40, 0, 0, 0)))
        c.drawCircle(cx, cy, 46f, stroke(Color.argb(90, 0, 0, 0), 3f))
        val r = 25f
        val p = stroke(col, 8f)
        p.strokeCap = Paint.Cap.ROUND
        c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), -60f, 290f, false, p)
        // arrow head at the end of the arc (angle -60 + 290 = 230 deg)
        val a = Math.toRadians(230.0)
        val ex = cx + (cos(a) * r).toFloat()
        val ey = cy + (sin(a) * r).toFloat()
        // tangent direction (clockwise) at the end point
        val tx = -sin(a).toFloat()
        val ty = cos(a).toFloat()
        val nx = cos(a).toFloat()
        val ny = sin(a).toFloat()
        val head = Path().apply {
            moveTo(ex + tx * 16f, ey + ty * 16f)
            lineTo(ex - nx * 14f, ey - ny * 14f)
            lineTo(ex + nx * 14f, ey + ny * 14f)
            close()
        }
        c.drawPath(head, fill(col))
    }

    // ---------- icons ----------

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    internal fun solar(c: Canvas, cx: Float, cy: Float, inkColor: Int = INK, bg: Int = BG) {
        val ink = fill(inkColor)
        val sx = cx - 28f
        val sy = cy - 40f
        c.drawCircle(sx, sy, 15f, stroke(inkColor, 4f))
        c.drawCircle(sx, sy, 8f, ink)
        val ray = stroke(inkColor, 3f)
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            c.drawLine(
                sx + (cos(a) * 20).toFloat(), sy + (sin(a) * 20).toFloat(),
                sx + (cos(a) * 27).toFloat(), sy + (sin(a) * 27).toFloat(), ray
            )
        }
        val tl = cx - 36f; val tr = cx + 52f; val bl = cx - 62f; val br = cx + 70f
        val top = cy - 16f; val bot = cy + 42f
        val panel = Path().apply {
            moveTo(bl, bot); lineTo(br, bot); lineTo(tr, top); lineTo(tl, top); close()
        }
        c.drawPath(panel, ink)
        val g = stroke(bg, 4f)
        for (i in 1..2) {
            val t = i / 3f
            val y = lerp(top, bot, t)
            c.drawLine(lerp(tl, bl, t), y, lerp(tr, br, t), y, g)
        }
        for (j in 1..4) {
            val u = j / 5f
            c.drawLine(lerp(tl, tr, u), top, lerp(bl, br, u), bot, g)
        }
        c.drawRect(cx - 1f, bot, cx + 9f, bot + 18f, ink)
        c.drawRect(cx - 30f, bot + 16f, cx + 40f, bot + 23f, ink)
    }

    internal fun tower(c: Canvas, cx: Float, cy: Float, col: Int = INK) {
        val p = stroke(col, 6f)
        val topY = cy - 58f; val botY = cy + 58f
        fun xl(y: Float) = lerp(cx - 8f, cx - 32f, (y - topY) / (botY - topY))
        fun xr(y: Float) = lerp(cx + 8f, cx + 32f, (y - topY) / (botY - topY))
        c.drawLine(xl(topY), topY, xl(botY), botY, p)
        c.drawLine(xr(topY), topY, xr(botY), botY, p)
        c.drawLine(xl(topY), topY, xr(topY), topY, p)
        val a1 = cy - 38f; val a2 = cy - 12f
        c.drawLine(cx - 44f, a1, cx + 44f, a1, p)
        c.drawLine(cx - 58f, a2, cx + 58f, a2, p)
        val ins = stroke(col, 4f)
        for (x in floatArrayOf(cx - 42f, cx + 42f)) c.drawLine(x, a1, x, a1 + 12f, ins)
        for (x in floatArrayOf(cx - 56f, cx + 56f)) c.drawLine(x, a2, x, a2 + 12f, ins)
        val levels = floatArrayOf(a1, a2, cy + 20f, botY)
        val br = stroke(col, 4f)
        for (i in 0 until levels.size - 1) {
            val y1 = levels[i]; val y2 = levels[i + 1]
            c.drawLine(xl(y1), y1, xr(y2), y2, br)
            c.drawLine(xr(y1), y1, xl(y2), y2, br)
            c.drawLine(xl(y2), y2, xr(y2), y2, br)
        }
        c.drawRect(cx - 48f, botY, cx + 48f, botY + 8f, fill(col))
    }

    private fun battery(c: Canvas, cx: Float, cy: Float, soc: Double?, hasData: Boolean) {
        val pct = if (hasData && soc != null) "${soc.toInt()}%" else "--%"
        text(c, pct, cx, cy - 22f, 52f, GREEN, Paint.Align.CENTER, true)
        c.drawRoundRect(RectF(cx - 54f, cy + 4f, cx + 44f, cy + 60f), 8f, 8f, stroke(INK, 6f))
        c.drawRect(cx + 44f, cy + 22f, cx + 54f, cy + 42f, fill(INK))
        val bolt = Path().apply {
            moveTo(cx - 34f, cy + 20f)
            lineTo(cx + 4f, cy + 30f)
            lineTo(cx - 2f, cy + 20f)
            lineTo(cx + 28f, cy + 44f)
            lineTo(cx - 10f, cy + 34f)
            lineTo(cx - 4f, cy + 44f)
            close()
        }
        c.drawPath(bolt, fill(INK))
    }

    internal fun house(c: Canvas, cx: Float, cy: Float, inkColor: Int = INK, bg: Int = BG) {
        val ink = fill(inkColor)
        c.drawRect(cx + 28f, cy - 62f, cx + 42f, cy - 28f, ink)
        val roof = stroke(inkColor, 12f)
        roof.strokeCap = Paint.Cap.ROUND
        val rp = Path().apply {
            moveTo(cx - 66f, cy - 2f); lineTo(cx, cy - 58f); lineTo(cx + 66f, cy - 2f)
        }
        c.drawPath(rp, roof)
        val body = Path().apply {
            moveTo(cx - 44f, cy - 10f); lineTo(cx, cy - 46f); lineTo(cx + 44f, cy - 10f)
            lineTo(cx + 44f, cy + 50f); lineTo(cx - 44f, cy + 50f); close()
        }
        c.drawPath(body, ink)
        val win = fill(bg)
        c.drawRect(cx - 24f, cy + 2f, cx - 4f, cy + 34f, win)
        c.drawRect(cx + 4f, cy + 2f, cx + 24f, cy + 34f, win)
        c.drawRect(cx - 64f, cy + 56f, cx + 64f, cy + 63f, ink)
    }
}
