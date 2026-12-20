package com.coldchocolate.strido.pose

import kotlin.math.acos
import kotlin.math.sqrt

/** MediaPipe BlazePose landmark indices used by Strido. Odd = left, even = right. */
object L {
    const val NOSE = 0
    const val L_SHOULDER = 11
    const val R_SHOULDER = 12
    const val L_HIP = 23
    const val R_HIP = 24
    const val L_KNEE = 25
    const val R_KNEE = 26
    const val L_ANKLE = 27
    const val R_ANKLE = 28
    const val L_HEEL = 29
    const val R_HEEL = 30
    const val L_FOOT = 31
    const val R_FOOT = 32

    val BONES = listOf(
        11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16,
        11 to 23, 12 to 24, 23 to 24,
        23 to 25, 25 to 27, 27 to 29, 29 to 31, 27 to 31,
        24 to 26, 26 to 28, 28 to 30, 30 to 32, 28 to 32,
    )
    val LEFT_SIDE = setOf(11, 13, 15, 23, 25, 27, 29, 31)
    val RIGHT_SIDE = setOf(12, 14, 16, 24, 26, 28, 30, 32)
}

/**
 * One frame of landmarks. Coordinates are normalised (0..1) in the upright image,
 * which is [imgW] x [imgH] pixels. Only floats are kept: no pixels, ever.
 */
class PoseFrame(
    val lm: FloatArray,
    val imgW: Int,
    val imgH: Int,
    val tMs: Double,
    val inferMs: Long,
) {
    fun x(i: Int) = lm[i * 4]
    fun y(i: Int) = lm[i * 4 + 1]
    fun vis(i: Int) = lm[i * 4 + 3]
    fun px(i: Int) = x(i) * imgW
    fun py(i: Int) = y(i) * imgH
}

object Kin {
    /** Angle at [b] formed by a-b-c, in degrees, using pixel space so the aspect ratio is right. */
    fun angle(f: PoseFrame, a: Int, b: Int, c: Int): Double {
        val ux = f.px(a) - f.px(b); val uy = f.py(a) - f.py(b)
        val vx = f.px(c) - f.px(b); val vy = f.py(c) - f.py(b)
        val nu = sqrt((ux * ux + uy * uy).toDouble()); val nv = sqrt((vx * vx + vy * vy).toDouble())
        if (nu < 1e-6 || nv < 1e-6) return 180.0
        val cos = ((ux * vx + uy * vy) / (nu * nv)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cos))
    }

    /** Knee flexion: 0 = straight leg, ~90 = seated. */
    fun kneeFlex(f: PoseFrame, left: Boolean): Double =
        if (left) 180 - angle(f, L.L_HIP, L.L_KNEE, L.L_ANKLE) else 180 - angle(f, L.R_HIP, L.R_KNEE, L.R_ANKLE)

    /** Hip flexion: 0 = upright, larger = trunk folded towards thigh. */
    fun hipFlex(f: PoseFrame, left: Boolean): Double =
        if (left) 180 - angle(f, L.L_SHOULDER, L.L_HIP, L.L_KNEE) else 180 - angle(f, L.R_SHOULDER, L.R_HIP, L.R_KNEE)

    fun legVis(f: PoseFrame, left: Boolean): Float =
        if (left) (f.vis(L.L_HIP) + f.vis(L.L_KNEE) + f.vis(L.L_ANKLE)) / 3f
        else (f.vis(L.R_HIP) + f.vis(L.R_KNEE) + f.vis(L.R_ANKLE)) / 3f

    fun midHipX(f: PoseFrame) = (f.x(L.L_HIP) + f.x(L.R_HIP)) / 2f

    /** Hip-to-ankle length in pixels, averaged over both legs. */
    fun legLenPx(f: PoseFrame): Double {
        fun d(a: Int, b: Int): Double {
            val dx = f.px(a) - f.px(b); val dy = f.py(a) - f.py(b)
            return sqrt((dx * dx + dy * dy).toDouble())
        }
        return (d(L.L_HIP, L.L_ANKLE) + d(L.R_HIP, L.R_ANKLE)) / 2
    }
}

/** Picks the leg nearer the camera (the better-seen one), with hysteresis so it doesn't flicker. */
class SidePicker {
    var left = true
        private set
    private var vl = 0.5f
    private var vr = 0.5f

    fun update(f: PoseFrame?) {
        if (f == null) return
        vl = 0.85f * vl + 0.15f * Kin.legVis(f, true)
        vr = 0.85f * vr + 0.15f * Kin.legVis(f, false)
        if (left && vr > vl + 0.08f) left = false
        else if (!left && vl > vr + 0.08f) left = true
    }
}

/** One Euro filter (Casiez et al.): smooth when still, responsive when moving. */
class OneEuro(
    private val minCutoff: Double = 1.5,
    private val beta: Double = 0.02,
    private val dCutoff: Double = 1.0,
) {
    private var xPrev = Double.NaN
    private var dxPrev = 0.0
    private var tPrev = 0.0

    fun filter(x: Double, tSec: Double): Double {
        if (xPrev.isNaN()) {
            xPrev = x; tPrev = tSec; return x
        }
        val dt = (tSec - tPrev).coerceAtLeast(1e-3)
        tPrev = tSec
        val dx = (x - xPrev) / dt
        val aD = alpha(dCutoff, dt)
        val dxHat = aD * dx + (1 - aD) * dxPrev
        dxPrev = dxHat
        val a = alpha(minCutoff + beta * kotlin.math.abs(dxHat), dt)
        xPrev = a * x + (1 - a) * xPrev
        return xPrev
    }

    private fun alpha(cutoff: Double, dt: Double): Double {
        val tau = 1.0 / (2 * Math.PI * cutoff)
        return 1.0 / (1.0 + tau / dt)
    }
}
