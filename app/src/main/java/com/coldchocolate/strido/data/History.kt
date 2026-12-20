package com.coldchocolate.strido.data

import com.coldchocolate.strido.tests.TestKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/* ---------------------------------------------------------------- Progress trends (numbers already saved) */

/** The one number a test is trended by on the Progress screen — the same key the note compares against. */
data class TrendMetric(val key: String, val label: String, val unit: String, val decimals: Int)

fun headlineMetric(kind: TestKind): TrendMetric = when (kind) {
    TestKind.STS -> TrendMetric("reps", "Stands", "", 0)
    TestKind.TUG -> TrendMetric("total", "Total time", "s", 1)
    TestKind.ROM -> TrendMetric("flex", "Peak knee bend", "°", 0)
    TestKind.GAIT -> TrendMetric("cadence", "Cadence", "steps/min", 0)
    else -> TrendMetric("pct", "Done correctly", "%", 0)
}

/** One saved session's value for a trended metric, ready to plot or list. */
data class TrendPoint(val time: Long, val date: String, val value: Double, val note: String) {
    fun text(m: TrendMetric) =
        if (m.decimals == 0) value.roundToInt().toString()
        else String.format(Locale.US, "%.${m.decimals}f", value)
}

fun dateLabel(time: Long): String = SimpleDateFormat("d MMM", Locale.UK).format(Date(time))

/**
 * The sessions for one metric, oldest first. A session that did not record that number is skipped,
 * so a test whose metric changed (or a run with too little movement) never distorts the trend.
 */
fun trend(sessions: List<SavedSession>, metric: TrendMetric): List<TrendPoint> =
    sessions.filter { it.values.containsKey(metric.key) }
        .sortedBy { it.time }
        .map { TrendPoint(it.time, dateLabel(it.time), it.values.getValue(metric.key), it.note) }
