package com.eye.ctl

import android.content.SharedPreferences
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * ИИ-помощник: правила по статистике кадров (размер лица, наклон, свет, пропуски, дрожь, как далеко вы
 * двигаете голову). Это не облачная нейросеть, всё считается на телефоне и никуда не отправляется.
 * Авто-настройка не трогает ваши сохранённые настройки: только множители поверх них.
 */
object Coach {
    class Tip(val short: String, val long: String)

    @Volatile var tips: List<Tip> = emptyList(); private set
    @Volatile var gainMul = 1f; private set
    @Volatile var cutMul = 1f; private set
    @Volatile var deadAdd = 0f; private set
    @Volatile private var seenAt = 0L
    @Volatile private var have = false
    @Volatile private var size = 0.2f
    @Volatile private var roll = 0f
    @Volatile private var nx = 0.5f
    @Volatile private var ny = 0.5f
    @Volatile private var light = 128f
    @Volatile private var lostRate = 0f

    private var wStart = 0L; private var lastEval = 0L; private var recAt = 0L; private var outAt = 0L
    private var minX = 1f; private var maxX = 0f; private var minY = 1f; private var maxY = 0f
    private var n = 0; private var sat = 0
    private var lx = -1f; private var ly = -1f; private var jit = 0.004f

    fun reset() {
        tips = emptyList(); gainMul = 1f; cutMul = 1f; deadAdd = 0f; have = false; lostRate = 0f
        wStart = 0L; lastEval = 0L; outAt = 0L; lx = -1f; jit = 0.004f
    }

    /** из потока камеры: размер лица (доля ширины кадра), наклон, положение носа в кадре, яркость */
    fun frame(sz: Float, rollDeg: Float, x: Float, y: Float, lum: Float) {
        if (!have) { size = sz; roll = abs(rollDeg); nx = x; ny = y; light = lum; have = true }
        else {
            size += (sz - size) * 0.08f; roll += (abs(rollDeg) - roll) * 0.08f
            nx += (x - nx) * 0.08f; ny += (y - ny) * 0.08f; light += (lum - light) * 0.05f
        }
        lostRate *= 0.99f
        seenAt = SystemClock.uptimeMillis()
    }

    fun lost() { lostRate += (1f - lostRate) * 0.03f }

