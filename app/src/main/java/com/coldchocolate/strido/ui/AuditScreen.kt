package com.coldchocolate.strido.ui

import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coldchocolate.strido.StridoController
import com.coldchocolate.strido.data.StorageAuditor
import com.coldchocolate.strido.data.bytes
import java.io.File

@Composable
fun AuditScreen(ctrl: StridoController, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(StorageAuditor.snapshot(ctx)) }
    var confirmDelete by remember { mutableStateOf(false) }
    val before = ctrl.auditBefore
    val perms = remember { StorageAuditor.requestedPermissions(ctx) }
    val internet = Manifest.permission.INTERNET in perms
    val media = now.photos + now.videos

    Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.width(250.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("←  Back", color = K.Dim, fontSize = 13.sp, modifier = Modifier.clickableNoRipple(onBack))
            Eyebrow("Privacy audit")
            Text("What Strido keeps", color = K.Paper, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Body("Read live from this phone. Camera frames are analysed in memory and dropped. Only numbers and note text are saved.")
            Spacer(Modifier.weight(1f))
            KButton(
                if (confirmDelete) "Tap again to delete" else "Delete saved results",
                Modifier.fillMaxWidth(), primary = confirmDelete,
                enabled = now.files.any { it.first == "sessions.json" },
            ) {
                if (confirmDelete) {
                    File(ctx.filesDir, "sessions.json").delete()
                    now = StorageAuditor.snapshot(ctx)
                    confirmDelete = false
                } else confirmDelete = true
            }
        }
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(border = if (media == 0) K.Good else K.Bad) {
                KV("Photos created by Strido", "${now.photos}", accent = if (now.photos == 0) K.Good else K.Bad)
                KV("Videos created by Strido", "${now.videos}", accent = if (now.videos == 0) K.Good else K.Bad)
                KV("Internet permission", if (internet) "Requested" else "None", accent = if (internet) K.Bad else K.Good)
                KV("Permissions requested", perms.joinToString { it.substringAfterLast('.') }.ifEmpty { "None" })
            }
            Card {
                Eyebrow("App storage", K.Dim)
                if (now.files.isEmpty()) Body("No files yet.")
                now.files.forEach { (name, size) -> KV(name, bytes(size)) }
                KV("Cache", bytes(now.cacheBytes))
                Body("sessions.json holds test numbers and approved notes. note_model.task is the on-device AI model you added; it holds no patient data. The cache holds compiled GPU code for the models.", K.Dim, 12.sp)
            }
            if (before != null) {
                Card {
                    Eyebrow("Since the last test started", K.Dim)
                    KV("Photos and videos added", "${(now.photos + now.videos) - (before.photos + before.videos)}",
                        accent = if (now.photos + now.videos == before.photos + before.videos) K.Good else K.Bad)
                    KV("App files changed by", bytes(now.fileBytes - before.fileBytes))
                    Body("Any change here is the saved numbers and note text, never images.", K.Dim, 12.sp)
                }
            }
        }
    }
}
