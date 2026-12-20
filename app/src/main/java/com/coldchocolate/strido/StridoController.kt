package com.coldchocolate.strido

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import com.coldchocolate.strido.data.AuditSnapshot
import com.coldchocolate.strido.data.StorageAuditor
import com.coldchocolate.strido.pose.CameraController
import com.coldchocolate.strido.pose.Kin
import com.coldchocolate.strido.pose.LevelSensor
import com.coldchocolate.strido.pose.PoseEngine
import com.coldchocolate.strido.pose.PoseFrame
import com.coldchocolate.strido.pose.Quality
import com.coldchocolate.strido.pose.QualityCheck
import com.coldchocolate.strido.pose.SidePicker
import com.coldchocolate.strido.pose.VideoPose
import com.coldchocolate.strido.pose.VideoSource
import com.coldchocolate.strido.pose.brightness
import com.coldchocolate.strido.tests.PlanItem
import com.coldchocolate.strido.tests.Readout
import com.coldchocolate.strido.tests.TestKind
import com.coldchocolate.strido.tests.TestResult
import com.coldchocolate.strido.tests.TestRun
import com.coldchocolate.strido.tests.newRun
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

enum class Phase { IDLE, COUNTDOWN, RUNNING, DONE }

private data class DecodedFrame(val bmp: Bitmap, val tMs: Double)

class StridoController(private val ctx: Context) {
    val frame = MutableStateFlow<PoseFrame?>(null)
    val quality = MutableStateFlow(Quality(0, "Starting camera"))
    val fps = MutableStateFlow(0f)
    val readout = MutableStateFlow<Readout?>(null)
    val phase = MutableStateFlow(Phase.IDLE)
    val error = MutableStateFlow<String?>(null)
    val sideLeft = MutableStateFlow(true)
    /** The latest spoken cue from an exercise (id makes repeats of the same words count). */
    val cue = MutableStateFlow<Pair<Int, String>?>(null)
    private var cueId = 0
    /** The physio's plan for the selected exercise, if it is one. */
    var plan: PlanItem? = null
        private set

    /** External feed: current frame and active pose delegate. */
    val videoFrame = MutableStateFlow<Bitmap?>(null)
    val videoDelegate = MutableStateFlow("GPU")
    @Volatile var videoMode = false
        private set
    private var videoJob: Job? = null
    private var previewJob: Job? = null
    private var videoPose: VideoPose? = null
    private var goSignal: CompletableDeferred<Unit>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    var kind: TestKind = TestKind.STS
        private set
    var result: TestResult? = null
        private set
    var auditBefore: AuditSnapshot? = null
        private set

    val level = LevelSensor(ctx)
    val engine: PoseEngine = PoseEngine(ctx, { f, t -> if (!videoMode) onPose(f, t, level.tilt.value, engine.stats.brightness) }) {
        if (!videoMode) error.value = it
    }
    val camera = CameraController(ctx, engine)

    private val side = SidePicker()
    private val lock = Any()
    private val poseLock = Any()
    private var run: TestRun? = null
    private val frameTimes = ArrayDeque<Double>()

    fun select(k: TestKind, p: PlanItem? = if (k == kind) plan else null) {
        plan = p
        useVideo(false)
        synchronized(lock) {
            kind = k; run = null; result = null
        }
        phase.value = Phase.IDLE
        readout.value = null
    }

    fun begin() {
        auditBefore = StorageAuditor.snapshot(ctx)
        synchronized(lock) {
            run = newRun(kind, plan)
            result = null
        }
        phase.value = Phase.RUNNING
    }

    fun stop() {
        videoJob?.cancel()
        videoJob = null
        goSignal = null
        synchronized(lock) {
            val r = run ?: return
            result = finish(r)
            run = null
        }
        phase.value = Phase.DONE
    }

    private fun finish(r: TestRun): TestResult = r.result()

    /** Switches between the live camera and an external video feed. */
    fun useVideo(on: Boolean) {
        videoJob?.cancel()
        videoJob = null
        previewJob?.cancel()
        previewJob = null
        goSignal = null
        videoMode = on
        videoFrame.value = null
        frameTimes.clear()
        error.value = null
        if (!on) {
            closeVideoPose()
        } else {
            quality.value = Quality(100, null, emptyList())
            readout.value = null
            fps.value = 30f
            frame.value = null
        }
    }

    private fun ensureVideoPose(): VideoPose = synchronized(poseLock) {
        videoPose ?: VideoPose(ctx).also {
            videoPose = it
            videoDelegate.value = it.delegate
        }
    }

    private fun closeVideoPose() {
        val old = synchronized(poseLock) { videoPose.also { videoPose = null } }
        old?.close()
    }

    /**
     * Runs pose detection on the chosen start frame so the idle screen shows a live skeleton,
     * knee angle, quality badge, leg side, and readout immediately—matching the live camera view.
     */
    fun loadVideoPreview(bmp: Bitmap, startMs: Long, clipFps: Double) {
        previewJob?.cancel()
        videoFrame.value = bmp
        val displayFps = (if (clipFps > 40.0) clipFps / 2.0 else clipFps).toFloat().coerceIn(15f, 30f)
        fps.value = displayFps
        previewJob = scope.launch {
            try {
                // Fresh pose landmarker for the newly picked start frame.
                closeVideoPose()
                val pose = ensureVideoPose()
                val f = synchronized(poseLock) { pose.detect(bmp, startMs.toDouble()) }
                val bright = brightness(bmp)
                videoDelegate.value = pose.delegate
                if (videoMode && phase.value == Phase.IDLE) {
                    applyPreviewPose(f, bright)
                }
            } catch (_: CancellationException) {
            } catch (_: Throwable) {
                // Keep the preview frame visible even if single-frame detection fails.
            }
        }
    }

