package com.coldchocolate.strido.tests

import com.coldchocolate.strido.pose.Kin
import com.coldchocolate.strido.pose.L
import com.coldchocolate.strido.pose.OneEuro
import com.coldchocolate.strido.pose.PoseFrame
import com.coldchocolate.strido.pose.Quality
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class TestKind(val title: String, val measures: String, val setup: String, val exercise: Boolean = false) {
    STS(
        "30 s Sit-to-Stand",
        "Stands in 30 seconds, time per stand, slow-down",
        "Phone side-on, 2–3 m away. Armless chair. Whole body in frame. Arms crossed on the chest.",
    ),
    TUG(
        "Timed Up and Go",
        "Total time, split into stand, walk, turn, walk back, sit",
        "Phone side-on, 3.5–4 m away. Chair and a mark 3 m away both in frame. Walk across the frame, not towards the camera.",
    ),
    ROM(
        "Knee range of motion",
        "Peak knee bend and best straightening",
        "Phone side-on, about 2 m away. Bend and straighten the knee nearest the camera 3–5 times, slowly.",
    ),
    GAIT(
        "Walking timing",
        "Cadence, step time, left vs right timing",
        "Phone side-on, about 3 m away. Walk across the frame at a normal pace, back and forth 2–3 times, then tap Stop.",
    ),

    // ---- home exercises (checked against the physio's plan; see Exercises.kt)
    SLR(
        "Straight leg raise",
        "Leg lift height, knee kept straight, hold",
        "Lie on your back, side-on to the phone, about 2 m away with the phone at floor level. Bend the far knee. Keep the near leg straight, lift it, hold, and lower slowly.",
        exercise = true,
    ),
    HEEL_SLIDE(
        "Heel slides",
        "Knee bend reached on each slide",
        "Lie on your back, side-on to the phone, about 2 m away with the phone at floor level. Slide the heel of the near leg towards you, bending the knee, then slide it back out.",
        exercise = true,
    ),
    KNEE_EXT(
        "Seated knee extension",
        "Full straightening, hold, thigh stays down",
        "Sit on a chair, side-on to the phone, about 2 m away. Straighten the near knee fully, hold, then lower slowly.",
        exercise = true,
    ),
    MINI_SQUAT(
        "Mini squat",
        "Squat depth in range, hold, chest up",
        "Stand side-on to the phone, about 2.5 m away. Hold a chair or counter if you need to. Bend both knees a little, hold, then stand up.",
        exercise = true,
    ),
    BRIDGE(
        "Glute bridge",
        "Hips lifted into a line, hold",
        "Lie on your back, knees bent and feet flat, side-on to the phone at floor level, about 2 m away. Lift your hips until shoulders, hips and knees are in a line. Hold, then lower.",
        exercise = true,
    ),
}

enum class Conf(val label: String) { HIGH("High"), MEDIUM("Medium"), LOW("Low") }

data class Metric(
    val key: String,
    val label: String,
    val value: Double,
    val unit: String,
    val decimals: Int,
    val conf: Conf,
) {
    val text: String
        get() = if (decimals == 0) value.roundToInt().toString()
        else String.format(Locale.US, "%.${decimals}f", value)
}

data class Chart(val title: String, val labels: List<String>, val values: List<Float>, val unit: String, val line: Boolean = false)

data class TestResult(
    val kind: TestKind,
    val metrics: List<Metric>,
    val chart: Chart?,
    val qualityPct: Int,
    val side: String,
    val durationS: Double,
    val notes: List<String> = emptyList(),
    val coaching: CoachingFacts? = null,
) {
    fun metric(key: String) = metrics.firstOrNull { it.key == key }
}

data class Readout(val big: String, val unit: String, val sub: String, val progress: Float? = null)

private const val SIT = 65.0      // knee flexion above this = seated
private const val STAND = 25.0    // knee flexion below this = standing

abstract class TestRun(val kind: TestKind) {
    protected var t0 = Double.NaN
    protected var tLast = 0.0
    private var good = 0
    private var total = 0
    protected var sideLeft = true
    @Volatile var finished = false
        protected set
    private var cached: TestResult? = null

