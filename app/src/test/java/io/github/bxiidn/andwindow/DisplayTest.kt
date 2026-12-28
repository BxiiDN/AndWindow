package io.github.bxiidn.andwindow

import io.github.bxiidn.andwindow.display.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class DisplayTest {
    private class Sink : PointerSink {
        val log = mutableListOf<String>()
        var pending: (() -> Unit)? = null
        override fun pointer(x: Int, y: Int, buttons: Int) { log += "$x,$y:$buttons" }
        override fun viewportChanged() { log += "view" }
        override fun schedule(delayMs: Long, run: () -> Unit) { pending = run }
        override fun cancel() { pending = null }
        override fun haptic() {}
    }

    // A 1280x720 guest on a 2560x1440 view: every guest pixel is two view pixels.
    private val view = Viewport().apply { setView(2560, 1440); setGuest(1280, 720) }
    private val sink = Sink()
    private fun f(x: Float, y: Float, id: Int = 0) = Finger(id, x, y)

    @Test fun directTapClicksWhereTheFingerIs() {
        val g = GestureMouse(view, sink, 1f, trackpad = false)
        g.down(listOf(f(200f, 100f)), 0); g.up(0, 50)
        assertEquals(listOf("100,50:0", "100,50:1", "100,50:0"), sink.log)
    }

    @Test fun directDragHoldsTheButton() {
        val g = GestureMouse(view, sink, 1f, trackpad = false)
        g.down(listOf(f(200f, 100f)), 0); g.move(listOf(f(203f, 100f))); assertEquals(1, sink.log.size)
        g.move(listOf(f(240f, 100f))); g.up(0, 90)
        assertEquals(listOf("100,50:0", "100,50:1", "120,50:1", "120,50:0"), sink.log)
        assertNull("no long press after moving", sink.pending)
    }

    @Test fun holdingRightClicksOnce() {
        val g = GestureMouse(view, sink, 1f, trackpad = false)
        g.down(listOf(f(200f, 100f)), 0); sink.pending!!(); g.up(0, 900)
        assertEquals(listOf("100,50:0", "100,50:4", "100,50:0"), sink.log)
    }

    @Test fun twoFingersScrollOrZoom() {
        val g = GestureMouse(view, sink, 1f, trackpad = false)
        g.down(listOf(f(200f, 200f)), 0); g.down(listOf(f(200f, 200f), f(300f, 200f, 1)), 10)
        g.move(listOf(f(200f, 250f), f(300f, 250f, 1))); g.up(1, 90); g.up(0, 95)
        assertEquals("two notches up and no click", listOf("100,100:0", "100,100:8", "100,100:0", "100,100:8", "100,100:0"), sink.log)
        sink.log.clear()
        g.down(listOf(f(1200f, 700f)), 200); g.down(listOf(f(1200f, 700f), f(1300f, 700f, 1)), 210)
        g.move(listOf(f(1150f, 700f), f(1350f, 700f, 1))); g.up(1, 290); g.up(0, 295)
        assertTrue(view.zoom > 1.2f); assertFalse(sink.log.any { it.endsWith(":4") || it.endsWith(":1") })
    }

    @Test fun trackpadMovesRelatively() {
        val g = GestureMouse(view, sink, 1f, trackpad = true); g.centerCursor()
        g.down(listOf(f(10f, 10f)), 0); g.move(listOf(f(110f, 10f))); g.up(0, 100)
        assertEquals(710f, g.cursorX, .01f); assertTrue(sink.log.all { !it.endsWith(":1") })
        sink.log.clear()
        g.down(listOf(f(10f, 10f)), 500); g.up(0, 550) // tap ...
        g.down(listOf(f(10f, 10f)), 650); g.move(listOf(f(30f, 10f))); g.up(0, 900) // ... and drag
        assertEquals(listOf("710,360:1", "710,360:0", "710,360:1", "724,360:1", "724,360:0"), sink.log.filter { it != "view" })
    }

    @Test fun twoFingerTapRightClicks() {
        val g = GestureMouse(view, sink, 1f, trackpad = true); g.centerCursor()
        g.down(listOf(f(10f, 10f)), 0); g.down(listOf(f(10f, 10f), f(90f, 10f, 1)), 10); g.up(1, 60); g.up(0, 70)
        assertEquals(listOf("640,360:4", "640,360:0"), sink.log)
    }

    @Test fun viewportLetterboxesAndNeverLosesThePicture() {
        val v = Viewport().apply { setView(2400, 1080); setGuest(1280, 720) }
        assertEquals(240f, v.left, .01f); assertEquals(0f, v.toGuestX(0f), 0f); assertEquals(1279f, v.toGuestX(2400f), 0f)
        v.zoomBy(3f, 1200f, 540f); v.panBy(1e6f, -1e6f)
        assertEquals(0f, v.left, .01f); assertEquals(1080f, v.top + 720 * v.scale, .5f)
    }

    @Test fun keysCoverTheUsKeyboard() {
        val all = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 !@#$%^&*()_+-=[]{};:'\"\\|,.<>/?`~\n\t"
        for (c in all) assertNotNull("$c", Keys.forChar(c))
        assertEquals(0x1e to false, Keys.forChar('a')); assertEquals(0x03 to true, Keys.forChar('@')); assertEquals(0x2b to true, Keys.forChar('|'))
        assertEquals(0x29 to true, Keys.forChar('~')); assertNull(Keys.forChar('é'))
        assertEquals("every character has its own key", all.length, all.map { Keys.forChar(it) }.distinct().size)
    }

    private fun server(body: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { out ->
        DataOutputStream(out).apply {
            writeBytes("RFB 003.008\n"); writeByte(1); writeByte(1); writeInt(0)
            writeShort(4); writeShort(3); write(ByteArray(16)); writeInt(4); writeBytes("QEMU")
            body()
        }
    }.toByteArray()

    private class Frames : RfbClient.Listener {
        val sizes = mutableListOf<Framebuffer>(); var frames = 0; var audio = 0
        override fun onResize(framebuffer: Framebuffer) { sizes += framebuffer }
        override fun onFrame() { frames++ }
        override fun onAudio(pcm: ByteArray, length: Int) { audio += length }
    }

    private fun DataOutputStream.rect(x: Int, y: Int, w: Int, h: Int, encoding: Int) { writeShort(x); writeShort(y); writeShort(w); writeShort(h); writeInt(encoding) }
    private fun DataOutputStream.update(rects: Int) { writeByte(0); writeByte(0); writeShort(rects) }

    private fun play(bytes: ByteArray, listener: Frames): Throwable? =
        runCatching { RfbClient(ByteArrayInputStream(bytes), ByteArrayOutputStream(), listener).run(audio = true) }.exceptionOrNull()

    @Test fun rfbDrawsResizesAndPlays() {
        val l = Frames()
        val end = play(server {
            update(2); rect(0, 0, 4, 3, -258); rect(1, 1, 2, 2, 0); write(ByteArray(16) { (it + 1).toByte() })
            writeByte(2) // bell
            writeByte(255); writeByte(1); writeShort(2); writeInt(6); write(ByteArray(6))
            update(1); rect(0, 0, 8, 6, -223)
        }, l)
        assertTrue("the stream just ends", end is java.io.EOFException)
        assertEquals(1, l.frames); assertEquals(6, l.audio); assertEquals(listOf(4 to 3, 8 to 6), l.sizes.map { it.width to it.height })
        assertEquals(1, l.sizes[0].pixels.get((1 * 4 + 1) * 4).toInt()); assertEquals(16, l.sizes[0].pixels.get((2 * 4 + 2) * 4 + 3).toInt())
    }

    @Test fun rfbRejectsNonsense() {
        assertEquals("RFB rectangle outside the screen", play(server { update(1); rect(3, 0, 4, 3, 0) }, Frames())!!.message)
        assertEquals("Unexpected RFB encoding 7", play(server { update(1); rect(0, 0, 1, 1, 7) }, Frames())!!.message)
        assertTrue(play(server { update(1); rect(0, 0, 60000, 60000, -223) }, Frames()) is IOException)
        assertTrue(play(server { writeByte(3); write(ByteArray(3)); writeInt(-5) }, Frames()) is IOException)
        assertEquals("Not an RFB server", play("HTTP/1.1 400 Bad".toByteArray(), Frames())!!.message)
    }

    @Test fun framebufferTracksWhatChanged() {
        val fb = Framebuffer(10, 10)
        fun dirty(): List<Int>? { var r: List<Int>? = null; fb.consume { _, x, y, w, h -> r = listOf(x, y, w, h) }; return r }
        assertEquals(listOf(0, 0, 10, 10), dirty()); assertNull(dirty())
        fb.write(2, 3, 1, 1, ByteArray(4)); fb.write(6, 5, 2, 2, ByteArray(16))
        assertEquals(listOf(2, 3, 6, 4), dirty())
    }
}
