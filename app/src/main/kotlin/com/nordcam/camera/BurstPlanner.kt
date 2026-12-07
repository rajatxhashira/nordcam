package com.nordcam.camera

import kotlin.math.pow
import kotlin.math.roundToInt

data class FrameSpec(val exposureNs: Long, val iso: Int, val isReference: Boolean)

/** Pure function so it can be unit-tested on the JVM. */
object BurstPlanner {
    const val MAX_HANDHELD_NS = 33_000_000L
    const val NIGHT_FRAME_NS = 125_000_000L
    private val NORMAL_EVS = listOf(-2f, -2f, 0f, 0f, 1.5f) // index 2 is the reference

    fun plan(
        refExpNs: Long, refIso: Int,
        minExpNs: Long, maxExpNs: Long, minIso: Int, maxIso: Int,
        night: Boolean,
    ): List<FrameSpec> {
        val total = refExpNs.toDouble() * refIso
        if (night) {
            val exp = refExpNs.coerceAtLeast(NIGHT_FRAME_NS).coerceIn(minExpNs, maxExpNs)
            val iso = (total / exp).roundToInt().coerceIn(minIso, maxIso)
            return List(8) { FrameSpec(exp, iso, it == 3) }
        }
        return NORMAL_EVS.mapIndexed { i, ev ->
            val target = total * 2.0.pow(ev.toDouble())
            val exp = if (ev < 0) (refExpNs * 2.0.pow(ev.toDouble())).toLong()
            else (target / refIso).toLong().coerceIn(refExpNs, maxOf(refExpNs, MAX_HANDHELD_NS))
            val e = exp.coerceIn(minExpNs, maxExpNs)
            FrameSpec(e, (target / e).roundToInt().coerceIn(minIso, maxIso), i == 2)
        }
    }
}
