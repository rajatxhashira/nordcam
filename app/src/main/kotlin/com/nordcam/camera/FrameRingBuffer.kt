package com.nordcam.camera

/** Small ring of the most recent preview-rate frames: the "zero shutter lag" source. */
class FrameRingBuffer(private val capacity: Int) {
    private val q = ArrayDeque<Frame>()
    @Synchronized fun push(f: Frame) { if (q.size == capacity) q.removeFirst(); q.addLast(f) }
    @Synchronized fun bestWhere(ok: (Frame) -> Boolean): Frame? = q.filter(ok).maxByOrNull { it.sharpness }
    @Synchronized fun clear() = q.clear()
}