    /** раз в кадр из Gestures: hx, hy = положение головы на экране (0..1, за пределами = упёрлись в край) */
    fun tick(c: SharedPreferences, hx: Float, hy: Float, now: Long, fps: Int, busy: Boolean) {
        val auto = c.getInt("coachAuto", 1) == 1
        val showTips = c.getInt("coachTips", 1) == 1
        if (!auto) { gainMul = 1f; cutMul = 1f; deadAdd = 0f }
        if (!auto && !showTips) { tips = emptyList(); return }
        if (wStart == 0L) { wStart = now; lastEval = now }
        minX = min(minX, hx); maxX = max(maxX, hx); minY = min(minY, hy); maxY = max(maxY, hy)
        n++
        val out = hx < 0f || hx > 1f || hy < 0f || hy > 1f
        if (out) sat++
        if (lx >= 0f) { val d = hypot(hx - lx, hy - ly); if (d < 0.02f) jit += (d - jit) * 0.03f }
        lx = hx; ly = hy
        if (out) { if (outAt == 0L) outAt = now } else outAt = 0L
        if (now - lastEval < 1000) return
        lastEval = now

        val t = ArrayList<Tip>()
        if (have && now - seenAt < 2000) {
            if (lostRate > 0.25f) t += Tip("Лицо пропадает из кадра",
                "Лицо часто пропадает из кадра: поправьте телефон, чтобы лицо было видно целиком.")
            if (size < 0.12f) t += Tip("Далеко: придвиньтесь",
                "Лицо маленькое в кадре (%.0f%%): придвиньтесь или включите «Режим издалека».".format(size * 100))
            else if (size > 0.40f) t += Tip("Слишком близко: отодвиньтесь",
                "Лицо занимает %.0f%% кадра: отодвиньтесь, иначе края лица обрезаются.".format(size * 100))
            if (light < 70f) t += Tip("Темно: добавьте света", "Слишком темно, лицо плохо видно: включите свет или повернитесь к окну.")
            else if (light > 225f) t += Tip("Пересвет: уберите яркий свет", "Лицо пересвечено: уберите яркий свет за собой или перед лицом.")
            if (roll > 14f) t += Tip("Выровняйте голову или телефон",
                "Лицо в кадре наклонено на %.0f°: выровняйте голову или телефон, иначе курсор будет уходить вбок.".format(roll))
            if (nx < 0.3f) t += Tip("Сдвиньте телефон левее", "Лицо у левого края кадра: сдвиньте телефон левее или сядьте правее.")
            else if (nx > 0.7f) t += Tip("Сдвиньте телефон правее", "Лицо у правого края кадра: сдвиньте телефон правее или сядьте левее.")
            if (ny < 0.25f) t += Tip("Поднимите телефон выше", "Лицо у верхнего края кадра: поднимите телефон выше.")
            else if (ny > 0.75f) t += Tip("Опустите телефон ниже", "Лицо у нижнего края кадра: опустите телефон ниже.")
            if (fps in 1..11) t += Tip("Низкий FPS ($fps)",
                "Низкий FPS ($fps): закройте лишние приложения, режим «Издалека» тяжелее обычного.")
            if (outAt != 0L && now - outAt > 5000) t += Tip("Курсор у края: нажмите «центр»",
                "Курсор долго стоит у края экрана: центр сдвинулся, нажмите «Выставить центр».")
            if (now - recAt < 6000) t += Tip("Центр переставлен", "Курсор долго стоял у края, поэтому центр переставлен автоматически.")
        }
        tips = t

        if (auto && have) {
            // далеко или шумно: плавнее и больше мёртвая зона; близко и чисто: резче
            val far = ((0.22f - size) / 0.09f).coerceIn(0f, 1f)
            val noisy = ((jit - 0.006f) / 0.012f).coerceIn(0f, 1f)
            val cutT = 1f - 0.3f * far - 0.2f * noisy
            val deadT = 6f * far + 3f * noisy
            cutMul += (cutT - cutMul) * 0.2f; deadAdd += (deadT - deadAdd) * 0.2f
            if (outAt != 0L && now - outAt > 8000 && now - recAt > 30000 && !busy) {
                recAt = now; outAt = 0L; Gestures.reset = true
            }
        }
        if (now - wStart >= 10000) {
            val span = max(maxX - minX, maxY - minY)
            if (auto && n > 100 && span > 0.08f) {
                // голову приходится двигать слишком далеко: усиливаем; упираетесь в края: ослабляем
                if (sat.toFloat() / n > 0.25f) gainMul = max(0.7f, gainMul * 0.94f)
                else if (span < 0.35f && sat == 0) gainMul = min(1.3f, gainMul * 1.03f)
            }
            wStart = now; n = 0; sat = 0; minX = 1f; maxX = 0f; minY = 1f; maxY = 0f
        }
    }

    fun report(c: SharedPreferences): String {
        if (!have || SystemClock.uptimeMillis() - seenAt > 3000)
            return "Запустите слежение и посидите несколько секунд: тогда я посмотрю на вас и подскажу.\n\n" +
                "Как это работает: правила по статистике кадров (размер лица, наклон, свет, дрожь курсора). " +
                "Это не облачная нейросеть, ничего не уходит с телефона."
        val sb = StringBuilder()
        val dist = if (size < 0.12f) "далеко" else if (size > 0.40f) "слишком близко" else "нормально"
        val lit = if (light < 70f) "темно" else if (light > 225f) "пересвет" else "нормально"
        sb.append("Лицо в кадре: %.0f%% (%s)\n".format(size * 100, dist))
        sb.append("Наклон: %.0f°\nСвет: %s\nПропуски лица: %.0f%%\n".format(roll, lit, lostRate * 100))
        if (c.getInt("coachAuto", 1) == 1)
            sb.append("\nАвто-настройка сейчас: усиление ×%.2f, резкость ×%.2f, мёртвая зона +%.0f\n".format(gainMul, cutMul, deadAdd))
        sb.append("\n")
        val t = tips
        if (t.isEmpty()) sb.append("Всё отлично, подсказок нет.") else t.forEach { sb.append("• ").append(it.long).append("\n") }
        return sb.toString().trimEnd()
    }
}
