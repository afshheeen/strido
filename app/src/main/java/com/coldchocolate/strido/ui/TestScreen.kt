package com.coldchocolate.strido.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.coldchocolate.strido.Phase
import com.coldchocolate.strido.StridoController
import com.coldchocolate.strido.data.Speaker
import com.coldchocolate.strido.pose.Kin
import com.coldchocolate.strido.pose.L
import com.coldchocolate.strido.pose.PoseFrame
import com.coldchocolate.strido.pose.VideoSource
import com.coldchocolate.strido.tests.TestKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun TestScreen(ctrl: StridoController, speaker: Speaker, kind: TestKind, onBack: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(ctx).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var front by remember { mutableStateOf(false) }

    // ---- external feed: pick a clip, optionally cue the start frame, then run identically to live camera
    val videoScope = rememberCoroutineScope()
    var video by remember { mutableStateOf<Uri?>(null) }
    var cueing by remember { mutableStateOf(false) }
    var videoName by remember { mutableStateOf("") }
    var videoLenMs by remember { mutableLongStateOf(0L) }
    var videoFps by remember { mutableDoubleStateOf(30.0) }
    var startMs by remember { mutableFloatStateOf(0f) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var previewSrc by remember { mutableStateOf<VideoSource?>(null) }
    val videoFrame by ctrl.videoFrame.collectAsState()
    val videoDelegate by ctrl.videoDelegate.collectAsState()

    val seen = remember { mutableMapOf<String, Long>() }
    var warnings by remember { mutableStateOf(emptyList<String>()) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            seen.clear()
            warnings = emptyList()
            ctrl.useVideo(true)
            startMs = 0f
            videoLenMs = 0L
            videoName = ""
            preview = null
            video = uri
            cueing = true
        }
    }
    fun leaveVideo() {
        seen.clear()
        warnings = emptyList()
        cueing = false
        video = null
        preview = null
        ctrl.useVideo(false)
    }

    // Keep VideoSource open only while cueing the start frame; close it once Ready is tapped.
    DisposableEffect(video, cueing) {
        val uri = video
        var src: VideoSource? = null
        val job = if (uri == null || !cueing) null else videoScope.launch {
            try {
                src = withContext(Dispatchers.IO) { VideoSource(ctx, uri) }
                videoName = src!!.name
                videoLenMs = src!!.durationMs
                videoFps = src!!.fps
                previewSrc = src
            } catch (e: Throwable) {
                ctrl.error.value = "Couldn't open the feed: ${e.message}"
                leaveVideo()
            }
        }
        onDispose { job?.cancel(); previewSrc = null; src?.close() }
    }
    LaunchedEffect(previewSrc, startMs) {
        val src = previewSrc ?: return@LaunchedEffect
        delay(100)   // wait for the slider to settle
        preview = withContext(Dispatchers.IO) {
            synchronized(src) { try { src.preview(startMs.toLong()) } catch (_: Throwable) { null } }
        }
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

    // Spoken exercise feedback ("Hold", "Keep your knee straight") in both live and external feed.
    LaunchedEffect(cue) { if (phase == Phase.RUNNING) cue?.let { speaker.say(it.second) } }

    var count by remember { mutableIntStateOf(0) }
    // Each warning stays on screen for a second after it was last seen, so the list doesn't flicker.
    LaunchedEffect(quality, cueing) {
        if (cueing) return@LaunchedEffect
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
            if (!kind.exercise) speaker.say("Stop")
            delay(700)
            onDone()
        }
    }

    fun confirmStartPoint() {
        val src = previewSrc
        val ms = startMs.toLong()
        val clipFps = videoFps
        val fallback = preview
        seen.clear()
        warnings = emptyList()
        videoScope.launch {
            val exactBmp = if (src != null) {
                withContext(Dispatchers.IO) {
                    synchronized(src) { try { src.preview(ms, exact = true) } catch (_: Throwable) { null } }
                }
            } else null
            val chosen = exactBmp ?: fallback
            if (chosen != null) {
                preview = chosen
                ctrl.loadVideoPreview(chosen, ms, clipFps)
            }
            cueing = false
        }
    }

    fun start() {
        val extUri = video
        val ms = startMs.toLong()
        scope.launch {
            ctrl.phase.value = Phase.COUNTDOWN
            if (extUri != null) ctrl.prepareVideo(extUri, ms)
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
            if (extUri != null) ctrl.beginVideo() else ctrl.begin()
        }
    }

    // ---- brief pre-load cue modal (dismisses completely on Ready before screenrecording)
    if (video != null && cueing) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(0.64f).fillMaxHeight().background(Color.Black)) {
                preview?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
            Column(
                Modifier.weight(0.36f).fillMaxHeight().background(K.Ink).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("←  Cancel", color = K.Dim, fontSize = 13.sp, modifier = Modifier.clickableNoRipple { leaveVideo() })
                }
                Eyebrow("External feed")
                Text(kind.title, color = K.Paper, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Body(videoName + if (videoLenMs > 0) " · ${secs(videoLenMs.toFloat())} s" else "Loading…", K.Soft, 13.sp)
                if (videoLenMs > 0) {
                    Spacer(Modifier.height(6.dp))
                    Body("Start at ${secs(startMs)} s", K.Paper, 14.sp)
                    Slider(
                        value = startMs,
                        onValueChange = { startMs = it },
                        valueRange = 0f..(videoLenMs - 1000).coerceAtLeast(1).toFloat(),
                        colors = SliderDefaults.colors(thumbColor = K.Volt, activeTrackColor = K.Volt, inactiveTrackColor = K.Line),
                    )
                    Body(
                        "Slide to the starting frame, then tap Ready." +
                            if (kind == TestKind.STS) " The 30 seconds are counted from here." else "",
                        K.Dim, 12.sp,
                    )
                }
                Spacer(Modifier.weight(1f))
                KButton("Ready", Modifier.fillMaxWidth(), enabled = videoLenMs > 0) { confirmStartPoint() }
            }
        }
        return
    }

    // ---- main test screen (identical layout, pills, countdown, cues, and buttons for live and external feed)
    val activeDelegate = if (video == null) diag.delegate else videoDelegate
    Row(Modifier.fillMaxSize()) {
        // ---------------------------------------------------------------- camera + overlay
        Box(Modifier.weight(0.64f).fillMaxHeight().background(Color.Black)) {
            if (video == null) {
                AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize()) { frame?.let { drawSkeleton(it, front, sideLeft) } }
            } else {
                val shown = videoFrame ?: preview
                shown?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                Canvas(Modifier.fillMaxSize()) { frame?.let { drawSkeleton(it, false, sideLeft) } }
            }

            val shownTilt = if (video == null) abs(tilt) else 0.2f
            Row(Modifier.align(Alignment.TopStart).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Quality: ${quality.label}", qualityColor(quality.score))
                Pill(
                    "Level ${String.format(Locale.US, "%.1f", shownTilt)}°",
                    if (shownTilt <= 2f) K.Good else if (shownTilt <= 5f) K.Warn else K.Bad,
                )
            }
            Row(Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                Box(Modifier.clickableNoRipple { showDiag = !showDiag }) {
                    Pill("${fps.roundToInt()} fps · $activeDelegate", K.Ink2, K.Soft)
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
                Text(
                    if (video == null && front) "Front camera" else "Back camera",
                    color = K.Dim, fontSize = 13.sp,
                    modifier = Modifier.clickableNoRipple {
                        if (phase == Phase.IDLE) {
                            if (video != null) leaveVideo() else front = !front
                        }
                    },
                )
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
                if (phase == Phase.IDLE) {
                    Eyebrow("Setup", K.Dim)
                    Body(kind.setup, K.Soft, 13.sp)
                    Spacer(Modifier.height(4.dp))
                    if (warnings.isEmpty()) Body("✓ Framing, light and level look good", K.Good, 13.sp)
                    else {
                        Eyebrow("Check before you start", K.Warn)
                        warnings.forEach { Body("⚠ $it", K.Warn, 13.sp) }
                        Body("You can still start. Results will carry lower confidence.", K.Dim, 12.sp)
                    }
                    if (video == null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "External feed", color = K.Dim, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickableNoRipple { picker.launch(arrayOf("video/*")) },
                        )
                    }
                } else if (phase != Phase.DONE) {
                    warnings.firstOrNull()?.let { Body("⚠ $it", qualityColor(quality.score), 13.sp) }
                }
                err?.let { Body(it, K.Bad, 12.sp) }
                if (showDiag) {
                    val d = diag
                    Body(
                        "engine $activeDelegate · frames ${d.framesIn} · results ${d.results} · with person ${d.withPose}\n" +
                            "image ${d.imgW}×${d.imgH} · rotation ${d.rotation}° · brightness ${d.brightness}" +
                            (d.lastError?.let { "\nerror: $it" } ?: ""),
                        K.Dim, 11.sp,
                    )
                }
            }
            when (phase) {
                Phase.IDLE -> KButton(if (warnings.isEmpty()) "Start test" else "Start anyway", Modifier.fillMaxWidth()) { start() }
                Phase.COUNTDOWN -> KButton("Get ready…", Modifier.fillMaxWidth(), enabled = false) {}
                Phase.RUNNING -> KButton(
                    if (kind == TestKind.STS) "Stop early" else if (kind.exercise) "Finish" else "Stop",
                    Modifier.fillMaxWidth(), primary = false,
                ) { ctrl.stop() }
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
