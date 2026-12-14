package com.eye.ctl

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.widget.*

private const val BG = 0xFF0E1116.toInt()
private const val CARD = 0xFF1B212B.toInt()
private const val ACCENT = 0xFF2F81F7.toInt()
private const val GRAY = 0xFF9AA4B2.toInt()

class MainActivity : Activity() {
    private var tab = 0
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); build() }
    override fun onResume() { super.onResume(); build() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun shape(c: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(14).toFloat() }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun text(t: String, size: Float, c: Int = Color.WHITE) =
        TextView(this).apply { text = t; textSize = size; setTextColor(c) }

    private fun build() {
        val y = if (::scroll.isInitialized) scroll.scrollY else 0
        val root = column().apply { setBackgroundColor(BG); setPadding(dp(16), dp(40), dp(16), dp(16)) }
        root.addView(text("👁 EyeControl", 26f))
        root.addView(text("от nanoprodoctions", 13f, GRAY))
        val cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        root.addView(text((if (cam) "✅" else "❌") + " камера    " +
            (if (CursorService.instance != null) "✅" else "❌") + " служба курсора", 14f, GRAY))

        val tabs = LinearLayout(this)
        listOf("Главная", "Курсор", "Жесты").forEachIndexed { i, name ->
            val b = text(name, 16f).apply {
                gravity = android.view.Gravity.CENTER; setPadding(0, dp(12), 0, dp(12))
                background = shape(if (i == tab) ACCENT else CARD)
                setOnClickListener { tab = i; scroll.scrollTo(0, 0); build() }
            }
            tabs.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(12), dp(3), dp(8)) })
        }
        root.addView(tabs)
        list = column()
        when (tab) { 0 -> home(); 1 -> cursor(); else -> GESTURES.forEach { gestureCard(it) } }
        scroll = ScrollView(this).apply { addView(list) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val bar = LinearLayout(this)
        fun big(t: String, c: Int, f: () -> Unit) {
            val b = text(t, 18f).apply {
                gravity = android.view.Gravity.CENTER; setPadding(0, dp(16), 0, dp(16))
                background = shape(c); setOnClickListener { f() }
            }
            bar.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(8), dp(3), 0) })
        }
        big("▶ Запустить", 0xFF238636.toInt()) { start() }
        big("■ Стоп", 0xFFB62324.toInt()) { stopService(Intent(this, TrackService::class.java)) }
        root.addView(bar)
        setContentView(root)
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun card(title: String, sub: String, f: () -> Unit) {
        val c = column().apply {
            background = shape(CARD); setPadding(dp(16), dp(12), dp(16), dp(12)); setOnClickListener { f() }
        }
        c.addView(text(title, 17f))
        if (sub.isNotEmpty()) c.addView(text(sub, 14f, GRAY))
        list.addView(c, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(4), 0, dp(4)) })
    }

    private fun home() {
        val err = lastError()
        if (err.isNotEmpty()) card("⚠ Последняя ошибка (нажмите, чтобы скопировать)", err.take(400)) {
            getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("error", err))
            toast("Скопировано")
        }
        card("1. Разрешить камеру", "Нужно один раз") {
            requestPermissions(arrayOf(Manifest.permission.CAMERA, "android.permission.POST_NOTIFICATIONS"), 1)
        }
        card("2. Включить службу курсора", "Рисует курсор и нажимает за вас") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        card("🤖 ИИ-помощник", "Подсказки: " + (if (cfg().getInt("coachTips", 1) == 1) "вкл" else "выкл") +
            " · авто-настройка: " + (if (cfg().getInt("coachAuto", 1) == 1) "вкл" else "выкл")) { coach() }
        card("🎯 Выставить центр", "Смотрите прямо секунду") { Gestures.reset = true; toast("Смотрите прямо") }
        card("🏠 Профиль «Вблизи»", "Обычные настройки") {
            preset("far" to 0, "smooth" to 55, "dead" to 8, "magnet" to 60)
        }
        card("🛰 Профиль «Издалека»", "Плавнее, сильнее магнит, без моргания") {
            preset("far" to 2, "smooth" to 75, "dead" to 12, "magnet" to 100, "a_blink" to 0)
        }
        card("🛡 Меньше случайных кликов", "Без моргания, брови строже") {
            preset("a_blink" to 0, "t_brow" to 28, "d_brow" to 150)
        }
        card("♻ Сбросить всё", "") {
            AlertDialog.Builder(this).setTitle("Сбросить все настройки?")
                .setPositiveButton("Да") { _, _ -> cfg().edit().clear().apply(); build() }
                .setNegativeButton("Нет", null).show()
        }
    }

    private fun coach() {
        val c = cfg()
        val tips = c.getInt("coachTips", 1) == 1; val auto = c.getInt("coachAuto", 1) == 1
        AlertDialog.Builder(this).setTitle("🤖 ИИ-помощник").setMessage(Coach.report(c))
            .setPositiveButton(if (tips) "Подсказки: выключить" else "Подсказки: включить") { _, _ ->
                c.edit().putInt("coachTips", if (tips) 0 else 1).apply(); build() }
            .setNeutralButton(if (auto) "Авто: выключить" else "Авто: включить") { _, _ ->
                c.edit().putInt("coachAuto", if (auto) 0 else 1).apply(); build() }
            .setNegativeButton("Закрыть", null).show()
    }

    private fun preset(vararg values: Pair<String, Int>) {
        val e = cfg().edit()
        // «Вблизи» возвращает клики морганием и обычные брови
        listOf("a_blink", "t_brow", "d_brow").forEach { e.remove(it) }
        values.forEach { e.putInt(it.first, it.second) }
        e.apply(); toast("Профиль включён")
    }

    private fun cursor() {
        choice("mode", "Чем водить", arrayOf("Голова", "Глаза (нужна калибровка)", "Глаза + голова"), 0)
        for (s in SLIDERS) {
            val key = s[0] as String; val title = s[1] as String; val def = s[2] as Int; val max = s[3] as Int
            card(title, "${cfg().getInt(key, def)}") { slide(key, title, def, max) }
        }
        card("👀 Калибровать глаза", "Только для режимов с глазами. 9 точек, 20 секунд") {
            AlertDialog.Builder(this).setTitle("Начать калибровку?").setMessage("Займёт около 20 секунд.")
                .setPositiveButton("Начать") { _, _ -> if (start()) Gestures.calibrate = true }
                .setNegativeButton("Отмена", null).show()
        }
        choice("swipeFrom", "Свайп головой начинается", arrayOf("От курсора", "От центра экрана"), 0)
        choice("far", "Режим издалека", arrayOf("Авто", "Выключен", "Всегда"), 1)
        choice("gpu", "Процессор нейросети", arrayOf("CPU (стабильнее)", "GPU"), 0)
        choice("style", "Вид курсора", arrayOf("● Круг", "◯ Кольцо", "⌖ Прицел", "➤ Стрелка", "✚ Крест", "◆ Ромб",
            "★ Звезда", "♥ Сердце", "✨ Свечение", "📡 Радар (пульс)"), 0)
        choice("color", "Цвет курсора", arrayOf("Голубой", "Зелёный", "Красный", "Жёлтый", "Розовый", "Белый", "Оранжевый"), 0)
        choice("invX", "Горизонталь", arrayOf("Обычная", "Перевёрнутая"), 0)
        choice("invY", "Вертикаль", arrayOf("Обычная", "Перевёрнутая"), 0)
        choice("eco", "Экономия батареи в покое", arrayOf("Выключена", "Включена"), 1)
        choice("debug", "Цифры на экране", arrayOf("Скрыть", "Показывать"), 1)
    }

    private fun choice(key: String, title: String, items: Array<String>, def: Int) =
        card(title, items[cfg().getInt(key, def)]) { pick(key, title, items, def) }

    private fun gestureCard(g: G) {
        val action = cfg().getInt("a_${g.id}", g.action)
        card(g.title, "→ " + ACTIONS[action]) {
            val items = mutableListOf("Что делает: ${ACTIONS[action]}")
            if (g.threshold > 0) items.add("Порог (меньше = чувствительнее): ${cfg().getInt("t_${g.id}", g.threshold)}")
            if (g.id != "dbl") items.add("Задержка, мс: ${cfg().getInt("d_${g.id}", g.delay)}")
            AlertDialog.Builder(this).setTitle(g.title).setItems(items.toTypedArray()) { _, i ->
                when {
                    i == 0 -> pick("a_${g.id}", g.title, ACTIONS, g.action)
                    i == 1 && g.threshold > 0 -> slide("t_${g.id}", "Порог, %", g.threshold, 90)
                    else -> slide("d_${g.id}", "Задержка, мс", g.delay, 3000)
                }
            }.show()
        }
    }

    private fun pick(key: String, title: String, items: Array<String>, def: Int) {
        AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(items, cfg().getInt(key, def)) { d, i ->
                cfg().edit().putInt(key, i).apply(); d.dismiss(); build()
            }.show()
    }

    private fun slide(key: String, title: String, def: Int, max: Int) {
        val view = column().apply { setPadding(dp(20), dp(12), dp(20), 0) }
        val label = TextView(this).apply { textSize = 28f; gravity = android.view.Gravity.CENTER }
        val bar = SeekBar(this).apply { this.max = max }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, v: Int, user: Boolean) { label.text = "$v" }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        bar.progress = cfg().getInt(key, def)
        label.text = "${bar.progress}"
        val step = if (max > 500) 50 else 1
        val buttons = LinearLayout(this)
        for ((t, d) in listOf("−" to -step, "+" to step)) buttons.addView(
            Button(this).apply { text = t; textSize = 22f; setOnClickListener { bar.progress = bar.progress + d } },
            LinearLayout.LayoutParams(0, -2, 1f))
        view.addView(label); view.addView(bar); view.addView(buttons)
        AlertDialog.Builder(this).setTitle(title).setView(view)
            .setPositiveButton("OK") { _, _ -> cfg().edit().putInt(key, bar.progress).apply(); build() }
            .setNeutralButton("Стандарт") { _, _ -> cfg().edit().remove(key).apply(); build() }
            .setNegativeButton("Отмена", null).show()
    }

    private fun start(): Boolean {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) toast("Сначала шаг 1")
        else if (CursorService.instance == null) toast("Сначала шаг 2")
        else { startForegroundService(Intent(this, TrackService::class.java)); return true }
        return false
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) { build() }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
