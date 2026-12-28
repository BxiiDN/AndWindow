package io.github.bxiidn.andwindow.display

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Where the guest screen sits on the phone: fitted, then zoomed and panned by the user. */
class Viewport {
    var viewW = 1; private set
    var viewH = 1; private set
    var guestW = 1; private set
    var guestH = 1; private set
    var zoom = 1f; private set
    var left = 0f; private set
    var top = 0f; private set
    val scale get() = fit * zoom
    private val fit get() = min(viewW / guestW.toFloat(), viewH / guestH.toFloat())

    fun setView(w: Int, h: Int) { viewW = max(1, w); viewH = max(1, h); reset() }
    fun setGuest(w: Int, h: Int) { guestW = max(1, w); guestH = max(1, h); reset() }
    fun reset() { zoom = 1f; left = 0f; top = 0f; clamp() }

    fun toGuestX(x: Float) = ((x - left) / scale).coerceIn(0f, guestW - 1f)
    fun toGuestY(y: Float) = ((y - top) / scale).coerceIn(0f, guestH - 1f)

    fun zoomBy(factor: Float, fx: Float, fy: Float) {
        val gx = (fx - left) / scale
        val gy = (fy - top) / scale
        zoom = (zoom * factor).coerceIn(1f, 6f)
        left = fx - gx * scale
        top = fy - gy * scale
        clamp()
    }

    fun panBy(dx: Float, dy: Float) { left += dx; top += dy; clamp() }

    /** Keep a guest point on screen, so the cursor never leaves the view while zoomed in. */
    fun reveal(gx: Float, gy: Float) {
        val x = left + gx * scale
        val y = top + gy * scale
        panBy(if (x < 0) -x else if (x > viewW) viewW - x else 0f, if (y < 0) -y else if (y > viewH) viewH - y else 0f)
    }

    private fun clamp() {
        val w = guestW * scale
        val h = guestH * scale
        left = if (w <= viewW) (viewW - w) / 2 else left.coerceIn(viewW - w, 0f)
        top = if (h <= viewH) (viewH - h) / 2 else top.coerceIn(viewH - h, 0f)
    }
}

/** What gestures turn into. */
interface PointerSink {
    fun pointer(x: Int, y: Int, buttons: Int)
    fun viewportChanged()
    /** Call [run] after [delayMs] unless [cancel] comes first. */
    fun schedule(delayMs: Long, run: () -> Unit)
    fun cancel()
    fun haptic()
}

data class Finger(val id: Int, val x: Float, val y: Float)

/**
 * Turns fingers into a mouse, without touching the Android framework so it can be unit tested.
 *
 * Direct: the pointer is where the finger is. Tap clicks, holding right-clicks, dragging drags.
 * Trackpad: the screen is a laptop trackpad. Tap clicks, two-finger tap right-clicks, and a tap
 * followed by a drag holds the button. In both, two fingers scroll and a pinch zooms the view.
 */
class GestureMouse(private val view: Viewport, private val sink: PointerSink, density: Float, var trackpad: Boolean) {
    private val slop = 10 * density
    private val scrollStep = 22 * density
    private enum class State { IDLE, PENDING, DRAG, HELD, TWO, DONE }
    private var state = State.IDLE
    private var startX = 0f; private var startY = 0f
    private var lastX = 0f; private var lastY = 0f
    private var lastSpan = 0f; private var startSpan = 0f
    private var scrolled = 0f
    private var twoMoved = false; private var pinching = false
    private var lastTapAt = Long.MIN_VALUE / 2
    private var tapDrag = false
    var cursorX = 0f; private set
    var cursorY = 0f; private set

    fun centerCursor() { cursorX = view.guestW / 2f; cursorY = view.guestH / 2f }

