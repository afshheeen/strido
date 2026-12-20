package com.coldchocolate.strido.data

import com.coldchocolate.strido.tests.TestKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Progress screen builds its trend from saved sessions; this checks the selection rules. */
class HistoryTrendTest {

    private fun session(kind: TestKind, time: Long, values: Map<String, Double>) =
        SavedSession(kind, time, values, note = "note for ${'$'}time")

    @Test
    fun trend_oldestFirst_and_skips_sessions_without_the_metric() {
        val sessions = listOf(
            session(TestKind.STS, 3000, mapOf("reps" to 12.0)),
            session(TestKind.STS, 1000, mapOf("len" to 20.0)), // stopped early, no rep count
            session(TestKind.STS, 2000, mapOf("reps" to 9.0)),
            session(TestKind.TUG, 4000, mapOf("reps" to 99.0)), // wrong kind
        )
        val points = trend(sessions.filter { it.kind == TestKind.STS }, headlineMetric(TestKind.STS))

        assertEquals(listOf(9.0, 12.0), points.map { it.value })
        assertTrue(points.all { it.note.isNotEmpty() })
    }

    @Test
    fun headline_metric_keys_match_the_saved_numbers() {
        assertEquals("reps", headlineMetric(TestKind.STS).key)
        assertEquals("total", headlineMetric(TestKind.TUG).key)
        assertEquals("flex", headlineMetric(TestKind.ROM).key)
        assertEquals("cadence", headlineMetric(TestKind.GAIT).key)
        assertEquals("pct", headlineMetric(TestKind.SLR).key)
    }

    @Test
    fun trend_point_formats_to_the_metric_decimals() {
        val m = TrendMetric("total", "Total time", "s", 1)
        assertEquals("12.4", TrendPoint(0, "1 Jan", 12.36, "").text(m))
    }
}
