package com.nordcam.camera

import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics as CC
import android.hardware.camera2.CameraManager
import android.util.Size

/** Everything is read from the device at runtime; nothing about the Nord 5 is hardcoded. */
data class CameraCapabilities(
    val cameraId: String, val hardwareLevel: Int, val supportsRaw: Boolean,
    val supportsManualSensor: Boolean, val sensorOrientation: Int,
    val minExpNs: Long, val maxExpNs: Long, val minIso: Int, val maxIso: Int,
    val yuvSize: Size, val previewSize: Size,
    val physicalIds: Set<String>, val focalLengths: List<Float>,
) {
    companion object {
        private const val MAX_YUV_PIXELS = 12_600_000

        fun query(mgr: CameraManager): CameraCapabilities {
            val ids = mgr.cameraIdList.filter { mgr.getCameraCharacteristics(it).get(CC.LENS_FACING) == CC.LENS_FACING_BACK }
            fun caps(id: String) = mgr.getCameraCharacteristics(id).get(CC.REQUEST_AVAILABLE_CAPABILITIES)?.toList().orEmpty()
            // Prefer the logical multi-camera that supports manual sensor control.
            val id = ids.firstOrNull { 11 in caps(it) && 2 in caps(it) } // LOGICAL_MULTI_CAMERA, MANUAL_SENSOR
                ?: ids.firstOrNull { 2 in caps(it) } ?: ids.first()
            val c = mgr.getCameraCharacteristics(id)
            val map = c.get(CC.SCALER_STREAM_CONFIGURATION_MAP)!!
            val yuv = map.getOutputSizes(ImageFormat.YUV_420_888)
                .filter { it.width.toLong() * it.height <= MAX_YUV_PIXELS }
                .maxBy { it.width * it.height }
            val preview = map.getOutputSizes(SurfaceTexture::class.java)
                .filter { it.width <= 1920 && it.width * yuv.height == it.height * yuv.width }
                .maxByOrNull { it.width * it.height } ?: Size(1280, 960)
            val exp = c.get(CC.SENSOR_INFO_EXPOSURE_TIME_RANGE)!!
            val iso = c.get(CC.SENSOR_INFO_SENSITIVITY_RANGE)!!
            val cs = caps(id)
            return CameraCapabilities(
                id, c.get(CC.INFO_SUPPORTED_HARDWARE_LEVEL) ?: 0, 3 in cs, 2 in cs,
                c.get(CC.SENSOR_ORIENTATION) ?: 90, exp.lower, exp.upper, iso.lower, iso.upper,
                yuv, preview, c.physicalCameraIds, c.get(CC.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList().orEmpty(),
            )
        }
    }
}
