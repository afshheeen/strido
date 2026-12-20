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
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import java.util.Locale

@Composable
fun ResultsScreen(
    ctrl: StridoController,
    store: SessionStore,
    speaker: Speaker,
    onAgain: () -> Unit,
    onAudit: () -> Unit,
    onHistory: () -> Unit,
    onHome: () -> Unit,
) {
    val r = ctrl.result ?: run { onHome(); return }
    val prev = remember(r) { store.last(r.kind) }

    var audience by remember(r) { mutableStateOf(Audience.PHYSIO) }
    var lang by remember(r) { mutableStateOf(NoteLang.EN) }
    var approvedNote by remember(r) { mutableStateOf<Note?>(null) }
    val approved = approvedNote != null

    val aiStatus by LocalModel.status.collectAsState()
    var aiOutcomes by remember(r) { mutableStateOf<Map<Pair<Audience, NoteLang>, AiOutcome>>(emptyMap()) }
    var runningKey by remember(r) { mutableStateOf<Pair<Audience, NoteLang>?>(null) }
    var useTemplate by remember(r) { mutableStateOf(false) }
    var showDraft by remember(r) { mutableStateOf(false) }
    var ttsHint by remember(r) { mutableStateOf<String?>(null) }
    val speaking by speaker.speaking.collectAsState()

    DisposableEffect(Unit) {
        onDispose { speaker.stop() }
    }

    val activeLang = if (audience == Audience.PHYSIO) NoteLang.EN else lang
    val key = audience to activeLang

    // Generate on-device AI copy lazily per (audience, language) pair; reuse cached outcome on tab switches.
    LaunchedEffect(r, aiStatus, key) {
        if (aiStatus == LocalModel.Status.READY && key !in aiOutcomes && r.metrics.isNotEmpty()) {
            runningKey = key
            val out = AiNoteWriter.write(r, prev, audience, activeLang)
            aiOutcomes = aiOutcomes + (key to out)
            if (runningKey == key) runningKey = null
        }
    }

    val physioTemplate = remember(r) { NoteWriter.write(r, prev, Audience.PHYSIO, NoteLang.EN) }
    val physioAi = aiOutcomes[Audience.PHYSIO to NoteLang.EN]?.note
    val physioNote = approvedNote ?: if (physioAi != null && !useTemplate) physioAi else physioTemplate

    val template = remember(r, audience, activeLang) { NoteWriter.write(r, prev, audience, activeLang) }
    val outcome = aiOutcomes[key]
    val aiRunning = runningKey == key
    val aiNote = outcome?.note
    val byAi = aiNote != null && !useTemplate
    val note = if (audience == Audience.PHYSIO && approvedNote != null) approvedNote!! else if (byAi) aiNote!! else template

    Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        // ---------------------------------------------------------------- numbers + coaching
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
            r.coaching?.let { CoachingCard(it) }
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

        // ---------------------------------------------------------------- two-audience note + voice
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                    showDraft = false
                                }
                            }
                            .padding(vertical = 8.dp),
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
                                            showDraft = false
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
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
                            .padding(horizontal = 12.dp, vertical = 5.dp),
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

            Eyebrow(
                when {
                    audience == Audience.PATIENT && byAi -> "Patient summary · ${activeLang.label} · on-device AI"
                    audience == Audience.PATIENT -> "Patient summary · ${activeLang.label} · template"
                    approved -> "Physio note · approved"
                    byAi -> "Physio note · written by on-device AI"
                    else -> "Physio note · template"
                },
                if (approved && audience == Audience.PHYSIO) K.Good else K.Volt,
            )

            Card(
                Modifier.weight(1f).fillMaxWidth(),
                border = if (approved && audience == Audience.PHYSIO) K.Good else K.Volt,
            ) {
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

            when {
                aiRunning -> Body(
                    if (audience == Audience.PATIENT) "On-device AI is writing the ${activeLang.englishName} summary…"
                    else "On-device AI is writing the note…",
                    K.Volt, 12.sp,
                )
                byAi -> {
                    Body(
                        "✓ Checked: all ${note.total} numbers match the measurements · written in " +
                            String.format(Locale.US, "%.1f", outcome!!.seconds) + " s",
                        K.Good, 12.sp,
                    )
                    if (!approved || audience == Audience.PATIENT) {
                        Text(
                            "Use the template instead",
                            color = K.Dim, fontSize = 12.sp,
                            modifier = Modifier.clickableNoRipple { useTemplate = true },
                        )
                    }
                }
                outcome != null && outcome.rejected.isNotEmpty() -> {
                    Body(
                        "✗ AI draft rejected: it wrote ${outcome.rejected.joinToString()}, which wasn't measured. " +
                            "Verified template used instead.",
                        K.Bad, 12.sp,
                    )
                    Text(
                        if (showDraft) "Hide the rejected draft" else "Show the rejected draft",
                        color = K.Dim, fontSize = 12.sp,
                        modifier = Modifier.clickableNoRipple { showDraft = !showDraft },
                    )
                    if (showDraft) Body(outcome.draft ?: "", K.Dim, 11.sp)
                }
                else -> {
                    Body("✓ Checked: all ${note.total} numbers match the measurements", K.Good, 12.sp)
                    when {
                        outcome?.error != null -> Body("On-device AI unavailable (${outcome.error}). Template used.", K.Dim, 11.sp)
                        aiNote != null && useTemplate -> Text(
                            "Use the AI note",
                            color = K.Volt, fontSize = 12.sp,
                            modifier = Modifier.clickableNoRipple { useTemplate = false },
                        )
                        aiStatus == LocalModel.Status.MISSING -> Body(
                            "Add an on-device AI model on the home screen to have notes written by AI.",
                            K.Dim, 11.sp,
                        )
                    }
                }
            }
            if (approved) Body("Saved on this phone: clinical note & numbers only. No video or frames.", K.Soft, 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!approved) KButton("Approve note", Modifier.weight(1f), enabled = r.metrics.isNotEmpty()) {
                    store.save(r, physioNote.text)
                    approvedNote = physioNote
                }
                KButton("Run again", Modifier.weight(1f), primary = approved, onClick = onAgain)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KButton("Privacy audit", Modifier.weight(1f), primary = false, onClick = onAudit)
                KButton("Progress", Modifier.weight(1f), primary = false, onClick = onHistory)
                KButton("All tests", Modifier.weight(1f), primary = false, onClick = onHome)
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
    Card(border = verdictColor) {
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
            Body("Range dropped by ${c.fatigueDropDeg}° across the second half of the session.", K.Warn, 12.sp)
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
