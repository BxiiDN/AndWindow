package io.github.bxiidn.andwindow.display

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import io.github.bxiidn.andwindow.vm.VmEngine
import java.io.IOException
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The connection between the VM screen and QEMU, for as long as that screen is open. */
class DisplaySession(private val engine: VmEngine) : RfbClient.Listener {
    private val frames = MutableStateFlow<Framebuffer?>(null)
    val framebuffer: StateFlow<Framebuffer?> = frames.asStateFlow()
    @Volatile var onDirty: () -> Unit = {}
    @Volatile private var client: RfbClient? = null
    @Volatile private var closed = false
    private var track: AudioTrack? = null

    fun open() = thread(name = "display", isDaemon = true) {
        while (!closed) {
            // The VM may still be coming up, or restarting its display.
            if (!engine.state.value.alive) { Thread.sleep(200); continue }
            try {
                val socket = engine.connectDisplay()
                RfbClient(socket.inputStream, socket.outputStream, this).also { client = it }.run(engine.active?.audio == true)
            } catch (e: IOException) {
                if (!closed && engine.state.value.alive) Log.w("AndWindow", "display", e)
            }
            client = null
            if (!closed) Thread.sleep(300)
        }
        track?.release()
    }

    fun pointer(x: Int, y: Int, buttons: Int) { client?.pointer(x, y, buttons) }
    fun key(scancode: Int, down: Boolean) { client?.key(scancode, down) }

    /** Press all in order, release in reverse: `chord(CTRL, ALT, DELETE)`. */
    fun chord(vararg codes: Int) {
        codes.forEach { key(it, true) }
        codes.reversed().forEach { key(it, false) }
    }

    fun type(text: CharSequence) {
        for (c in text) {
            val (code, shift) = Keys.forChar(c) ?: continue
            if (shift) chord(Keys.SHIFT, code) else chord(code)
        }
    }

    /** Slow enough for a keyboard whose buffer holds sixteen events and a guest that empties it when it has time. */
    fun typeSlowly(text: String) = thread(name = "typing", isDaemon = true) {
        for (c in text) { if (closed) return@thread; type(c.toString()); Thread.sleep(150) }
    }

    override fun onResize(framebuffer: Framebuffer) { frames.value = framebuffer }
    override fun onFrame() = onDirty()

    override fun onAudio(pcm: ByteArray, length: Int) {
        val out = track ?: AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RfbClient.AUDIO_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(RfbClient.AUDIO_RATE * 4 / 5) // 200 ms
            .build().also { track = it; it.play() }
        // Never wait for the speaker: the same thread carries the picture.
        out.write(pcm, 0, length, AudioTrack.WRITE_NON_BLOCKING)
    }

    fun close() { closed = true; client?.close() }
}
