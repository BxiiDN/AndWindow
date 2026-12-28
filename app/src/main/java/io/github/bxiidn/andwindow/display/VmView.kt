package io.github.bxiidn.andwindow.display

import android.annotation.SuppressLint
import android.content.Context
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import io.github.bxiidn.andwindow.vm.QmpClient
import io.github.bxiidn.andwindow.vm.TouchMode
import io.github.bxiidn.andwindow.vm.VmConfig

/** The guest screen plus every way to talk to it: fingers, mouse, keyboard and the on-screen keyboard. */
@SuppressLint("ViewConstructor")
class VmView(
    context: Context,
    config: VmConfig,
    private val session: DisplaySession,
    private val touch: (List<QmpClient.Contact>) -> Unit,
) : FrameLayout(context), PointerSink {
    private val viewport = Viewport()
    private val screen: Screen =
        if (config.gpuRender) GlScreen(context, viewport, config.smoothScaling) else CanvasScreen(context, viewport, config.smoothScaling)
    private val gestures = GestureMouse(viewport, this, resources.displayMetrics.density, trackpad = false)
    private var pending: Runnable? = null

    var mode: TouchMode = config.touchMode
        set(value) {
            field = value
            gestures.cancelAll()
            gestures.trackpad = value == TouchMode.TRACKPAD
        }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        addView(screen.view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        mode = config.touchMode
        session.onDirty = { screen.refresh() }
    }

    fun setFramebuffer(fb: Framebuffer?) {
        if (fb != null && (fb.width != viewport.guestW || fb.height != viewport.guestH)) {
            viewport.setGuest(fb.width, fb.height)
            gestures.centerCursor()
        }
        screen.framebuffer = fb
    }

    fun resetZoom() { viewport.reset(); screen.refresh() }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        viewport.setView(w, h)
        screen.refresh()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); requestFocus() }

    // --- pointer ---------------------------------------------------------------------------------

    override fun onInterceptTouchEvent(event: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility") // a remote screen: there is no click for a service to perform
    override fun onTouchEvent(event: MotionEvent): Boolean {
        requestFocus()
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) { mouse(event); return true }
        if (mode == TouchMode.MULTITOUCH) { multitouch(event); return true }
        val lifted = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
        val fingers = (0 until event.pointerCount).filter { it != lifted }.map { Finger(event.getPointerId(it), event.getX(it), event.getY(it)) }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> gestures.down(fingers, event.eventTime)
            MotionEvent.ACTION_MOVE -> gestures.move(fingers)
            MotionEvent.ACTION_POINTER_UP -> gestures.up(fingers.size, event.eventTime)
            MotionEvent.ACTION_UP -> gestures.up(0, event.eventTime)
            MotionEvent.ACTION_CANCEL -> gestures.cancelAll()
        }
        return true
    }

    /** Android's pointer ids are small and reused, exactly what the virtual touchscreen wants for slots. */
    private fun multitouch(event: MotionEvent) {
        val action = event.actionMasked
        val contacts = (0 until event.pointerCount).filter { event.getPointerId(it) < QmpClient.MAX_CONTACTS }.map { i ->
            val phase = when {
                action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL -> QmpClient.Phase.END
                action == MotionEvent.ACTION_POINTER_UP && i == event.actionIndex -> QmpClient.Phase.END
                action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN && i == event.actionIndex -> QmpClient.Phase.BEGIN
                else -> QmpClient.Phase.UPDATE
            }
            QmpClient.Contact(
                event.getPointerId(i), phase,
                (viewport.toGuestX(event.getX(i)) / viewport.guestW * QmpClient.AXIS_MAX).toInt(),
                (viewport.toGuestY(event.getY(i)) / viewport.guestH * QmpClient.AXIS_MAX).toInt(),
            )
        }
        touch(contacts)
    }

    private fun mouse(event: MotionEvent) {
        var buttons = 0
        if (event.buttonState and MotionEvent.BUTTON_PRIMARY != 0) buttons = buttons or GestureMouse.LEFT
        if (event.buttonState and MotionEvent.BUTTON_TERTIARY != 0) buttons = buttons or GestureMouse.MIDDLE
        if (event.buttonState and MotionEvent.BUTTON_SECONDARY != 0) buttons = buttons or GestureMouse.RIGHT
        val x = viewport.toGuestX(event.x).toInt()
        val y = viewport.toGuestY(event.y).toInt()
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
            val up = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (up != 0f) session.pointer(x, y, buttons or if (up > 0) GestureMouse.WHEEL_UP else GestureMouse.WHEEL_DOWN)
        }
        session.pointer(x, y, buttons)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_MOUSE)) return super.onGenericMotionEvent(event)
        mouse(event)
        return true
    }

    override fun pointer(x: Int, y: Int, buttons: Int) = session.pointer(x, y, buttons)
    override fun viewportChanged() = screen.refresh()
    override fun schedule(delayMs: Long, run: () -> Unit) { cancel(); pending = Runnable(run).also { postDelayed(it, delayMs) } }
    override fun cancel() { pending?.let(::removeCallbacks); pending = null }
    override fun haptic() { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }

    // --- keyboard --------------------------------------------------------------------------------

    override fun onKeyDown(keyCode: Int, event: KeyEvent) = key(keyCode, event, true) || super.onKeyDown(keyCode, event)
    override fun onKeyUp(keyCode: Int, event: KeyEvent) = key(keyCode, event, false) || super.onKeyUp(keyCode, event)

    private fun key(keyCode: Int, event: KeyEvent, down: Boolean): Boolean {
        val code = Keys.forAndroid(keyCode) ?: return false
        // An on-screen keyboard reports Shift as a flag instead of a key.
        val softShift = event.flags and KeyEvent.FLAG_SOFT_KEYBOARD != 0 && event.isShiftPressed && code != Keys.SHIFT
        if (softShift && down) session.key(Keys.SHIFT, true)
        session.key(code, down)
        if (softShift && !down) session.key(Keys.SHIFT, false)
        return true
    }

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(info: EditorInfo): InputConnection {
        // "Visible password" turns off prediction, so every letter arrives at once and only once.
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        info.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            private var composing = ""

            override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean { replace(text.toString()); composing = ""; return true }
            override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean { replace(text.toString()); composing = text.toString(); return true }
            override fun finishComposingText(): Boolean { composing = ""; return true }
            override fun deleteSurroundingText(before: Int, after: Int): Boolean {
                repeat(before) { session.chord(Keys.BACKSPACE) }
                repeat(after) { session.chord(Keys.DELETE) }
                return true
            }

            /** Some keyboards revise a word as it grows: undo what differs and type the rest. */
            private fun replace(text: String) {
                val same = composing.commonPrefixWith(text).length
                repeat(composing.length - same) { session.chord(Keys.BACKSPACE) }
                session.type(text.substring(same))
            }
        }
    }

    fun toggleKeyboard() {
        requestFocus()
        @Suppress("DEPRECATION")
        context.getSystemService(InputMethodManager::class.java).toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
    }
}
