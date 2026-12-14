package com.eye.ctl

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File

fun Context.logError(e: Throwable) {
    try { File(filesDir, "error.txt").writeText(Log.getStackTraceString(e).take(3000)) } catch (_: Exception) {}
}

/** последняя ошибка: из кода или, на Android 11+, системная причина падения */
fun Context.lastError(): String {
    val f = File(filesDir, "error.txt")
    var s = if (f.exists()) f.readText() else ""
    if (Build.VERSION.SDK_INT >= 30) {
        val x = getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()
        if (x != null && x.reason in listOf(4, 5, 6)) s = "exit ${x.reason}: ${x.description}\n$s"
    }
    return s
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e -> logError(e); system?.uncaughtException(t, e) }
    }
}
