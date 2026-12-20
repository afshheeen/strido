package com.coldchocolate.strido.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.coldchocolate.strido.StridoController
import com.coldchocolate.strido.data.AiNoteWriter
import com.coldchocolate.strido.data.AiOutcome
import com.coldchocolate.strido.data.Audience
import com.coldchocolate.strido.data.LocalModel
import com.coldchocolate.strido.data.Note
import com.coldchocolate.strido.data.NoteLang
import com.coldchocolate.strido.data.NoteWriter
import com.coldchocolate.strido.data.SessionStore
import com.coldchocolate.strido.data.SpeakResult
import com.coldchocolate.strido.data.Speaker
import com.coldchocolate.strido.tests.Chart
import com.coldchocolate.strido.tests.CoachingFacts
import com.coldchocolate.strido.tests.Conf
import com.coldchocolate.strido.tests.PlanVerdict
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun ResultsScreen(
    ctrl: StridoController,
    store: SessionStore,
    speaker: Speaker,
    onAgain: () -> Unit,
    onHistory: () -> Unit,
    onHome: () -> Unit,
) {
    val r = ctrl.result ?: run { onHome(); return }
    val prev = remember(r) { store.last(r.kind) }

    var audience by remember(r) { mutableStateOf(Audience.PATIENT) }
    var lang by remember(r) { mutableStateOf(NoteLang.EN) }
    var approvedNote by remember(r) { mutableStateOf<Note?>(null) }
    val approved = approvedNote != null

    val aiStatus by LocalModel.status.collectAsState()
    val aiScope = rememberCoroutineScope()
    var aiOutcomes by remember(r) { mutableStateOf<Map<Pair<Audience, NoteLang>, AiOutcome>>(emptyMap()) }
    var inFlight by remember(r) { mutableStateOf<Set<Pair<Audience, NoteLang>>>(emptySet()) }
    var ttsHint by remember(r) { mutableStateOf<String?>(null) }
    val speaking by speaker.speaking.collectAsState()

    DisposableEffect(Unit) {
        onDispose { speaker.stop() }
    }

    val activeLang = if (audience == Audience.PHYSIO) NoteLang.EN else lang
    val key = audience to activeLang

    // Generate on-device AI copy lazily per (audience, language) pair without cancelling on tab switches.
    LaunchedEffect(r, aiStatus, key) {
        if (aiStatus == LocalModel.Status.READY && key !in aiOutcomes && key !in inFlight && r.metrics.isNotEmpty()) {
            val targetKey = key
            val targetAudience = audience
            val targetLang = activeLang
            inFlight = inFlight + targetKey
            aiScope.launch {
                val out = AiNoteWriter.write(r, prev, targetAudience, targetLang)
                aiOutcomes = aiOutcomes + (targetKey to out)
                inFlight = inFlight - targetKey
            }
        }
    }

    val physioTemplate = remember(r) { NoteWriter.write(r, prev, Audience.PHYSIO, NoteLang.EN) }
    val physioAi = aiOutcomes[Audience.PHYSIO to NoteLang.EN]?.note
    val physioNote = approvedNote ?: physioAi ?: physioTemplate

    val template = remember(r, audience, activeLang) { NoteWriter.write(r, prev, audience, activeLang) }
    val aiRunning = key in inFlight
    val aiNote = aiOutcomes[key]?.note
    val byAi = aiNote != null
    val note = if (audience == Audience.PHYSIO && approvedNote != null) approvedNote!! else aiNote ?: template

    Row(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ---------------------------------------------------------------- numbers + coaching
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Eyebrow("Results · ${r.kind.title}")
            if (r.metrics.isEmpty()) Body("Not enough clean movement was captured. Check the setup tips and try again.", K.Warn)
            r.metrics.firstOrNull()?.let { main ->
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(main.text, color = K.Volt, fontSize = 50.sp, fontWeight = FontWeight.Bold, lineHeight = 50.sp)
                    Text("  ${main.unit.ifEmpty { main.label.lowercase() }}", color = K.Soft, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
                }
            }
            r.coaching?.let { CoachingCard(it) }
            Card(pad = 12.dp) {
                r.metrics.drop(1).forEach { m ->
                    KV(m.label, m.text, m.unit) { ConfPill(m.conf) }
                }
                KV("Capture quality", "${r.qualityPct}", "% good frames", qualityColor(r.qualityPct))
                if (r.side != "Both") KV("Leg measured", r.side)
                r.notes.forEach { Body(it, K.Dim, 12.sp) }
            }
            r.chart?.let { ChartCard(it) }
        }

        // ---------------------------------------------------------------- two-audience note + voice
        Column(Modifier.weight(1.15f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Audience.entries.forEach { a ->
                    val selected = audience == a
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) K.Ink2 else K.Ink)
                            .border(BorderStroke(1.5.dp, if (selected) K.Volt else K.Line), RoundedCornerShape(10.dp))
                            .clickable {
                                if (audience != a) {
                                    audience = a
                                    speaker.stop()
                                    ttsHint = null
                                }
                            }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            a.label,
                            color = if (selected) K.Volt else K.Soft,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (audience == Audience.PATIENT) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        NoteLang.entries.forEach { l ->
                            val selected = lang == l
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) K.Volt else K.Ink2)
                                    .border(BorderStroke(1.dp, if (selected) K.Volt else K.Line), RoundedCornerShape(50))
                                    .clickable {
                                        if (lang != l) {
                                            lang = l
                                            speaker.stop()
                                            ttsHint = null
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    l.label,
                                    color = if (selected) K.VoltInk else K.Soft,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (speaking) K.Bad else K.Ink2)
                            .border(BorderStroke(1.dp, if (speaking) K.Bad else K.Volt), RoundedCornerShape(50))
                            .clickable {
                                if (speaking) {
                                    speaker.stop()
                                    ttsHint = null
                                } else {
                                    ttsHint = when (speaker.speakNote(NoteWriter.forSpeech(note.text, activeLang), activeLang.locale)) {
                                        SpeakResult.STARTED -> null
                                        SpeakResult.NOT_READY -> "Voice engine is still starting, tap again."
                                        SpeakResult.VOICE_MISSING -> "${activeLang.englishName} voice not installed in Android Text-to-speech settings."
                                    }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text(
                            if (speaking) "■ Stop" else "▶ Listen",
                            color = if (speaking) K.VoltInk else K.Volt,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                ttsHint?.let { Body(it, K.Warn, 11.sp) }
            }

            // Large readable summary card with compact inline status header
            val headerLabel = when {
                audience == Audience.PATIENT && byAi -> "PATIENT SUMMARY · ${activeLang.label} · AI"
                audience == Audience.PATIENT -> "PATIENT SUMMARY · ${activeLang.label}"
                approved -> "PHYSIO NOTE · SAVED"
                byAi -> "PHYSIO NOTE · AI"
                else -> "PHYSIO NOTE"
            }
            val headerColor = if (approved && audience == Audience.PHYSIO) K.Good else K.Volt
            Card(
                Modifier.weight(1f).fillMaxWidth(),
                border = headerColor,
                pad = 12.dp,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        headerLabel,
                        color = headerColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (aiRunning) "Writing…" else "✓ ${note.total} verified",
                        color = if (aiRunning) K.Volt else K.Good,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text(
                        buildAnnotatedString {
                            note.segs.forEach { s ->
                                if (s.num) withStyle(SpanStyle(color = K.Volt, fontWeight = FontWeight.Bold)) { append(s.text) }
                                else append(s.text)
                            }
                        },
                        color = K.Paper, fontSize = 15.sp, lineHeight = 22.sp,
                    )
                }
            }

            // Single compact bottom action row (Privacy audit lives on Home screen only)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!approved) {
                    KButton(
                        "Approve",
                        Modifier.weight(1f),
                        enabled = r.metrics.isNotEmpty(),
                        height = 40.dp, fontSize = 13.sp, hPad = 10.dp,
                    ) {
                        store.save(r, physioNote.text)
                        approvedNote = physioNote
                    }
                }
                KButton("Run again", Modifier.weight(1f), primary = approved, height = 40.dp, fontSize = 13.sp, hPad = 10.dp, onClick = onAgain)
                KButton("Progress", Modifier.weight(1f), primary = false, height = 40.dp, fontSize = 13.sp, hPad = 10.dp, onClick = onHistory)
                KButton("All tests", Modifier.weight(1f), primary = false, height = 40.dp, fontSize = 13.sp, hPad = 10.dp, onClick = onHome)
            }
        }
    }
}

