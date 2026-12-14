package com.eye.ctl

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.*
import android.util.Size
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

class TrackService : LifecycleService() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var provider: ProcessCameraProvider? = null
    private var landmarker: FaceLandmarker? = null
    private val gestures = Gestures()
    private var last = 0L
    @Volatile private var far = false
    private var streak = 0
    private var stillY = 0f; private var stillP = 0f; private var movedAt = 0L
    @Volatile private var alive = true

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == "stop") { stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("t", "Трекинг", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, TrackService::class.java).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "t").setContentTitle("EyeControl работает")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .addAction(Notification.Action.Builder(null, "Стоп", stop).build()).build()
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        else startForeground(1, n)
        if (provider == null) startCamera()
        return START_NOT_STICKY
    }

    private fun create(d: Delegate) = FaceLandmarker.createFromOptions(this,
        FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").setDelegate(d).build())
            .setRunningMode(RunningMode.VIDEO).setNumFaces(1).setOutputFaceBlendshapes(true)
            .setOutputFacialTransformationMatrixes(true).build())

    @Suppress("DEPRECATION")
    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (!alive) return@addListener
            provider = future.get()
            bind()
        }, { r -> main.post(r) })
    }

    @Suppress("DEPRECATION")
    private fun bind() {
            val analysis = ImageAnalysis.Builder().setTargetResolution(if (far) Size(960, 1280) else Size(480, 640))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build()
            analysis.setAnalyzer(worker) { img -> img.use {
                    try { analyze(it) } catch (e: Throwable) {
                        logError(e)
                        landmarker?.close(); landmarker = null
                    }
                } }
            provider?.unbindAll()
            provider?.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
    }

    /** лицо маленькое в кадре = далеко: берём кадр крупнее, вблизи возвращаем обычный */
    private fun adapt(faceSize: Float) {
        val want = when (cfg().getInt("far", 1)) { 1 -> false; 2 -> true
            else -> if (far) faceSize < 0.2f else faceSize < 0.13f }
        streak = if (want != far) streak + 1 else 0
        if (streak < 20) return
        streak = 0; far = want
        main.post { if (alive) bind() }
    }

    private fun analyze(img: ImageProxy) {
        val now = SystemClock.uptimeMillis()
        var step = 1000L / maxOf(5, cfg().getInt("fps", 30))
        if (cfg().getInt("eco", 1) == 1 && now - movedAt > 3000 && CursorService.instance?.holding != true) step = maxOf(step, 62L)
        if (now - last < step - 3) return
        if (last > 0) CursorService.instance?.fps = (1000 / (now - last)).toInt()
        last = now
        val lm = landmarker ?: (if (cfg().getInt("gpu", 0) == 1) create(Delegate.GPU) else create(Delegate.CPU))
            .also { landmarker = it }
        val m = Matrix().apply {
            postRotate(img.imageInfo.rotationDegrees.toFloat())
            postScale(-1f, 1f)
        }
        val src = img.toBitmap()
        val bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        val res = lm.detectForVideo(BitmapImageBuilder(bmp).build(), now)
        val p = res.faceLandmarks().firstOrNull() ?: run { Coach.lost(); return }
        val shapes = res.faceBlendshapes().orElse(null)?.firstOrNull()
            ?.associate { it.categoryName() to it.score() } ?: return
        val w = bmp.width; val h = bmp.height
        // направление "вперёд" головы из 3D-матрицы всего лица (хранится по столбцам)
        val mat = res.facialTransformationMatrixes().orElse(null)?.firstOrNull() ?: return
        val yaw = atan2(mat[8], mat[10]) * 0.5f
        val pitch = -atan2(mat[9], mat[10]) * 0.5f
        val faceSize = hypot((p[263].x() - p[33].x()) * w, (p[263].y() - p[33].y()) * h) / w
        adapt(faceSize)
        // для ИИ-помощника: наклон лица и средняя яркость вокруг носа
        var lum = 0f; var lc = 0
        for (i in -1..1) for (j in -1..1) {
            val x = (p[1].x() * w + i * faceSize * w * 0.3f).toInt(); val y = (p[1].y() * h + j * faceSize * w * 0.3f).toInt()
            if (x < 0 || y < 0 || x >= w || y >= h) continue
            val px = bmp.getPixel(x, y)
            lum += ((px shr 16 and 255) * 299 + (px shr 8 and 255) * 587 + (px and 255) * 114) / 1000f; lc++
        }
        Coach.frame(faceSize, Math.toDegrees(atan2((p[263].y() - p[33].y()) * h, (p[263].x() - p[33].x()) * w).toDouble()).toFloat(),
            p[1].x(), p[1].y(), if (lc > 0) lum / lc else 128f)
        // положение радужки внутри глаза; глаз шире в кадре = больше веса, закрытый почти не считается
        var gx = 0f; var gy = 0f; var sum = 0f
        for ((iris, corners, blink) in listOf(
            Triple(468, 33 to 133, shapes["eyeBlinkRight"] ?: 0f), Triple(473, 362 to 263, shapes["eyeBlinkLeft"] ?: 0f))) {
            val (l, r) = corners
            val ax = (p[r].x() - p[l].x()) * w; val ay = (p[r].y() - p[l].y()) * h
            val len = ax * ax + ay * ay
            if (len < 1f) continue
            val ix = p[iris].x() * w - (p[l].x() + p[r].x()) / 2 * w
            val iy = p[iris].y() * h - (p[l].y() + p[r].y()) / 2 * h
            val k = len * (1.05f - blink)
            gx += k * (ix * ax + iy * ay) / len; gy += k * (iy * ax - ix * ay) / len; sum += k
        }
        if (sum > 0f) { gx /= sum; gy /= sum }
        val look = ((shapes["eyeLookDownLeft"] ?: 0f) + (shapes["eyeLookDownRight"] ?: 0f) -
            (shapes["eyeLookUpLeft"] ?: 0f) - (shapes["eyeLookUpRight"] ?: 0f)) / 2
        val vy = gy + look * 0.15f
        if (abs(yaw - stillY) > 0.012f || abs(pitch - stillP) > 0.012f) {
            stillY = yaw; stillP = pitch; movedAt = now
        }
        // раскрытие век по точкам: при взгляде вниз веки опущены, но не сомкнуты
        fun dist(a: Int, b: Int) = hypot((p[a].x() - p[b].x()) * w, (p[a].y() - p[b].y()) * h)
        val ear = maxOf(dist(159, 145) / maxOf(1f, dist(33, 133)), dist(386, 374) / maxOf(1f, dist(362, 263)))
        // язык: насколько "краснее" участок под нижней губой
        val tx = ((p[17].x() * 0.75f + p[152].x() * 0.25f) * w).toInt()
        val ty = ((p[17].y() * 0.75f + p[152].y() * 0.25f) * h).toInt()
        val rad = maxOf(2, (dist(33, 263) * 0.08f).toInt())
        var red = 0f; var cnt = 0
        for (i in -2..2) for (j in -2..2) {
            val x = tx + i * rad / 2; val y = ty + j * rad / 2
            if (x < 0 || y < 0 || x >= w || y >= h) continue
            val c = bmp.getPixel(x, y)
            val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
            red += (r - g).toFloat() / (r + g + b + 1); cnt++
        }
        val all = shapes + mapOf("ear" to ear, "red" to if (cnt > 0) red / cnt else 0f)
        main.post { if (alive) try { gestures.update(yaw, pitch, gx, vy, all, now) } catch (e: Exception) { logError(e) } }
    }

    override fun onDestroy() {
        alive = false
        provider?.unbindAll()
        worker.execute { landmarker?.close() }
        worker.shutdown()
        CursorService.instance?.hide()
        Coach.reset()
        super.onDestroy()
    }
}
