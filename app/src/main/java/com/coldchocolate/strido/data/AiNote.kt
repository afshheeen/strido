package com.coldchocolate.strido.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.coldchocolate.strido.BuildConfig
import com.coldchocolate.strido.tests.TestKind
import com.coldchocolate.strido.tests.TestResult
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * The on-device language model that phrases the progress note.
 *
 * The model file (a MediaPipe .task bundle, e.g. a 1B-parameter instruction model) is imported by the
 * user from phone storage. The app has no internet permission, so it can never download one itself.
 * Everything runs on the phone: GPU first, CPU if the GPU path fails.
 */
object LocalModel {
    enum class Status { MISSING, IMPORTING, LOADING, READY, FAILED }

    val status = MutableStateFlow(Status.MISSING)
    val detail = MutableStateFlow("")
    @Volatile var backend = "-"
        private set

    private var llm: LlmInference? = null
    private val lock = Mutex()

    private const val BUNDLED = "note_model.task"
    val bundled get() = BuildConfig.BUNDLED_MODEL

    fun file(ctx: Context) = File(ctx.filesDir, "note_model.task")

    /** Loads the model if a file is present. Safe to call more than once. */
    suspend fun load(ctx: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (llm != null) return@withLock
            val f = file(ctx)
            if (!f.exists() && BuildConfig.BUNDLED_MODEL) unpackBundled(ctx, f)
            if (!f.exists()) { if (status.value != Status.FAILED) { status.value = Status.MISSING; detail.value = "" }; return@withLock }
            status.value = Status.LOADING
            detail.value = "Loading ${bytes(f.length())} model…"
            val prefs = ctx.getSharedPreferences("ai", Context.MODE_PRIVATE)
            // If a GPU load ever crashed the app, the flag is still set: use the CPU from then on.
            val gpuCrashedBefore = prefs.getBoolean("gpu_pending", false)
            val order = if (gpuCrashedBefore) listOf(LlmInference.Backend.CPU)
            else listOf(LlmInference.Backend.GPU, LlmInference.Backend.CPU)
            var lastError: Throwable? = null
            for (b in order) {
                try {
                    if (b == LlmInference.Backend.GPU) prefs.edit().putBoolean("gpu_pending", true).commit()
                    val opts = LlmInference.LlmInferenceOptions.builder()
                        .setModelPath(f.absolutePath)
                        .setMaxTokens(1024)
                        .setMaxTopK(40)
                        .setPreferredBackend(b)
                        .build()
                    val m = LlmInference.createFromOptions(ctx, opts)
                    llm = m
                    backend = b.name
                    if (b == LlmInference.Backend.GPU) prefs.edit().putBoolean("gpu_pending", false).commit()
                    status.value = Status.READY
                    detail.value = "Ready on the $backend"
                    return@withLock
                } catch (e: Throwable) {
                    lastError = e
                    if (b == LlmInference.Backend.GPU) prefs.edit().putBoolean("gpu_pending", false).commit()
                }
            }
            status.value = Status.FAILED
            detail.value = "Couldn't load the model: ${lastError?.message ?: "unknown error"}"
        }
    }

    /**
     * The "ai" build carries the model inside the APK. It must be a real file for the model runtime to
     * map it, so on first launch it is copied once into private storage (about half a minute).
     */
    private fun unpackBundled(ctx: Context, dest: File) {
        val total = try { ctx.assets.openFd(BUNDLED).use { it.length } } catch (_: Throwable) { -1L }
        val tmp = File(ctx.filesDir, "note_model.part")
        status.value = Status.IMPORTING
        try {
            ctx.assets.open(BUNDLED).use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20)
                    var copied = 0L
                    var shown = -1L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        copied += n
                        val pct = if (total > 0) 100 * copied / total else copied shr 20
                        if (pct != shown) { shown = pct; detail.value = if (total > 0) "Setting up on-device AI… $pct%" else "Setting up on-device AI… $pct MB" }
                    }
                }
            }
            if (!tmp.renameTo(dest)) error("Couldn't save the model file")
        } catch (e: Throwable) {
            tmp.delete()
            status.value = Status.FAILED
            detail.value = "Couldn't set up the built-in model: ${e.message}"
        }
    }

    /** Copies a model file the user picked into the app's private storage, then loads it. */
    suspend fun import(ctx: Context, uri: Uri) = withContext(Dispatchers.IO) {
        close()
        status.value = Status.IMPORTING
        val total = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) it.getLong(0) else -1L
        } ?: -1L
        val tmp = File(ctx.filesDir, "note_model.part")
        try {
            ctx.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Can't open the file" }
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20)
                    var copied = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        copied += n
                        detail.value = if (total > 0) "Copying model… ${100 * copied / total}%" else "Copying model… ${bytes(copied)}"
                    }
                }
            }
            file(ctx).delete()
            if (!tmp.renameTo(file(ctx))) error("Couldn't save the model file")
        } catch (e: Throwable) {
            tmp.delete()
            status.value = Status.FAILED
            detail.value = "Import failed: ${e.message}"
            return@withContext
        }
        ctx.getSharedPreferences("ai", Context.MODE_PRIVATE).edit().putBoolean("gpu_pending", false).apply()
        load(ctx)
    }

    suspend fun remove(ctx: Context) = withContext(Dispatchers.IO) {
        close()
        file(ctx).delete()
        status.value = Status.MISSING
        detail.value = ""
    }

    private suspend fun close() = lock.withLock {
        try { llm?.close() } catch (_: Throwable) {}
        llm = null
        backend = "-"
    }

    /** Runs one prompt with low randomness, so the note sticks to the facts. */
    suspend fun generate(prompt: String): String = withContext(Dispatchers.Default) {
        lock.withLock {
            val m = llm ?: error("Model not loaded")
            val opts = LlmInferenceSession.LlmInferenceSessionOptions.builder()
                .setTemperature(0.2f)
                .setTopK(20)
                .setTopP(0.9f)
                .setRandomSeed(7)
                .build()
            LlmInferenceSession.createFromOptions(m, opts).use { s ->
                s.addQueryChunk(prompt)
                s.generateResponse()
            }
        }
    }
}

