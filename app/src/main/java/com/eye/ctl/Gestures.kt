package com.eye.ctl

import android.accessibilityservice.AccessibilityService as A
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.hypot

class Gestures {
    companion object { @Volatile var calibrate = false; @Volatile var reset = false }
    private var n = 0
    private val base = FloatArray(8) // yaw, pitch, brow, up, down, left, right, mouth
    private var fx = OneEuro(); private var fy = OneEuro()
    private var paused = false
    private val since = HashMap<String, Long>()
    private val fired = HashSet<String>()
    private var closedAt = 0L; private var openedAt = 0L; private var pendingBlink = 0L
    private var blinkRun = 0L
    private var ox = -1f; private var oy = -1f
    private var ear0 = 0f; private var red0 = 0f
    private var headX = 0f; private var headY = 0f
    private var fromX = 0f; private var fromY = 0f; private var offAt = 0L
    private var dwellX = 0f; private var dwellY = 0f; private var dwellAt = 0L; private var dwelt = false
    private var holder = ""
    private var sx0 = 0f; private var sy0 = 0f
    private val hist = ArrayList<FloatArray>() // t, x, y пальца за последние ~350 мс, для инерции
    private var fingerX = 0f; private var fingerY = 0f; private var restartAt = 0L
    private var baseX = 0f; private var baseY = 0f; private var restarts = 0

    /** самая быстрая скорость пальца за последние 350 мс (px/мс) */
    private fun fling(ui: CursorService, now: Long, gain: Float) {
        var bx = 0f; var by = 0f; var best = 0f
        for (i in hist.indices) {
            val a = hist[i]
            val b = hist.firstOrNull { a[0] - it[0] in 40f..110f } ?: continue
            val dt = a[0] - b[0]; val vx = (a[1] - b[1]) / dt; val vy = (a[2] - b[2]) / dt
            val s = hypot(vx, vy); if (s > best) { best = s; bx = vx; by = vy }
        }
        // медленное движение головы: всё равно доводим до броска по направлению смещения, иначе TikTok откатит назад
        if (best < 0.6f) {
            var mx = 0f; var my = 0f; var md = 0f
            for (h in hist) { val d = hypot(h[1] - baseX, h[2] - baseY); if (d > md) { md = d; mx = h[1] - baseX; my = h[2] - baseY } }
            if (md > 0.12f * minOf(ui.width, ui.height)) { bx = mx / md * 3f; by = my / md * 3f }
        }
        ui.flingGain = gain
        ui.flingVx = bx; ui.flingVy = by
    }
    private var sfx = OneEuro(3f, 0.02f); private var sfy = OneEuro(3f, 0.02f)
    private var calAt = 0L; private var calI = 0
    private val rows = ArrayList<FloatArray>()
    private val targets = listOf(0.08f, 0.5f, 0.92f).flatMap { y -> listOf(0.08f, 0.5f, 0.92f).map { x -> x to y } }

    private fun feat(gx: Float, gy: Float, mx: Float, my: Float): FloatArray {
        val a = (gx - mx) * 10; val b = (gy - my) * 10
        return floatArrayOf(1f, a, b, a * a, b * b)
    }

    private fun solve(x: List<FloatArray>, y: List<Float>): FloatArray {
        val m = Array(5) { i -> DoubleArray(6) { j ->
            if (j < 5) x.sumOf { (it[i] * it[j]).toDouble() } + (if (i == j && i > 0) 0.05 else 0.0)
            else x.indices.sumOf { (x[it][i] * y[it]).toDouble() } } }
        for (c in 0 until 5) for (r in 0 until 5) if (r != c) {
            val k = m[r][c] / m[c][c]
            for (j in c..5) m[r][j] -= k * m[c][j]
        }
        return FloatArray(5) { (m[it][5] / m[it][it]).toFloat() }
    }

    private fun calibration(ui: CursorService, gx: Float, gy: Float, now: Long) {
        if (calAt == 0L) { calAt = now; calI = 0; rows.clear(); ui.release() }
        ui.target(targets[calI].first * ui.width, targets[calI].second * ui.height)
        val t = now - calAt
        if (t > 800) rows.add(floatArrayOf(gx, gy, targets[calI].first, targets[calI].second))
        if (t < 2000) return
        calAt = now
        if (++calI < targets.size) return
        val mx = rows.map { it[0] }.average().toFloat(); val my = rows.map { it[1] }.average().toFloat()
        val x = rows.map { feat(it[0], it[1], mx, my) }
        val all = floatArrayOf(mx, my) + solve(x, rows.map { it[2] }) + solve(x, rows.map { it[3] })
        ui.cfg().edit().putString("cal", all.joinToString(",")).apply()
        calibrate = false; calAt = 0L; ui.target(-1f, -1f); n = 0
    }

