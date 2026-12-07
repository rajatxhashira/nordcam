package com.nordcam.processing

import android.graphics.Bitmap
import android.graphics.Matrix
import com.nordcam.camera.Frame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * CPU REFERENCE merger (Phase 1). Exposure-normalised, well-exposedness-weighted fusion in
 * linear light with ghost rejection; chroma comes from the reference frame; luma goes through
 * ToneMapper. Equal-exposure frames average => temporal noise reduction.
 * Missing (Phase 2): tile alignment, Deep-Fusion detail pass, spatial NR, sharpening, GPU port.
 */
class FrameMerger(
    private val tone: ToneMapper.Params = ToneMapper.Params(),
    private val vibrance: Float = 0.25f,
    private val ghostThreshold: Float = 0.35f,
) {
    private val decode = FloatArray(1024) { ToneMapper.srgbToLinear(it / 1023f) }
    private val encode = FloatArray(4097) { ToneMapper.linearToSrgb(it / 4096f) }
    private val wLut = FloatArray(256) { val d = it / 255f - 0.5f; exp(-(d * d) / (2 * 0.2f * 0.2f)) + 0.01f }
    private fun dec(v: Float) = decode[(v * 1023f + 0.5f).toInt().coerceIn(0, 1023)]
    private fun enc(v: Float) = encode[(v * 4096f).toInt().coerceIn(0, 4096)]

    suspend fun merge(frames: List<Frame>, sensorOrientation: Int): Bitmap = coroutineScope {
        val refIdx = frames.indexOfFirst { it.isReference }.coerceAtLeast(0)
        val ref = frames[refIdx]
        val w = ref.width; val h = ref.height
        val gains = FloatArray(frames.size) { (ref.totalExposure / frames[it].totalExposure).toFloat() }
        val out = IntArray(w * h)
        (0 until h step 64).map { y0 ->
            async(Dispatchers.Default) { rows(frames, refIdx, gains, out, y0, min(h, y0 + 64)) }
        }.awaitAll()
        val bmp = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        if (sensorOrientation == 0) bmp
        else Bitmap.createBitmap(bmp, 0, 0, w, h, Matrix().apply { postRotate(sensorOrientation.toFloat()) }, true)
    }

    private fun rows(frames: List<Frame>, refIdx: Int, gains: FloatArray, out: IntArray, y0: Int, y1: Int) {
        val ref = frames[refIdx]; val w = ref.width
        for (y in y0 until y1) for (x in 0 until w) {
            val yr = ref.y[y * ref.yRowStride + x].toInt() and 0xFF
            val lr = decode[yr * 1023 / 255]
            var num = 0f; var den = 0f
            for (i in frames.indices) {
                val f = frames[i]
                val yi = f.y[y * f.yRowStride + x].toInt() and 0xFF
                val li = decode[yi * 1023 / 255] * gains[i]
                var wt = wLut[yi]
                if (i != refIdx && yr in 8..240 && abs(li - lr) > ghostThreshold * max(lr, 0.03f)) wt *= 0.05f
                num += wt * li; den += wt
            }
            val lm = num / den
            val t = ToneMapper.curve(lm, tone)

            // chroma direction from reference (BT.601 full range)
            val ci = (y shr 1) * ref.uvRowStride + (x shr 1) * ref.uvPixelStride
            val yf = yr / 255f
            val uf = ((ref.u[ci].toInt() and 0xFF) - 128) / 255f
            val vf = ((ref.v[ci].toInt() and 0xFF) - 128) / 255f
            var r = dec((yf + 1.402f * vf).coerceIn(0f, 1f))
            var g = dec((yf - 0.344f * uf - 0.714f * vf).coerceIn(0f, 1f))
            var b = dec((yf + 1.772f * uf).coerceIn(0f, 1f))
            val ls = 0.2126f * r + 0.7152f * g + 0.0722f * b
            if (ls > 1e-5f) { val k = t / ls; r *= k; g *= k; b *= k } else { r = t; g = t; b = t }
            var re = enc(r.coerceIn(0f, 1f)); var ge = enc(g.coerceIn(0f, 1f)); var be = enc(b.coerceIn(0f, 1f))

            // vibrance: boost low-chroma pixels more; damp on skin-hue pixels (heuristic until segmentation lands)
            val chroma = max(re, max(ge, be)) - min(re, min(ge, be))
            var amt = 1f + vibrance * (1f - chroma)
            if (re > ge && ge >= be && re > 0.3f && (ge - be) <= 0.6f * (re - be)) amt = 1f + (amt - 1f) * 0.3f
            val lum = 0.2126f * re + 0.7152f * ge + 0.0722f * be
            re = (lum + (re - lum) * amt).coerceIn(0f, 1f)
            ge = (lum + (ge - lum) * amt).coerceIn(0f, 1f)
            be = (lum + (be - lum) * amt).coerceIn(0f, 1f)
            out[y * w + x] = (0xFF shl 24) or ((re * 255f + 0.5f).toInt() shl 16) or ((ge * 255f + 0.5f).toInt() shl 8) or (be * 255f + 0.5f).toInt()
        }
    }
}