/** What happened when the AI tried to write the note. */
data class AiOutcome(
    val note: Note?,            // the checked AI note, or null if there is none to use
    val draft: String?,         // the raw AI text (kept to show a rejected draft)
    val rejected: List<String>, // numbers or number words in the draft that weren't measured
    val error: String?,
    val seconds: Double,
)

/**
 * Asks the on-device model to phrase the note, then checks it.
 * The model never measures anything: it gets the finished numbers and may only repeat them.
 * Any number it writes that doesn't match a measurement rejects the whole draft.
 */
object AiNoteWriter {
    private val numberRe = Regex("""(?<![\w.])-?\d+(?:\.\d+)?""")
    private val numberWords = Regex(
        """\b(two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|""" +
            """seventeen|eighteen|nineteen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred|thousand|half|twice|double|triple)\b""",
        RegexOption.IGNORE_CASE,
    )
    // "one" is usually a pronoun ("one of the reps"), so it only counts when it's a count of something.
    private val oneCount = Regex(
        """\bone\s+(rep|reps|stand|stands|step|steps|set|sets|second|seconds|degree|degrees|bend|bends|time|times)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun prompt(r: TestResult, prev: SavedSession?): String = buildString {
        appendLine("You write short progress notes for a physiotherapist.")
        appendLine("Write 2 to 4 plain sentences about this test, in the third person (\"The patient ...\").")
        appendLine("Rules:")
        appendLine("- Use only the numbers listed below, written exactly as shown, as digits. Write no other number, date or age.")
        appendLine("- Do not diagnose, give advice or guess causes.")
        appendLine("- No headings, lists or markdown. Plain sentences only.")
        appendLine()
        appendLine("Test: ${testName(r.kind)}")
        if (r.side != "Both") appendLine("Leg measured: ${r.side.lowercase()}")
        appendLine("Measurements:")
        r.metrics.forEach { m ->
            val unit = if (m.unit.isEmpty()) "" else " ${m.unit}"
            appendLine("- ${m.label}: ${m.text}$unit (${m.conf.label.lowercase()} confidence)")
        }
        if (prev != null) {
            val main = r.metrics.firstOrNull()
            val before = main?.let { prev.values[it.key] }
            if (main != null && before != null) {
                val unit = if (main.unit.isEmpty()) "" else " ${main.unit}"
                appendLine("Previous session: ${main.label} was ${fmt(before, main.decimals)}$unit")
            }
        }
        appendLine("Capture quality: ${if (r.qualityPct >= 85) "good" else if (r.qualityPct >= 60) "fair" else "poor"} (do not give a percentage)")
        appendLine()
        append("Note:")
    }

    suspend fun write(r: TestResult, prev: SavedSession?): AiOutcome {
        val t0 = System.nanoTime()
        fun secs() = (System.nanoTime() - t0) / 1e9
        if (r.metrics.isEmpty()) return AiOutcome(null, null, emptyList(), "Nothing measured", 0.0)
        val raw = try { LocalModel.generate(prompt(r, prev)) } catch (e: Throwable) {
            return AiOutcome(null, null, emptyList(), e.message ?: "Model error", secs())
        }
        return review(raw, r, prev, secs())
    }

    /** Checks a draft: every number in it must be a measured (or previously saved) value. */
    fun review(raw: String, r: TestResult, prev: SavedSession?, seconds: Double = 0.0): AiOutcome {
        fun secs() = seconds
        val text = clean(raw)
        if (text.length < 20) return AiOutcome(null, text, emptyList(), "The draft was empty", secs())

        val allowed = allowedNumbers(r, prev)
        val bad = mutableListOf<String>()
        numberRe.findAll(text).forEach { mt ->
            val v = mt.value.toDouble()
            if (allowed.none { abs(it - v) < 1e-6 } && allowed.none { abs(it - abs(v)) < 1e-6 }) bad += mt.value
        }
        numberWords.findAll(text).forEach { bad += "\"${it.value}\"" }
        oneCount.findAll(text).forEach { bad += "\"${it.value}\"" }
        if (bad.isNotEmpty()) return AiOutcome(null, text, bad.distinct(), null, secs())

        val segs = mutableListOf<Seg>()
        var last = 0
        numberRe.findAll(text).forEach { mt ->
            if (mt.range.first > last) segs += Seg(text.substring(last, mt.range.first))
            segs += Seg(mt.value, num = true)
            last = mt.range.last + 1
        }
        if (last < text.length) segs += Seg(text.substring(last))
        val nums = segs.count { it.num }
        return AiOutcome(Note(segs, nums, nums), text, emptyList(), null, secs())
    }

    /** Every number the note may contain: each measurement as displayed, previous values, and the test's name. */
    private fun allowedNumbers(r: TestResult, prev: SavedSession?): Set<Double> {
        val out = mutableSetOf<Double>()
        r.metrics.forEach { m ->
            out += m.text.toDouble()
            out += abs(m.text.toDouble())
            prev?.values?.get(m.key)?.let { out += round(it, m.decimals); out += abs(round(it, m.decimals)) }
        }
        if (r.kind == TestKind.STS) out += 30.0
        return out
    }

    private fun clean(s: String): String = s
        .replace(Regex("""[*#_`]"""), "")
        .replace(Regex("""^\s*(Note|Progress note)\s*:\s*""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+"""), " ")
        .trim()

    private fun testName(k: TestKind) = when (k) {
        TestKind.STS -> "30-second sit-to-stand"
        TestKind.TUG -> "Timed Up and Go"
        TestKind.ROM -> "Knee range of motion"
        TestKind.GAIT -> "Walking timing"
        else -> "Home exercise: ${k.title} (reps checked against the physiotherapist's plan)"
    }

    private fun round(v: Double, d: Int): Double {
        val p = 10.0.pow(d)
        return (v * p).roundToLong() / p
    }

    private fun fmt(v: Double, d: Int) = if (d == 0) round(v, 0).toLong().toString() else String.format(Locale.US, "%.${d}f", v)
}
