package com.coldchocolate.strido.tests

import com.coldchocolate.strido.pose.Kin
import com.coldchocolate.strido.pose.L
import com.coldchocolate.strido.pose.OneEuro
import com.coldchocolate.strido.pose.PoseFrame
import com.coldchocolate.strido.pose.Quality
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * A home exercise, described as data: one angle that moves from [rest] towards a target the
 * physio sets, an optional hold at the target, and guards that catch the usual mistake.
 */
class ExerciseSpec(
    val angleName: String,                       // "leg lift", "knee bend" …
    val rest: Double,                            // the angle in the start position
    val defaultTarget: Int,
    val targetRange: IntRange,
    val targetLabel: String,                     // how the target reads on the plan screen
    val defaultHold: Int,
    val defaultSets: Int,
    val defaultReps: Int,
    val signal: (PoseFrame, Boolean) -> Double,  // (frame, measuring the left leg?) → degrees
    val guards: List<Guard> = emptyList(),
    val maxOver: Double? = null,                 // degrees past the target that count as "too far"
    val shortCue: String,
)

/** A form check that must hold while the limb is moving. */
class Guard(val issue: String, val cue: String, val bad: (PoseFrame, Boolean) -> Boolean)

/** Angles used by the exercises, all in pixel space so the picture's aspect ratio doesn't skew them. */
object ExAngles {
    private fun side(left: Boolean, l: Int, r: Int) = if (left) l else r

    /** Whole leg (hip → ankle) above horizontal: 0 lying flat, 90 pointing straight up. */
    fun legLift(f: PoseFrame, left: Boolean): Double {
        val h = side(left, L.L_HIP, L.R_HIP); val a = side(left, L.L_ANKLE, L.R_ANKLE)
        return Math.toDegrees(atan2((f.py(h) - f.py(a)).toDouble(), abs(f.px(a) - f.px(h)).toDouble()))
    }

    /** Thigh (hip → knee) above horizontal. Seated with the thigh on the chair ≈ 0. */
    fun thighLift(f: PoseFrame, left: Boolean): Double {
        val h = side(left, L.L_HIP, L.R_HIP); val k = side(left, L.L_KNEE, L.R_KNEE)
        return Math.toDegrees(atan2((f.py(h) - f.py(k)).toDouble(), abs(f.px(k) - f.px(h)).toDouble()))
    }

    /** Trunk (hip → shoulder) away from vertical: 0 upright. */
    fun trunkLean(f: PoseFrame, left: Boolean): Double {
        val h = side(left, L.L_HIP, L.R_HIP); val s = side(left, L.L_SHOULDER, L.R_SHOULDER)
        return Math.toDegrees(atan2(abs(f.px(s) - f.px(h)).toDouble(), (f.py(h) - f.py(s)).toDouble()))
    }

    /** Shoulder–hip–knee angle: 180 when they form a straight line (top of a bridge). */
    fun bridgeLine(f: PoseFrame, left: Boolean): Double =
        Kin.angle(f, side(left, L.L_SHOULDER, L.R_SHOULDER), side(left, L.L_HIP, L.R_HIP), side(left, L.L_KNEE, L.R_KNEE))
}

val TestKind.spec: ExerciseSpec?
    get() = when (this) {
        TestKind.SLR -> ExerciseSpec(
            "leg lift", rest = 0.0, defaultTarget = 40, targetRange = 20..70, targetLabel = "Lift to",
            defaultHold = 3, defaultSets = 2, defaultReps = 10,
            signal = ExAngles::legLift,
            guards = listOf(Guard("Knee bent during the lift", "Keep your knee straight") { f, l -> Kin.kneeFlex(f, l) > 15 }),
            shortCue = "Lift a little higher",
        )
        TestKind.HEEL_SLIDE -> ExerciseSpec(
            "knee bend", rest = 10.0, defaultTarget = 90, targetRange = 40..130, targetLabel = "Bend to",
            defaultHold = 0, defaultSets = 2, defaultReps = 10,
            signal = Kin::kneeFlex,
            shortCue = "Slide your heel a little further",
        )
        TestKind.KNEE_EXT -> ExerciseSpec(
            "knee bend", rest = 90.0, defaultTarget = 5, targetRange = 0..30, targetLabel = "Straighten to",
            defaultHold = 3, defaultSets = 2, defaultReps = 10,
            signal = Kin::kneeFlex,
            guards = listOf(Guard("Thigh lifted off the chair", "Keep your thigh on the chair") { f, l -> ExAngles.thighLift(f, l) > 30 }),
            shortCue = "Straighten your knee fully",
        )
        TestKind.MINI_SQUAT -> ExerciseSpec(
            "knee bend", rest = 5.0, defaultTarget = 45, targetRange = 25..80, targetLabel = "Bend to",
            defaultHold = 2, defaultSets = 2, defaultReps = 10,
            signal = Kin::kneeFlex,
            guards = listOf(Guard("Leaning too far forward", "Keep your chest up") { f, l -> ExAngles.trunkLean(f, l) > 45 }),
            maxOver = 20.0,
            shortCue = "Bend a little deeper",
        )
        TestKind.BRIDGE -> ExerciseSpec(
            "hip line", rest = 135.0, defaultTarget = 165, targetRange = 150..180, targetLabel = "Lift hips to",
            defaultHold = 5, defaultSets = 2, defaultReps = 10,
            signal = ExAngles::bridgeLine,
            shortCue = "Lift your hips higher",
        )
        else -> null
    }

