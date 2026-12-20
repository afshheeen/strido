package com.coldchocolate.strido.data

import com.coldchocolate.strido.pose.L
import com.coldchocolate.strido.pose.PoseFrame
import com.coldchocolate.strido.pose.Quality
import com.coldchocolate.strido.tests.CoachingFacts
import com.coldchocolate.strido.tests.Conf
import com.coldchocolate.strido.tests.ExerciseRun
import com.coldchocolate.strido.tests.IssueStat
import com.coldchocolate.strido.tests.Metric
import com.coldchocolate.strido.tests.PlanItem
import com.coldchocolate.strido.tests.PlanVerdict
import com.coldchocolate.strido.tests.TestKind
import com.coldchocolate.strido.tests.TestResult
import com.coldchocolate.strido.tests.TestRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class CoachingAndMultilingualNoteTest {
    private val q = Quality(100, null, emptyList())

    private val sts = TestResult(
        TestKind.STS,
        listOf(
            Metric("reps", "Stands in 30 s", 8.0, "", 0, Conf.HIGH),
            Metric("mean", "Average time per stand", 3.42, "s", 1, Conf.HIGH),
            Metric("slow", "Slowest stand", 4.04, "s", 1, Conf.HIGH),
            Metric("fatigue", "Slow-down, first to last third", -12.4, "%", 0, Conf.MEDIUM),
        ),
        chart = null, qualityPct = 90, side = "Right", durationS = 30.0,
    )
    private val tug = TestResult(
        TestKind.TUG,
        listOf(
            Metric("total", "Total time", 12.3, "s", 1, Conf.HIGH),
            Metric("stand", "Stand phase", 2.1, "s", 1, Conf.MEDIUM),
            Metric("turn", "Turn phase", 3.4, "s", 1, Conf.MEDIUM),
            Metric("sit", "Sit phase", 2.0, "s", 1, Conf.MEDIUM),
        ),
        chart = null, qualityPct = 88, side = "Left", durationS = 12.3,
    )
    private val rom = TestResult(
        TestKind.ROM,
        listOf(
            Metric("flex", "Peak knee bend", 105.0, "°", 0, Conf.MEDIUM),
            Metric("ext", "Smallest bend", 6.0, "°", 0, Conf.MEDIUM),
            Metric("reps", "Bends counted", 4.0, "", 0, Conf.HIGH),
        ),
        chart = null, qualityPct = 90, side = "Right", durationS = 18.0,
    )
    private val gait = TestResult(
        TestKind.GAIT,
        listOf(
            Metric("cadence", "Cadence", 102.0, "steps/min", 0, Conf.HIGH),
            Metric("step", "Average step time", 0.59, "s", 2, Conf.HIGH),
            Metric("cv", "Step time variability (CV)", 4.0, "%", 0, Conf.MEDIUM),
            Metric("lstep", "Left step time", 0.58, "s", 2, Conf.MEDIUM),
            Metric("rstep", "Right step time", 0.60, "s", 2, Conf.MEDIUM),
        ),
        chart = null, qualityPct = 86, side = "Both", durationS = 20.0,
    )
    private val squatCoaching = CoachingFacts(
        angleName = "knee bend",
        plannedReps = 12,
        doneReps = 10,
        setsPlanned = 2,
        repsPerSet = 6,
        goodReps = 6,
        goodPct = 60,
        targetDeg = 45,
        reachedTargetReps = 7,
        avgDeg = 38,
        bestDeg = 48,
        shortfallDeg = 7,
        targetHoldS = 2,
        avgHoldS = 1.8,
        shortHoldReps = 1,
        fatigueDropDeg = 6,
        issues = listOf(
            IssueStat(
                issue = "Leaning too far forward",
                count = 3,
                firstHalf = 0,
                secondHalf = 3,
                latePattern = true,
                cue = "Keep your chest upright and bend from the knees.",
            ),
        ),
        repOk = listOf(true, true, true, true, true, false, true, false, false, false),
        verdict = PlanVerdict.PARTIAL,
    )
    private val squat = TestResult(
        TestKind.MINI_SQUAT,
        listOf(
            Metric("reps", "Reps done", 10.0, "", 0, Conf.HIGH),
            Metric("good", "Done correctly", 6.0, "", 0, Conf.MEDIUM),
            Metric("pct", "Share done correctly", 60.0, "%", 0, Conf.MEDIUM),
            Metric("best", "Best knee bend", 48.0, "°", 0, Conf.MEDIUM),
            Metric("avg", "Average knee bend", 38.0, "°", 0, Conf.MEDIUM),
            Metric("target", "Target", 45.0, "°", 0, Conf.HIGH),
            Metric("hold", "Average hold", 1.8, "s", 1, Conf.MEDIUM),
        ),
        chart = null, qualityPct = 88, side = "Left", durationS = 35.0, coaching = squatCoaching,
    )
    private val prevSts = SavedSession(TestKind.STS, 0L, mapOf("reps" to 6.0), "")
    private val prevSquat = SavedSession(TestKind.MINI_SQUAT, 0L, mapOf("pct" to 50.0), "")

    // ---------------------------------------------------------------- deterministic CoachingFacts

    private fun frame(pts: Map<Int, Pair<Double, Double>>, t: Double): PoseFrame {
        val arr = FloatArray(33 * 4)
        for (i in 0 until 33) arr[i * 4 + 3] = 1f
        pts.forEach { (i, p) -> arr[i * 4] = p.first.toFloat(); arr[i * 4 + 1] = p.second.toFloat() }
        listOf(L.L_HIP to L.R_HIP, L.L_KNEE to L.R_KNEE, L.L_ANKLE to L.R_ANKLE, L.L_SHOULDER to L.R_SHOULDER).forEach { (l, r) ->
            arr[r * 4] = arr[l * 4]; arr[r * 4 + 1] = arr[l * 4 + 1]; arr[r * 4 + 3] = 0.3f
        }
        return PoseFrame(arr, 1000, 1000, t, 0)
    }

    private fun rad(d: Double) = Math.toRadians(d)

    private fun lying(lift: Double, kneeBend: Double, t: Double): PoseFrame {
        val hip = 0.5 to 0.6
        val knee = hip.first + 0.2 * cos(rad(lift)) to hip.second - 0.2 * sin(rad(lift))
        val shin = lift - kneeBend
        val ankle = knee.first + 0.2 * cos(rad(shin)) to knee.second - 0.2 * sin(rad(shin))
        return frame(mapOf(L.NOSE to (0.15 to 0.58), L.L_SHOULDER to (0.25 to 0.6), L.L_HIP to hip, L.L_KNEE to knee, L.L_ANKLE to ankle), t)
    }

    private fun seated(flex: Double, t: Double): PoseFrame {
        val hip = 0.35 to 0.55
        val knee = 0.60 to 0.55
        val shinRad = rad(flex)
        val ankle = knee.first + 0.25 * cos(shinRad) to knee.second + 0.25 * sin(shinRad)
        return frame(mapOf(L.NOSE to (0.33 to 0.28), L.L_SHOULDER to (0.35 to 0.35), L.L_HIP to hip, L.L_KNEE to knee, L.L_ANKLE to ankle), t)
    }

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

    @Test fun coachingFactsDetectsLatePatternAndShortfall() {
        val run = ExerciseRun(TestKind.SLR, PlanItem(TestKind.SLR, true, 1, 6, 45, 0))
        var t = 0.0
        // First 3 reps: clean high lifts (50°), last 3 reps: bent knee + lower lifts (32°).
        repeat(3) { t = rep(run, t, 0.0, 50.0, 0.5) { v, tt -> lying(v, 0.0, tt) } }
        repeat(3) { t = rep(run, t, 0.0, 32.0, 0.5) { v, tt -> lying(v, 30.0 * v / 32.0, tt) } }
        val c = run.result().coaching
        assertNotNull(c)
        c!!
        assertEquals(6, c.doneReps)
        assertEquals(6, c.plannedReps)
        assertEquals(3, c.goodReps)
        assertEquals(50, c.goodPct)
        assertEquals(3, c.reachedTargetReps)
        assertTrue("expected shortfall > 0, got ${c.shortfallDeg}", c.shortfallDeg > 0)
        assertTrue("expected fatigue drop >= 3, got ${c.fatigueDropDeg}", c.fatigueDropDeg >= 3)
        assertEquals(listOf(true, true, true, false, false, false), c.repOk)
        val top = c.issues.first()
        assertEquals("Knee bent during the lift", top.issue)
        assertEquals(3, top.count)
        assertEquals(0, top.firstHalf)
        assertEquals(3, top.secondHalf)
        assertTrue(top.latePattern)
        assertEquals(PlanVerdict.PARTIAL, c.verdict)
    }

    @Test fun coachingFactsHandlesReverseDirectionKneeExtension() {
        // KNEE_EXT goes from rest=90° down to target=5° (dir = -1). Stopping at 20° is a 15° shortfall.
        val run = ExerciseRun(TestKind.KNEE_EXT, PlanItem(TestKind.KNEE_EXT, true, 1, 2, 5, 0))
        var t = 0.0
        repeat(2) { t = rep(run, t, 90.0, 20.0, 0.5) { v, tt -> seated(v, tt) } }
        val c = run.result().coaching
        assertNotNull(c)
        c!!
        assertTrue("expected positive shortfall for incomplete knee extension, got ${c.shortfallDeg}", c.shortfallDeg >= 10)
        assertEquals(0, c.goodReps)
        assertEquals(0, c.reachedTargetReps)
        assertEquals(PlanVerdict.NEEDS_FOCUS, c.verdict)
    }

    // ---------------------------------------------------------------- two-audience & multilingual templates

    @Test fun allTemplatesAcrossAudiencesAndLanguagesPassStrictVerifier() {
        val cases = listOf(
            sts to prevSts,
            tug to null,
            rom to null,
            gait to null,
            squat to prevSquat,
        )
        for ((r, prev) in cases) {
            val physio = NoteWriter.write(r, prev, Audience.PHYSIO, NoteLang.EN)
            assertTrue("physio empty for ${r.kind}", physio.text.isNotBlank())
            assertTrue("physio has no numbers for ${r.kind}", physio.total > 0)
            assertEquals("physio failed check for ${r.kind}: ${physio.text}", physio.total, physio.checked)

            for (lang in NoteLang.entries) {
                val patient = NoteWriter.write(r, prev, Audience.PATIENT, lang)
                assertTrue("patient empty for ${r.kind}/$lang", patient.text.isNotBlank())
                assertTrue("patient has no numbers for ${r.kind}/$lang", patient.total > 0)
                assertEquals("patient failed check for ${r.kind}/$lang: ${patient.text}", patient.total, patient.checked)
            }
        }
    }

    @Test fun forSpeechExpandsSymbolsAndRatiosInAllLanguages() {
        val en = NoteWriter.forSpeech("You hit 38° on 6/12 reps (60%) in 3.4 s.", NoteLang.EN)
        assertTrue(en, en.contains("38 degrees") && en.contains("6 out of 12") && en.contains("60 percent") && en.contains("3.4 seconds"))
        val hi = NoteWriter.forSpeech("आपने 38° किया, 6/12 (60%), 3.4 s।", NoteLang.HI)
        assertTrue(hi, hi.contains("38 डिग्री") && hi.contains("12 में से 6") && hi.contains("60 प्रतिशत") && hi.contains("3.4 सेकंड"))
        val ta = NoteWriter.forSpeech("38° 6/12 (60%) 3.4 s.", NoteLang.TA)
        assertTrue(ta, ta.contains("38 டிகிரி") && ta.contains("12 இல் 6") && ta.contains("60 சதவீதம்") && ta.contains("3.4 வினாடிகள்"))
        val te = NoteWriter.forSpeech("38° 6/12 (60%) 3.4 s.", NoteLang.TE)
        assertTrue(te, te.contains("38 డిగ్రీలు") && te.contains("12 లో 6") && te.contains("60 శాతం") && te.contains("3.4 సెకన్లు"))
    }

    // ---------------------------------------------------------------- multilingual AI verifier

    @Test fun acceptsMultilingualDraftsWithAsciiAndDevanagariDigits() {
        val hiAscii = AiNoteWriter.review(
            "सारांश: आपने 30 सेकंड में 8 बार उठकर बैठने का अभ्यास किया और औसतन 3.4 सेकंड लिए।",
            sts, prevSts, audience = Audience.PATIENT, lang = NoteLang.HI,
        )
        assertNotNull("hi ascii rejected: ${hiAscii.rejected} ${hiAscii.error}", hiAscii.note)
        assertEquals(3, hiAscii.note!!.total)

        val hiDevanagari = AiNoteWriter.review(
            "आपने ३० सेकंड में ८ बार उठकर बैठने का अभ्यास किया। ध्यान दो और फिजियोथेरेपिस्ट से बात करें।",
            sts, prevSts, audience = Audience.PATIENT, lang = NoteLang.HI,
        )
        assertNotNull("hi devanagari rejected (or 'ध्यान दो' false-positive): ${hiDevanagari.rejected} ${hiDevanagari.error}", hiDevanagari.note)
        assertEquals(2, hiDevanagari.note!!.total)

        val ta = AiNoteWriter.review(
            "நீங்கள் 30 வினாடிகளில் 8 முறை எழுந்து அமர்ந்தீர்கள், சராசரி 3.4 வினாடிகள்.",
            sts, prevSts, audience = Audience.PATIENT, lang = NoteLang.TA,
        )
        assertNotNull("ta rejected: ${ta.rejected} ${ta.error}", ta.note)
        assertEquals(3, ta.note!!.total)

        val te = AiNoteWriter.review(
            "మీరు 30 సెకన్లలో 8 సార్లు లేచి కూర్చున్నారు, సగటు 3.4 సెకన్లు.",
            sts, prevSts, audience = Audience.PATIENT, lang = NoteLang.TE,
        )
        assertNotNull("te rejected: ${te.rejected} ${te.error}", te.note)
        assertEquals(3, te.note!!.total)
    }

    @Test fun rejectsInventedDigitsRegionalNumberWordsAndWrongScript() {
        val badDevanagari = AiNoteWriter.review(
            "आपने ३० सेकंड में ९ बार उठकर बैठने का अभ्यास किया।",
            sts, prevSts, audience = Audience.PATIENT, lang = NoteLang.HI,
        )
        assertNull(badDevanagari.note)
        assertTrue(badDevanagari.rejected.contains("९"))

        val badHiWord = AiNoteWriter.review(
            "आपने 30 सेकंड में आठ बार उठकर बैठने का अभ्यास किया।",
            sts, prevSts, audience = Audience.PATIENT, lang = NoteLang.HI,
        )
        assertNull(badHiWord.note)
        assertTrue(badHiWord.rejected.any { it.contains("आठ") })

        val badTaWord = AiNoteWriter.review(
            "நீங்கள் 30 வினாடிகளில் எட்டு முறை எழுந்து அமர்ந்தீர்கள்.",
            sts, prevSts, audience = Audience.PATIENT, lang = NoteLang.TA,
        )
        assertNull(badTaWord.note)
        assertTrue(badTaWord.rejected.any { it.contains("எட்டு") })

        val badTeWord = AiNoteWriter.review(
            "మీరు 30 సెకన్లలో ఎనిమిది సార్లు లేచి కూర్చున్నారు.",
            sts, prevSts, audience = Audience.PATIENT, lang = NoteLang.TE,
        )
        assertNull(badTeWord.note)
        assertTrue(badTeWord.rejected.any { it.contains("ఎనిమిది") })

        val wrongScript = AiNoteWriter.review(
            "You completed 8 stands in 30 seconds with good control.",
            sts, prevSts, audience = Audience.PATIENT, lang = NoteLang.HI,
        )
        assertNull(wrongScript.note)
        assertTrue(wrongScript.error?.contains("Hindi") == true)
    }

    @Test fun coachingReportPromptAndVerifierUseCoachingFacts() {
        val p = AiNoteWriter.prompt(squat, prevSquat, Audience.PATIENT, NoteLang.HI)
        listOf("Hindi script", "standard 0-9 digits", "Planned reps: 12", "Average shortfall from target: 7°", "Range drop in later reps: 6°", "mostly in later reps").forEach {
            assertTrue("missing '$it' in prompt:\n$p", p.contains(it))
        }

        val ok = AiNoteWriter.review(
            "You hit 38° of your 45° target on 7/10 reps (6 done cleanly, 60%, 7° short). " +
                "Leaning too far forward happened on 3 reps, mostly in later reps; keep your chest upright.",
            squat, prevSquat, audience = Audience.PATIENT, lang = NoteLang.EN,
        )
        assertNotNull("coaching draft rejected: ${ok.rejected} ${ok.error}", ok.note)
        assertEquals(ok.note!!.total, ok.note!!.checked)

        val bad = AiNoteWriter.review(
            "You hit 38° of your 45° target on 11/12 reps, great job.",
            squat, prevSquat, audience = Audience.PATIENT, lang = NoteLang.EN,
        )
        assertNull(bad.note)
        assertEquals(listOf("11"), bad.rejected)
        assertFalse(bad.rejected.isEmpty())
    }

    @Test fun patientSummaryIsFirstAndHalfAndDerivedCountsAreAccepted() {
        assertEquals(Audience.PATIENT, Audience.entries.first())

        val okHalf = AiNoteWriter.review(
            "You hit 38° of your 45° target on 7/10 reps (6 done cleanly, 4 missed, 2 remaining, 60%). " +
                "Your range dropped by 6° in the second half; keep your chest upright.",
            squat, prevSquat, audience = Audience.PATIENT, lang = NoteLang.EN,
        )
        assertNotNull("draft using 'second half' or derived counts rejected: ${okHalf.rejected} ${okHalf.error}", okHalf.note)
        assertEquals(okHalf.note!!.total, okHalf.note!!.checked)
    }
}
