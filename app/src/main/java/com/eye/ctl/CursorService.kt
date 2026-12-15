package com.eye.ctl

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.hypot

class CursorService : AccessibilityService() {
    companion object { var instance: CursorService? = null }
    var width = 1f; var height = 1f
    var fps = 0
    var info = ""
    var holding = false; private set
    private var px = 0f; private var py = 0f
    private var sx = 0f; private var sy = 0f
    private var tx = -1f; private var ty = -1f
    private var view: View? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val colors = intArrayOf(Color.CYAN, Color.GREEN, Color.RED, Color.YELLOW, Color.MAGENTA, Color.WHITE, 0xFFFF9800.toInt())

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { hide(); instance = null; super.onDestroy() }

    private fun poly(vararg p: Float): Path = Path().apply {
        moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]); close()
    }

    /** 10 видов курсора; острая вершина стрелки стоит ровно в точке касания */
    private fun drawCursor(c: Canvas, style: Int, x: Float, y: Float, r: Float, col: Int) {
        fun fill(p: Path, a: Int = 210) {
            paint.style = Paint.Style.FILL; paint.color = col; paint.alpha = a; c.drawPath(p, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 4f; paint.strokeJoin = Paint.Join.ROUND
            paint.color = Color.WHITE; c.drawPath(p, paint)
        }
        when (style) {
            1 -> { // кольцо
                paint.style = Paint.Style.STROKE; paint.strokeWidth = r * 0.28f + 2; paint.color = col; paint.alpha = 230
                c.drawCircle(x, y, r, paint)
                paint.style = Paint.Style.FILL; paint.color = Color.WHITE; c.drawCircle(x, y, 3f, paint)
            }
            2 -> { // прицел
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 4f; paint.color = col; paint.alpha = 240
                c.drawCircle(x, y, r * 0.75f, paint)
                for ((dx, dy) in listOf(0 to -1, 0 to 1, -1 to 0, 1 to 0))
                    c.drawLine(x + dx * r * 0.5f, y + dy * r * 0.5f, x + dx * r * 1.5f, y + dy * r * 1.5f, paint)
                paint.style = Paint.Style.FILL; paint.color = Color.WHITE; c.drawCircle(x, y, 3.5f, paint)
            }
            3 -> { // стрелка
                val k = r * 1.3f
                fill(poly(x, y, x, y + 1.6f * k, x + 0.4f * k, y + 1.25f * k, x + 0.75f * k, y + 1.9f * k,
                    x + 0.98f * k, y + 1.78f * k, x + 0.64f * k, y + 1.14f * k, x + 1.15f * k, y + 1.1f * k))
            }
            4 -> { // крест
                val a = r * 1.1f; val b = r * 0.28f
                fill(poly(x - b, y - a, x + b, y - a, x + b, y - b, x + a, y - b, x + a, y + b, x + b, y + b,
                    x + b, y + a, x - b, y + a, x - b, y + b, x - a, y + b, x - a, y - b, x - b, y - b))
            }
            5 -> fill(poly(x, y - r * 1.2f, x + r * 0.9f, y, x, y + r * 1.2f, x - r * 0.9f, y)) // ромб
            6 -> { // звезда
                val p = Path()
                for (i in 0 until 10) {
                    val ang = Math.PI / 5 * i - Math.PI / 2; val rr = if (i % 2 == 0) r * 1.25f else r * 0.55f
                    val px2 = x + (Math.cos(ang) * rr).toFloat(); val py2 = y + (Math.sin(ang) * rr).toFloat()
                    if (i == 0) p.moveTo(px2, py2) else p.lineTo(px2, py2)
                }
                p.close(); fill(p)
            }
            7 -> { // сердце
                val s = r * 1.15f; val p = Path()
                p.moveTo(x, y + s * 0.9f)
                p.cubicTo(x - s * 1.5f, y - s * 0.1f, x - s * 0.7f, y - s * 1.2f, x, y - s * 0.45f)
                p.cubicTo(x + s * 0.7f, y - s * 1.2f, x + s * 1.5f, y - s * 0.1f, x, y + s * 0.9f)
                p.close(); fill(p)
            }
            8 -> { // свечение
                paint.style = Paint.Style.FILL
                paint.shader = RadialGradient(x, y, r * 2.2f, intArrayOf(col, (col and 0x00FFFFFF) or 0x55000000, 0x00000000),
                    floatArrayOf(0.1f, 0.5f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(x, y, r * 2.2f, paint); paint.shader = null
                paint.color = Color.WHITE; paint.alpha = 255; c.drawCircle(x, y, r * 0.3f, paint)
            }
            9 -> { // радар: точка и расходящиеся кольца
                val ph = (SystemClock.uptimeMillis() % 1200) / 1200f
                paint.style = Paint.Style.FILL; paint.color = col; paint.alpha = 230; c.drawCircle(x, y, r * 0.35f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 4f; paint.color = col
                paint.alpha = ((1f - ph) * 220).toInt(); c.drawCircle(x, y, r * (0.5f + 1.5f * ph), paint)
                paint.alpha = ((1f - ((ph + 0.5f) % 1f)) * 220).toInt(); c.drawCircle(x, y, r * (0.5f + 1.5f * ((ph + 0.5f) % 1f)), paint)
            }
            else -> { // круг
                paint.style = Paint.Style.FILL; paint.color = col; paint.alpha = 160; c.drawCircle(x, y, r, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 4f; paint.color = Color.WHITE; c.drawCircle(x, y, r, paint)
            }
        }
        paint.alpha = 255
    }

    private fun wm() = getSystemService(Context.WINDOW_SERVICE) as WindowManager

    @Suppress("DEPRECATION")
    private fun show(): View {
        val m = DisplayMetrics()
        wm().defaultDisplay.getRealMetrics(m)
        width = m.widthPixels.toFloat(); height = m.heightPixels.toFloat()
        view?.let { return it }
        val v = object : View(this) {
            override fun onDraw(c: Canvas) {
                paint.style = Paint.Style.FILL; paint.textSize = 36f
                if (tx >= 0) {
                    c.drawColor(0xEE000000.toInt()); paint.color = Color.RED
                    c.drawCircle(tx, ty, 30f, paint); paint.color = Color.WHITE
                    c.drawText("Смотрите на красную точку", width / 4f, height * 0.3f, paint)
                    return
                }
                paint.color = Color.YELLOW
                if (cfg().getInt("debug", 1) == 1) c.drawText("FPS $fps  $info", 30f, 140f, paint)
                if (cfg().getInt("coachTips", 1) == 1) Coach.tips.firstOrNull()?.let {
                    paint.color = 0xFF7EE787.toInt(); c.drawText("🤖 " + it.short, 30f, 190f, paint)
                }
                sx += (px - sx) * 0.3f; sy += (py - sy) * 0.3f
                val r = cfg().getInt("size", 24).coerceAtLeast(6).toFloat()
                val style = cfg().getInt("style", 0)
                drawCursor(c, style, sx, sy, r, if (holding) Color.WHITE else colors[cfg().getInt("color", 0).coerceIn(0, colors.size - 1)])
                if (hypot(px - sx, py - sy) > 1f || style == 9) postInvalidateOnAnimation()
            }
        }
        val lp = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT)
        if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        wm().addView(v, lp)
        view = v
        return v
    }

    fun hide() {
        release(); tx = -1f
        view?.let { wm().removeView(it) }
        view = null
    }

    fun move(x: Float, y: Float) { val v = show(); px = x; py = y; v.invalidate() }
    fun target(x: Float, y: Float) { val v = show(); tx = x; ty = y; v.invalidate() }

    private fun snap(): PointF {
        var best = PointF(px.coerceIn(1f, width - 1), py.coerceIn(1f, height - 1))
        var dist = cfg().getInt("magnet", 60) * resources.displayMetrics.density
        if (dist <= 0) return best
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 30 || !node.isVisibleToUser) return
            if (node.isClickable) {
                val r = Rect(); node.getBoundsInScreen(r)
                val d = hypot(px - px.coerceIn(r.left.toFloat(), r.right.toFloat()),
                    py - py.coerceIn(r.top.toFloat(), r.bottom.toFloat()))
                // большие области (видео, весь экран) не притягивают
                if (d < dist && r.height() < height / 3) { dist = d; best = PointF(r.exactCenterX(), r.exactCenterY()) }
            }
            for (i in 0 until node.childCount) walk(node.getChild(i), depth + 1)
        }
        walk(rootInActiveWindow, 0)
        return best
    }

    private fun send(s: StrokeDescription, cb: GestureResultCallback? = null) =
        dispatchGesture(GestureDescription.Builder().addStroke(s).build(), cb, null)

    private fun tap(ms: Long) {
        val p = snap()
        move(p.x, p.y)
        send(StrokeDescription(Path().apply { moveTo(p.x, p.y) }, 0, ms))
    }
    fun click() = tap(60)
    fun longPress() = tap(700)

    fun swipe(dx: Int, dy: Int) {
        val cx = width / 2; val cy = height / 2
        val path = Path().apply {
            moveTo(cx - dx * width * 0.4f, cy - dy * height * 0.28f)
            lineTo(cx + dx * width * 0.4f, cy + dy * height * 0.28f)
        }
        send(StrokeDescription(path, 0, 160))
    }

    /** палец опущен и едет за курсором, пока не вызван release() */
    /** скорость пальца в момент отпускания, px/мс: если задана, палец «долетает» по инерции, как при броске */
    @Volatile var flingVx = 0f; @Volatile var flingVy = 0f; @Volatile var flingGain = 1f

    fun hold(at: PointF? = null, seg: Long = 50) {
        if (holding) return
        val p = at ?: snap()
        move(p.x, p.y)
        holding = true
        var last = p
        var lastT = SystemClock.uptimeMillis(); var cyc = seg.toFloat()
        fun next(prev: StrokeDescription) {
            // длина отрезка = реальное время цикла «отправить - выполнить - подтвердить», иначе палец едет рывками:
            // быстро доезжает и стоит в ожидании следующего отрезка
            val t = SystemClock.uptimeMillis(); cyc += ((t - lastT).toFloat() - cyc) * 0.4f; lastT = t
            var to = PointF(px.coerceIn(1f, width - 1), py.coerceIn(1f, height - 1))
            val more = holding
            var dur = cyc.toLong().coerceIn(seg, 110)
            val sp = hypot(flingVx, flingVy)
            if (!more && flingGain > 0f && sp > 0.35f) {
                // инерция: продолжаем движение в сторону броска, быстро, чтобы приложение увидело fling
                val len = (sp * 260f * flingGain).coerceIn(minOf(width, height) * 0.25f, minOf(width, height) * 0.65f)
                to = PointF((to.x + flingVx / sp * len).coerceIn(1f, width - 1), (to.y + flingVy / sp * len).coerceIn(1f, height - 1))
                dur = 90
            }
            flingVx = 0f; flingVy = 0f
            val path = Path().apply { moveTo(last.x, last.y); lineTo(to.x, to.y) }
            last = to
            val s = prev.continueStroke(path, 0, dur, more)
            send(s, object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) { if (more) next(s) }
                override fun onCancelled(g: GestureDescription?) { holding = false }
            })
        }
        val first = StrokeDescription(Path().apply { moveTo(p.x, p.y) }, 0, seg, true)
        send(first, object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) = next(first)
            override fun onCancelled(g: GestureDescription?) { holding = false }
        })
    }

    fun release() { holding = false }
}
