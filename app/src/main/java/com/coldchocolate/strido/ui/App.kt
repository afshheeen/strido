package com.coldchocolate.strido.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coldchocolate.strido.StridoController
import com.coldchocolate.strido.data.LocalModel
import com.coldchocolate.strido.data.PlanStore
import com.coldchocolate.strido.tests.PlanItem
import com.coldchocolate.strido.data.SessionStore
import kotlinx.coroutines.launch
import com.coldchocolate.strido.data.Speaker
import com.coldchocolate.strido.tests.TestKind

sealed interface Screen {
    data object Home : Screen
    data class Test(val kind: TestKind) : Screen
    data object Results : Screen
    data object Audit : Screen
    data object Plan : Screen
    data object History : Screen
}

@Composable
fun StridoApp() {
    val ctx = LocalContext.current.applicationContext
    val ctrl = remember { StridoController(ctx) }
    val store = remember { SessionStore(ctx) }
    val speaker = remember { Speaker(ctx) }
    val planStore = remember { PlanStore(ctx) }
    var plan by remember { mutableStateOf(planStore.load()) }
    var exercisesTab by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        ctrl.level.start()
        onDispose { ctrl.close(); speaker.close() }
    }
    // Load the on-device language model in the background if one has been imported.
    LaunchedEffect(Unit) { LocalModel.load(ctx) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }

    BackHandler(enabled = screen != Screen.Home) {
        screen = when (screen) {
            Screen.Audit, Screen.Plan, Screen.History -> Screen.Home
            else -> { ctrl.reset(); Screen.Home }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(K.Ink)
            .windowInsetsPadding(WindowInsets.displayCutout)
    ) {
        when (val s = screen) {
            Screen.Home -> HomeScreen(
                engineName = ctrl.engine.delegateName,
                onTest = { ctrl.select(it); screen = Screen.Test(it) },
                onAudit = { screen = Screen.Audit },
                onHistory = { screen = Screen.History },
                exercisesTab = exercisesTab,
                onTab = { exercisesTab = it },
                exercises = {
                    ExercisesPanel(
                        plan, store,
                        onStart = { p: PlanItem -> ctrl.select(p.kind, p); screen = Screen.Test(p.kind) },
                        onEditPlan = { screen = Screen.Plan },
                    )
                },
            )
            Screen.Plan -> PlanScreen(plan, onChange = { plan = it; planStore.save(it) }, onBack = { screen = Screen.Home })
            is Screen.Test -> TestScreen(
                ctrl, speaker, s.kind,
                onBack = { ctrl.reset(); screen = Screen.Home },
                onDone = { screen = Screen.Results },
            )
            Screen.Results -> ResultsScreen(
                ctrl, store, speaker,
                onAgain = { ctrl.select(ctrl.kind); screen = Screen.Test(ctrl.kind) },
                onHistory = { screen = Screen.History },
                onHome = { ctrl.reset(); screen = Screen.Home },
            )
            Screen.History -> HistoryScreen(store, onBack = { screen = Screen.Home })
            Screen.Audit -> AuditScreen(ctrl, onBack = { screen = Screen.Home })
        }
    }
}

@Composable
fun HomeScreen(
    engineName: String,
    onTest: (TestKind) -> Unit,
    onAudit: () -> Unit,
    onHistory: () -> Unit,
    exercisesTab: Boolean,
    onTab: (Boolean) -> Unit,
    exercises: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Column(Modifier.width(268.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Eyebrow("Rehab tests · on device")
            Text("Strido", color = K.Paper, fontSize = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
            Body("Camera-measured physiotherapy tests. Offline, no video saved.", size = 12.sp)
            Spacer(Modifier.weight(1f))
            AiModelCard()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KButton("Progress", Modifier.weight(1f), primary = false, height = 40.dp, fontSize = 13.sp, hPad = 10.dp, onClick = onHistory)
                KButton("Privacy audit", Modifier.weight(1f), primary = false, height = 40.dp, fontSize = 13.sp, hPad = 10.dp, onClick = onAudit)
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                listOf(false to "Clinic tests", true to "Home exercises").forEach { (ex, label) ->
                    Text(label, color = if (exercisesTab == ex) K.Volt else K.Dim, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickableNoRipple { onTab(ex) })
                }
            }
            if (exercisesTab) { exercises(); return@Column }
            val kinds = TestKind.entries.filter { !it.exercise }
            for (row in kinds.chunked(2)) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { k ->
                        val idx = kinds.indexOf(k) + 1
                        Card(
                            Modifier.weight(1f).fillMaxHeight().clickable { onTest(k) },
                            border = if (idx == 1) K.Volt else K.Line,
                            pad = 12.dp,
                        ) {
                            Eyebrow("0$idx")
                            Text(k.title, color = K.Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Body(k.measures, size = 12.sp)
                            Spacer(Modifier.weight(1f))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Start test", color = K.Volt, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text("  →", color = K.Volt, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(K.Ink).padding(40.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Eyebrow("Camera needed")
        Spacer(Modifier.height(8.dp))
        Text("Strido measures movement with the camera", color = K.Paper, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Body("Frames are analysed in memory and thrown away. Nothing is recorded, and the app has no internet access.")
        Spacer(Modifier.height(20.dp))
        KButton("Allow camera", onClick = onRequest)
    }
}

/** Shows whether the on-device language model is present, and lets the user add or remove it. */
@Composable
fun AiModelCard() {
    val ctx = LocalContext.current.applicationContext
    val status by LocalModel.status.collectAsState()
    val detail by LocalModel.detail.collectAsState()
    val scope = rememberCoroutineScope()
    var confirmRemove by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { LocalModel.import(ctx, uri) }
    }
    val ready = status == LocalModel.Status.READY
    Card(Modifier.fillMaxWidth(), border = if (ready) K.Good else K.Line, pad = 10.dp) {
        Eyebrow(if (ready) "On-device AI · ready" else "On-device AI", if (ready) K.Good else K.Dim)
        Body(
            when (status) {
                LocalModel.Status.MISSING -> "No model added."
                LocalModel.Status.READY -> "Offline on ${LocalModel.backend.lowercase()}."
                else -> detail
            },
            K.Soft, 11.sp,
        )
        when (status) {
            LocalModel.Status.MISSING, LocalModel.Status.FAILED ->
                Text("+ Add model file (.task)", color = K.Volt, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickableNoRipple { picker.launch(arrayOf("*/*")) })
            LocalModel.Status.READY -> if (!LocalModel.bundled)
                Text(if (confirmRemove) "Tap again to remove" else "Remove model", color = if (confirmRemove) K.Bad else K.Dim,
                    fontSize = 11.sp, modifier = Modifier.clickableNoRipple {
                        if (confirmRemove) { confirmRemove = false; scope.launch { LocalModel.remove(ctx) } } else confirmRemove = true
                    })
            else -> {}
        }
        // Required notice for the bundled model (full text in the APK's MODEL_NOTICE.txt).
        if (LocalModel.bundled) {
            Text(
                "Gemma is provided under and subject to the Gemma Terms of Use found at ai.google.dev/gemma/terms",
                color = K.Dim, fontSize = 9.sp, lineHeight = 11.sp,
            )
        }
    }
}
