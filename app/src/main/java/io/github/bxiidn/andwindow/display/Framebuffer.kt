package io.github.bxiidn.andwindow.display

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The guest screen: RGBX bytes, plus the area that changed since the renderer last looked. */
class Framebuffer(val width: Int, val height: Int) {
    val pixels: ByteBuffer = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
    private var left = 0
    private var top = 0
    private var right = width
    private var bottom = height

    @Synchronized
    fun write(x: Int, y: Int, w: Int, rows: Int, src: ByteArray) {
        for (row in 0 until rows) {
            pixels.position(((y + row) * width + x) * 4)
            pixels.put(src, row * w * 4, w * 4)
        }
        left = minOf(left, x); top = minOf(top, y)
        right = maxOf(right, x + w); bottom = maxOf(bottom, y + rows)
    }

    @Synchronized
    fun invalidate() { left = 0; top = 0; right = width; bottom = height }

    /** Runs [block] with the dirty rectangle while no writer can touch the pixels. */
    @Synchronized
    fun consume(block: (pixels: ByteBuffer, x: Int, y: Int, w: Int, h: Int) -> Unit) {
        if (right <= left || bottom <= top) return
        block(pixels, left, top, right - left, bottom - top)
        left = width; top = height; right = 0; bottom = 0
    }
}
