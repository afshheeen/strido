package com.coldchocolate.kadam.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coldchocolate.kadam.KadamController
import com.coldchocolate.kadam.data.NoteWriter
import com.coldchocolate.kadam.data.SessionStore
import com.coldchocolate.kadam.tests.Chart
import com.coldchocolate.kadam.tests.Conf

@Composable
fun ResultsScreen(ctrl: KadamController, store: SessionStore, onAgain: () -> Unit, onAudit: () -> Unit, onHome: () -> Unit) {
    val r = ctrl.result ?: run { onHome(); return }
    val prev = remember(r) { store.last(r.kind) }
    val note = remember(r) { NoteWriter.write(r, prev) }
    var approved by remember(r) { mutableStateOf(false) }

    Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        // ---------------------------------------------------------------- numbers
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Eyebrow("Results · ${r.kind.title}")
            if (r.metrics.isEmpty()) Body("Not enough clean movement was captured. Check the setup tips and try again.", K.Warn)
            r.metrics.firstOrNull()?.let { main ->
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(main.text, color = K.Volt, fontSize = 64.sp, fontWeight = FontWeight.Bold, lineHeight = 64.sp)
                    Text("  ${main.unit.ifEmpty { main.label.lowercase() }}", color = K.Soft, fontSize = 16.sp, modifier = Modifier.padding(bottom = 10.dp))
                }
            }
            Card {
                r.metrics.drop(1).forEach { m ->
                    KV(m.label, m.text, m.unit) { ConfPill(m.conf) }
                }
                KV("Capture quality", "${r.qualityPct}", "% good frames", qualityColor(r.qualityPct))
                if (r.side != "Both") KV("Leg measured", r.side)
                r.notes.forEach { Body(it, K.Dim, 12.sp) }
            }
            r.chart?.let { ChartCard(it) }
        }

        // ---------------------------------------------------------------- note
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Eyebrow(if (approved) "Note · approved" else "Draft note · on device")
            Card(Modifier.weight(1f).fillMaxWidth(), border = if (approved) K.Good else K.Volt) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        buildAnnotatedString {
                            note.segs.forEach { s ->
                                if (s.num) withStyle(SpanStyle(color = K.Volt, fontWeight = FontWeight.Bold)) { append(s.text) }
                                else append(s.text)
                            }
                        },
                        color = K.Paper, fontSize = 16.sp, lineHeight = 24.sp,
                    )
                }
            }
            val allOk = note.checked == note.total
            Body(
                if (allOk) "✓ Checked: all ${note.total} numbers match the measurements"
                else "✗ ${note.total - note.checked} numbers don't match. Template note used.",
                if (allOk) K.Good else K.Bad, 13.sp,
            )
            if (approved) Body("Saved on this phone: numbers and note text only. No video or frames.", K.Soft, 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!approved) KButton("Approve note", Modifier.weight(1f), enabled = r.metrics.isNotEmpty()) {
                    store.save(r, note.text); approved = true
                }
                KButton("Run again", Modifier.weight(1f), primary = approved, onClick = onAgain)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KButton("Privacy audit", Modifier.weight(1f), primary = false, onClick = onAudit)
                KButton("All tests", Modifier.weight(1f), primary = false, onClick = onHome)
            }
        }
    }
}

@Composable
private fun ConfPill(c: Conf) {
    val col = when (c) { Conf.HIGH -> K.Good; Conf.MEDIUM -> K.Warn; Conf.LOW -> K.Bad }
    Pill(c.label, col)
}

@Composable
fun ChartCard(c: Chart) {
    Card {
        Eyebrow(c.title, K.Dim)
        Canvas(Modifier.fillMaxWidth().height(130.dp)) {
            if (c.values.isEmpty()) return@Canvas
            val maxV = (c.values.maxOrNull() ?: 1f).coerceAtLeast(1e-3f) * 1.15f
            val minV = if (c.line) (c.values.minOrNull() ?: 0f).coerceAtMost(0f) else 0f
            val h = size.height - 22f
            fun yOf(v: Float) = h - (v - minV) / (maxV - minV) * h
            val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.rgb(182, 186, 196); textSize = 24f; isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
            }
            if (c.line) {
                val p = Path()
                c.values.forEachIndexed { i, v ->
                    val x = i * size.width / (c.values.size - 1).coerceAtLeast(1)
                    if (i == 0) p.moveTo(x, yOf(v)) else p.lineTo(x, yOf(v))
                }
                drawPath(p, K.Volt, style = Stroke(width = 4f))
            } else {
                val n = c.values.size
                val slot = size.width / n
                val bw = (slot * 0.62f).coerceAtMost(60f)
                c.values.forEachIndexed { i, v ->
                    val x = i * slot + (slot - bw) / 2
                    val top = yOf(v)
                    drawRoundRect(K.Volt, Offset(x, top), Size(bw, h - top), CornerRadius(6f, 6f))
                    if (c.labels.size == n && (n <= 12 || i % 2 == 0)) {
                        drawContext.canvas.nativeCanvas.drawText(c.labels[i], x + bw / 2, size.height - 2f, paint)
                    }
                }
            }
        }
    }
}
