package com.coldchocolate.strido.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import com.coldchocolate.strido.tests.TestKind
import com.coldchocolate.strido.tests.TestResult
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/* ---------------------------------------------------------------- Saved sessions: numbers and text only */

data class SavedSession(val kind: TestKind, val time: Long, val values: Map<String, Double>, val note: String)

class SessionStore(ctx: Context) {
    private val file = File(ctx.filesDir, "sessions.json")

    fun all(): List<SavedSession> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val v = o.getJSONObject("values")
                SavedSession(
                    TestKind.valueOf(o.getString("kind")),
                    o.getLong("time"),
                    v.keys().asSequence().associateWith { v.getDouble(it) },
                    o.optString("note"),
                )
            }
        } catch (_: Exception) { emptyList() }
    }

    fun last(kind: TestKind): SavedSession? = all().filter { it.kind == kind }.maxByOrNull { it.time }

    fun history(kind: TestKind): List<SavedSession> = all().filter { it.kind == kind }.sortedBy { it.time }

    fun save(r: TestResult, note: String) {
        val arr = if (file.exists()) try { JSONArray(file.readText()) } catch (_: Exception) { JSONArray() } else JSONArray()
        val values = JSONObject()
        r.metrics.forEach { values.put(it.key, it.value) }
        arr.put(JSONObject().put("kind", r.kind.name).put("time", System.currentTimeMillis()).put("values", values).put("note", note))
        file.writeText(arr.toString())
    }
}

/* ---------------------------------------------------------------- Privacy audit */

data class AuditSnapshot(
    val files: List<Pair<String, Long>>,
    val cacheBytes: Long,
    val photos: Int,
    val videos: Int,
) {
    val fileBytes get() = files.sumOf { it.second }
}

object StorageAuditor {
    fun snapshot(ctx: Context): AuditSnapshot {
        val files = ctx.filesDir.walkTopDown().filter { it.isFile }
            .map { it.relativeTo(ctx.filesDir).path to it.length() }.toList()
        val cache = ctx.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return AuditSnapshot(files, cache, countMedia(ctx, true), countMedia(ctx, false))
    }

    /** Photos or videos in the shared gallery that this app created. Without media permissions only our own are visible. */
    private fun countMedia(ctx: Context, images: Boolean): Int {
        val uri = if (images) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val (sel, args) = if (Build.VERSION.SDK_INT >= 29)
            "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=?" to arrayOf(ctx.packageName)
        else null to null
        return try {
            ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), sel, args, null)?.use { it.count } ?: 0
        } catch (_: Exception) { 0 }
    }

    fun requestedPermissions(ctx: Context): List<String> {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS)
        return info.requestedPermissions?.toList() ?: emptyList()
    }
}

fun bytes(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", n / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", n / 1024.0 / 1024.0)
}

/* ---------------------------------------------------------------- Voice cues */

class Speaker(ctx: Context) {
    private var ready = false
    private val tts: TextToSpeech = TextToSpeech(ctx) { status ->
        if (status == TextToSpeech.SUCCESS) ready = true
    }

    init {
        tts.setSpeechRate(1.05f)
        try { tts.language = Locale("en", "IN") } catch (_: Exception) {}
    }

    fun say(text: String) {
        if (ready) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, text)
    }

    fun close() = tts.shutdown()
}