    /** Spoken feedback for the user. Only the newest cue is kept, so speech never lags behind. */
    private var pendingCue: String? = null
    protected fun say(text: String) { synchronized(this) { pendingCue = text } }
    fun takeCue(): String? = synchronized(this) { pendingCue.also { pendingCue = null } }

    fun frame(f: PoseFrame?, t: Double, q: Quality, left: Boolean) {
        if (finished) return
        if (t0.isNaN()) { t0 = t; sideLeft = left }   // the measured leg is locked at the start
        tLast = t
        total++
        if (q.score >= 60) good++
        else q.reason?.let { issues[it] = (issues[it] ?: 0) + 1 }
        onFrame(f, t - t0, q)
    }

    /** How often each quality problem caused a frame to count as poor. */
    private val issues = HashMap<String, Int>()

    protected abstract fun onFrame(f: PoseFrame?, e: Double, q: Quality)
    abstract fun readout(): Readout
    protected abstract fun build(qPct: Int): TestResult

    fun result(): TestResult {
        cached?.let { return it }
        finished = true
        var r = build(qualityPct())
        val top = issues.maxByOrNull { it.value }
        if (top != null && qualityPct() < 85) {
            val pct = 100 * top.value / total.coerceAtLeast(1)
            r = r.copy(notes = r.notes + "Main capture issue: ${top.key.lowercase()} ($pct% of frames).")
        }
        return r.also { cached = it }
    }

    fun qualityPct() = if (total == 0) 0 else 100 * good / total
    protected val elapsedS get() = if (t0.isNaN()) 0.0 else (tLast - t0) / 1000
    protected val sideName get() = if (sideLeft) "Left" else "Right"

    protected fun conf(base: Conf): Conf {
        val q = qualityPct()
        return when {
            q < 60 -> Conf.LOW
            q < 85 -> if (base == Conf.HIGH) Conf.MEDIUM else base
            else -> base
        }
    }
}

private fun List<Double>.mean() = if (isEmpty()) 0.0 else sum() / size
private fun List<Double>.median(): Double {
    if (isEmpty()) return 0.0
    val s = sorted(); val m = s.size / 2
    return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
}
private fun deg(v: Double) = if (v.isNaN()) "—" else v.roundToInt().toString()

/* ---------------------------------------------------------------- 30 s sit-to-stand */

class StsTest : TestRun(TestKind.STS) {
    private val flexF = OneEuro()
    private var flex = Double.NaN
    private var state = 0          // 0 unknown, 1 seated, 2 standing
    private var halfway = false
    private var partial = false
    /** Elapsed time (ms from Go) at which each full stand was reached. */
    private val standAt = mutableListOf<Double>()
    private var e = 0.0

    override fun onFrame(f: PoseFrame?, e: Double, q: Quality) {
        this.e = e
        if (e >= 30_000) {
            if (state == 1 && halfway) partial = true
            finished = true
            return
        }
        if (f == null) return
        flex = flexF.filter(Kin.kneeFlex(f, sideLeft), e / 1000)
        when (state) {
            0 -> state = when { flex > SIT -> 1; flex < STAND -> 2; else -> 0 }
            1 -> {
                if (flex < 45) halfway = true
                if (flex < STAND) {
                    state = 2; halfway = false
                    standAt += e
                }
            }
            2 -> if (flex > SIT) { state = 1; halfway = false }
        }
    }

    override fun readout(): Readout {
        val left = (30 - e / 1000).coerceAtLeast(0.0)
        return Readout(standAt.size.toString(), "stands", "${left.toInt()} s left · knee ${deg(flex)}°", (e / 30_000).toFloat())
    }

