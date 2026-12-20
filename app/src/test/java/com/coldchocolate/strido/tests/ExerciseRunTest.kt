package com.coldchocolate.strido.tests

import com.coldchocolate.strido.data.NoteWriter
import com.coldchocolate.strido.pose.L
import com.coldchocolate.strido.pose.PoseFrame
import com.coldchocolate.strido.pose.Quality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * Feeds simulated movements (30 frames a second) into the exercise checker and checks that reps
 * are counted and judged the way a physio would expect.
 */
class ExerciseRunTest {
    private val q = Quality(100, null, emptyList())

    // ---------------------------------------------------------------- simulated bodies (left side nearest)

    private fun frame(pts: Map<Int, Pair<Double, Double>>, t: Double): PoseFrame {
        val arr = FloatArray(33 * 4)
        for (i in 0 until 33) arr[i * 4 + 3] = 1f
        pts.forEach { (i, p) -> arr[i * 4] = p.first.toFloat(); arr[i * 4 + 1] = p.second.toFloat() }
        // the other leg mirrors this one, so both ankles are in frame
        listOf(L.L_HIP to L.R_HIP, L.L_KNEE to L.R_KNEE, L.L_ANKLE to L.R_ANKLE, L.L_SHOULDER to L.R_SHOULDER).forEach { (l, r) ->
            arr[r * 4] = arr[l * 4]; arr[r * 4 + 1] = arr[l * 4 + 1]; arr[r * 4 + 3] = 0.3f
        }
        return PoseFrame(arr, 1000, 1000, t, 0)
    }

    private fun rad(d: Double) = Math.toRadians(d)

    /** Lying on the back; the near leg lifted [lift]° with the knee bent [kneeBend]°. */
    private fun lying(lift: Double, kneeBend: Double, t: Double): PoseFrame {
        val hip = 0.5 to 0.6
        val knee = hip.first + 0.2 * cos(rad(lift)) to hip.second - 0.2 * sin(rad(lift))
        val shin = lift - kneeBend
        val ankle = knee.first + 0.2 * cos(rad(shin)) to knee.second - 0.2 * sin(rad(shin))
        return frame(mapOf(L.NOSE to (0.15 to 0.58), L.L_SHOULDER to (0.25 to 0.6), L.L_HIP to hip, L.L_KNEE to knee, L.L_ANKLE to ankle), t)
    }

    /** Standing with the knee bent [flex]° (shin vertical) and the trunk leaning [lean]° forward. */
    private fun standing(flex: Double, lean: Double, t: Double): PoseFrame {
        val ankle = 0.5 to 0.9
        val knee = 0.5 to 0.65
        val hip = knee.first - 0.25 * sin(rad(flex)) to knee.second - 0.25 * cos(rad(flex))
        val shoulder = hip.first + 0.3 * sin(rad(lean)) to hip.second - 0.3 * cos(rad(lean))
        return frame(mapOf(L.NOSE to (shoulder.first to shoulder.second - 0.08), L.L_SHOULDER to shoulder, L.L_HIP to hip, L.L_KNEE to knee, L.L_ANKLE to ankle), t)
    }

    /**
     * One rep: 1 s up to [peak], [holdS] at the top, 1 s down, 0.7 s rest. [body] builds a frame for
     * an angle value. Returns the time after the rep.
     */
    private fun rep(run: TestRun, t0: Double, rest: Double, peak: Double, holdS: Double, body: (Double, Double) -> PoseFrame): Double {
        var t = t0
        val dt = 1000.0 / 30
        fun emit(v: Double) { run.frame(body(v, t), t, q, true); t += dt }
        repeat(30) { emit(rest + (peak - rest) * (it + 1) / 30) }
        repeat((holdS * 30).toInt()) { emit(peak) }
        repeat(30) { emit(peak + (rest - peak) * (it + 1) / 30) }
        repeat(21) { emit(rest) }
        return t
    }

    private fun slr(plan: PlanItem) = ExerciseRun(TestKind.SLR, plan)

    // ---------------------------------------------------------------- straight leg raise

    @Test fun countsGoodLegRaisesAndFinishesThePlan() {
        val run = slr(PlanItem(TestKind.SLR, true, 1, 3, 40, 3))
        var t = 0.0
        repeat(3) { t = rep(run, t, 0.0, 48.0, 3.6) { v, tt -> lying(v, 0.0, tt) } }
        assertEquals(3, run.reps.size)
        assertTrue(run.reps.toString(), run.reps.all { it.ok })
        assertTrue(run.finished)
    }

    @Test fun flagsBentKneeDuringLegRaise() {
        val run = slr(PlanItem(TestKind.SLR, true, 1, 5, 40, 2))
        rep(run, 0.0, 0.0, 70.0, 2.6) { v, tt -> lying(v, 35.0 * v / 70, tt) }
        assertEquals(1, run.reps.size)
        assertEquals("Knee bent during the lift", run.reps[0].issue)
    }

    @Test fun flagsLiftShortOfTarget() {
        val run = slr(PlanItem(TestKind.SLR, true, 1, 5, 40, 0))
        rep(run, 0.0, 0.0, 28.0, 1.0) { v, tt -> lying(v, 0.0, tt) }
        assertEquals("Didn't reach the target", run.reps.single().issue)
    }

    @Test fun flagsHoldTooShort() {
        val run = slr(PlanItem(TestKind.SLR, true, 1, 5, 40, 5))
        rep(run, 0.0, 0.0, 48.0, 1.5) { v, tt -> lying(v, 0.0, tt) }
        assertEquals("Hold too short", run.reps.single().issue)
    }

    @Test fun ignoresSmallTwitches() {
        val run = slr(PlanItem(TestKind.SLR, true, 1, 5, 40, 0))
        rep(run, 0.0, 0.0, 8.0, 0.0) { v, tt -> lying(v, 0.0, tt) }
        assertEquals(0, run.reps.size)
    }

    // ---------------------------------------------------------------- mini squat

    @Test fun flagsSquatTooDeepAndLeaning() {
        val run = ExerciseRun(TestKind.MINI_SQUAT, PlanItem(TestKind.MINI_SQUAT, true, 1, 5, 45, 0))
        var t = rep(run, 0.0, 5.0, 85.0, 0.5) { v, tt -> standing(v, 10.0, tt) }
        t = rep(run, t, 5.0, 50.0, 0.5) { v, tt -> standing(v, 60.0, tt) }
        rep(run, t, 5.0, 50.0, 0.5) { v, tt -> standing(v, 15.0, tt) }
        assertEquals(listOf("Went too far", "Leaning too far forward", null), run.reps.map { it.issue })
    }

    // ---------------------------------------------------------------- results and note

    @Test fun resultAndNoteUseOnlyMeasuredNumbers() {
        val plan = PlanItem(TestKind.SLR, true, 2, 2, 40, 2)
        val run = slr(plan)
        var t = rep(run, 0.0, 0.0, 48.0, 2.6) { v, tt -> lying(v, 0.0, tt) }
        t = rep(run, t, 0.0, 48.0, 2.6) { v, tt -> lying(v, 0.0, tt) }
        rep(run, t, 0.0, 28.0, 0.5) { v, tt -> lying(v, 0.0, tt) }
        val r = run.result()
        assertEquals(3.0, r.metric("reps")!!.value, 0.0)
        assertEquals(2.0, r.metric("good")!!.value, 0.0)
        assertEquals(67, r.metric("pct")!!.text.toInt())
        val note = NoteWriter.write(r, null)
        assertEquals(note.text, note.total, note.checked)
        assertTrue(note.text, note.text.contains("Most common problem: didn't reach the target"))
    }
}
