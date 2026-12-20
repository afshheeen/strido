package com.coldchocolate.strido.data

import com.coldchocolate.strido.tests.CoachingFacts
import com.coldchocolate.strido.tests.TestKind
import com.coldchocolate.strido.tests.TestResult
import com.coldchocolate.strido.tests.spec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Who the generated note is written for. Both audiences are grounded in the exact same facts. */
enum class Audience(val label: String) {
    PATIENT("Patient summary"),
    PHYSIO("Physio note"),
}

/** Languages supported for the patient summary and spoken TTS read-aloud. */
enum class NoteLang(val label: String, val englishName: String, val locale: Locale) {
    EN("English", "English", Locale("en", "IN")),
    HI("हिन्दी", "Hindi", Locale("hi", "IN")),
    TA("தமிழ்", "Tamil", Locale("ta", "IN")),
    TE("తెలుగు", "Telugu", Locale("te", "IN")),
}

/** A piece of the note. Numbers are marked so the UI can highlight them and the checker can verify them. */
data class Seg(val text: String, val num: Boolean = false)

data class Note(val segs: List<Seg>, val checked: Int, val total: Int) {
    val text get() = segs.joinToString("") { it.text }
}

private fun roundDec(v: Double, d: Int): Double {
    val p = 10.0.pow(d)
    return (v * p).roundToLong() / p
}

private fun fmtDec(v: Double, d: Int): String =
    if (d == 0) roundDec(v, 0).toLong().toString() else String.format(Locale.US, "%.${d}f", v)

/**
 * Shared strict whitelist of numbers allowed in a note (used by both deterministic templates
 * and the on-device AI verifier). Decimal metrics are only allowed at their displayed precision.
 */
internal fun allowedNumbers(r: TestResult, prev: SavedSession?): Set<Double> {
    val out = mutableSetOf<Double>()
    r.metrics.forEach { m ->
        val displayed = m.text.toDoubleOrNull()
        if (displayed != null) {
            out += displayed
            out += abs(displayed)
        }
        prev?.values?.get(m.key)?.let {
            val rounded = roundDec(it, m.decimals)
            out += rounded
            out += abs(rounded)
        }
    }
    if (r.kind == TestKind.STS) out += 30.0
    r.coaching?.let { c ->
        out += c.plannedReps.toDouble()
        out += c.doneReps.toDouble()
        out += c.setsPlanned.toDouble()
        out += c.repsPerSet.toDouble()
        out += c.goodReps.toDouble()
        out += c.goodPct.toDouble()
        val missed = c.doneReps - c.goodReps
        if (missed > 0) out += missed.toDouble()
        val remaining = c.plannedReps - c.doneReps
        if (remaining > 0) out += remaining.toDouble()
        out += c.targetDeg.toDouble()
        out += c.reachedTargetReps.toDouble()
        out += c.avgDeg.toDouble()
        out += c.bestDeg.toDouble()
        if (c.shortfallDeg > 0) out += c.shortfallDeg.toDouble()
        if (c.targetHoldS > 0) out += c.targetHoldS.toDouble()
        if (c.shortHoldReps > 0) out += c.shortHoldReps.toDouble()
        c.avgHoldS?.let { out += roundDec(it, 1) }
        if (c.fatigueDropDeg >= 3) out += c.fatigueDropDeg.toDouble()
        c.issues.forEach { issue ->
            out += issue.count.toDouble()
            if (issue.firstHalf > 0) out += issue.firstHalf.toDouble()
            if (issue.secondHalf > 0) out += issue.secondHalf.toDouble()
        }
    }
    return out
}

/**
 * Drafts progress notes from measured numbers and deterministic coaching facts only.
 * Supports two audiences (clinical physio note and plain-language patient summary) and four
 * Indian languages (English, Hindi, Tamil, Telugu) with a shared strict numeric verifier.
 */
object NoteWriter {
    fun write(r: TestResult, prev: SavedSession?): Note =
        write(r, prev, Audience.PHYSIO, NoteLang.EN)

