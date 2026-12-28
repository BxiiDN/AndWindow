package io.github.bxiidn.andwindow.display

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Something that can show a [Framebuffer]. */
interface Screen {
    var framebuffer: Framebuffer?
    val view: View
    fun refresh()
}

/** The fallback for phones whose OpenGL driver misbehaves: a bitmap drawn by the CPU. */
@SuppressLint("ViewConstructor")
class CanvasScreen(context: Context, private val viewport: Viewport, smooth: Boolean) : View(context), Screen {
    override val view get() = this
    private val paint = Paint().apply { isFilterBitmap = smooth }
    private var bitmap: Bitmap? = null
    override var framebuffer: Framebuffer? = null
        set(value) {
            field = value
            bitmap = value?.let { Bitmap.createBitmap(it.width, it.height, Bitmap.Config.ARGB_8888).apply { setHasAlpha(false) } }
            value?.invalidate()
            invalidate()
        }

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    override fun refresh() = postInvalidateOnAnimation()

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        val bmp = bitmap ?: return
        framebuffer?.consume { pixels, _, _, _, _ -> pixels.position(0); bmp.copyPixelsFromBuffer(pixels) }
        canvas.drawBitmap(bmp, null, RectF(viewport.left, viewport.top, viewport.left + bmp.width * viewport.scale, viewport.top + bmp.height * viewport.scale), paint)
    }
}
