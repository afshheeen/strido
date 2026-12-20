package com.coldchocolate.strido.pose

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.Closeable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Reads frames from a video the user picked, in memory. The video is only read: it is never
 * copied, and no frame is written anywhere.
 */
class VideoSource(ctx: Context, uri: Uri) : Closeable {
    private val mmr = MediaMetadataRetriever()
    val name: String
    val durationMs: Long
    private val frameCount: Int
    private val rotation: Int
    private val rawW: Int
    private val rawH: Int
    /** Decided on the first frame: whether the decoder already applied the video's rotation. */
    private var rotateSelf: Boolean? = null

    init {
        mmr.setDataSource(ctx, uri)
        fun meta(k: Int) = mmr.extractMetadata(k)
        require(meta(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes") { "This file has no video track" }
        durationMs = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        frameCount = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull() ?: -1
        rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        rawW = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        rawH = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        name = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "video"
        require(durationMs > 0) { "Couldn't read the video's length" }
    }

    val fps: Double get() = if (frameCount > 0) frameCount * 1000.0 / durationMs else 30.0

    /** A frame near [ms] (or the exact frame when [exact] is true), for choosing the start point and idle display. */
    fun preview(ms: Long, exact: Boolean = false): Bitmap? {
        val opt = if (exact) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        return mmr.getFrameAtTime(ms * 1000, opt)?.let { prepare(it) }
    }

    /**
     * Calls [onFrame] with every frame from [startMs] (up to ~30 per second of video), its time in
     * the video in ms, and progress 0–1. Stops when [onFrame] returns false.
     */
    suspend fun forEachFrame(startMs: Long, onFrame: suspend (Bitmap, Double, Float) -> Boolean) {
        val span = (durationMs - startMs).coerceAtLeast(1).toFloat()
        if (frameCount > 0 && byIndex(startMs, span, onFrame)) return
        // Fallback for files that don't report a frame count: step through by time (slower).
        var t = startMs.toDouble()
        while (t < durationMs) {
            currentCoroutineContext().ensureActive()
            val b = mmr.getFrameAtTime((t * 1000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST) ?: break
            if (!onFrame(prepare(b), t, ((t - startMs) / span).toFloat())) return
            t += 1000.0 / 15
        }
    }

    /** Decodes frames in order, a few at a time. Returns false if this decoder can't do it. */
    private suspend fun byIndex(startMs: Long, span: Float, onFrame: suspend (Bitmap, Double, Float) -> Boolean): Boolean {
        val frameMs = durationMs.toDouble() / frameCount
        val first = (startMs / frameMs).toInt().coerceIn(0, frameCount - 1)
        val stride = if (fps > 40) 2 else 1               // 60 fps clips: every other frame is plenty
        val bytes = max(1L, rawW.toLong() * rawH * 4)
        val batch = (48L * 1024 * 1024 / bytes).toInt().coerceIn(1, 8)   // keep decoded frames under ~48 MB
        var idx = first
        while (idx < frameCount) {
            currentCoroutineContext().ensureActive()
            val n = min(batch, frameCount - idx)
            val list = try { mmr.getFramesAtIndex(idx, n) } catch (e: Exception) {
                if (idx == first) return false else throw e
            }
            for ((k, raw) in list.withIndex()) {
                val i = idx + k
                if ((i - first) % stride != 0) { raw.recycle(); continue }
                val t = i * frameMs
                if (!onFrame(prepare(raw), t, ((t - startMs) / span).toFloat())) {
                    // Recycle remaining unused frames in this batch before returning.
                    for (j in (k + 1) until list.size) list[j].recycle()
                    return true
                }
            }
            idx += n
        }
        return true
    }

    /** Turns a decoded frame upright and scales it to at most 960 px on the long edge for crisp display. */
    private fun prepare(raw: Bitmap): Bitmap {
        val turn = rotateSelf ?: (rotation % 180 != 0 && rawW != rawH && raw.width == rawW && raw.height == rawH)
            .also { rotateSelf = it }
        val scale = min(1f, 960f / max(raw.width, raw.height))
        if (!turn && scale >= 1f) return raw
        val m = Matrix().apply {
            if (scale < 1f) postScale(scale, scale)
            if (turn) postRotate(rotation.toFloat())
        }
        val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        if (out !== raw) raw.recycle()
        return out
    }

    override fun close() {
        try { mmr.release() } catch (_: Throwable) {}
    }
}

/** Pose Landmarker in video mode: one frame at a time, with the video's own timestamps. */
class VideoPose(private val ctx: Context) : Closeable {
    var delegate = "GPU"
        private set
    private var lmk: PoseLandmarker = try { build(Delegate.GPU) } catch (_: Throwable) { delegate = "CPU"; build(Delegate.CPU) }
    private var lastTs = -1L
    private var frames = 0
    private var found = 0

    private fun build(d: Delegate): PoseLandmarker {
        val base = BaseOptions.builder().setModelAssetPath("pose_landmarker_full.task").setDelegate(d).build()
        val opts = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.VIDEO)
            .setNumPoses(1)
            .setMinPoseDetectionConfidence(0.4f)
            .setMinPosePresenceConfidence(0.4f)
            .setMinTrackingConfidence(0.4f)
            .build()
        return PoseLandmarker.createFromOptions(ctx, opts)
    }

    private fun toCpu() {
        try { lmk.close() } catch (_: Throwable) {}
        delegate = "CPU"
        lmk = build(Delegate.CPU)
    }

    fun detect(b: Bitmap, tMs: Double): PoseFrame? {
        var ts = tMs.roundToInt().toLong()
        if (ts <= lastTs) ts = lastTs + 1
        lastTs = ts
        val start = SystemClock.uptimeMillis()
        val result = try {
            lmk.detectForVideo(BitmapImageBuilder(b).build(), ts)
        } catch (e: Throwable) {
            if (delegate != "GPU") throw e
            toCpu()
            lmk.detectForVideo(BitmapImageBuilder(b).build(), ts)
        }
        val f = poseFrameOf(result, b.width, b.height, tMs, SystemClock.uptimeMillis() - start)
        frames++
        if (f != null) found++
        // Same safeguard as the live engine: a GPU that never finds anyone is probably broken.
        if (delegate == "GPU" && found == 0 && frames >= 90) toCpu()
        return f
    }

    override fun close() {
        try { lmk.close() } catch (_: Throwable) {}
    }
}
