package com.coldchocolate.kadam

import android.content.Context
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
import com.coldchocolate.kadam.tests.Readout
import com.coldchocolate.kadam.tests.TestKind
import com.coldchocolate.kadam.tests.TestResult
import com.coldchocolate.kadam.tests.TestRun
import com.coldchocolate.kadam.tests.newRun
import kotlinx.coroutines.flow.MutableStateFlow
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

    var kind: TestKind = TestKind.STS
        private set
    var result: TestResult? = null
        private set
    var auditBefore: AuditSnapshot? = null
        private set

    val level = LevelSensor(ctx)
    val engine = PoseEngine(ctx, ::onPose) { error.value = it }
    val camera = CameraController(ctx, engine)

    private val side = SidePicker()
    private val lock = Any()
    private var run: TestRun? = null
    private val frameTimes = ArrayDeque<Double>()

    fun select(k: TestKind) {
        synchronized(lock) {
            kind = k; run = null; result = null
        }
        phase.value = Phase.IDLE
        readout.value = null
    }

    fun begin() {
        auditBefore = StorageAuditor.snapshot(ctx)
        synchronized(lock) {
            run = newRun(kind)
            result = null
        }
        phase.value = Phase.RUNNING
    }

    fun stop() {
        synchronized(lock) {
            val r = run ?: return
            result = r.result()
            run = null
        }
        phase.value = Phase.DONE
    }

    fun reset() = select(kind)

    private fun onPose(f: PoseFrame?, t: Double) {
        // frame rate over the last second
        frameTimes.addLast(t)
        while (frameTimes.size > 1 && t - frameTimes.first() > 1000) frameTimes.removeFirst()
        if (frameTimes.size > 1) fps.value = (frameTimes.size - 1) * 1000f / (t - frameTimes.first()).toFloat()

        side.update(f)
        sideLeft.value = side.left
        val q = QualityCheck.eval(f, side.left, fps.value, level.tilt.value, engine.stats.brightness)
        frame.value = f
        quality.value = q

        var done = false
        synchronized(lock) {
            val r = run
            if (r != null && phase.value == Phase.RUNNING) {
                r.frame(f, t, q, side.left)
                readout.value = r.readout()
                if (r.finished) {
                    result = r.result(); run = null; done = true
                }
            } else if (phase.value != Phase.DONE) {
                val knee = f?.let { Kin.kneeFlex(it, side.left).roundToInt().toString() } ?: "—"
                readout.value = Readout(knee, "° knee bend", q.reason ?: "Ready")
            }
        }
        if (done) phase.value = Phase.DONE
    }

    fun close() {
        camera.unbind()
        engine.close()
        level.stop()
    }
}
