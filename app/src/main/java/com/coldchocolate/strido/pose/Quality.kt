package com.coldchocolate.strido.pose

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/**
 * Capture quality for one frame. [score] is the worst single problem (100 = none),
 * [reason] names that problem, and [issues] lists every problem, worst first.
 * Quality never blocks a test: it warns, and it lowers the confidence labels on results.
 */
data class Quality(val score: Int, val reason: String?, val issues: List<String> = listOfNotNull(reason)) {
    val label get() = when {
        score >= 75 -> "Good"
        score >= 50 -> "Fair"
        else -> "Poor"
    }
}

object QualityCheck {
    /** [brightness] is the frame's mean brightness 0–255, or -1 when not measured yet. */
    fun eval(f: PoseFrame?, left: Boolean, fps: Float, tiltDeg: Float, brightness: Int = -1): Quality {
        val found = mutableListOf<Pair<Int, String>>()
        fun hit(s: Int, r: String) { found += s to r }

        if (f == null) hit(0, "No one in view")
        else {
            // Whole body in frame: head and both ankles inside the picture.
            val pts = listOf(L.NOSE, L.L_ANKLE, L.R_ANKLE)
            val outside = pts.any { f.x(it) < 0.01f || f.x(it) > 0.99f || f.y(it) < 0.01f || f.y(it) > 0.99f }
            if (outside) hit(35, "Whole body must be in frame: step back")
            val v = Kin.legVis(f, left)
            if (v < 0.4f) hit(40, "Leg not clearly visible: turn side-on")
            else if (v < 0.65f) hit(70, "Leg partly hidden")
        }
        // Sit-to-stand and knee bends are slow movements: 8+ fps is enough to time them.
        if (fps > 0f && fps < 8f) hit(45, "Frame rate too low")
        else if (fps >= 8f && fps < 15f) hit(80, "Frame rate a bit low")
        // Tilt skews angles a little but doesn't break counting or timing.
        val t = abs(tiltDeg)
        if (t > 10f) hit(55, "Phone is tilted: level it for accurate angles")
        else if (t > 3f) hit(80, "Phone slightly tilted")
        // The camera brightens dim scenes itself, so only a really dark picture is flagged.
        if (brightness in 0..44) hit(55, "Too dark: turn on a light or face a window")
        else if (brightness in 45..69) hit(80, "Lighting is dim")

        if (found.isEmpty()) return Quality(100, null, emptyList())
        val sorted = found.sortedBy { it.first }
        return Quality(sorted.first().first, sorted.first().second, sorted.map { it.second })
    }
}

/** Uses the gravity sensor to check the phone is level before a test. */
class LevelSensor(ctx: Context) : SensorEventListener {
    private val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val tilt = MutableStateFlow(0f)
    private var smooth = Float.NaN

    fun start() {
        sensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() = sm.unregisterListener(this)

    override fun onSensorChanged(e: SensorEvent) {
        val a = Math.toDegrees(atan2(e.values[1].toDouble(), e.values[0].toDouble())).toFloat()
        val nearest = (a / 90f).roundToInt() * 90f
        val dev = a - nearest
        smooth = if (smooth.isNaN()) dev else 0.8f * smooth + 0.2f * dev
        tilt.value = smooth
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}