    override fun build(qPct: Int): TestResult {
        val lengthS = (e / 1000).coerceAtMost(30.0)
        val stoppedEarly = lengthS < 29.5
        val reps = standAt.size + if (partial) 1 else 0
        // A "stand cycle" is stand → sit → stand: the time between two consecutive stands.
        // The first stand has no cycle before it, so it's reported on its own (it includes reaction time).
        val cycles = standAt.zipWithNext { a, b -> (b - a) / 1000 }
        val label = if (stoppedEarly) "Stands before stopping" else "Stands in 30 s"
        val m = mutableListOf(Metric("reps", label, reps.toDouble(), "", 0, conf(Conf.HIGH)))
        if (stoppedEarly) m += Metric("len", "Stopped early at", lengthS, "s", 0, conf(Conf.HIGH))
        if (cycles.isNotEmpty()) {
            m += Metric("mean", "Average time per stand", cycles.mean(), "s", 1, conf(Conf.HIGH))
            m += Metric("slow", "Slowest stand", cycles.max(), "s", 1, conf(Conf.HIGH))
            m += Metric("fast", "Fastest stand", cycles.min(), "s", 1, conf(Conf.HIGH))
        }
        standAt.firstOrNull()?.let { m += Metric("first", "First stand, from Go", it / 1000, "s", 1, conf(Conf.MEDIUM)) }
        if (cycles.size >= 6) {
            val third = cycles.size / 3
            val first = cycles.take(third).mean()
            val last = cycles.takeLast(third).mean()
            m += Metric("fatigue", "Slow-down, first to last third", (last - first) / first * 100, "%", 0, conf(Conf.MEDIUM))
        }
        val notes = buildList {
            if (partial) add("A stand more than halfway up at 30 s was counted, as the standard test does.")
            if (stoppedEarly) add("Stopped before 30 s, so the count can't be compared with the standard test.")
            if (cycles.isNotEmpty()) add("Stand times are full sit-to-stand cycles, timed from one stand to the next.")
        }
        val chart = if (cycles.isEmpty()) null
        else Chart("Time per stand", cycles.indices.map { "${it + 2}" }, cycles.map { it.toFloat() }, "s")
        return TestResult(kind, m, chart, qPct, sideName, lengthS, notes)
    }
}

/* ---------------------------------------------------------------- Timed Up and Go */

class TugTest : TestRun(TestKind.TUG) {
    private val flexF = OneEuro()
    private val xF = OneEuro(minCutoff = 1.0, beta = 0.5)
    private var flex = Double.NaN
    private var x0 = Double.NaN
    private var standT = Double.NaN
    private var sitStartT = Double.NaN
    private var endT = Double.NaN
    private var maxDist = 0.0
    private var returned = false
    private var seatedSince = Double.NaN
    private val tr = ArrayList<Double>()
    private val dr = ArrayList<Double>()
    private var e = 0.0

    override fun onFrame(f: PoseFrame?, e: Double, q: Quality) {
        this.e = e
        if (e > 60_000) { endT = e; finished = true; return }
        if (f == null) return
        flex = flexF.filter(Kin.kneeFlex(f, sideLeft), e / 1000)
        val hx = xF.filter(Kin.midHipX(f).toDouble(), e / 1000)
        if (x0.isNaN()) x0 = hx
        val d = abs(hx - x0)
        tr += e; dr += d
        if (d > maxDist) maxDist = d
        if (standT.isNaN() && flex < STAND) standT = e
        if (!standT.isNaN() && maxDist > 0.12 && d < maxDist * 0.5) returned = true
        if (returned) {
            if (flex > 30 && sitStartT.isNaN()) sitStartT = e
            if (flex < STAND) sitStartT = Double.NaN
            if (flex > SIT) {
                if (seatedSince.isNaN()) seatedSince = e
                if (e - seatedSince > 300) { endT = seatedSince; finished = true }
            } else seatedSince = Double.NaN
        }
    }

    override fun readout(): Readout {
        val stage = when {
            standT.isNaN() -> "standing up"
            !returned -> "walking out and turning"
            else -> "walking back and sitting"
        }
        return Readout(String.format(Locale.US, "%.1f", e / 1000), "seconds", stage)
    }

