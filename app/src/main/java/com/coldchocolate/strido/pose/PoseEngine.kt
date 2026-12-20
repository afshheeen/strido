package com.coldchocolate.strido.pose

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import java.util.concurrent.ConcurrentHashMap

/** Live counters shown on screen so problems on a real phone can be seen without a cable. */
data class EngineStats(
    val delegate: String = "-",
    val framesIn: Int = 0,
    val results: Int = 0,
    val withPose: Int = 0,
    val imgW: Int = 0,
    val imgH: Int = 0,
    val rotation: Int = 0,
    val brightness: Int = -1,
    val lastError: String? = null,
)

/**
 * Runs MediaPipe Pose Landmarker on camera frames, on-device.
 * Frames are converted in memory, passed to the model and dropped. Nothing is written anywhere.
 *
 * Starts on the GPU. It rebuilds itself on the CPU if the GPU path reports an error, or if it
 * has never found a person after [FALLBACK_AFTER] results (about 10 s), which points to a broken
 * GPU driver rather than an empty room. The long wait stops a few seconds of nobody in view
 * from pushing a working GPU onto the slower CPU.
 */
class PoseEngine(
    private val ctx: Context,
    private val onResult: (PoseFrame?, Double) -> Unit,
    private val onError: (String) -> Unit,
) {
    @Volatile var delegateName = "GPU"
        private set
    @Volatile var stats = EngineStats()
        private set

    @Volatile private var landmarker: PoseLandmarker? = null
    @Volatile private var wantCpu = false
    private var lastTs = 0L
    private val pending = ConcurrentHashMap<Long, Pair<Double, Long>>()
    private var framesIn = 0
    @Volatile private var results = 0
    @Volatile private var withPose = 0
    @Volatile private var lastError: String? = null

    init {
        landmarker = try {
            build(Delegate.GPU)
        } catch (e: Throwable) {
            lastError = "GPU init: ${e.message}"
            delegateName = "CPU"
            tryBuildCpu()
        }
    }

    private fun tryBuildCpu(): PoseLandmarker? = try {
        build(Delegate.CPU)
    } catch (e: Throwable) {
        lastError = "CPU init: ${e.message}"
        onError("Pose model failed to load: ${e.message}")
        null
    }

    private fun build(delegate: Delegate): PoseLandmarker {
        val base = BaseOptions.builder()
            .setModelAssetPath("pose_landmarker_full.task")
            .setDelegate(delegate)
            .build()
        val opts = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumPoses(1)
            .setMinPoseDetectionConfidence(0.4f)
            .setMinPosePresenceConfidence(0.4f)
            .setMinTrackingConfidence(0.4f)
            .setResultListener { r: PoseLandmarkerResult, img: MPImage -> handle(r, img) }
            .setErrorListener { e ->
                lastError = e.message ?: "Pose error"
                if (delegateName == "GPU") wantCpu = true
                onError(lastError!!)
            }
            .build()
        return PoseLandmarker.createFromOptions(ctx, opts)
    }

    /** Called on the camera analysis thread. */
    fun process(proxy: ImageProxy) {
        if (wantCpu && delegateName == "GPU") switchToCpu()
        val lmk = landmarker
        if (lmk == null) { proxy.close(); return }
        try {
            val tFrameMs = proxy.imageInfo.timestamp / 1_000_000.0
            val raw = proxy.toBitmap()
            val rot = proxy.imageInfo.rotationDegrees
            val upright = if (rot != 0) {
                val m = Matrix().apply { postRotate(rot.toFloat()) }
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            } else raw
            framesIn++
            val bright = if (framesIn % 15 == 1) brightness(upright) else stats.brightness
            stats = EngineStats(delegateName, framesIn, results, withPose, upright.width, upright.height, rot, bright, lastError)

            var ts = SystemClock.uptimeMillis()
            if (ts <= lastTs) ts = lastTs + 1
            lastTs = ts
            if (pending.size > 30) pending.keys.filter { it < ts - 2000 }.forEach { pending.remove(it) }
            pending[ts] = tFrameMs to SystemClock.uptimeMillis()
            lmk.detectAsync(BitmapImageBuilder(upright).build(), ts)
        } catch (e: Throwable) {
            lastError = "Frame: ${e.message}"
            onError(lastError!!)
        } finally {
            proxy.close()
        }
    }

    private fun switchToCpu() {
        val old = landmarker
        landmarker = null
        try { old?.close() } catch (_: Throwable) {}
        delegateName = "CPU"
        results = 0; withPose = 0
        landmarker = tryBuildCpu()
    }

    private fun handle(result: PoseLandmarkerResult, image: MPImage) {
        results++
        val meta = pending.remove(result.timestampMs())
        val tMs = meta?.first ?: result.timestampMs().toDouble()
        val infer = meta?.let { SystemClock.uptimeMillis() - it.second } ?: 0L
        val f = poseFrameOf(result, image.width, image.height, tMs, infer)
        if (f == null) {
            if (delegateName == "GPU" && withPose == 0 && results >= FALLBACK_AFTER) wantCpu = true
            onResult(null, tMs); return
        }
        withPose++
        onResult(f, tMs)
    }

    fun close() {
        landmarker?.close()
        landmarker = null
    }

    private companion object { const val FALLBACK_AFTER = 300 }
}

/** Converts the first detected person into a [PoseFrame], or null when nobody was found. */
internal fun poseFrameOf(result: PoseLandmarkerResult, w: Int, h: Int, tMs: Double, infer: Long): PoseFrame? {
    val poses = result.landmarks()
    if (poses.isEmpty()) return null
    val p = poses[0]
    val arr = FloatArray(33 * 4)
    for (i in 0 until minOf(33, p.size)) {
        val l = p[i]
        arr[i * 4] = l.x()
        arr[i * 4 + 1] = l.y()
        arr[i * 4 + 2] = l.z()
        arr[i * 4 + 3] = l.visibility().orElse(1f)
    }
    return PoseFrame(arr, w, h, tMs, infer)
}

/** Mean brightness 0-255 from a coarse grid; 0 means the camera is sending black frames. */
internal fun brightness(b: Bitmap): Int {
        var sum = 0L; var n = 0
        val stepX = (b.width / 16).coerceAtLeast(1); val stepY = (b.height / 12).coerceAtLeast(1)
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                val c = b.getPixel(x, y)
                sum += ((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF); n += 3
                x += stepX
            }
            y += stepY
        }
        return if (n == 0) -1 else (sum / n).toInt()
}
