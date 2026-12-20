package com.coldchocolate.strido.data

import com.coldchocolate.strido.tests.Conf
import com.coldchocolate.strido.tests.Metric
import com.coldchocolate.strido.tests.TestKind
import com.coldchocolate.strido.tests.TestResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiNoteCheckTest {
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
    private val prev = SavedSession(TestKind.STS, 0L, mapOf("reps" to 6.0, "mean" to 3.96), "")

    @Test fun acceptsDraftUsingOnlyMeasuredNumbers() {
        val out = AiNoteWriter.review(
            "The patient completed 8 stands in the 30-second test, up from 6 last time. " +
                "Average time per stand was 3.4 s and the slowest was 4.0 s. Pace improved by 12% over the test.",
            sts, prev,
        )
        assertTrue(out.rejected.toString(), out.rejected.isEmpty())
        val note = assertNotNullNote(out)
        assertEquals(note.total, note.checked)
        assertEquals(6, note.total) // 8, 30, 6, 3.4, 4.0 and 12, each highlighted
    }

    @Test fun rejectsInventedNumber() {
        val out = AiNoteWriter.review("The patient completed 9 stands with an average of 3.4 s per stand.", sts, prev)
        assertNull(out.note)
        assertEquals(listOf("9"), out.rejected)
    }

    @Test fun rejectsRoundedOrAlteredValue() {
        val out = AiNoteWriter.review("The patient completed 8 stands, averaging about 3 s per stand.", sts, prev)
        assertNull(out.note)
        assertEquals(listOf("3"), out.rejected)
    }

    @Test fun rejectsNumbersWrittenAsWords() {
        val out = AiNoteWriter.review("The patient completed eight stands, averaging 3.4 s each.", sts, prev)
        assertNull(out.note)
        assertTrue(out.rejected.any { it.contains("eight") })
    }

    @Test fun rejectsOneAsACountButNotAsAPronoun() {
        val bad = AiNoteWriter.review("The patient completed one stand more than before, 8 in total.", sts, prev)
        assertNull(bad.note)
        val ok = AiNoteWriter.review("The patient completed 8 stands; one of them was slower at 4.0 s.", sts, prev)
        assertNotNull(ok.note)
    }

    @Test fun stripsMarkdownAndLabel() {
        val out = AiNoteWriter.review("**Note:** The patient completed 8 stands in 30 seconds.", sts, null)
        val note = assertNotNullNote(out)
        assertTrue(note.text, note.text.startsWith("The patient"))
    }

    @Test fun promptListsEveryMeasurement() {
        val p = AiNoteWriter.prompt(sts, prev)
        listOf("Stands in 30 s: 8", "Average time per stand: 3.4 s", "Slowest stand: 4.0 s", "was 6").forEach {
            assertTrue("missing '$it'", p.contains(it))
        }
    }

    private fun assertNotNullNote(out: AiOutcome): Note {
        assertNotNull("draft was rejected: ${out.rejected} ${out.error}", out.note)
        return out.note!!
    }
}