    override fun build(qPct: Int): TestResult {
        val end = if (endT.isNaN()) e else endT
        val total = end / 1000
        val m = mutableListOf(Metric("total", "Total time", total, "s", 1, conf(Conf.HIGH)))
        var chart: Chart? = null
        // Turn = the stretch where the hips are at least 90% of their furthest distance from the chair.
        val iMax = dr.indices.maxByOrNull { dr[it] } ?: -1
        if (iMax >= 0 && maxDist > 0.12 && !standT.isNaN() && !sitStartT.isNaN()) {
            var a = iMax; var b = iMax
            while (a > 0 && dr[a - 1] >= 0.9 * maxDist) a--
            while (b < dr.size - 1 && dr[b + 1] >= 0.9 * maxDist) b++
            val turnS = tr[a]; val turnE = tr[b]
            val phases = listOf(
                "Stand" to standT / 1000,
                "Walk out" to (turnS - standT) / 1000,
                "Turn" to (turnE - turnS) / 1000,
                "Walk back" to (sitStartT - turnE) / 1000,
                "Sit" to (end - sitStartT) / 1000,
            )
            if (phases.all { it.second >= 0 }) {
                val keys = listOf("stand", "walkOut", "turn", "walkBack", "sit")
                phases.forEachIndexed { i, (label, v) ->
                    m += Metric(keys[i], "$label phase", v, "s", 1, conf(Conf.MEDIUM))
                }
                chart = Chart("Phases (approximate)", phases.map { it.first }, phases.map { it.second.toFloat() }, "s")
            }
        }
        val notes = if (chart == null) listOf("Phases could not be split; total time is still valid.") else emptyList()
        return TestResult(kind, m, chart, qPct, sideName, total, notes)
    }
}

/* ---------------------------------------------------------------- Knee range of motion */

class RomTest : TestRun(TestKind.ROM) {
    private val flexF = OneEuro()
    private var flex = Double.NaN
    private var up = true
    private var extreme = Double.NaN
    private var extremeGood = false
    private val peaks = mutableListOf<Double>()
    private val valleys = mutableListOf<Double>()
    private val trace = mutableListOf<Float>()
    private var lastTraceT = -1e9
    private var e = 0.0

    override fun onFrame(f: PoseFrame?, e: Double, q: Quality) {
        this.e = e
        if (e > 40_000) { finished = true; return }
        if (f == null) return
        flex = flexF.filter(Kin.kneeFlex(f, sideLeft), e / 1000)
        if (e - lastTraceT >= 66) { trace += flex.toFloat(); lastTraceT = e }
        val ok = q.score >= 60
        if (extreme.isNaN()) { extreme = flex; extremeGood = ok; return }
        if (up) {
            if (flex > extreme) { extreme = flex; extremeGood = ok }
            else if (flex < extreme - PROM) {
                if (extremeGood) peaks += extreme
                up = false; extreme = flex; extremeGood = ok
            }
        } else {
            if (flex < extreme) { extreme = flex; extremeGood = ok }
            else if (flex > extreme + PROM) {
                if (extremeGood) valleys += extreme
                up = true; extreme = flex; extremeGood = ok
            }
        }
    }

    override fun readout(): Readout {
        val best = peaks.maxOrNull()
        return Readout(deg(flex), "° knee bend", "best ${best?.let { deg(it) } ?: "—"}° · ${peaks.size} reps")
    }

    override fun build(qPct: Int): TestResult {
        val m = mutableListOf<Metric>()
        if (peaks.isNotEmpty()) {
            val top = peaks.sortedDescending().take(3)
            m += Metric("flex", "Peak knee bend (median of best 3)", top.median(), "°", 0, conf(Conf.MEDIUM))
            m += Metric("reps", "Bends counted", peaks.size.toDouble(), "", 0, conf(Conf.HIGH))
        }
        val ext = (valleys + listOfNotNull(trace.minOrNull()?.toDouble())).minOrNull()
        if (ext != null) m += Metric("ext", "Smallest bend (straightest)", max(0.0, ext), "°", 0, conf(Conf.MEDIUM))
        val chart = if (trace.size > 5) Chart("Knee bend over time", emptyList(), trace.toList(), "°", line = true) else null
        val notes = listOf("Angles from one camera are about ±5–8° against a goniometer.")
        return TestResult(kind, m, chart, qPct, sideName, elapsedS, notes)
    }

