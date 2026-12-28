package io.github.bxiidn.andwindow.display

import android.view.KeyEvent

/** PC (set 1) scan codes. Extended keys, the ones with an E0 prefix, have bit 7 set. */
object Keys {
    const val ESC = 0x01; const val BACKSPACE = 0x0e; const val TAB = 0x0f; const val ENTER = 0x1c
    const val CTRL = 0x1d; const val SHIFT = 0x2a; const val ALT = 0x38; const val SPACE = 0x39
    const val DELETE = 0xd3; const val WIN = 0xdb; const val UP = 0xc8; const val DOWN = 0xd0
    const val LEFT = 0xcb; const val RIGHT = 0xcd; const val F1 = 0x3b; const val F4 = 0x3e; const val F5 = 0x3f

    private const val ROW1 = "1234567890-="
    private const val ROW1_SHIFT = "!@#$%^&*()_+"
    private const val ROW2 = "qwertyuiop[]"
    private const val ROW2_SHIFT = "QWERTYUIOP{}"
    private const val ROW3 = "asdfghjkl;'`"
    private const val ROW3_SHIFT = "ASDFGHJKL:\"~"
    private const val ROW4 = "\\zxcvbnm,./"
    private const val ROW4_SHIFT = "|ZXCVBNM<>?"

    /** Scan code and whether Shift is needed on a US layout; null if the character is not on it. */
    fun forChar(c: Char): Pair<Int, Boolean>? {
        when (c) {
            ' ' -> return SPACE to false
            '\n' -> return ENTER to false
            '\t' -> return TAB to false
        }
        for ((plain, shifted, base) in listOf(
            Triple(ROW1, ROW1_SHIFT, 0x02), Triple(ROW2, ROW2_SHIFT, 0x10),
            Triple(ROW3, ROW3_SHIFT, 0x1e), Triple(ROW4, ROW4_SHIFT, 0x2b),
        )) {
            plain.indexOf(c).let { if (it >= 0) return base + it to false }
            shifted.indexOf(c).let { if (it >= 0) return base + it to true }
        }
        return null
    }

    fun forAndroid(keyCode: Int): Int? = when (keyCode) {
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> forChar('a' + (keyCode - KeyEvent.KEYCODE_A))!!.first
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> forChar('0' + (keyCode - KeyEvent.KEYCODE_0))!!.first
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F10 -> F1 + (keyCode - KeyEvent.KEYCODE_F1)
        KeyEvent.KEYCODE_F11 -> 0x57
        KeyEvent.KEYCODE_F12 -> 0x58
        KeyEvent.KEYCODE_ENTER -> ENTER
        KeyEvent.KEYCODE_NUMPAD_ENTER -> 0x9c
        KeyEvent.KEYCODE_ESCAPE -> ESC
        KeyEvent.KEYCODE_DEL -> BACKSPACE
        KeyEvent.KEYCODE_FORWARD_DEL -> DELETE
        KeyEvent.KEYCODE_TAB -> TAB
        KeyEvent.KEYCODE_SPACE -> SPACE
        KeyEvent.KEYCODE_SHIFT_LEFT -> SHIFT
        KeyEvent.KEYCODE_SHIFT_RIGHT -> 0x36
        KeyEvent.KEYCODE_CTRL_LEFT -> CTRL
        KeyEvent.KEYCODE_CTRL_RIGHT -> 0x9d
        KeyEvent.KEYCODE_ALT_LEFT -> ALT
        KeyEvent.KEYCODE_ALT_RIGHT -> 0xb8
        KeyEvent.KEYCODE_META_LEFT -> WIN
        KeyEvent.KEYCODE_META_RIGHT -> 0xdc
        KeyEvent.KEYCODE_MENU -> 0xdd
        KeyEvent.KEYCODE_CAPS_LOCK -> 0x3a
        KeyEvent.KEYCODE_DPAD_UP -> UP
        KeyEvent.KEYCODE_DPAD_DOWN -> DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> RIGHT
        KeyEvent.KEYCODE_MOVE_HOME -> 0xc7
        KeyEvent.KEYCODE_MOVE_END -> 0xcf
        KeyEvent.KEYCODE_PAGE_UP -> 0xc9
        KeyEvent.KEYCODE_PAGE_DOWN -> 0xd1
        KeyEvent.KEYCODE_INSERT -> 0xd2
        KeyEvent.KEYCODE_MINUS -> 0x0c
        KeyEvent.KEYCODE_EQUALS -> 0x0d
        KeyEvent.KEYCODE_LEFT_BRACKET -> 0x1a
        KeyEvent.KEYCODE_RIGHT_BRACKET -> 0x1b
        KeyEvent.KEYCODE_BACKSLASH -> 0x2b
        KeyEvent.KEYCODE_SEMICOLON -> 0x27
        KeyEvent.KEYCODE_APOSTROPHE -> 0x28
        KeyEvent.KEYCODE_GRAVE -> 0x29
        KeyEvent.KEYCODE_COMMA -> 0x33
        KeyEvent.KEYCODE_PERIOD -> 0x34
        KeyEvent.KEYCODE_SLASH -> 0x35
        else -> null
    }
}