/** What the physio set for one exercise. */
data class PlanItem(val kind: TestKind, val on: Boolean, val sets: Int, val reps: Int, val target: Int, val holdS: Int) {
    val total get() = sets * reps
    val summary: String
        get() {
            val s = kind.spec!!
            val hold = if (holdS > 0) " · hold $holdS s" else ""
            return "$sets × $reps · ${s.targetLabel.lowercase()} $target°$hold"
        }

    companion object {
        fun default(k: TestKind): PlanItem {
            val s = k.spec!!
            return PlanItem(k, true, s.defaultSets, s.defaultReps, s.defaultTarget, s.defaultHold)
        }
    }
}

/** Overall verdict comparing one completed exercise session against the physio's plan. */
enum class PlanVerdict(val label: String) {
    ON_TRACK("On track"),
    PARTIAL("Getting closer"),
    NEEDS_FOCUS("Needs focus"),
}

/** Deterministic count and timing pattern for one exercise form issue. */
data class IssueStat(
    val issue: String,
    val count: Int,
    val firstHalf: Int,
    val secondHalf: Int,
    val latePattern: Boolean,
    val cue: String,
)

/** Deterministic coaching facts comparing an exercise session against its assigned plan. */
data class CoachingFacts(
    val angleName: String,
    val plannedReps: Int,
    val doneReps: Int,
    val setsPlanned: Int,
    val repsPerSet: Int,
    val goodReps: Int,
    val goodPct: Int,
    val targetDeg: Int,
    val reachedTargetReps: Int,
    val avgDeg: Int,
    val bestDeg: Int,
    val shortfallDeg: Int,
    val targetHoldS: Int,
    val avgHoldS: Double?,
    val shortHoldReps: Int,
    val fatigueDropDeg: Int,
    val issues: List<IssueStat>,
    val repOk: List<Boolean>,
    val verdict: PlanVerdict,
)

/** One rep as checked: how far it went, how long it was held, and what (if anything) was wrong. */
data class Rep(
    val peak: Double,
    val heldS: Double,
    val issue: String?,
    val reachedTarget: Boolean = issue != "Didn't reach the target",
) {
    val ok get() = issue == null
}

private fun coachingTip(issue: String, spec: ExerciseSpec, plan: PlanItem): String = when (issue) {
    "Knee bent during the lift" -> "Keep your knee locked straight before lifting and slow the lowering."
    "Thigh lifted off the chair" -> "Keep the back of your thigh resting flat on the chair."
    "Leaning too far forward" -> "Keep your chest upright and bend from the knees."
    "Went too far" -> "Stop near the ${plan.target}° target instead of going deeper."
    "Didn't reach the target" -> "${spec.shortCue} towards ${plan.target}°."
    "Hold too short" -> "Hold steady for the full ${plan.holdS} s before lowering."
    else -> "Slow the movement down and keep control through each rep."
}

/**
 * Counts and checks reps of one exercise. A rep starts when the angle is 30% of the way from rest
 * to the target and ends when it comes back below 20%. It is done correctly if it reached the
 * target (within 5°), was held long enough, didn't go too far, and the guard held for most of it.
 */
