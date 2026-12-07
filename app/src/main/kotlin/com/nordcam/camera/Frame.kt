package com.nordcam.camera

import android.media.Image
import kotlin.math.abs

/** CPU copy of a YUV_420_888 frame plus the metadata the merger needs. */
class Frame(
    val width: Int, val height: Int, val timestamp: Long,
    val y: ByteArray, val u: ByteArray, val v: ByteArray,
    val yRowStride: Int, val uvRowStride: Int, val uvPixelStride: Int,
    val sharpness: Float,
) {
    var exposureNs: Long = 0
    var iso: Int = 100
    var isReference: Boolean = false
    val totalExposure: Double get() = exposureNs.toDouble() * iso

    companion object {
        fun from(img: Image): Frame {
            val p = img.planes
            fun copy(b: java.nio.ByteBuffer) = ByteArray(b.remaining()).also { b.get(it) }
            val yArr = copy(p[0].buffer)
            val rs = p[0].rowStride
            // Cheap sharpness score: mean |dx| on a sparse grid (used to pick the ZSL reference).
            var acc = 0L; var n = 0
            var row = 0
            while (row < img.height) {
                var col = 0
                while (col < img.width - 1) {
                    acc += abs((yArr[row * rs + col + 1].toInt() and 0xFF) - (yArr[row * rs + col].toInt() and 0xFF)); n++
                    col += 4
                }
                row += 4
            }
            return Frame(
                img.width, img.height, img.timestamp, yArr, copy(p[1].buffer), copy(p[2].buffer),
                rs, p[1].rowStride, p[1].pixelStride, acc.toFloat() / n.coerceAtLeast(1),
            )
        }
    }
}