    private companion object { const val PROM = 20.0 }
}

/* ---------------------------------------------------------------- Walking timing */

class GaitTest : TestRun(TestKind.GAIT) {
    private val dF = OneEuro(minCutoff = 3.0, beta = 0.1)
    private val vF = OneEuro(minCutoff = 1.0, beta = 0.0)
    private var lastX = Double.NaN
    private var lastT = Double.NaN
    private var sign = 0
    private val steps = mutableListOf<Pair<Double, Boolean>>() // time ms, leading foot is left
    private var e = 0.0

    override fun onFrame(f: PoseFrame?, e: Double, q: Quality) {
        this.e = e
        if (e > 60_000) { finished = true; return }
        if (f == null || q.score < 40) return
        val leg = Kin.legLenPx(f)
        if (leg < 20) return
        val hx = Kin.midHipX(f).toDouble()
        val v = if (lastX.isNaN()) 0.0 else vF.filter((hx - lastX) / ((e - lastT) / 1000).coerceAtLeast(1e-3), e / 1000)
        lastX = hx; lastT = e
        val d = dF.filter((f.px(L.L_ANKLE) - f.px(L.R_ANKLE)) / leg, e / 1000)
        val moving = abs(v) > 0.05   // hips crossing the frame at a walking pace
        val newSign = when { d > 0.12 -> 1; d < -0.12 -> -1; else -> sign }
        if (newSign != sign && newSign != 0) {
            if (sign != 0 && moving) {
                val walkingRight = v > 0
                val leftLeads = if (walkingRight) newSign > 0 else newSign < 0
                steps += e to leftLeads
            }
            sign = newSign
        }
    }

    private fun stepIntervals(): List<Pair<Double, Boolean>> =
        steps.zipWithNext { a, b -> (b.first - a.first) / 1000 to b.second }.filter { it.first in 0.25..1.2 }

    override fun readout(): Readout {
        val iv = stepIntervals()
        val cad = if (iv.size >= 2) (60 / iv.map { it.first }.mean()).roundToInt().toString() else "—"
        return Readout(cad, "steps / min", "${steps.size} steps detected · tap Stop when done")
    }

    override fun build(qPct: Int): TestResult {
        val iv = stepIntervals()
        val m = mutableListOf<Metric>()
        if (iv.size >= 3) {
            val times = iv.map { it.first }
            val mean = times.mean()
            val sd = sqrt(times.map { (it - mean) * (it - mean) }.mean())
            m += Metric("cadence", "Cadence", 60 / mean, "steps/min", 0, conf(Conf.HIGH))
            m += Metric("step", "Average step time", mean, "s", 2, conf(Conf.HIGH))
            m += Metric("cv", "Step time variability (CV)", sd / mean * 100, "%", 0, conf(Conf.MEDIUM))
            val l = iv.filter { it.second }.map { it.first }
            val r = iv.filter { !it.second }.map { it.first }
            if (l.size >= 2 && r.size >= 2) {
                m += Metric("lstep", "Left step time", l.mean(), "s", 2, conf(Conf.MEDIUM))
                m += Metric("rstep", "Right step time", r.mean(), "s", 2, conf(Conf.MEDIUM))
            }
            m += Metric("steps", "Steps used", iv.size.toDouble(), "", 0, conf(Conf.HIGH))
        }
        val chart = if (iv.size >= 2) Chart("Step times", iv.indices.map { "${it + 1}" }, iv.map { it.first.toFloat() }, "s") else null
        val notes = if (iv.size < 3) listOf("Too few clean steps. Walk across the whole frame, side-on, 2–3 times.") else emptyList()
        return TestResult(kind, m, chart, qPct, "Both", elapsedS, notes)
    }
}

fun newRun(kind: TestKind, plan: PlanItem? = null): TestRun = when (kind) {
    TestKind.STS -> StsTest()
    TestKind.TUG -> TugTest()
    TestKind.ROM -> RomTest()
    TestKind.GAIT -> GaitTest()
    else -> ExerciseRun(kind, plan ?: PlanItem.default(kind))
}