class ExerciseRun(kind: TestKind, val plan: PlanItem) : TestRun(kind) {
    private val spec = kind.spec!!
    private val target = plan.target.toDouble()
    private val dir = sign(target - spec.rest).let { if (it == 0.0) 1.0 else it }
    private val filt = OneEuro(minCutoff = 1.0, beta = 0.05)

    private var moving = false
    private var angle = Double.NaN
    private var repStart = 0.0
    private var peak = 0.0
    private var holdStart = Double.NaN
    private var heldMs = 0.0
    private var reached = false
    private var over = false
    private var frames = 0
    private val bad = IntArray(spec.guards.size)
    private val cued = mutableSetOf<String>()
    private var e = 0.0
    val reps = mutableListOf<Rep>()

    private fun progress(s: Double) = (s - spec.rest) / (target - spec.rest)

    override fun onFrame(f: PoseFrame?, e: Double, q: Quality) {
        this.e = e
        if (f == null) return
        val s = filt.filter(spec.signal(f, sideLeft), e / 1000)
        angle = s
        val p = progress(s)
        if (!moving) {
            if (p >= 0.3) startRep(s, e)
            return
        }
        frames++
        if (dir * (s - peak) > 0) peak = s
        spec.guards.forEachIndexed { i, g ->
            if (g.bad(f, sideLeft)) {
                bad[i]++
                if (bad[i] >= 8 && cued.add(g.cue)) say(g.cue)
            }
        }
        val atTarget = dir * (s - target) >= -TOL
        if (atTarget) {
            reached = true
            if (holdStart.isNaN()) {
                holdStart = e
                if (plan.holdS > 0) say("Hold")
            }
            heldMs = max(heldMs, e - holdStart)
            if (plan.holdS > 0 && heldMs >= plan.holdS * 1000 && cued.add("relax")) say(if (kind == TestKind.KNEE_EXT || kind == TestKind.SLR) "And lower slowly" else "And relax")
        } else holdStart = Double.NaN
        val limit = spec.maxOver
        if (limit != null && dir * (s - target) > limit) {
            over = true
            if (cued.add("over")) say("Not so deep")
        }
        if (p < 0.2) endRep(e)
    }

    private fun startRep(s: Double, e: Double) {
        moving = true; repStart = e; peak = s
        holdStart = Double.NaN; heldMs = 0.0; reached = false; over = false; frames = 0
        bad.fill(0); cued.clear()
    }

    private fun endRep(e: Double) {
        moving = false
        if (e - repStart < 400 || frames < 3) return     // a twitch, not a rep
        val worst = spec.guards.indices.maxByOrNull { bad[it] }
        val issue = when {
            worst != null && bad[worst] >= frames * 0.25 -> spec.guards[worst].issue
            over -> "Went too far"
            !reached -> "Didn't reach the target"
            plan.holdS > 0 && heldMs < plan.holdS * 1000 - 300 -> "Hold too short"
            else -> null
        }
        reps += Rep(peak, heldMs / 1000, issue, reachedTarget = reached)
        val n = reps.size
        when {
            n >= plan.total -> { say("All done. Well done."); finished = true }
            n % plan.reps == 0 -> say("Set ${n / plan.reps} done. Rest, then carry on.")
            issue == null -> say("$n")
            issue == "Didn't reach the target" -> say(spec.shortCue)
            issue == "Hold too short" -> say("Hold a little longer")
            issue == "Went too far" -> {}                 // already said "Not so deep"
            else -> {}                                     // the guard's cue was already spoken
        }
    }

    override fun readout(): Readout {
        val good = reps.count { it.ok }
        val holding = if (moving && plan.holdS > 0 && !holdStart.isNaN())
            " · hold ${(heldMs / 1000).toInt()}/${plan.holdS} s" else ""
        val a = if (angle.isNaN()) "—" else "${angle.roundToInt()}°"
        val set = (reps.size / plan.reps + 1).coerceAtMost(plan.sets)
        return Readout(
            "${reps.size}/${plan.total}", "reps · $good correct",
            "Set $set of ${plan.sets} · ${spec.angleName} $a · target ${plan.target}°$holding",
            reps.size.toFloat() / plan.total,
        )
    }