    private fun run(ui: CursorService, action: Int) {
        if (paused && action != 12) return
        when (action) {
            1 -> ui.click()
            2 -> ui.longPress()
            3 -> if (ui.holding) ui.release() else ui.hold()
            4 -> ui.swipe(0, -1); 5 -> ui.swipe(0, 1); 6 -> ui.swipe(-1, 0); 7 -> ui.swipe(1, 0)
            8 -> ui.performGlobalAction(A.GLOBAL_ACTION_BACK)
            9 -> ui.performGlobalAction(A.GLOBAL_ACTION_HOME)
            10 -> ui.performGlobalAction(A.GLOBAL_ACTION_RECENTS)
            11 -> ui.performGlobalAction(A.GLOBAL_ACTION_NOTIFICATIONS)
            12 -> { paused = !paused; if (paused) { ui.release(); ui.hide() } else n = 0 }
            13 -> n = 0
        }
    }

    fun update(yaw: Float, pitch: Float, gx: Float, gy: Float, s: Map<String, Float>, now: Long) {
        val ui = CursorService.instance ?: return
        val c = ui.cfg()
        fun v(k: String) = s[k] ?: 0f
        fun avg(a: String, b: String) = (v(a) + v(b)) / 2
        if (reset) { reset = false; n = 0; paused = false }
        if (calibrate) { calibration(ui, gx, gy, now); return }
        val brow = maxOf(v("browInnerUp"), avg("browOuterUpLeft", "browOuterUpRight"))
        val up = avg("eyeLookUpLeft", "eyeLookUpRight"); val down = avg("eyeLookDownLeft", "eyeLookDownRight")
        val left = avg("eyeLookOutLeft", "eyeLookInRight"); val right = avg("eyeLookInLeft", "eyeLookOutRight")
        val mouth = v("jawOpen")
        // кадр зеркальный: левый глаз пользователя = Right у модели
        val bl = v("eyeBlinkRight"); val br = v("eyeBlinkLeft")
        if (n < 15) {
            ui.target(-1f, -1f); ui.info = "смотрите прямо..."
            if (n == 0) { base.fill(0f); ear0 = 0f; red0 = 0f }
            ear0 += v("ear") / 15; red0 += v("red") / 15
            floatArrayOf(yaw, pitch, brow, up, down, left, right, mouth).forEachIndexed { i, f -> base[i] += f / 15 }
            n++; return
        }
        ui.info = "бр %.0f мрг %.0f/%.0f рот %.0f".format((brow - base[2]) * 100, bl * 100, br * 100, mouth * 100)
        fun action(id: String) = c.getInt("a_$id", GESTURES.first { it.id == id }.action)
        fun thr(id: String) = c.getInt("t_$id", GESTURES.first { it.id == id }.threshold) / 100f
        fun delay(id: String) = c.getInt("d_$id", GESTURES.first { it.id == id }.delay).toLong()

        // закрыты = и модель так считает, и веки реально сошлись относительно вашей нормы
        val closed = bl > thr("blink") && br > thr("blink") && v("ear") < ear0 * 0.6f
        if (!closed) ear0 += (v("ear") - ear0) * 0.03f
        val redUp = v("red") - red0
        val tongue = mouth > 0.08f && redUp > thr("tongue")
        if (mouth < 0.05f) red0 += (v("red") - red0) * 0.02f
        ui.info += " язык %.0f".format(redUp * 100)
        if (closed) {
            if (closedAt == 0L) closedAt = now
            if (now - closedAt >= delay("long") && fired.add("long")) run(ui, action("long"))
        } else if (closedAt != 0L) {
            val len = now - closedAt
            closedAt = 0L; openedAt = now
            if (!fired.remove("long") && len >= delay("blink") && len < delay("blink") + 700 && now - blinkRun > 900) {
                blinkRun = now
                if (action("dbl") == 0) run(ui, action("blink"))
                else if (pendingBlink != 0L) { pendingBlink = 0L; run(ui, action("dbl")) }
                else pendingBlink = now
            }
        }
        if (pendingBlink != 0L && !closed && now - pendingBlink > 600) { pendingBlink = 0L; run(ui, action("blink")) }
        if (paused || closed || now - openedAt < 150) return

        val headOnly = c.getInt("mode", 0) == 0
        val look = up - base[3] > 0.2f
        val active = mapOf(
            "brow" to (brow - base[2] > thr("brow") && !look),
            "winkL" to (bl > thr("winkL") && br < 0.3f), "winkR" to (br > thr("winkR") && bl < 0.3f),
            "tongue" to tongue,
            "mouth" to (!tongue && mouth - base[7] > thr("mouth")),
            "smile" to (avg("mouthSmileLeft", "mouthSmileRight") > thr("smile")),
            "up" to (headOnly && up - base[3] > thr("up")), "down" to (headOnly && down - base[4] > thr("down")),
            "left" to (headOnly && left - base[5] > thr("left")),
            "right" to (headOnly && right - base[6] > thr("right")))
        for ((id, on) in active) {
            if (on) {
                if (holder == id) offAt = 0L
                val start = since.getOrPut(id) { now }
                if (now - start >= delay(id) && fired.add(id)) {
                    val act = action(id)
                    if (act == 3) { ui.hold(); holder = id }
                    else if (act == 14) {
                        // свайп в реальном времени: палец сразу «касается» центра и едет за головой
                        holder = id; offAt = 0L
                        sfx = OneEuro(2f, 0.015f); sfy = OneEuro(2f, 0.015f)
                        restarts = 0
                        sx0 = sfx.filter(headX * ui.width, now); sy0 = sfy.filter(headY * ui.height, now)
                        hist.clear()
                        // палец опускается там, где стоит курсор (или в центре, если так выбрано в настройках)
                        val fromCursor = c.getInt("swipeFrom", 0) == 0 && ox >= 0f
                        baseX = if (fromCursor) ox.coerceIn(1f, ui.width - 1) else ui.width / 2
                        baseY = if (fromCursor) oy.coerceIn(1f, ui.height - 1) else ui.height / 2
                        fingerX = baseX; fingerY = baseY
                        ui.hold(PointF(fingerX, fingerY), 40)
                    }
                    else run(ui, act)
                }
            } else if (holder == id) {
                // отпускаем, только если жест пропал на 250 мс: значения мимики мигают
                if (offAt == 0L) offAt = now
                if (now - offAt < 250) continue
                if (action(id) == 14) fling(ui, now, c.getInt("fling", 10) / 10f)
                ui.release()
                holder = ""; offAt = 0L; since.remove(id); fired.remove(id)
            } else { since.remove(id); fired.remove(id) }
        }
        if (holder != "" && action(holder) == 14) ui.info += "  СВАЙП: ведите головой"
        if (paused) return

        val gainX = c.getInt("gainX", 40) / 10f * Coach.gainMul; val gainY = c.getInt("gainY", 50) / 10f * Coach.gainMul
        val hx = (yaw - base[0]) * gainX * (if (c.getInt("invX", 0) == 1) -1 else 1)
        val hy = (pitch - base[1]) * gainY * (if (c.getInt("invY", 0) == 1) -1 else 1)
        headX = 0.5f + hx; headY = 0.5f + hy
        Coach.tick(c, headX, headY, now, ui.fps, ui.holding)
        // жест касания мог сорваться (приложение или система отменили его): сразу опускаем палец заново
        if (holder != "" && action(holder) == 14 && !ui.holding && now - restartAt > 200 && restarts < 2) {
            restartAt = now; restarts++; hist.clear(); ui.hold(PointF(fingerX, fingerY), 40)
        }
        if (holder != "" && action(holder) == 14 && ui.holding) {
            // палец = центр экрана + смещение головы от начала жеста, обновляется каждый кадр
            val g = c.getInt("swipeGain", 15) / 10f
            val X = (baseX + (sfx.filter(headX * ui.width, now) - sx0) * g).coerceIn(1f, ui.width - 1)
            val Y = (baseY + (sfy.filter(headY * ui.height, now) - sy0) * g).coerceIn(1f, ui.height - 1)
            ui.move(X, Y); ox = X; oy = Y; dwellAt = now; dwelt = true
            fingerX = X; fingerY = Y
            hist.add(floatArrayOf(now.toFloat(), X, Y)); while (hist.size > 14 || (hist.size > 1 && now - hist[0][0] > 350)) hist.removeAt(0)
            return
        }
        var x = headX; var y = headY
        val cal = c.getString("cal", null)?.split(",")?.map { it.toFloat() }
        if (!headOnly && cal != null) {
            val f = feat(gx, gy, cal[0], cal[1])
            x = 0f; y = 0f
            for (i in 0..4) { x += f[i] * cal[2 + i]; y += f[i] * cal[7 + i] }
            if (c.getInt("mode", 0) == 2) { x += hx * 0.5f; y += hy * 0.5f }
        }
        val cut = (3f - c.getInt("smooth", 55) * 0.028f) * Coach.cutMul
        fx.minCutoff = cut; fy.minCutoff = cut
        // пока жест только начинается, курсор стоит, чтобы клик не уехал
        val freeze = !ui.holding && holder == "" && (active["brow"] == true || active["mouth"] == true || active["tongue"] == true)
        val px = fx.filter(x.coerceIn(0f, 1f) * ui.width, now)
        val py = fy.filter(y.coerceIn(0f, 1f) * ui.height, now)
        // мёртвая зона держит курсор на месте, ускорение замедляет мелкие движения
        if (ox < 0) { ox = px; oy = py }
        if (n == 15) { n = 16; ox = px; oy = py; ui.move(ox, oy) }
        val dist = hypot(px - ox, py - oy)
        val dead = c.getInt("dead", 8).toFloat() + Coach.deadAdd
        if (!freeze && dist > dead) {
            val slow = c.getInt("accel", 50) / 100f * 0.8f
            val k = (1f - slow * (1f - minOf(1f, dist / (ui.width * 0.15f)))) * (dist - dead) / dist
            ox += (px - ox) * k; oy += (py - oy) * k
            ui.move(ox, oy)
        }

        val dwell = c.getInt("dwell", 0)
        if (hypot(ox - dwellX, oy - dwellY) > 45f || dwell == 0) { dwellX = ox; dwellY = oy; dwellAt = now; dwelt = false }
        else if (!dwelt && now - dwellAt >= dwell) { dwelt = true; ui.click() }
    }
}