    private fun applyPreviewPose(f: PoseFrame?, bright: Int) {
        side.update(f)
        sideLeft.value = side.left
        val q = QualityCheck.eval(f, side.left, fps.value.coerceAtLeast(15f), 0f, bright)
        frame.value = f
        quality.value = q
        val knee = f?.let { Kin.kneeFlex(it, side.left).roundToInt().toString() } ?: "—"
        readout.value = Readout(knee, "° knee bend", q.reason ?: "Ready")
    }

    /**
     * Pre-warms video decoding and pose tracking during the 3-2-1 countdown so playback begins
     * smoothly at 1.0x real-time speed the instant [beginVideo] is called.
     */
    fun prepareVideo(uri: Uri, startMs: Long) {
        videoJob?.cancel()
        previewJob?.cancel()
        error.value = null
        val signal = CompletableDeferred<Unit>()
        goSignal = signal
        videoJob = scope.launch {
            val channel = Channel<DecodedFrame>(capacity = 4)
            var producer: Job? = null
            try {
                val pose = ensureVideoPose()
                producer = launch(Dispatchers.IO) {
                    try {
                        VideoSource(ctx, uri).use { src ->
                            src.forEachFrame(startMs) { bmp, tMs, _ ->
                                ensureActive()
                                channel.send(DecodedFrame(bmp, tMs))
                                true
                            }
                        }
                    } catch (_: CancellationException) {
                    } catch (e: Throwable) {
                        error.value = "Couldn't read the feed: ${e.message}"
                    } finally {
                        channel.close()
                    }
                }

                // Wait for the 3-2-1 countdown to finish ("Go").
                signal.await()

                var wallStartMs = -1L
                var firstFrameMs = Double.NaN
                var n = 0
                var bright = -1
                var item = channel.receiveCatching().getOrNull()
                while (item != null) {
                    ensureActive()
                    if (phase.value != Phase.RUNNING) break
                    if (wallStartMs < 0L) {
                        wallStartMs = SystemClock.elapsedRealtime()
                        firstFrameMs = item.tMs
                    }

                    // Keep-latest drop: if decoding/inference ever falls >80 ms behind real time
                    // and newer decoded frames are ready, skip stale ones so playback stays 1.0x.
                    var cur: DecodedFrame = item
                    while (true) {
                        val target = (cur.tMs - firstFrameMs).toLong().coerceAtLeast(0L)
                        val behind = (SystemClock.elapsedRealtime() - wallStartMs) - target
                        if (behind <= 80L) break
                        val newer = channel.tryReceive().getOrNull() ?: break
                        cur = newer
                    }

                    val f = synchronized(poseLock) { pose.detect(cur.bmp, cur.tMs) }
                    if (n++ % 15 == 0) bright = brightness(cur.bmp)

                    val target = (cur.tMs - firstFrameMs).toLong().coerceAtLeast(0L)
                    val waitMs = target - (SystemClock.elapsedRealtime() - wallStartMs)
                    if (waitMs > 1L) delay(waitMs)

                    ensureActive()
                    if (phase.value != Phase.RUNNING) break
                    videoFrame.value = cur.bmp
                    videoDelegate.value = pose.delegate
                    onPose(f, cur.tMs, 0f, bright)

                    item = channel.receiveCatching().getOrNull()
                }
            } catch (_: CancellationException) {
            } catch (e: Throwable) {
                error.value = "Couldn't read the feed: ${e.message}"
            } finally {
                channel.close()
                producer?.cancel()
            }
            // End of clip before the test finished by itself.
            if (phase.value == Phase.RUNNING) stop()
        }
    }

    /** Releases the pre-warmed external feed pipeline to run at 1.0x real-time speed. */
    fun beginVideo() {
        auditBefore = StorageAuditor.snapshot(ctx)
        frameTimes.clear()
        synchronized(lock) {
            run = newRun(kind, plan)
            result = null
        }
        phase.value = Phase.RUNNING
        goSignal?.complete(Unit)
    }

    fun reset() = select(kind)

    private fun onPose(f: PoseFrame?, t: Double, tilt: Float, bright: Int) {
        // frame rate over the last second
        frameTimes.addLast(t)
        while (frameTimes.size > 1 && t - frameTimes.first() > 1000) frameTimes.removeFirst()
        if (frameTimes.size > 1) fps.value = (frameTimes.size - 1) * 1000f / (t - frameTimes.first()).toFloat()

        side.update(f)
        sideLeft.value = side.left
        val q = QualityCheck.eval(f, side.left, fps.value, tilt, bright)
        frame.value = f
        quality.value = q

        var done = false
        synchronized(lock) {
            val r = run
            if (r != null && phase.value == Phase.RUNNING) {
                r.frame(f, t, q, side.left)
                readout.value = r.readout()
                r.takeCue()?.let { cue.value = ++cueId to it }
                if (r.finished) {
                    result = finish(r); run = null; done = true
                }
            } else if (phase.value != Phase.DONE) {
                val knee = f?.let { Kin.kneeFlex(it, side.left).roundToInt().toString() } ?: "—"
                readout.value = Readout(knee, "° knee bend", q.reason ?: "Ready")
            }
        }
        if (done) phase.value = Phase.DONE
    }

    fun close() {
        scope.cancel()
        closeVideoPose()
        camera.unbind()
        engine.close()
        level.stop()
    }
}
