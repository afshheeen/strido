package com.coldchocolate.kadam.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.coldchocolate.kadam.KadamController
import com.coldchocolate.kadam.Phase
import com.coldchocolate.kadam.data.Speaker
import com.coldchocolate.kadam.pose.Kin
import com.coldchocolate.kadam.pose.L
import com.coldchocolate.kadam.pose.PoseFrame
import com.coldchocolate.kadam.pose.VideoSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.coldchocolate.kadam.tests.TestKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun TestScreen(ctrl: KadamController, speaker: Speaker, kind: TestKind, onBack: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(ctx).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var front by remember { mutableStateOf(false) }

    // ---- video mode: run the test on a recorded clip instead of the live camera
    val videoScope = rememberCoroutineScope()
    var video by remember { mutableStateOf<Uri?>(null) }
    var videoName by remember { mutableStateOf("") }
    var videoLenMs by remember { mutableStateOf(0L) }
    var startMs by remember { mutableFloatStateOf(0f) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var previewSrc by remember { mutableStateOf<VideoSource?>(null) }
    val videoFrame by ctrl.videoFrame.collectAsState()
    val videoProgress by ctrl.videoProgress.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { ctrl.useVideo(true); startMs = 0f; preview = null; video = uri }
    }
    fun leaveVideo() { video = null; ctrl.useVideo(false) }
    DisposableEffect(video) {
        val uri = video
        var src: VideoSource? = null
        val job = if (uri == null) null else videoScope.launch {
            try {
                src = withContext(Dispatchers.IO) { VideoSource(ctx, uri) }
                videoName = src!!.name; videoLenMs = src!!.durationMs; previewSrc = src
            } catch (e: Throwable) {
                ctrl.error.value = "Couldn't open the video: ${e.message}"
                video = null; ctrl.useVideo(false)
            }
        }
        onDispose { job?.cancel(); previewSrc = null; src?.close() }
    }
    LaunchedEffect(previewSrc, startMs) {
        val src = previewSrc ?: return@LaunchedEffect
        delay(120)   // wait for the slider to settle
        preview = withContext(Dispatchers.IO) { synchronized(src) { try { src.preview(startMs.toLong()) } catch (_: Throwable) { null } } }
    }

    DisposableEffect(front, video) {
        if (video == null) ctrl.camera.bind(owner, previewView, front)
        onDispose { ctrl.camera.unbind() }
    }

    val frame by ctrl.frame.collectAsState()
    val quality by ctrl.quality.collectAsState()
    val fps by ctrl.fps.collectAsState()
    val readout by ctrl.readout.collectAsState()
    val phase by ctrl.phase.collectAsState()
    val tilt by ctrl.level.tilt.collectAsState()
    val sideLeft by ctrl.sideLeft.collectAsState()
    val err by ctrl.error.collectAsState()
    val cue by ctrl.cue.collectAsState()
    // Spoken exercise feedback ("Hold", "Keep your knee straight"). Silent when analysing a video.
    LaunchedEffect(cue) { if (video == null && phase == Phase.RUNNING) cue?.let { speaker.say(it.second) } }
    var count by remember { mutableIntStateOf(0) }
    // Each warning stays on screen for a second after it was last seen, so the list doesn't flicker.
    val seen = remember { mutableMapOf<String, Long>() }
    var warnings by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(quality) {
        val now = System.currentTimeMillis()
        quality.issues.forEach { seen[it] = now }
        seen.entries.removeAll { now - it.value > 1000 }
        warnings = seen.keys.sortedBy { quality.issues.indexOf(it).let { i -> if (i < 0) 99 else i } }
    }
    var showDiag by remember { mutableStateOf(false) }   // tap the fps badge to show
    var diag by remember { mutableStateOf(ctrl.engine.stats) }
    LaunchedEffect(Unit) {
        while (true) { diag = ctrl.engine.stats; delay(500) }
    }
    val scope = rememberCoroutineScope()

    LaunchedEffect(phase) {
        if (phase == Phase.DONE) {
            if (video == null && !kind.exercise) speaker.say("Stop")
            delay(700)
            onDone()
        }
    }

    fun start() {
        scope.launch {
            ctrl.phase.value = Phase.COUNTDOWN
            for (i in 3 downTo 1) {
                count = i; speaker.say("$i"); delay(1000)
            }
            count = 0
            speaker.say(
                when {
                    kind == TestKind.STS -> "Go. Stand up and sit down as many times as you can."
                    kind.exercise -> "Begin. Move slowly."
                    else -> "Go"
                }
            )
            ctrl.begin()
        }
    }

    Row(Modifier.fillMaxSize()) {
        // ---------------------------------------------------------------- camera + overlay
        Box(Modifier.weight(0.64f).fillMaxHeight().background(Color.Black)) {
            if (video == null) {
                AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize()) { frame?.let { drawSkeleton(it, front, sideLeft) } }
            } else {
                val shown = if (phase == Phase.IDLE) preview else videoFrame ?: preview
                shown?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                if (phase != Phase.IDLE) Canvas(Modifier.fillMaxSize()) { frame?.let { drawSkeleton(it, false, sideLeft) } }
            }

            Row(Modifier.align(Alignment.TopStart).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (video != null && phase == Phase.IDLE) Pill("Recorded video", K.Ink2, K.Volt)
                else Pill("Quality: ${quality.label}", qualityColor(quality.score))
                if (video == null) Pill(
                    "Level ${String.format(Locale.US, "%.1f", abs(tilt))}°",
                    if (abs(tilt) <= 2f) K.Good else if (abs(tilt) <= 5f) K.Warn else K.Bad,
                )
            }
            Row(Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                Box(Modifier.clickableNoRipple { showDiag = !showDiag }) {
                    Pill("${fps.roundToInt()} fps · ${diag.delegate}", K.Ink2, K.Soft)
                }
            }
            Row(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                Pill("Measuring ${if (sideLeft) "left" else "right"} leg", K.Ink2, K.Volt)
            }
            if (phase == Phase.COUNTDOWN && count > 0) {
                Text(
                    "$count", color = K.Volt, fontSize = 160.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }

        // ---------------------------------------------------------------- side panel
        Column(
            Modifier.weight(0.36f).fillMaxHeight().background(K.Ink).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("←  Tests", color = K.Dim, fontSize = 13.sp, modifier = Modifier.weight(1f).clickableNoRipple(onBack))
                if (video == null) Text(if (front) "Front camera" else "Back camera", color = K.Dim, fontSize = 13.sp,
                    modifier = Modifier.clickableNoRipple { if (phase == Phase.IDLE) front = !front })
                else if (phase == Phase.IDLE) Text("Use camera", color = K.Dim, fontSize = 13.sp,
                    modifier = Modifier.clickableNoRipple { leaveVideo() })
            }
            Eyebrow(kind.title)
            val r = readout
            Row(verticalAlignment = Alignment.Bottom) {
                Text(r?.big ?: "—", color = K.Paper, fontSize = 72.sp, fontWeight = FontWeight.Bold, lineHeight = 72.sp)
                Spacer(Modifier.width(8.dp))
                Text(r?.unit ?: "", color = K.Soft, fontSize = 16.sp, modifier = Modifier.padding(bottom = 12.dp))
            }
            Body(r?.sub ?: "", K.Soft, 14.sp)
            r?.progress?.let {
                if (phase == Phase.RUNNING) LinearProgressIndicator(
                    progress = { it }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = K.Volt, trackColor = K.Line,
                )
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (phase == Phase.IDLE && video != null) {
                    Eyebrow("Recorded video", K.Dim)
                    Body(videoName + if (videoLenMs > 0) " · ${secs(videoLenMs.toFloat())} s" else "", K.Soft, 13.sp)
                    if (videoLenMs > 0) {
                        Spacer(Modifier.height(4.dp))
                        Body("Test starts at ${secs(startMs)} s", K.Paper, 14.sp)
                        Slider(
                            value = startMs, onValueChange = { startMs = it },
                            valueRange = 0f..(videoLenMs - 1000).coerceAtLeast(1).toFloat(),
                            colors = SliderDefaults.colors(thumbColor = K.Volt, activeTrackColor = K.Volt, inactiveTrackColor = K.Line),
                        )
                        Body(
                            "Drag to the moment the test begins." +
                                if (kind == TestKind.STS) " The 30 seconds are counted from here." else "",
                            K.Dim, 12.sp,
                        )
                    }
                    Body("Warnings appear while the video is analysed.", K.Dim, 12.sp)
                } else if (phase == Phase.IDLE) {
                    Eyebrow("Setup", K.Dim)
                    Body(kind.setup, K.Soft, 13.sp)
                    Spacer(Modifier.height(4.dp))
                    if (warnings.isEmpty()) Body("✓ Framing, light and level look good", K.Good, 13.sp)
                    else {
                        Eyebrow("Check before you start", K.Warn)
                        warnings.forEach { Body("⚠ $it", K.Warn, 13.sp) }
                        Body("You can still start. Results will carry lower confidence.", K.Dim, 12.sp)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("▶  Test from a recorded video", color = K.Volt, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickableNoRipple { picker.launch(arrayOf("video/*")) })
                } else if (phase != Phase.DONE) {
                    if (video != null && phase == Phase.RUNNING) Body("Analysing video… ${(videoProgress * 100).roundToInt()}%", K.Soft, 13.sp)
                    warnings.firstOrNull()?.let { Body("⚠ $it", qualityColor(quality.score), 13.sp) }
                }
                err?.let { Body(it, K.Bad, 12.sp) }
                if (showDiag) {
                    val d = diag
                    Body(
                        "engine ${d.delegate} · frames ${d.framesIn} · results ${d.results} · with person ${d.withPose}\n" +
                            "image ${d.imgW}×${d.imgH} · rotation ${d.rotation}° · brightness ${d.brightness}" +
                            (d.lastError?.let { "\nerror: $it" } ?: ""),
                        K.Dim, 11.sp,
                    )
                }
            }
            when (phase) {
                Phase.IDLE -> if (video != null) KButton("Analyse video", Modifier.fillMaxWidth(), enabled = videoLenMs > 0) {
                    ctrl.runVideo(video!!, startMs.toLong())
                } else KButton(if (warnings.isEmpty()) "Start test" else "Start anyway", Modifier.fillMaxWidth()) { start() }
                Phase.COUNTDOWN -> KButton("Get ready…", Modifier.fillMaxWidth(), enabled = false) {}
                Phase.RUNNING -> if (video != null) KButton("Stop analysing", Modifier.fillMaxWidth(), primary = false) { ctrl.cancelVideo() }
                else KButton(if (kind == TestKind.STS) "Stop early" else if (kind.exercise) "Finish" else "Stop", Modifier.fillMaxWidth(), primary = false) { ctrl.stop() }
                Phase.DONE -> KButton("Opening results…", Modifier.fillMaxWidth(), enabled = false) {}
            }
        }
    }
}

private fun DrawScope.drawSkeleton(f: PoseFrame, mirror: Boolean, sideLeft: Boolean) {
    val s = min(size.width / f.imgW, size.height / f.imgH)
    val ox = (size.width - f.imgW * s) / 2
    val oy = (size.height - f.imgH * s) / 2
    fun pt(i: Int): Offset {
        var x = ox + f.x(i) * f.imgW * s
        val y = oy + f.y(i) * f.imgH * s
        if (mirror) x = size.width - x
        return Offset(x, y)
    }
    val active = if (sideLeft) L.LEFT_SIDE else L.RIGHT_SIDE
    for ((a, b) in L.BONES) {
        if (f.vis(a) < 0.3f || f.vis(b) < 0.3f) continue
        val hot = a in active && b in active
        drawLine(
            if (hot) K.Volt else Color(0xCCF2F1EC), pt(a), pt(b),
            strokeWidth = if (hot) 9f else 5f, cap = StrokeCap.Round,
        )
    }
    for (i in 11..32) {
        if (f.vis(i) < 0.3f) continue
        drawCircle(K.Paper, radius = if (i in active) 8f else 5f, center = pt(i))
    }
    // knee angle label next to the measured knee
    val knee = if (sideLeft) L.L_KNEE else L.R_KNEE
    if (f.vis(knee) > 0.4f) {
        val p = pt(knee)
        val txt = "${Kin.kneeFlex(f, sideLeft).roundToInt()}°"
        val paint = android.graphics.Paint().apply {
            color = android.graphics.Color.rgb(255, 210, 31); textSize = 44f; isFakeBoldText = true; isAntiAlias = true
            setShadowLayer(6f, 0f, 0f, android.graphics.Color.BLACK)
        }
        drawContext.canvas.nativeCanvas.drawText(txt, p.x + 18f, p.y - 10f, paint)
    }
}

private fun secs(ms: Float) = String.format(Locale.US, "%.1f", ms / 1000f)
