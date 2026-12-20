package com.coldchocolate.strido.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coldchocolate.strido.data.SessionStore
import com.coldchocolate.strido.data.TrendPoint
import com.coldchocolate.strido.data.headlineMetric
import com.coldchocolate.strido.data.trend
import com.coldchocolate.strido.tests.Chart
import com.coldchocolate.strido.tests.TestKind

/**
 * For the physiotherapist: the patient's measured numbers over time, one test at a time.
 * Deliberately shows no normal ranges or cut-offs — only this patient's own trend, which the
 * physio interprets. Reads the same sessions.json that the Results screen already saves.
 */
@Composable
fun HistoryScreen(store: SessionStore, onBack: () -> Unit) {
    val sessions = remember { store.all() }
    val kinds = remember(sessions) { TestKind.entries.filter { k -> sessions.any { it.kind == k } } }
    var selected by remember(kinds) { mutableStateOf(kinds.firstOrNull()) }

    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("←  Back", color = K.Dim, fontSize = 13.sp, modifier = Modifier.clickableNoRipple(onBack))
            Spacer(Modifier.width(20.dp))
            Eyebrow("Progress · for the physiotherapist")
        }

        if (kinds.isEmpty()) {
            Body("No saved sessions yet. Run a test, then tap Approve note on the Results screen. " +
                "Approved sessions are what appears here.", K.Warn)
            return@Column
        }

        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            // ---------------------------------------------------------------- pick a test
            Column(Modifier.width(280.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Body("The patient's own measured numbers over time. No normal ranges are shown — " +
                    "the physiotherapist reads the trend.", K.Soft, 12.sp)
                kinds.forEach { k ->
                    val isSel = k == selected
                    val count = sessions.count { it.kind == k }
                    Card(Modifier.fillMaxWidth().clickableNoRipple { selected = k }, border = if (isSel) K.Volt else K.Line, pad = 12.dp) {
                        Text(k.title, color = if (isSel) K.Paper else K.Soft, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Body("$count session${if (count == 1) "" else "s"} saved", K.Dim, 12.sp)
                    }
                }
            }

            // ---------------------------------------------------------------- the trend
            val kind = selected
            if (kind == null) return@Row
            val metric = headlineMetric(kind)
            val points = trend(sessions.filter { it.kind == kind }, metric)
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Eyebrow(kind.title, K.Volt)
                val latest = points.lastOrNull()
                if (latest == null) {
                    Body("Sessions for this test were saved without its main number.", K.Dim)
                } else {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(latest.text(metric), color = K.Volt, fontSize = 56.sp, fontWeight = FontWeight.Bold, lineHeight = 56.sp)
                        Text(if (metric.unit.isEmpty()) "" else "  ${metric.unit}", color = K.Soft, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp))
                        Text("   ${metric.label} · latest ${latest.date}", color = K.Soft, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
                    }
                    changeLine(points, metric)
                    ChartCard(
                        Chart(
                            title = "${metric.label} over ${points.size} session${if (points.size == 1) "" else "s"}",
                            labels = points.map { it.date },
                            values = points.map { it.value.toFloat() },
                            unit = metric.unit,
                            line = true,
                        )
                    )
                    Eyebrow("Sessions", K.Dim)
                    Card(Modifier.fillMaxWidth()) {
                        points.reversed().forEach { p -> SessionRow(p, metric) }
                    }
                }
            }
        }
    }
}

/** "Latest 12 vs first 9 on 3 Nov · higher." Only shown when there are at least two sessions. */
@Composable
private fun changeLine(points: List<TrendPoint>, metric: com.coldchocolate.strido.data.TrendMetric) {
    if (points.size < 2) return
    val first = points.first()
    val last = points.last()
    val word = when {
        last.value > first.value -> "higher"
        last.value < first.value -> "lower"
        else -> "unchanged"
    }
    Body("First ${first.text(metric)} on ${first.date}, now ${last.text(metric)} (${word}).", K.Soft, 13.sp)
}

@Composable
private fun SessionRow(p: TrendPoint, metric: com.coldchocolate.strido.data.TrendMetric) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(p.date, color = K.Soft, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(p.text(metric), color = K.Paper, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (metric.unit.isNotEmpty()) Text(" ${metric.unit}", color = K.Soft, fontSize = 12.sp)
        }
        if (p.note.isNotEmpty()) {
            Body(p.note, K.Dim, 11.sp, Modifier.padding(top = 2.dp))
        }
    }
}
