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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coldchocolate.strido.data.SessionStore
import com.coldchocolate.strido.tests.PlanItem
import com.coldchocolate.strido.tests.spec
import kotlin.math.roundToInt

/** Home tab: the patient's exercises from the physio's plan, with this week's record for each. */
@Composable
fun ExercisesPanel(plan: List<PlanItem>, store: SessionStore, onStart: (PlanItem) -> Unit, onEditPlan: () -> Unit) {
    val weekAgo = remember { System.currentTimeMillis() - 7L * 24 * 3600 * 1000 }
    val active = plan.filter { it.on }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Body("Set by your physiotherapist. The app counts reps and checks your form; no video is saved.", K.Soft, 13.sp, Modifier.weight(1f))
            Text("Edit plan (physio)", color = K.Volt, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 12.dp).clickableNoRipple(onEditPlan))
        }
        if (active.isEmpty()) Body("No exercises in the plan yet. Ask your physiotherapist to add them.", K.Warn)
        active.forEach { item ->
            val week = store.history(item.kind).filter { it.time >= weekAgo }
            Card(Modifier.fillMaxWidth().clickableNoRipple { onStart(item) }, pad = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.kind.title, color = K.Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Body(item.summary, K.Volt, 13.sp)
                        Body(weekLine(week.map { it.values }), K.Dim, 12.sp)
                    }
                    Text("Start  →", color = K.Volt, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
    }
}

/** "This week: 3 sessions · 54 reps · 81% correct · best 42°" from saved sessions (numbers only). */
private fun weekLine(sessions: List<Map<String, Double>>): String {
    if (sessions.isEmpty()) return "Not done this week"
    val reps = sessions.sumOf { it["reps"] ?: 0.0 }.roundToInt()
    val good = sessions.sumOf { it["good"] ?: 0.0 }.roundToInt()
    val pct = if (reps > 0) " · ${good * 100 / reps}% correct" else ""
    val n = sessions.size
    return "This week: $n session${if (n == 1) "" else "s"} · $reps reps$pct"
}

/** For the physio: choose exercises and set sets, reps, target angle and hold for each. */
@Composable
fun PlanScreen(plan: List<PlanItem>, onChange: (List<PlanItem>) -> Unit, onBack: () -> Unit) {
    fun update(i: PlanItem, f: (PlanItem) -> PlanItem) = onChange(plan.map { if (it.kind == i.kind) f(it) else it })
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("←  Back", color = K.Dim, fontSize = 13.sp, modifier = Modifier.clickableNoRipple(onBack))
            Spacer(Modifier.width(20.dp))
            Eyebrow("Home exercise plan · for the physiotherapist")
        }
        Body("Tick the exercises this patient should do and set the targets. Changes are saved on this phone straight away.", K.Soft, 13.sp)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            plan.forEach { item ->
                val spec = item.kind.spec!!
                Card(Modifier.fillMaxWidth(), border = if (item.on) K.Volt else K.Line, pad = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (item.on) "☑" else "☐", color = if (item.on) K.Volt else K.Dim, fontSize = 22.sp,
                            modifier = Modifier.clickableNoRipple { update(item) { it.copy(on = !it.on) } })
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.kind.title, color = if (item.on) K.Paper else K.Dim, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Body(item.kind.measures, K.Dim, 12.sp)
                        }
                        if (item.on) {
                            Stepper("Sets", item.sets, 1..6) { v -> update(item) { it.copy(sets = v) } }
                            Stepper("Reps", item.reps, 3..30) { v -> update(item) { it.copy(reps = v) } }
                            Stepper(spec.targetLabel, item.target, spec.targetRange, step = 5, unit = "°") { v -> update(item) { it.copy(target = v) } }
                            Stepper("Hold", item.holdS, 0..15, unit = " s") { v -> update(item) { it.copy(holdS = v) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stepper(label: String, value: Int, range: IntRange, step: Int = 1, unit: String = "", onChange: (Int) -> Unit) {
    Column(Modifier.widthIn(min = 92.dp).padding(start = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = K.Dim, fontSize = 11.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("−", color = if (value > range.first) K.Volt else K.Line, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 6.dp).clickableNoRipple { onChange((value - step).coerceIn(range)) })
            Text("$value$unit", color = K.Paper, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 36.dp))
            Text("+", color = if (value < range.last) K.Volt else K.Line, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 6.dp).clickableNoRipple { onChange((value + step).coerceIn(range)) })
        }
    }
}