    fun write(r: TestResult, prev: SavedSession?, audience: Audience, lang: NoteLang = NoteLang.EN): Note {
        if (r.metrics.isEmpty()) {
            val emptyText = when {
                audience == Audience.PHYSIO -> "Not enough clean movement was captured to measure this test. Please repeat it. Capture quality: ${qualityWord(r.qualityPct)}. Measured with the phone camera; for clinician review, not a diagnosis."
                lang == NoteLang.HI -> "इस जांच को मापने के लिए पर्याप्त स्पष्ट गतिविधि नहीं मिली। कृपया इसे दोबारा करें। यह फिजियोथेरेपिस्ट की समीक्षा के लिए है, निदान नहीं।"
                lang == NoteLang.TA -> "இந்த சோதனையை அளவிட போதுமான தெளிவான இயக்கம் கிடைக்கவில்லை. தயவுசெய்து மீண்டும் செய்யவும். இது பிசியோதெரபிஸ்ட் பரிசீலனைக்காக மட்டுமே, நோய் கண்டறிதல் அல்ல."
                lang == NoteLang.TE -> "ఈ పరీక్షను కొలవడానికి తగిన స్పష్టమైన కదలిక నమోదు కాలేదు. దయచేసి మళ్లీ చేయండి. ఇది ఫిజియోథెరపిస్ట్ సమీక్ష కోసం మాత్రమే, వ్యాధి నిర్ధారణ కాదు."
                else -> "We did not capture enough clear movement to measure this session. Please try again with your whole body in view. Share this with your physiotherapist; it is not a diagnosis."
            }
            return check(listOf(Seg(emptyText)), r, prev)
        }
        val s = mutableListOf<Seg>()
        when (audience) {
            Audience.PHYSIO -> writePhysio(s, r, prev)
            Audience.PATIENT -> when (lang) {
                NoteLang.EN -> writePatientEn(s, r, prev)
                NoteLang.HI -> writePatientHi(s, r, prev)
                NoteLang.TA -> writePatientTa(s, r, prev)
                NoteLang.TE -> writePatientTe(s, r, prev)
            }
        }
        return check(s, r, prev)
    }

