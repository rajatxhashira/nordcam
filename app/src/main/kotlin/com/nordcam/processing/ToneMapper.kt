package com.nordcam.processing

import kotlin.math.exp
import kotlin.math.min

/** Global tone curve on linear luminance: shadow lift -> highlight shoulder -> gentle S -> lifted black. */
object ToneMapper {
    data class Params(
        val shadowLift: Float = 0.30f,   // 0..1, raises darks (x*(1-x)^2 bump)
        val shoulderKnee: Float = 0.70f, // where highlight roll-off begins
        val contrast: Float = 0.12f,     // S-curve strength
        val blackPoint: Float = 0.006f,  // output floor
    )

    fun curve(x0: Float, p: Params = Params()): Float {
        val x = x0.coerceIn(0f, 4f)
        val inv = 1f - min(x, 1f)
        var y = x + p.shadowLift * x * inv * inv
        val k = p.shoulderKnee
        if (y > k) { val r = 1f - k; y = k + r * (1f - exp(-(y - k) / r)) }
        val s = y * y * (3f - 2f * y)
        y += p.contrast * (s - y)
        return p.blackPoint + (1f - p.blackPoint) * y
    }

    fun srgbToLinear(v: Float) = if (v <= 0.04045f) v / 12.92f else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    fun linearToSrgb(v: Float) = if (v <= 0.0031308f) v * 12.92f else (1.055 * Math.pow(v.toDouble(), 1 / 2.4) - 0.055).toFloat()
}
