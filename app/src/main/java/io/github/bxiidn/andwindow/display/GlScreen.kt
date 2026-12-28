package io.github.bxiidn.andwindow.display

import android.content.Context
import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Draws the guest screen on the phone's GPU: only what changed is uploaded, scaling costs nothing. */
class GlScreen(context: Context, private val viewport: Viewport, private val smooth: Boolean) :
    GLSurfaceView(context), GLSurfaceView.Renderer, Screen {
    @Volatile override var framebuffer: Framebuffer? = null
        set(value) { field = value; requestRender() }
    override val view get() = this
    private var program = 0
    private var texture = 0
    private var uploaded: Framebuffer? = null
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        setEGLContextClientVersion(3)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    override fun refresh() = requestRender()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = glCreateProgram()
        for ((type, source) in listOf(GL_VERTEX_SHADER to VERTEX, GL_FRAGMENT_SHADER to FRAGMENT)) {
            val shader = glCreateShader(type)
            glShaderSource(shader, source)
            glCompileShader(shader)
            glAttachShader(program, shader)
            glDeleteShader(shader)
        }
        glLinkProgram(program)
        val id = IntArray(1)
        glGenTextures(1, id, 0)
        texture = id[0]
        glBindTexture(GL_TEXTURE_2D, texture)
        val filter = if (smooth) GL_LINEAR else GL_NEAREST
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        uploaded = null
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) = glViewport(0, 0, width, height)

    override fun onDrawFrame(gl: GL10?) {
        glClearColor(0f, 0f, 0f, 1f)
        glClear(GL_COLOR_BUFFER_BIT)
        val fb = framebuffer ?: return
        glBindTexture(GL_TEXTURE_2D, texture)
        if (uploaded !== fb) {
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, fb.width, fb.height, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
            fb.invalidate()
            uploaded = fb
        }
        fb.consume { pixels, x, y, w, h ->
            glPixelStorei(GL_UNPACK_ROW_LENGTH, fb.width)
            pixels.position((y * fb.width + x) * 4)
            glTexSubImage2D(GL_TEXTURE_2D, 0, x, y, w, h, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
        }
        // The viewport is in view pixels with y down; clip space runs from -1 to 1 with y up.
        val left = viewport.left / viewport.viewW * 2 - 1
        val right = (viewport.left + fb.width * viewport.scale) / viewport.viewW * 2 - 1
        val top = 1 - viewport.top / viewport.viewH * 2
        val bottom = 1 - (viewport.top + fb.height * viewport.scale) / viewport.viewH * 2
        quad.position(0)
        quad.put(floatArrayOf(left, top, 0f, 0f, left, bottom, 0f, 1f, right, top, 1f, 0f, right, bottom, 1f, 1f))
        glUseProgram(program)
        for (attribute in 0..1) {
            quad.position(attribute * 2)
            glEnableVertexAttribArray(attribute)
            glVertexAttribPointer(attribute, 2, GL_FLOAT, false, 16, quad)
        }
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    private companion object {
        const val VERTEX = """#version 300 es
layout(location = 0) in vec2 position;
layout(location = 1) in vec2 coord;
out vec2 uv;
void main() { gl_Position = vec4(position, 0.0, 1.0); uv = coord; }"""
        const val FRAGMENT = """#version 300 es
precision highp float; // mediump cannot address every column of a screen wider than 1024
in vec2 uv;
uniform sampler2D screen;
out vec4 color;
void main() { color = vec4(texture(screen, uv).rgb, 1.0); }"""
    }
}