    override fun build(qPct: Int): TestResult {
        val m = mutableListOf<Metric>()
        val good = reps.count { it.ok }
        m += Metric("reps", "Reps done", reps.size.toDouble(), "", 0, conf(Conf.HIGH))
        if (reps.isNotEmpty()) {
            m += Metric("good", "Done correctly", good.toDouble(), "", 0, conf(Conf.MEDIUM))
            m += Metric("pct", "Share done correctly", good * 100.0 / reps.size, "%", 0, conf(Conf.MEDIUM))
            val peaks = reps.map { it.peak }
            val best = if (dir > 0) peaks.max() else peaks.min()
            m += Metric("best", "Best ${spec.angleName}", best, "°", 0, conf(Conf.MEDIUM))
            m += Metric("avg", "Average ${spec.angleName}", peaks.average(), "°", 0, conf(Conf.MEDIUM))
            m += Metric("target", "Target", plan.target.toDouble(), "°", 0, Conf.HIGH)
            if (plan.holdS > 0) m += Metric("hold", "Average hold", reps.map { it.heldS }.average(), "s", 1, conf(Conf.MEDIUM))
        }
        val notes = buildList {
            reps.mapNotNull { it.issue }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.forEach { (issue, n) ->
                add("$issue: $n of ${reps.size} reps.")
            }
            if (reps.size < plan.total) add("Plan was ${plan.total} reps (${plan.sets} sets of ${plan.reps}).")
            add("Form checks are guidance from one camera, not a clinical assessment.")
        }
        val chart = if (reps.isEmpty()) null
        else Chart("${spec.angleName.replaceFirstChar { it.uppercase() }} per rep (target ${plan.target}°)",
            reps.indices.map { "${it + 1}" }, reps.map { it.peak.toFloat() }, "°")
        val coaching = if (reps.isEmpty()) null else buildCoaching(good)
        return TestResult(kind, m, chart, qPct, sideName, e / 1000, notes, coaching)
    }

    private fun buildCoaching(good: Int): CoachingFacts {
        val peaks = reps.map { it.peak }
        val avgVal = peaks.average()
        val bestVal = if (dir > 0) peaks.max() else peaks.min()
        val goodPct = (good * 100.0 / reps.size).roundToInt()
        val shortfallDeg = max(0, (dir * (target - avgVal)).roundToInt())
        val fatigueDropDeg = if (reps.size >= 4) {
            val mid = reps.size / 2
            val firstHalfAvg = peaks.take(mid).average()
            val secondHalfAvg = peaks.drop(mid).average()
            val drop = (dir * (firstHalfAvg - secondHalfAvg)).roundToInt()
            if (drop >= 3) drop else 0
        } else 0
        val mid = reps.size / 2
        val issueStats = reps.withIndex()
            .filter { it.value.issue != null }
            .groupBy { it.value.issue!! }
            .map { (issue, entries) ->
                val firstHalf = entries.count { it.index < mid }
                val secondHalf = entries.count { it.index >= mid }
                val count = entries.size
                IssueStat(
                    issue = issue,
                    count = count,
                    firstHalf = firstHalf,
                    secondHalf = secondHalf,
                    latePattern = reps.size >= 4 && count >= 2 && secondHalf > firstHalf,
                    cue = coachingTip(issue, spec, plan),
                )
            }
            .sortedByDescending { it.count }
        val verdict = when {
            goodPct >= 80 && reps.size >= plan.total -> PlanVerdict.ON_TRACK
            goodPct >= 50 || (reps.size * 2 >= plan.total && goodPct >= 40) -> PlanVerdict.PARTIAL
            else -> PlanVerdict.NEEDS_FOCUS
        }
        return CoachingFacts(
            angleName = spec.angleName,
            plannedReps = plan.total,
            doneReps = reps.size,
            setsPlanned = plan.sets,
            repsPerSet = plan.reps,
            goodReps = good,
            goodPct = goodPct,
            targetDeg = plan.target,
            reachedTargetReps = reps.count { it.reachedTarget },
            avgDeg = avgVal.roundToInt(),
            bestDeg = bestVal.roundToInt(),
            shortfallDeg = shortfallDeg,
            targetHoldS = plan.holdS,
            avgHoldS = if (plan.holdS > 0) reps.map { it.heldS }.average() else null,
            shortHoldReps = reps.count { it.issue == "Hold too short" },
            fatigueDropDeg = fatigueDropDeg,
            issues = issueStats,
            repOk = reps.map { it.ok },
            verdict = verdict,
        )
    }

    /** The most common problem, for the note. */
    fun mainIssue(): String? = reps.mapNotNull { it.issue }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

    private companion object { const val TOL = 5.0 }
}