@Composable
private fun CoachingCard(c: CoachingFacts) {
    val verdictColor = when (c.verdict) {
        PlanVerdict.ON_TRACK -> K.Good
        PlanVerdict.PARTIAL -> K.Warn
        PlanVerdict.NEEDS_FOCUS -> K.Bad
    }
    Card(border = verdictColor, pad = 12.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Eyebrow("Plan vs session", verdictColor)
            Box(Modifier.weight(1f))
            Pill(c.verdict.label, verdictColor)
        }
        KV("Completed vs plan", "${c.doneReps}/${c.plannedReps}", "reps")
        KV("Reached target", "${c.reachedTargetReps}/${c.doneReps}", "reps")
        KV(
            "Avg vs target",
            "${c.avgDeg}° / ${c.targetDeg}°",
            if (c.shortfallDeg > 0) "${c.shortfallDeg}° short" else "on target",
            if (c.shortfallDeg > 0) K.Warn else K.Good,
        )
        if (c.targetHoldS > 0 && c.avgHoldS != null) {
            KV("Avg hold vs target", String.format(Locale.US, "%.1f", c.avgHoldS), "/ ${c.targetHoldS} s")
        }
        if (c.repOk.isNotEmpty()) {
            Body("Reps 1–${c.repOk.size}", K.Dim, 11.sp)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                c.repOk.forEach { ok ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (ok) K.Good else K.Bad),
                    )
                }
            }
        }
        if (c.fatigueDropDeg >= 3) {
            Body("Range dropped by ${c.fatigueDropDeg}° in later reps.", K.Warn, 12.sp)
        }
        c.issues.forEach { st ->
            Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(st.issue, color = K.Paper, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (st.latePattern) Pill("later reps", K.Warn)
                    Text("${st.count}/${c.doneReps}", color = K.Bad, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Body(st.cue, K.Soft, 11.sp)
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
    Card(pad = 12.dp) {
        Eyebrow(c.title, K.Dim)
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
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
