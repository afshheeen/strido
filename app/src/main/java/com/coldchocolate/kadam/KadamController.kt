package com.coldchocolate.kadam

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.coldchocolate.kadam.data.AuditSnapshot
import com.coldchocolate.kadam.data.StorageAuditor
import com.coldchocolate.kadam.pose.CameraController
import com.coldchocolate.kadam.pose.Kin
import com.coldchocolate.kadam.pose.LevelSensor
import com.coldchocolate.kadam.pose.PoseEngine
import com.coldchocolate.kadam.pose.PoseFrame
import com.coldchocolate.kadam.pose.Quality
import com.coldchocolate.kadam.pose.QualityCheck
import com.coldchocolate.kadam.pose.SidePicker
import com.coldchocolate.kadam.pose.VideoPose
import com.coldchocolate.kadam.pose.VideoSource
import com.coldchocolate.kadam.pose.brightness
import com.coldchocolate.kadam.tests.Readout
import com.coldchocolate.kadam.tests.PlanItem
import com.coldchocolate.kadam.tests.TestKind
import com.coldchocolate.kadam.tests.TestResult
import com.coldchocolate.kadam.tests.TestRun
import com.coldchocolate.kadam.tests.newRun
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

enum class Phase { IDLE, COUNTDOWN, RUNNING, DONE }

class KadamController(private val ctx: Context) {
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

    /** Video mode: the frame being analysed (shown instead of the camera) and how far through the clip. */
    val videoFrame = MutableStateFlow<Bitmap?>(null)
    val videoProgress = MutableStateFlow(0f)
    @Volatile var videoMode = false
        private set
    private var videoStartMs = 0L
    private var videoJob: Job? = null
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
        synchronized(lock) {
            val r = run ?: return
            result = finish(r)
            run = null
        }
        phase.value = Phase.DONE
    }

    private fun finish(r: TestRun): TestResult {
        val res = r.result()
        if (!videoMode) return res
        val from = String.format(Locale.US, "%.1f", videoStartMs / 1000.0)
        return res.copy(notes = res.notes + "Measured from a recorded video, starting $from s in. The video was only read, not saved.")
    }

    /** Switches between the live camera and a recorded video. */
    fun useVideo(on: Boolean) {
        videoJob?.cancel()
        videoMode = on
        videoFrame.value = null
        videoProgress.value = 0f
        frameTimes.clear()
        error.value = null
        if (on) {
            quality.value = Quality(100, null, emptyList())
            readout.value = null
            fps.value = 0f
        }
    }

    /** Runs the selected test on a video, from [startMs] into the clip, as fast as the phone can. */
    fun runVideo(uri: Uri, startMs: Long) {
        if (videoJob?.isActive == true) return
        auditBefore = StorageAuditor.snapshot(ctx)
        videoStartMs = startMs
        frameTimes.clear()
        error.value = null
        synchronized(lock) { run = newRun(kind, plan); result = null }
        phase.value = Phase.RUNNING
        videoJob = scope.launch {
            try {
                VideoSource(ctx, uri).use { src ->
                    VideoPose(ctx).use { pose ->
                        var n = 0
                        var bright = -1
                        src.forEachFrame(startMs) { bmp, tMs, progress ->
                            ensureActive()
                            val f = pose.detect(bmp, tMs)
                            if (n++ % 15 == 0) bright = brightness(bmp)
                            videoFrame.value = bmp
                            videoProgress.value = progress
                            onPose(f, tMs, 0f, bright)   // no tilt check: the phone that filmed it isn't this one
                            phase.value == Phase.RUNNING
                        }
                    }
                }
            } catch (_: CancellationException) {
            } catch (e: Throwable) {
                error.value = "Couldn't read the video: ${e.message}"
            }
            // End of the clip (or Stop) before the test finished by itself.
            if (phase.value == Phase.RUNNING) stop()
        }
    }

    fun cancelVideo() { videoJob?.cancel() }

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
        camera.unbind()
        engine.close()
        level.stop()
    }
}
