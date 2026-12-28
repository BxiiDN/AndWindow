package io.github.bxiidn.andwindow.display

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue

/**
 * RFB 3.8 client for the QEMU display on a local socket. It asks for raw pixels only: compressing
 * them would just cost both ends CPU time. Input is queued, so callers may be on the main thread.
 */
class RfbClient(input: InputStream, private val output: OutputStream, private val listener: Listener) : Closeable {
    interface Listener {
        fun onResize(framebuffer: Framebuffer)
        fun onFrame()
        fun onAudio(pcm: ByteArray, length: Int) {}
    }

    private val inp = DataInputStream(BufferedInputStream(input, 1 shl 16))
    private val outbox = LinkedBlockingQueue<ByteArray>()
    @Volatile private var closed = false
    @Volatile private var extendedKeys = false
    private lateinit var framebuffer: Framebuffer

    /** Handshake, then the receive loop until the connection ends. Blocking. */
    fun run(audio: Boolean) {
        handshake()
        val sender = Thread({ sendLoop() }, "rfb-send").apply { isDaemon = true; start() }
        try {
            // 32 bits per pixel, little endian, so the bytes in memory are R, G, B, unused.
            send(message(20) {
                put(0).put(0).put(0).put(0)
                put(32).put(24).put(0).put(1).putShort(255).putShort(255).putShort(255).put(0).put(8).put(16)
            })
            val encodings = listOfNotNull(RAW, DESKTOP_SIZE, EXT_KEY, AUDIO.takeIf { audio })
            send(message(4 + 4 * encodings.size) { put(2).put(0).putShort(encodings.size.toShort()); encodings.forEach { putInt(it) } })
            requestUpdate(incremental = false)
            while (!closed) receive()
        } catch (e: IOException) {
            if (!closed) throw e
        } finally {
            close()
            sender.interrupt()
        }
    }

    private fun handshake() {
        val version = ByteArray(12).also { inp.readFully(it) }
        if (!version.decodeToString().startsWith("RFB 003.")) throw IOException("Not an RFB server")
        output.write("RFB 003.008\n".toByteArray())
        val types = ByteArray(inp.readUnsignedByte()).also { inp.readFully(it) }
        if (types.isEmpty()) throw IOException("RFB refused: ${readText()}")
        if (1.toByte() !in types) throw IOException("RFB server wants authentication")
        output.write(1)
        if (inp.readInt() != 0) throw IOException("RFB security failed: ${readText()}")
        output.write(1) // shared
        val w = inp.readUnsignedShort()
        val h = inp.readUnsignedShort()
        inp.skipFully(16)
        readText()
        resize(w, h)
    }

    private fun receive() {
        when (val type = inp.readUnsignedByte()) {
            0 -> update()
            1 -> { inp.skipFully(3); inp.skipFully(inp.readUnsignedShort() * 6) }
            2 -> {}
            3 -> { inp.skipFully(3); inp.skipFully(length(inp.readInt())) }
            255 -> audio()
            else -> throw IOException("Unknown RFB message $type")
        }
    }

    private fun update() {
        inp.skipFully(1)
        var drawn = false
        repeat(inp.readUnsignedShort()) {
            val x = inp.readUnsignedShort()
            val y = inp.readUnsignedShort()
            val w = inp.readUnsignedShort()
            val h = inp.readUnsignedShort()
            when (val encoding = inp.readInt()) {
                RAW -> { raw(x, y, w, h); drawn = true }
                DESKTOP_SIZE -> resize(w, h)
                EXT_KEY -> extendedKeys = true
                AUDIO -> { // the server's go-ahead: 48 kHz stereo, signed 16 bit
                    send(message(10) { put(-1).put(1).putShort(2).put(3).put(2).putInt(AUDIO_RATE) })
                    send(message(4) { put(-1).put(1).putShort(0) })
                }
                else -> throw IOException("Unexpected RFB encoding $encoding")
            }
        }
        if (drawn) listener.onFrame()
        requestUpdate(incremental = true)
    }

    private var scratch = ByteArray(0)

    private fun raw(x: Int, y: Int, w: Int, h: Int) {
        if (x + w > framebuffer.width || y + h > framebuffer.height) throw IOException("RFB rectangle outside the screen")
        if (w == 0 || h == 0) return
        val rows = minOf(h, maxOf(1, CHUNK / (w * 4)))
        if (scratch.size < rows * w * 4) scratch = ByteArray(rows * w * 4)
        var done = 0
        while (done < h) {
            val n = minOf(rows, h - done)
            inp.readFully(scratch, 0, n * w * 4)
            framebuffer.write(x, y + done, w, n, scratch)
            done += n
        }
    }

    private var pcm = ByteArray(0)

    private fun audio() {
        if (inp.readUnsignedByte() != 1) throw IOException("Unknown QEMU message")
        if (inp.readUnsignedShort() != 2) return // begin and end carry nothing
        val n = length(inp.readInt())
        if (pcm.size < n) pcm = ByteArray(n)
        inp.readFully(pcm, 0, n)
        listener.onAudio(pcm, n)
    }

    private fun resize(w: Int, h: Int) {
        if (w !in 1..MAX_SIDE || h !in 1..MAX_SIDE) throw IOException("Unreasonable screen size ${w}x$h")
        framebuffer = Framebuffer(w, h)
        listener.onResize(framebuffer)
    }

    private fun requestUpdate(incremental: Boolean) = send(message(10) {
        put(3).put(if (incremental) 1 else 0).putInt(0)
        putShort(framebuffer.width.toShort()).putShort(framebuffer.height.toShort())
    })

    /** [buttons]: bit 0 left, 1 middle, 2 right, 3 wheel up, 4 wheel down. */
    fun pointer(x: Int, y: Int, buttons: Int) = send(message(6) {
        put(5).put(buttons.toByte())
        putShort(x.coerceIn(0, framebuffer.width - 1).toShort()).putShort(y.coerceIn(0, framebuffer.height - 1).toShort())
    })

    /** [scancode] is an XT scan code; keys with an E0 prefix have bit 7 set. Layout-independent. */
    fun key(scancode: Int, down: Boolean) {
        if (!extendedKeys) return
        send(message(12) { put(-1).put(0).putShort(if (down) 1 else 0).putInt(0).putInt(scancode) })
    }

    private fun send(bytes: ByteArray) { if (!closed) outbox.put(bytes) }

    private fun sendLoop() {
        try {
            while (!closed) output.write(outbox.take())
        } catch (_: IOException) {
            close()
        } catch (_: InterruptedException) {
        }
    }

    private fun readText() = ByteArray(length(inp.readInt())).also { inp.readFully(it) }.decodeToString()
    private fun length(n: Int) = if (n in 0..MAX_BLOB) n else throw IOException("Bad RFB length $n")

    override fun close() {
        closed = true
        runCatching { output.close() }
        runCatching { inp.close() }
    }

    companion object {
        const val AUDIO_RATE = 48000
        private const val RAW = 0
        private const val DESKTOP_SIZE = -223
        private const val EXT_KEY = -258
        private const val AUDIO = -259
        private const val CHUNK = 1 shl 18
        private const val MAX_SIDE = 8192
        private const val MAX_BLOB = 1 shl 24

        private fun message(size: Int, fill: ByteBuffer.() -> Unit) = ByteBuffer.allocate(size).apply(fill).array()

        private fun DataInputStream.skipFully(n: Int) {
            var left = n
            while (left > 0) {
                val k = skipBytes(left)
                if (k > 0) left -= k else { readUnsignedByte(); left-- }
            }
        }
    }
}