    fun down(fingers: List<Finger>, time: Long) {
        if (fingers.size == 1) {
            val f = fingers[0]
            state = State.PENDING
            startX = f.x; startY = f.y; lastX = f.x; lastY = f.y
            tapDrag = trackpad && time - lastTapAt < DOUBLE_TAP_MS
            if (!trackpad) { moveTo(f.x, f.y); send(0) }
            sink.schedule(LONG_PRESS_MS) { longPress() }
        } else if (fingers.size == 2 && state != State.DONE) {
            sink.cancel()
            if (state == State.DRAG) send(0)
            state = State.TWO
            twoMoved = false; pinching = false; scrolled = 0f
            startX = midX(fingers); startY = midY(fingers); lastX = startX; lastY = startY
            startSpan = span(fingers); lastSpan = startSpan
        }
    }

    fun move(fingers: List<Finger>) {
        when (state) {
            State.PENDING -> {
                val f = fingers[0]
                if (hypot(f.x - startX, f.y - startY) < slop) return
                sink.cancel()
                state = State.DRAG
                if (!trackpad || tapDrag) send(LEFT)
                drag(f)
            }
            State.DRAG -> drag(fingers[0])
            State.TWO -> if (fingers.size >= 2) two(fingers)
            else -> {}
        }
    }

    /** [remaining] fingers are still down. */
    fun up(remaining: Int, time: Long) {
        sink.cancel()
        when (state) {
            State.PENDING -> { click(LEFT); lastTapAt = time; state = State.IDLE }
            State.DRAG -> { send(0); state = State.IDLE }
            State.TWO -> {
                if (!twoMoved) { if (!trackpad) moveTo(startX, startY); click(RIGHT) }
                state = State.DONE
            }
            else -> {}
        }
        if (remaining == 0) state = State.IDLE
    }

    fun cancelAll() { sink.cancel(); if (state == State.DRAG) send(0); state = State.IDLE }

    private fun longPress() {
        if (state != State.PENDING) return
        state = State.HELD
        sink.haptic()
        click(RIGHT)
    }

    private fun drag(f: Finger) {
        if (trackpad) {
            cursorX = (cursorX + (f.x - lastX) / view.scale * TRACKPAD_GAIN).coerceIn(0f, view.guestW - 1f)
            cursorY = (cursorY + (f.y - lastY) / view.scale * TRACKPAD_GAIN).coerceIn(0f, view.guestH - 1f)
            view.reveal(cursorX, cursorY)
            sink.viewportChanged()
        } else moveTo(f.x, f.y)
        lastX = f.x; lastY = f.y
        send(if (!trackpad || tapDrag) LEFT else 0)
    }

    private fun two(fingers: List<Finger>) {
        val x = midX(fingers); val y = midY(fingers); val span = span(fingers)
        if (!twoMoved) {
            pinching = abs(span - startSpan) > slop * 2
            if (!pinching && hypot(x - startX, y - startY) < slop) return
            twoMoved = true
        }
        if (pinching) {
            if (lastSpan > 1) view.zoomBy(span / lastSpan, x, y)
            view.panBy(x - lastX, y - lastY)
            sink.viewportChanged()
        } else {
            scrolled += y - lastY
            while (abs(scrolled) >= scrollStep) {
                click(if (scrolled > 0) WHEEL_UP else WHEEL_DOWN)
                scrolled -= if (scrolled > 0) scrollStep else -scrollStep
            }
        }
        lastX = x; lastY = y; lastSpan = span
    }

    private fun moveTo(x: Float, y: Float) { cursorX = view.toGuestX(x); cursorY = view.toGuestY(y) }
    private fun click(button: Int) { send(button); send(0) }
    private fun send(buttons: Int) = sink.pointer(cursorX.toInt(), cursorY.toInt(), buttons)
    private fun midX(f: List<Finger>) = (f[0].x + f[1].x) / 2
    private fun midY(f: List<Finger>) = (f[0].y + f[1].y) / 2
    private fun span(f: List<Finger>) = hypot(f[0].x - f[1].x, f[0].y - f[1].y)

    companion object {
        const val LEFT = 1; const val MIDDLE = 2; const val RIGHT = 4; const val WHEEL_UP = 8; const val WHEEL_DOWN = 16
        const val LONG_PRESS_MS = 450L
        const val DOUBLE_TAP_MS = 280L
        private const val TRACKPAD_GAIN = 1.4f
    }
}