    private fun writePhysio(s: MutableList<Seg>, r: TestResult, prev: SavedSession?) {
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
                comparePhysio(s, r, prev, "reps", "stands", 0)
            }
            TestKind.TUG -> {
                t("Timed Up and Go: ")
                m("total")?.let { n(it.text); t(" s in total") }
                val stand = m("stand"); val turn = m("turn"); val sit = m("sit")
                if (stand != null && turn != null && sit != null) {
                    t(". Standing up took "); n(stand.text); t(" s, the turn "); n(turn.text); t(" s and sitting down "); n(sit.text); t(" s (approximate phases)")
                }
                t(".")
                comparePhysio(s, r, prev, "total", "s", 1)
            }
            TestKind.ROM -> {
                t("Knee range of motion, ${r.side.lowercase()} leg: ")
                m("flex")?.let { t("peak bend "); n(it.text); t("°") }
                m("ext")?.let { t(", straightest "); n(it.text); t("°") }
                m("reps")?.let { t(", over "); n(it.text); t(" bends") }
                t(".")
                comparePhysio(s, r, prev, "flex", "°", 0)
            }
            TestKind.GAIT -> {
                t("Walking timing: ")
                m("cadence")?.let { t("cadence "); n(it.text); t(" steps per minute") }
                m("step")?.let { t(", average step time "); n(it.text); t(" s") }
                m("cv")?.let { t(", variability "); n(it.text); t("%") }
                val l = m("lstep"); val rr = m("rstep")
                if (l != null && rr != null) { t(". Left steps "); n(l.text); t(" s, right steps "); n(rr.text); t(" s") }
                t(".")
                comparePhysio(s, r, prev, "cadence", "steps per minute", 0)
            }
            else -> {
                val c = r.coaching
                val name = r.kind.spec?.angleName ?: "angle"
                t("${r.kind.title}" + if (r.side != "Both") ", ${r.side.lowercase()} leg: " else ": ")
                if (c != null) {
                    n(c.doneReps.toString()); t(" of "); n(c.plannedReps.toString()); t(" planned reps completed, ")
                    n(c.goodReps.toString()); t(" done correctly ("); n(c.goodPct.toString()); t("%).")
                    t(" Average $name "); n(c.avgDeg.toString()); t("° (best "); n(c.bestDeg.toString()); t("°) against a target of "); n(c.targetDeg.toString()); t("°")
                    if (c.shortfallDeg > 0) { t(" ("); n(c.shortfallDeg.toString()); t("° short)") }
                    t(".")
                    if (c.targetHoldS > 0 && c.avgHoldS != null) {
                        t(" Average hold "); n(fmtDec(c.avgHoldS, 1)); t(" s (target "); n(c.targetHoldS.toString()); t(" s).")
                    }
                    if (c.fatigueDropDeg >= 3) {
                        t(" Range dropped by "); n(c.fatigueDropDeg.toString()); t("° across the second half.")
                    }
                    c.issues.firstOrNull()?.let { top ->
                        t(" Most common problem: ${top.issue.lowercase()} ("); n(top.count.toString()); t(" of "); n(c.doneReps.toString()); t(" reps")
                        if (top.latePattern) t(", mostly in later reps")
                        t(").")
                    }
                } else {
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
                }
                comparePhysio(s, r, prev, "pct", "% correct", 0)
            }
        }
        t(" Capture quality: ${qualityWord(r.qualityPct)}.")
        t(" Measured with the phone camera; for clinician review, not a diagnosis.")
    }

    private fun writePatientEn(s: MutableList<Seg>, r: TestResult, prev: SavedSession?) {
        fun t(x: String) { s += Seg(x) }
        fun n(x: String) { s += Seg(x, true) }
        fun m(key: String) = r.metric(key)
        val c = r.coaching
        when {
            c != null -> {
                t("You hit "); n(c.avgDeg.toString()); t("° of your "); n(c.targetDeg.toString()); t("° target on ")
                n(c.reachedTargetReps.toString()); t("/"); n(c.doneReps.toString()); t(" ${r.kind.title.lowercase()} reps (")
                n(c.goodReps.toString()); t(" done cleanly, "); n(c.goodPct.toString()); t("%).")
                if (c.doneReps < c.plannedReps) {
                    t(" You completed "); n(c.doneReps.toString()); t(" of "); n(c.plannedReps.toString()); t(" planned reps.")
                }
                val top = c.issues.firstOrNull()
                if (top != null) {
                    t(" ${top.issue} happened on "); n(top.count.toString()); t(" reps")
                    if (top.latePattern) t(", mostly in later reps")
                    t(". Next time: ${top.cue}")
                } else if (c.fatigueDropDeg >= 3) {
                    t(" Your movement dropped by "); n(c.fatigueDropDeg.toString()); t("° in the later reps. Next time: pace your reps evenly.")
                } else {
                    t(" Nice steady control throughout your session.")
                }
                comparePatient(s, r, prev, "pct", "%", 0, NoteLang.EN)
            }
            r.kind == TestKind.STS -> {
                m("len")?.let { t("You stopped at "); n(it.text); t(" s and completed ") } ?: t("You completed ")
                m("reps")?.let { n(it.text); t(" sit-to-stands") }
                if (m("len") == null) { t(" in "); n("30"); t(" s") }
                m("mean")?.let { t(", taking about "); n(it.text); t(" s per stand") }
                t(".")
                m("fatigue")?.let {
                    if (it.value >= 0) { t(" Your pace slowed by "); n(abs(it.value).roundToInt().toString()); t("% near the end.") }
                    else { t(" Your pace sped up by "); n(abs(it.value).roundToInt().toString()); t("% near the end.") }
                }
                comparePatient(s, r, prev, "reps", "stands", 0, NoteLang.EN)
            }
            r.kind == TestKind.TUG -> {
                t("You finished the stand-walk-turn test in ")
                m("total")?.let { n(it.text); t(" s") }
                val stand = m("stand"); val turn = m("turn"); val sit = m("sit")
                if (stand != null && turn != null && sit != null) {
                    t(" (standing "); n(stand.text); t(" s, turn "); n(turn.text); t(" s, sitting "); n(sit.text); t(" s)")
                }
                t(".")
                comparePatient(s, r, prev, "total", "s", 1, NoteLang.EN)
            }
            r.kind == TestKind.ROM -> {
                t("On your ${r.side.lowercase()} leg, your best knee bend was ")
                m("flex")?.let { n(it.text); t("°") }
                m("ext")?.let { t(" and your straightest position was "); n(it.text); t("°") }
                m("reps")?.let { t(" across "); n(it.text); t(" bends") }
                t(".")
                comparePatient(s, r, prev, "flex", "°", 0, NoteLang.EN)
            }
            r.kind == TestKind.GAIT -> {
                t("Your walking pace was ")
                m("cadence")?.let { n(it.text); t(" steps per minute") }
                m("step")?.let { t(" with an average step of "); n(it.text); t(" s") }
                val l = m("lstep"); val rr = m("rstep")
                if (l != null && rr != null) { t(" (left "); n(l.text); t(" s, right "); n(rr.text); t(" s)") }
                t(".")
                comparePatient(s, r, prev, "cadence", "steps/min", 0, NoteLang.EN)
            }
        }
        t(" Share this summary with your physiotherapist; it is not a diagnosis.")
    }

    private fun writePatientHi(s: MutableList<Seg>, r: TestResult, prev: SavedSession?) {
        fun t(x: String) { s += Seg(x) }
        fun n(x: String) { s += Seg(x, true) }
        fun m(key: String) = r.metric(key)
        val c = r.coaching
        when {
            c != null -> {
                t("आपने ${kindName(r.kind, NoteLang.HI)} में औसतन "); n(c.avgDeg.toString()); t("° किया, जबकि आपका लक्ष्य "); n(c.targetDeg.toString()); t("° था। ")
                n(c.doneReps.toString()); t(" में से "); n(c.reachedTargetReps.toString()); t(" बार लक्ष्य पूरा हुआ और "); n(c.goodReps.toString()); t(" रेप सही हुए ("); n(c.goodPct.toString()); t("%)।")
                if (c.doneReps < c.plannedReps) {
                    t(" योजना के "); n(c.plannedReps.toString()); t(" में से "); n(c.doneReps.toString()); t(" रेप किए गए।")
                }
                val top = c.issues.firstOrNull()
                if (top != null) {
                    t(" "); n(top.count.toString()); t(" रेप में ${issueText(top.issue, NoteLang.HI)} देखा गया")
                    if (top.latePattern) t(", ज्यादातर आखिरी आधे हिस्से में")
                    t("। अगली बार: ${cueText(top.issue, c.targetDeg, c.targetHoldS, NoteLang.HI)}")
                } else if (c.fatigueDropDeg >= 3) {
                    t(" दूसरे आधे हिस्से में गति "); n(c.fatigueDropDeg.toString()); t("° कम हुई। अगली बार गति संतुलित रखें।")
                } else {
                    t(" पूरे सत्र में आपका नियंत्रण बहुत अच्छा रहा।")
                }
                comparePatient(s, r, prev, "pct", "%", 0, NoteLang.HI)
            }
            r.kind == TestKind.STS -> {
                m("len")?.let { t("आपने "); n(it.text); t(" सेकंड में रुककर ") } ?: t("आपने ")
                m("reps")?.let { n(it.text); t(" बार उठकर बैठने का अभ्यास किया") }
                if (m("len") == null) { t(" ("); n("30"); t(" सेकंड में)") }
                m("mean")?.let { t(", औसतन हर बार में "); n(it.text); t(" सेकंड लगे") }
                t("।")
                m("fatigue")?.let {
                    if (it.value >= 0) { t(" अंत की ओर गति "); n(abs(it.value).roundToInt().toString()); t("% धीमी हुई।") }
                    else { t(" अंत की ओर गति "); n(abs(it.value).roundToInt().toString()); t("% तेज हुई।") }
                }
                comparePatient(s, r, prev, "reps", "बार", 0, NoteLang.HI)
            }
            r.kind == TestKind.TUG -> {
                t("आपने उठकर चलने और मुड़ने की जांच ")
                m("total")?.let { n(it.text); t(" सेकंड में पूरी की") }
                val stand = m("stand"); val turn = m("turn"); val sit = m("sit")
                if (stand != null && turn != null && sit != null) {
                    t(" (खड़े होने में "); n(stand.text); t(" सेकंड, मुड़ने में "); n(turn.text); t(" सेकंड, बैठने में "); n(sit.text); t(" सेकंड)")
                }
                t("।")
                comparePatient(s, r, prev, "total", "सेकंड", 1, NoteLang.HI)
            }
            r.kind == TestKind.ROM -> {
                t("आपके ${sideWord(r.side, NoteLang.HI)} पैर के घुटने का सबसे ज्यादा मोड़ ")
                m("flex")?.let { n(it.text); t("°") }
                m("ext")?.let { t(" और सबसे सीधी स्थिति "); n(it.text); t("° रही") }
                m("reps")?.let { t(" ("); n(it.text); t(" बार मोड़ने पर)") }
                t("।")
                comparePatient(s, r, prev, "flex", "°", 0, NoteLang.HI)
            }
            r.kind == TestKind.GAIT -> {
                t("आपकी चाल की गति ")
                m("cadence")?.let { n(it.text); t(" कदम प्रति मिनट रही") }
                m("step")?.let { t(", औसतन एक कदम "); n(it.text); t(" सेकंड का था") }
                val l = m("lstep"); val rr = m("rstep")
                if (l != null && rr != null) { t(" (बायां "); n(l.text); t(" सेकंड, दायां "); n(rr.text); t(" सेकंड)") }
                t("।")
                comparePatient(s, r, prev, "cadence", "कदम/मिनट", 0, NoteLang.HI)
            }
        }
        t(" इसे अपने फिजियोथेरेपिस्ट को दिखाएं; यह निदान नहीं है।")
    }

    private fun writePatientTa(s: MutableList<Seg>, r: TestResult, prev: SavedSession?) {
        fun t(x: String) { s += Seg(x) }
        fun n(x: String) { s += Seg(x, true) }
        fun m(key: String) = r.metric(key)
        val c = r.coaching
        when {
            c != null -> {
                t("${kindName(r.kind, NoteLang.TA)} பயிற்சியில் உங்கள் இலக்கு "); n(c.targetDeg.toString()); t("°, உங்கள் சராசரி "); n(c.avgDeg.toString()); t("°. ")
                n(c.doneReps.toString()); t(" முறைகளில் "); n(c.reachedTargetReps.toString()); t(" முறை இலக்கை எட்டினீர்கள்; "); n(c.goodReps.toString()); t(" முறை சரியாக இருந்தது ("); n(c.goodPct.toString()); t("%).")
                if (c.doneReps < c.plannedReps) {
                    t(" திட்டமிட்ட "); n(c.plannedReps.toString()); t(" இல் "); n(c.doneReps.toString()); t(" முறை செய்தீர்கள்.")
                }
                val top = c.issues.firstOrNull()
                if (top != null) {
                    t(" "); n(top.count.toString()); t(" முறைகளில் ${issueText(top.issue, NoteLang.TA)} காணப்பட்டது")
                    if (top.latePattern) t(", பெரும்பாலும் கடைசி பகுதியில்")
                    t(". அடுத்த முறை: ${cueText(top.issue, c.targetDeg, c.targetHoldS, NoteLang.TA)}")
                } else if (c.fatigueDropDeg >= 3) {
                    t(" இரண்டாம் பகுதியில் இயக்கம் "); n(c.fatigueDropDeg.toString()); t("° குறைந்தது. அடுத்த முறை ஒரே வேகத்தில் செய்யவும்.")
                } else {
                    t(" பயிற்சி முழுவதும் நல்ல கட்டுப்பாட்டுடன் செய்தீர்கள்.")
                }
                comparePatient(s, r, prev, "pct", "%", 0, NoteLang.TA)
            }
            r.kind == TestKind.STS -> {
                m("len")?.let { t("நீங்கள் "); n(it.text); t(" வினாடிகளில் நிறுத்தி ") } ?: t("நீங்கள் ")
                m("reps")?.let { n(it.text); t(" முறை எழுந்து அமர்ந்தீர்கள்") }
                if (m("len") == null) { t(" ("); n("30"); t(" வினாடிகளில்)") }
                m("mean")?.let { t(", ஒரு முறைக்கு சராசரி "); n(it.text); t(" வினாடி") }
                t(".")
                m("fatigue")?.let {
                    if (it.value >= 0) { t(" இறுதியில் வேகம் "); n(abs(it.value).roundToInt().toString()); t("% குறைந்தது.") }
                    else { t(" இறுதியில் வேகம் "); n(abs(it.value).roundToInt().toString()); t("% அதிகரித்தது.") }
                }
                comparePatient(s, r, prev, "reps", "முறை", 0, NoteLang.TA)
            }
            r.kind == TestKind.TUG -> {
                t("எழுந்து நடந்து திரும்பும் சோதனையை ")
                m("total")?.let { n(it.text); t(" வினாடிகளில் முடித்தீர்கள்") }
                val stand = m("stand"); val turn = m("turn"); val sit = m("sit")
                if (stand != null && turn != null && sit != null) {
                    t(" (எழ "); n(stand.text); t(" வி, திரும்ப "); n(turn.text); t(" வி, அமர "); n(sit.text); t(" வி)")
                }
                t(".")
                comparePatient(s, r, prev, "total", "வினாடி", 1, NoteLang.TA)
            }
            r.kind == TestKind.ROM -> {
                t("உங்கள் ${sideWord(r.side, NoteLang.TA)} கால் முழங்கால் அதிகபட்ச வளைவு ")
                m("flex")?.let { n(it.text); t("°") }
                m("ext")?.let { t(", நேராக இருந்த நிலை "); n(it.text); t("°") }
                m("reps")?.let { t(" ("); n(it.text); t(" முறைகளில்)") }
                t(".")
                comparePatient(s, r, prev, "flex", "°", 0, NoteLang.TA)
            }
            r.kind == TestKind.GAIT -> {
                t("உங்கள் நடை வேகம் நிமிடத்திற்கு ")
                m("cadence")?.let { n(it.text); t(" அடிகள்") }
                m("step")?.let { t(", ஒரு அடியின் சராசரி நேரம் "); n(it.text); t(" வினாடி") }
                val l = m("lstep"); val rr = m("rstep")
                if (l != null && rr != null) { t(" (இடது "); n(l.text); t(" வி, வலது "); n(rr.text); t(" வி)") }
                t(".")
                comparePatient(s, r, prev, "cadence", "அடிகள்/நி", 0, NoteLang.TA)
            }
        }
        t(" இதை உங்கள் பிசியோதெரபிஸ்டிடம் பகிரவும்; இது நோய் கண்டறிதல் அல்ல.")
    }

    private fun writePatientTe(s: MutableList<Seg>, r: TestResult, prev: SavedSession?) {
        fun t(x: String) { s += Seg(x) }
        fun n(x: String) { s += Seg(x, true) }
        fun m(key: String) = r.metric(key)
        val c = r.coaching
        when {
            c != null -> {
                t("${kindName(r.kind, NoteLang.TE)} వ్యాయామంలో మీ లక్ష్యం "); n(c.targetDeg.toString()); t("°, మీ సగటు "); n(c.avgDeg.toString()); t("°. ")
                n(c.doneReps.toString()); t(" లో "); n(c.reachedTargetReps.toString()); t(" సార్లు లక్ష్యాన్ని చేరుకున్నారు; "); n(c.goodReps.toString()); t(" సార్లు సరిగ్గా చేశారు ("); n(c.goodPct.toString()); t("%).")
                if (c.doneReps < c.plannedReps) {
                    t(" ప్రణాళికలోని "); n(c.plannedReps.toString()); t(" లో "); n(c.doneReps.toString()); t(" సార్లు పూర్తి చేశారు.")
                }
                val top = c.issues.firstOrNull()
                if (top != null) {
                    t(" "); n(top.count.toString()); t(" సార్లు ${issueText(top.issue, NoteLang.TE)} కనిపించింది")
                    if (top.latePattern) t(", ఎక్కువగా చివరి సగంలో")
                    t(". తదుపరిసారి: ${cueText(top.issue, c.targetDeg, c.targetHoldS, NoteLang.TE)}")
                } else if (c.fatigueDropDeg >= 3) {
                    t(" రెండో సగంలో కదలిక "); n(c.fatigueDropDeg.toString()); t("° తగ్గింది. తదుపరిసారి ఒకే వేగంతో చేయండి.")
                } else {
                    t(" మొత్తం సెషన్‌లో మంచి నియంత్రణతో చేశారు.")
                }
                comparePatient(s, r, prev, "pct", "%", 0, NoteLang.TE)
            }
            r.kind == TestKind.STS -> {
                m("len")?.let { t("మీరు "); n(it.text); t(" సెకన్లలో ఆపి ") } ?: t("మీరు ")
                m("reps")?.let { n(it.text); t(" సార్లు లేచి కూర్చున్నారు") }
                if (m("len") == null) { t(" ("); n("30"); t(" సెకన్లలో)") }
                m("mean")?.let { t(", ఒకసారికి సగటు "); n(it.text); t(" సెకన్లు") }
                t(".")
                m("fatigue")?.let {
                    if (it.value >= 0) { t(" చివరిలో వేగం "); n(abs(it.value).roundToInt().toString()); t("% తగ్గింది.") }
                    else { t(" చివరిలో వేగం "); n(abs(it.value).roundToInt().toString()); t("% పెరిగింది.") }
                }
                comparePatient(s, r, prev, "reps", "సార్లు", 0, NoteLang.TE)
            }
            r.kind == TestKind.TUG -> {
                t("లేచి నడిచి తిరిగే పరీక్షను ")
                m("total")?.let { n(it.text); t(" సెకన్లలో పూర్తి చేశారు") }
                val stand = m("stand"); val turn = m("turn"); val sit = m("sit")
                if (stand != null && turn != null && sit != null) {
                    t(" (లేవడానికి "); n(stand.text); t(" సె, తిరగడానికి "); n(turn.text); t(" సె, కూర్చోవడానికి "); n(sit.text); t(" సె)")
                }
                t(".")
                comparePatient(s, r, prev, "total", "సెకన్లు", 1, NoteLang.TE)
            }
            r.kind == TestKind.ROM -> {
                t("మీ ${sideWord(r.side, NoteLang.TE)} కాలి మోకాలి గరిష్ఠ వంపు ")
                m("flex")?.let { n(it.text); t("°") }
                m("ext")?.let { t(", అత్యంత నేరుగా ఉన్న స్థితి "); n(it.text); t("°") }
                m("reps")?.let { t(" ("); n(it.text); t(" సార్లలో)") }
                t(".")
                comparePatient(s, r, prev, "flex", "°", 0, NoteLang.TE)
            }
            r.kind == TestKind.GAIT -> {
                t("మీ నడక వేగం నిమిషానికి ")
                m("cadence")?.let { n(it.text); t(" అడుగులు") }
                m("step")?.let { t(", సగటు అడుగు సమయం "); n(it.text); t(" సెకన్లు") }
                val l = m("lstep"); val rr = m("rstep")
                if (l != null && rr != null) { t(" (ఎడమ "); n(l.text); t(" సె, కుడి "); n(rr.text); t(" సె)") }
                t(".")
                comparePatient(s, r, prev, "cadence", "అడుగులు/ని", 0, NoteLang.TE)
            }
        }
        t(" దీనిని మీ ఫిజియోథెరపిస్ట్‌తో పంచుకోండి; ఇది వ్యాధి నిర్ధారణ కాదు.")
    }

    private fun comparePhysio(s: MutableList<Seg>, r: TestResult, prev: SavedSession?, key: String, unit: String, dec: Int) {
        val now = r.metric(key) ?: return
        val before = prev?.values?.get(key) ?: return
        val date = SimpleDateFormat("d MMM", Locale.UK).format(Date(prev.time))
        val fmt = fmtDec(before, dec)
        s += Seg(" Previous session ($date): ")
        s += Seg(fmt, true)
        s += Seg(" $unit")
        s += Seg(if (now.value > before) ", now higher." else if (now.value < before) ", now lower." else ", unchanged.")
    }

    private fun comparePatient(s: MutableList<Seg>, r: TestResult, prev: SavedSession?, key: String, unit: String, dec: Int, lang: NoteLang) {
        val now = r.metric(key) ?: return
        val before = prev?.values?.get(key) ?: return
        val fmt = fmtDec(before, dec)
        when (lang) {
            NoteLang.EN -> {
                s += Seg(" Last time it was "); s += Seg(fmt, true); s += Seg(" $unit")
                s += Seg(if (now.value > before) ", now higher." else if (now.value < before) ", now lower." else ", about the same.")
            }
            NoteLang.HI -> {
                s += Seg(" पिछली बार यह "); s += Seg(fmt, true); s += Seg(" $unit था")
                s += Seg(if (now.value > before) ", अब ज्यादा है।" else if (now.value < before) ", अब कम है।" else ", लगभग बराबर है।")
            }
            NoteLang.TA -> {
                s += Seg(" கடந்த முறை "); s += Seg(fmt, true); s += Seg(" $unit இருந்தது")
                s += Seg(if (now.value > before) ", இப்போது அதிகம்." else if (now.value < before) ", இப்போது குறைவு." else ", சமமாக உள்ளது.")
            }
            NoteLang.TE -> {
                s += Seg(" గతసారి ఇది "); s += Seg(fmt, true); s += Seg(" $unit ఉంది")
                s += Seg(if (now.value > before) ", ఇప్పుడు ఎక్కువ." else if (now.value < before) ", ఇప్పుడు తక్కువ." else ", దాదాపు సమానం.")
            }
        }
    }

    private fun kindName(k: TestKind, lang: NoteLang): String = when (lang) {
        NoteLang.EN -> k.title.lowercase()
        NoteLang.HI -> when (k) {
            TestKind.SLR -> "स्ट्रेट लेग रेज़"
            TestKind.HEEL_SLIDE -> "हील स्लाइड"
            TestKind.KNEE_EXT -> "नी एक्सटेंशन"
            TestKind.MINI_SQUAT -> "मिनी स्क्वैट"
            TestKind.BRIDGE -> "ग्लूट ब्रिज"
            else -> k.title
        }
        NoteLang.TA -> when (k) {
            TestKind.SLR -> "நேர் கால் தூக்கும்"
            TestKind.HEEL_SLIDE -> "குதிகால் நகர்த்தும்"
            TestKind.KNEE_EXT -> "முழங்கால் நேராக்கும்"
            TestKind.MINI_SQUAT -> "சிறிய ஸ்க்வாட்"
            TestKind.BRIDGE -> "இடுப்பு தூக்கும்"
            else -> k.title
        }
        NoteLang.TE -> when (k) {
            TestKind.SLR -> "స్ట్రెయిట్ లెగ్ రైజ్"
            TestKind.HEEL_SLIDE -> "హీల్ స్లైడ్"
            TestKind.KNEE_EXT -> "మోకాలి స్ట్రెయిట్"
            TestKind.MINI_SQUAT -> "మినీ స్క్వాట్"
            TestKind.BRIDGE -> "గ్లూట్ బ్రిడ్జ్"
            else -> k.title
        }
    }

    private fun sideWord(side: String, lang: NoteLang): String = when (lang) {
        NoteLang.HI -> if (side.equals("Left", true)) "बाएं" else "दाएं"
        NoteLang.TA -> if (side.equals("Left", true)) "இடது" else "வலது"
        NoteLang.TE -> if (side.equals("Left", true)) "ఎడమ" else "కుడి"
        NoteLang.EN -> side.lowercase()
    }

    private fun issueText(issue: String, lang: NoteLang): String = when (lang) {
        NoteLang.HI -> when (issue) {
            "Knee bent during the lift" -> "उठाते समय घुटना मुड़ना"
            "Thigh lifted off the chair" -> "जांघ का कुर्सी से उठ जाना"
            "Leaning too far forward" -> "आगे ज्यादा झुकना"
            "Went too far" -> "लक्ष्य से ज्यादा नीचे जाना"
            "Didn't reach the target" -> "लक्ष्य तक न पहुंच पाना"
            "Hold too short" -> "रोकने का समय कम रहना"
            else -> "फॉर्म में कमी"
        }
        NoteLang.TA -> when (issue) {
            "Knee bent during the lift" -> "தூக்கும்போது முழங்கால் வளைவு"
            "Thigh lifted off the chair" -> "தொடை நாற்காலியிலிருந்து உயர்ந்தது"
            "Leaning too far forward" -> "முன்னால் அதிகம் சாய்வது"
            "Went too far" -> "இலக்கை விட அதிகம் சென்றது"
            "Didn't reach the target" -> "இலக்கை அடையாதது"
            "Hold too short" -> "பிடித்து வைக்கும் நேரம் குறைவு"
            else -> "முறை தவறு"
        }
        NoteLang.TE -> when (issue) {
            "Knee bent during the lift" -> "ఎత్తేటప్పుడు మోకాలు వంగడం"
            "Thigh lifted off the chair" -> "తొడ కుర్చీ నుంచి పైకి లేవడం"
            "Leaning too far forward" -> "ముందుకు ఎక్కువగా వంగడం"
            "Went too far" -> "లక్ష్యానికి మించి వెళ్లడం"
            "Didn't reach the target" -> "లక్ష్యాన్ని చేరుకోకపోవడం"
            "Hold too short" -> "ఆపే సమయం తక్కువగా ఉండటం"
            else -> "ఫామ్ లోపం"
        }
        NoteLang.EN -> issue.lowercase()
    }

    private fun cueText(issue: String, targetDeg: Int, holdS: Int, lang: NoteLang): String = when (lang) {
        NoteLang.HI -> when (issue) {
            "Knee bent during the lift" -> "पैर उठाने से पहले घुटना सीधा रखें और धीरे नीचे लाएं।"
            "Thigh lifted off the chair" -> "जांघ को कुर्सी पर टिका कर रखें।"
            "Leaning too far forward" -> "छाती सीधी रखें और घुटनों से झुकें।"
            "Went too far" -> "$targetDeg° लक्ष्य के पास रुकें, ज्यादा नीचे न जाएं।"
            "Didn't reach the target" -> "धीरे-धीरे $targetDeg° लक्ष्य तक पहुंचने की कोशिश करें।"
            "Hold too short" -> "नीचे लाने से पहले पूरा $holdS सेकंड रोकें।"
            else -> "गति को धीमा और संतुलित रखें।"
        }
        NoteLang.TA -> when (issue) {
            "Knee bent during the lift" -> "தூக்கும் முன் முழங்காலை நேராக வைத்து மெதுவாக இறக்கவும்."
            "Thigh lifted off the chair" -> "தொடையை நாற்காலியின் மேல் வைத்திருக்கவும்."
            "Leaning too far forward" -> "நெஞ்சை நேராக வைத்து முழங்காலில் வளைக்கவும்."
            "Went too far" -> "$targetDeg° இலக்கில் நிறுத்தவும், அதிகம் ஆழமாகச் செல்ல வேண்டாம்."
            "Didn't reach the target" -> "மெதுவாக $targetDeg° இலக்கை அடைய முயற்சிக்கவும்."
            "Hold too short" -> "இறக்கும் முன் முழு $holdS வினாடிகள் பிடித்து வைக்கவும்."
            else -> "இயக்கத்தை மெதுவாகவும் கட்டுப்பாட்டுடனும் செய்யவும்."
        }
        NoteLang.TE -> when (issue) {
            "Knee bent during the lift" -> "ఎత్తే ముందు మోకాలిని నేరుగా ఉంచి నెమ్మదిగా దించండి."
            "Thigh lifted off the chair" -> "తొడను కుర్చీపై ఆనించి ఉంచండి."
            "Leaning too far forward" -> "ఛాతీని నేరుగా ఉంచి మోకాళ్లతో వంగండి."
            "Went too far" -> "$targetDeg° లక్ష్యం దగ్గర ఆపండి, మరీ లోతుగా వెళ్లకండి."
            "Didn't reach the target" -> "నెమ్మదిగా $targetDeg° లక్ష్యం వరకు చేయడానికి ప్రయత్నించండి."
            "Hold too short" -> "దించే ముందు పూర్తి $holdS సెకన్లు ఆపండి."
            else -> "కదలికను నెమ్మదిగా, నియంత్రణతో చేయండి."
        }
        NoteLang.EN -> "Slow the movement down and keep control through each rep."
    }

    private fun qualityWord(q: Int) = when {
        q >= 85 -> "good"
        q >= 60 -> "fair"
        else -> "poor, interpret with care"
    }

    /** Formats a verified note cleanly for Android TextToSpeech playback in [lang]. */
    fun forSpeech(text: String, lang: NoteLang): String {
        val ratio = Regex("""(\d+)/(\d+)""")
        val deg = Regex("""(\d+(?:\.\d+)?)\s*°""")
        val sec = Regex("""(\d+(?:\.\d+)?)\s*s\b""")
        val pct = Regex("""(\d+(?:\.\d+)?)\s*%""")
        return when (lang) {
            NoteLang.EN -> text
                .replace(ratio, "$1 out of $2")
                .replace(deg, "$1 degrees")
                .replace(sec, "$1 seconds")
                .replace(pct, "$1 percent")
            NoteLang.HI -> text
                .replace(ratio, "$2 में से $1")
                .replace(deg, "$1 डिग्री")
                .replace(sec, "$1 सेकंड")
                .replace(pct, "$1 प्रतिशत")
            NoteLang.TA -> text
                .replace(ratio, "$2 இல் $1")
                .replace(deg, "$1 டிகிரி")
                .replace(Regex("""(\d+(?:\.\d+)?)\s*வி(?![\p{L}])"""), "$1 வினாடிகள்")
                .replace(sec, "$1 வினாடிகள்")
                .replace(pct, "$1 சதவீதம்")
            NoteLang.TE -> text
                .replace(ratio, "$2 లో $1")
                .replace(deg, "$1 డిగ్రీలు")
                .replace(Regex("""(\d+(?:\.\d+)?)\s*సె(?![\p{L}])"""), "$1 సెకన్లు")
                .replace(sec, "$1 సెకన్లు")
                .replace(pct, "$1 శాతం")
        }.replace(Regex("""\s+"""), " ").trim()
    }

    /** Every number marked in the note must equal a measured, coaching, or previously saved value. */
    fun check(segs: List<Seg>, r: TestResult, prev: SavedSession?): Note {
        val allowed = allowedNumbers(r, prev)
        val nums = segs.filter { it.num }
        val ok = nums.count { seg -> seg.text.toDoubleOrNull()?.let { v -> allowed.any { abs(it - v) < 1e-6 } } == true }
        return Note(segs, ok, nums.size)
    }
}
