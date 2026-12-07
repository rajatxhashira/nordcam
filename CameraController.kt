package com.nordcam.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Camera2 session: preview + one YUV stream shared by (a) a throttled ZSL ring buffer and
 * (b) manually-exposed bracket bursts. Camera2 is used directly (not CameraX) because
 * CameraX cannot vary exposure per frame inside one burst.
 */
class CameraController(private val ctx: Context) {
    private val mgr = ctx.getSystemService(CameraManager::class.java)
    private val thread = HandlerThread("camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private val ring = FrameRingBuffer(3)
    private val results = ConcurrentHashMap<Long, TotalCaptureResult>()

    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    @Volatile private var lastResult: TotalCaptureResult? = null
    @Volatile private var pending: Pending? = null
    private var ringTick = 0
    lateinit var caps: CameraCapabilities; private set

    class Burst(val frames: List<Frame>)

    private class Pending(val specs: List<FrameSpec>) {
        val specByTs = ConcurrentHashMap<Long, FrameSpec>()
        val frames = ConcurrentHashMap<Long, Frame>()
        val results = ConcurrentHashMap<Long, TotalCaptureResult>()
        val done = CompletableDeferred<Unit>()
        fun check() { if (frames.size >= specs.size && results.size >= specs.size) done.complete(Unit) }
    }

    @SuppressLint("MissingPermission")
    suspend fun start(texture: SurfaceTexture): CameraCapabilities {
        caps = CameraCapabilities.query(mgr)
        texture.setDefaultBufferSize(caps.previewSize.width, caps.previewSize.height)
        val previewSurface = Surface(texture)
        val r = ImageReader.newInstance(caps.yuvSize.width, caps.yuvSize.height, ImageFormat.YUV_420_888, 8)
        reader = r
        r.setOnImageAvailableListener({ rd ->
            val img = rd.acquireNextImage() ?: return@setOnImageAvailableListener
            try {
                val p = pending
                if (p != null) {
                    if (p.specByTs.containsKey(img.timestamp)) { p.frames[img.timestamp] = Frame.from(img); p.check() }
                } else if (++ringTick % 3 == 0) ring.push(Frame.from(img)) // ~10 fps into the ring
            } finally { img.close() }
        }, handler)

        val dev = openDevice(caps.cameraId); device = dev
        val s = createSession(dev, listOf(previewSurface, r.surface)); session = s
        val req = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(previewSurface); addTarget(r.surface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }.build()
        s.setRepeatingRequest(req, object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(s: CameraCaptureSession, rq: CaptureRequest, res: TotalCaptureResult) {
                lastResult = res
                val ts = res.get(CaptureResult.SENSOR_TIMESTAMP) ?: return
                results[ts] = res
                if (results.size > 40) results.keys.filter { it < ts - 2_000_000_000L }.forEach { results.remove(it) }
            }
        }, handler)
        return caps
    }

    fun stop() {
        session?.close(); device?.close(); reader?.close()
        session = null; device = null; reader = null; ring.clear(); results.clear()
    }

    /** ZSL reference from the ring (if any) + manually exposed bracket frames. */
    suspend fun captureBurst(night: Boolean): Burst {
        val s = session ?: throw IOException("camera not started")
        val dev = device!!
        val last = lastResult ?: throw IOException("no AE state yet")
        val refExp = last.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 10_000_000L
        val refIso = last.get(CaptureResult.SENSOR_SENSITIVITY) ?: 100
        val plan = BurstPlanner.plan(refExp, refIso, caps.minExpNs, caps.maxExpNs, caps.minIso, caps.maxIso, night)
        val ringRef = if (night) null else ring.bestWhere { results.containsKey(it.timestamp) }
        val specs = if (ringRef != null) plan.filter { !it.isReference } else plan

        val p = Pending(specs); pending = p
        try {
            val reqs = specs.mapIndexed { i, sp ->
                dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(reader!!.surface)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                    set(CaptureRequest.SENSOR_EXPOSURE_TIME, sp.exposureNs)
                    set(CaptureRequest.SENSOR_SENSITIVITY, sp.iso)
                    set(CaptureRequest.SENSOR_FRAME_DURATION, maxOf(sp.exposureNs, 33_000_000L))
                    set(CaptureRequest.CONTROL_AWB_LOCK, true)
                    set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_MINIMAL) // we do temporal NR
                    set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_OFF)                            // we sharpen later
                    setTag(i)
                }.build()
            }
            s.captureBurst(reqs, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureStarted(se: CameraCaptureSession, rq: CaptureRequest, ts: Long, fn: Long) {
                    (rq.tag as? Int)?.let { p.specByTs[ts] = specs[it] }
                }
                override fun onCaptureCompleted(se: CameraCaptureSession, rq: CaptureRequest, res: TotalCaptureResult) {
                    res.get(CaptureResult.SENSOR_TIMESTAMP)?.let { p.results[it] = res }; p.check()
                }
                override fun onCaptureFailed(se: CameraCaptureSession, rq: CaptureRequest, f: CaptureFailure) {
                    p.done.completeExceptionally(IOException("burst frame failed"))
                }
            }, handler)
            withTimeout(if (night) 8_000 else 4_000) { p.done.await() }
        } finally { pending = null }

        val captured = p.frames.values.sortedBy { it.timestamp }.onEach { f ->
            p.results[f.timestamp]?.let {
                f.exposureNs = it.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0
                f.iso = it.get(CaptureResult.SENSOR_SENSITIVITY) ?: 100
            }
            f.isReference = p.specByTs[f.timestamp]?.isReference == true
        }
        val all = ArrayList<Frame>()
        ringRef?.let { f ->
            results[f.timestamp]?.let { f.exposureNs = it.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0; f.iso = it.get(CaptureResult.SENSOR_SENSITIVITY) ?: 100 }
            f.isReference = true; all += f
        }
        all += captured
        return Burst(all.filter { it.exposureNs > 0 })
    }

    @SuppressLint("MissingPermission")
    private suspend fun openDevice(id: String): CameraDevice = suspendCancellableCoroutine { c ->
        mgr.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(d: CameraDevice) { c.resume(d) }
            override fun onDisconnected(d: CameraDevice) { d.close(); if (c.isActive) c.resumeWithException(IOException("disconnected")) }
            override fun onError(d: CameraDevice, e: Int) { d.close(); if (c.isActive) c.resumeWithException(IOException("camera error $e")) }
        }, handler)
    }

    private suspend fun createSession(d: CameraDevice, surfaces: List<Surface>): CameraCaptureSession =
        suspendCancellableCoroutine { c ->
            val cfg = SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR, surfaces.map { OutputConfiguration(it) }, executor,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) { c.resume(s) }
                    override fun onConfigureFailed(s: CameraCaptureSession) { c.resumeWithException(IOException("configure failed")) }
                })
            d.createCaptureSession(cfg)
        }
}
