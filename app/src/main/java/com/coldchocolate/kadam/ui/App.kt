package com.coldchocolate.kadam.ui

import androidx.activity.compose.BackHandler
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
import com.coldchocolate.kadam.KadamController
import com.coldchocolate.kadam.data.SessionStore
import com.coldchocolate.kadam.data.Speaker
import com.coldchocolate.kadam.tests.TestKind

sealed interface Screen {
    data object Home : Screen
    data class Test(val kind: TestKind) : Screen
    data object Results : Screen
    data object Audit : Screen
}

@Composable
fun KadamApp() {
    val ctx = LocalContext.current.applicationContext
    val ctrl = remember { KadamController(ctx) }
    val store = remember { SessionStore(ctx) }
    val speaker = remember { Speaker(ctx) }
    DisposableEffect(Unit) {
        ctrl.level.start()
        onDispose { ctrl.close(); speaker.close() }
    }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var auditFrom by remember { mutableStateOf<Screen>(Screen.Home) }

    BackHandler(enabled = screen != Screen.Home) {
        screen = when (screen) {
            Screen.Audit -> auditFrom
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
                onAudit = { auditFrom = Screen.Home; screen = Screen.Audit },
            )
            is Screen.Test -> TestScreen(
                ctrl, speaker, s.kind,
                onBack = { ctrl.reset(); screen = Screen.Home },
                onDone = { screen = Screen.Results },
            )
            Screen.Results -> ResultsScreen(
                ctrl, store,
                onAgain = { ctrl.select(ctrl.kind); screen = Screen.Test(ctrl.kind) },
                onAudit = { auditFrom = Screen.Results; screen = Screen.Audit },
                onHome = { ctrl.reset(); screen = Screen.Home },
            )
            Screen.Audit -> AuditScreen(ctrl, onBack = { screen = auditFrom })
        }
    }
}

@Composable
fun HomeScreen(engineName: String, onTest: (TestKind) -> Unit, onAudit: () -> Unit) {
    Row(Modifier.fillMaxSize().padding(28.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        Column(Modifier.width(260.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Eyebrow("Rehab tests · on device")
            Text("Kadam", color = K.Paper, fontSize = 56.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
            Body("Measures standard physiotherapy tests with the phone camera. Works offline and never saves video.")
            Spacer(Modifier.weight(1f))
            KButton("Privacy audit", Modifier.fillMaxWidth(), primary = false, onClick = onAudit)
            Body("Pose model on $engineName · no internet permission", K.Dim, 12.sp)
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val kinds = TestKind.entries
            for (row in kinds.chunked(2)) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEachIndexed { i, k ->
                        val idx = kinds.indexOf(k) + 1
                        Card(
                            Modifier.weight(1f).fillMaxHeight().clickable { onTest(k) },
                            border = if (idx == 1) K.Volt else K.Line,
                        ) {
                            Eyebrow("0$idx")
                            Text(k.title, color = K.Paper, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Body(k.measures)
                            Spacer(Modifier.weight(1f))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Start test", color = K.Volt, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("  →", color = K.Volt, fontSize = 14.sp)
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
        Text("Kadam measures movement with the camera", color = K.Paper, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Body("Frames are analysed in memory and thrown away. Nothing is recorded, and the app has no internet access.")
        Spacer(Modifier.height(20.dp))
        KButton("Allow camera", onClick = onRequest)
    }
}
