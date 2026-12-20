package com.coldchocolate.strido.data

import com.coldchocolate.strido.tests.TestKind
import com.coldchocolate.strido.tests.spec
import com.coldchocolate.strido.tests.TestResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** A piece of the note. Numbers are marked so the UI can highlight them and the checker can verify them. */
data class Seg(val text: String, val num: Boolean = false)

data class Note(val segs: List<Seg>, val checked: Int, val total: Int) {
    val text get() = segs.joinToString("") { it.text }
}

/**
 * Drafts the progress note from measured numbers only.
 * This is the deterministic template writer. The on-device Gemma writer plugs in behind the same
 * checker: any number in its text that isn't a measurement is rejected and this template is used.
 */
object NoteWriter {
    fun write(r: TestResult, prev: SavedSession?): Note {
        val s = mutableListOf<Seg>()
        fun t(x: String) { s += Seg(x) }
        fun n(x: String) { s += Seg(x, true) }
        fun m(key: String) = r.metric(key)

        when (r.kind) {
            TestKind.STS -> {
                val len = m("len")
                if (len != null) { t("Sit-to-stand, stopped early at "); n(len.text); t(" s: ") }
                else t("30-second sit-to-stand: ")
                m("reps")?.let { n(it.text); t(" stands") }
                m("mean")?.let { t(". Average time per stand "); n(it.text); t(" s") }
                m("slow")?.let { t(", slowest "); n(it.text); t(" s") }
                t(".")
                m("fatigue")?.let {
                    val v = it.value
                    if (v >= 0) { t(" Pace slowed by "); n(abs(v).roundToInt().toString()); t("% from the first to the last third of the test.") }
                    else { t(" Pace got faster by "); n(abs(v).roundToInt().toString()); t("% over the test.") }
                }
                compare(s, r, prev, "reps", "stands", 0)
            }
            TestKind.TUG -> {
                t("Timed Up and Go: ")
                m("total")?.let { n(it.text); t(" s in total") }
                val stand = m("stand"); val turn = m("turn"); val sit = m("sit")
                if (stand != null && turn != null && sit != null) {
                    t(". Standing up took "); n(stand.text); t(" s, the turn "); n(turn.text); t(" s and sitting down "); n(sit.text); t(" s (approximate phases)")
                }
                t(".")
                compare(s, r, prev, "total", "s", 1)
            }
            TestKind.ROM -> {
                t("Knee range of motion, ${r.side.lowercase()} leg: ")
                m("flex")?.let { t("peak bend "); n(it.text); t("°") }
                m("ext")?.let { t(", straightest "); n(it.text); t("°") }
                m("reps")?.let { t(", over "); n(it.text); t(" bends") }
                t(".")
                compare(s, r, prev, "flex", "°", 0)
            }
            TestKind.GAIT -> {
                t("Walking timing: ")
                m("cadence")?.let { t("cadence "); n(it.text); t(" steps per minute") }
                m("step")?.let { t(", average step time "); n(it.text); t(" s") }
                m("cv")?.let { t(", variability "); n(it.text); t("%") }
                val l = m("lstep"); val rr = m("rstep")
                if (l != null && rr != null) { t(". Left steps "); n(l.text); t(" s, right steps "); n(rr.text); t(" s") }
                t(".")
                compare(s, r, prev, "cadence", "steps per minute", 0)
            }
            else -> {
                // Home exercises: reps against the plan, how many were done correctly, range reached.
                val name = r.kind.spec?.angleName ?: "angle"
                t("${r.kind.title}" + if (r.side != "Both") ", ${r.side.lowercase()} leg: " else ": ")
                m("reps")?.let { n(it.text); t(" reps") }
                val good = m("good"); val pct = m("pct")
                if (good != null && pct != null) { t(", "); n(good.text); t(" done correctly ("); n(pct.text); t("%)") }
                t(".")
                m("best")?.let { t(" Best $name "); n(it.text); t("°") }
                m("target")?.let { t(" against a target of "); n(it.text); t("°") }
                m("avg")?.let { t(", average "); n(it.text); t("°") }
                if (m("best") != null) t(".")
                m("hold")?.let { t(" Average hold "); n(it.text); t(" s.") }
                r.notes.firstOrNull { it.contains(" reps.") && it.contains(":") }?.let { t(" Most common problem: ${it.substringBefore(":").lowercase()}.") }
                compare(s, r, prev, "pct", "% correct", 0)
            }
        }
        if (r.metrics.isEmpty()) {
            s.clear(); t("Not enough clean movement was captured to measure this test. Please repeat it.")
        }
        t(" Capture quality: ${qualityWord(r.qualityPct)}.")
        t(" Measured with the phone camera; for clinician review, not a diagnosis.")
        return check(s, r, prev)
    }

    private fun compare(s: MutableList<Seg>, r: TestResult, prev: SavedSession?, key: String, unit: String, dec: Int) {
        val now = r.metric(key) ?: return
        val before = prev?.values?.get(key) ?: return
        val date = SimpleDateFormat("d MMM", Locale.UK).format(Date(prev.time))
        val fmt = if (dec == 0) before.roundToInt().toString() else String.format(Locale.US, "%.${dec}f", before)
        s += Seg(" Previous session ($date): ")
        s += Seg(fmt, true)
        s += Seg(" $unit")
        s += Seg(if (now.value > before) ", now higher." else if (now.value < before) ", now lower." else ", unchanged.")
    }

    private fun qualityWord(q: Int) = when {
        q >= 85 -> "good"
        q >= 60 -> "fair"
        else -> "poor, interpret with care"
    }

    /** Every number marked in the note must equal a measured (or previously saved) value. */
    fun check(segs: List<Seg>, r: TestResult, prev: SavedSession?): Note {
        val allowed = mutableSetOf<Double>()
        r.metrics.forEach { allowed += it.text.toDouble(); allowed += abs(it.value).roundToInt().toDouble() }
        prev?.values?.values?.forEach { allowed += it; allowed += (it * 10).roundToInt() / 10.0; allowed += it.roundToInt().toDouble() }
        val nums = segs.filter { it.num }
        val ok = nums.count { seg -> seg.text.toDoubleOrNull()?.let { v -> allowed.any { abs(it - v) < 1e-6 } } == true }
        return Note(segs, ok, nums.size)
    }
}
