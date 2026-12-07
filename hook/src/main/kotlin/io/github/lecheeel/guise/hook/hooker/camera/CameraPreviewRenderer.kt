package io.github.lecheeel.guise.hook.hooker.camera

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES20.*
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.util.Pair
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer
import java.util.function.Function

/** The camera writes to input. The renderer is the sole producer for the app's window. */
internal class CameraPreviewRenderer(
    private val window: Surface,
    width: Int,
    height: Int,
    private val frame: AtomicReference<Function<Long, Pair<Bitmap, Boolean>?>?>,
    private val onOutput: AtomicReference<Consumer<String>?>,
) : AutoCloseable {
    private class Program(val id: Int) {
        val position = glGetAttribLocation(id, "position")
        val coordinate = glGetAttribLocation(id, "coordinate")
        val transform = glGetUniformLocation(id, "transform")
    }

    private val texture = SurfaceTexture(false).apply { setDefaultBufferSize(width, height) }
    val input = Surface(texture)
    private val thread = HandlerThread("Guise camera preview").apply { start() }
    private val handler = Handler(thread.looper)
    private val closed = AtomicBoolean()
    private var display = EGL14.EGL_NO_DISPLAY
    private var context = EGL14.EGL_NO_CONTEXT
    private var target = EGL14.EGL_NO_SURFACE
    private var real = 0
    private var synthetic = 0
    private lateinit var realProgram: Program
    private lateinit var syntheticProgram: Program
    private var uploaded: Bitmap? = null
    private var textureWidth = 0
    private var textureHeight = 0
    private val transform = FloatArray(16)
    private val size = IntArray(2)
    private var lastTimestamp = Long.MIN_VALUE
    private val vertices = ByteBuffer.allocateDirect(16 * Float.SIZE_BYTES)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)) }

    fun start() {
        val setup = FutureTask { setup() }
        check(handler.post(setup))
        setup.get(2, TimeUnit.SECONDS)
    }

    private fun setup() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY && EGL14.eglInitialize(display, null, 0, null, 0))
        val config = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val attributes = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, attributes, 0, config, 0, 1, count, 0) && count[0] > 0)
        context = EGL14.eglCreateContext(display, config[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT)
        target = EGL14.eglCreateWindowSurface(display, config[0], window, intArrayOf(EGL14.EGL_NONE), 0)
        check(target != EGL14.EGL_NO_SURFACE) { "Camera preview window: EGL error ${EGL14.eglGetError()}" }
        check(EGL14.eglMakeCurrent(display, target, target, context))
        EGL14.eglSwapInterval(display, 0)
        real = newTexture()
        texture.attachToGLContext(real)
        configureTexture(GL_TEXTURE_EXTERNAL_OES, real)
        synthetic = newTexture()
        configureTexture(GL_TEXTURE_2D, synthetic)
        realProgram = program(REAL_FRAGMENT)
        syntheticProgram = program(SYNTHETIC_FRAGMENT)
        texture.setOnFrameAvailableListener({
            try {
                draw()
            } catch (_: RuntimeException) {
                onOutput.get()?.accept("preview_error")
            }
        }, handler)
    }

    private fun draw() {
        texture.updateTexImage()
        val timestamp = texture.timestamp
        if (timestamp == lastTimestamp) return
        lastTimestamp = timestamp
        EGL14.eglQuerySurface(display, target, EGL14.EGL_WIDTH, size, 0)
        EGL14.eglQuerySurface(display, target, EGL14.EGL_HEIGHT, size, 1)
        val width = size[0]
        val height = size[1]
        if (width <= 0 || height <= 0) return
        val replacement = frame.get()?.apply(timestamp)
        glViewport(0, 0, width, height)
        if (replacement != null) {
            val bitmap = replacement.first
            if (!replacement.second) {
                val scale = maxOf(width.toDouble() / bitmap.width, height.toDouble() / bitmap.height)
                val contentWidth = kotlin.math.ceil(bitmap.width * scale).toInt()
                val contentHeight = kotlin.math.ceil(bitmap.height * scale).toInt()
                glViewport((width - contentWidth) / 2, (height - contentHeight) / 2, contentWidth, contentHeight)
            }
            glBindTexture(GL_TEXTURE_2D, synthetic)
            if (bitmap !== uploaded) {
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, if (replacement.second) GL_NEAREST else GL_LINEAR)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, if (replacement.second) GL_NEAREST else GL_LINEAR)
                if (textureWidth == bitmap.width && textureHeight == bitmap.height) {
                    GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, bitmap)
                } else {
                    GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0)
                    textureWidth = bitmap.width
                    textureHeight = bitmap.height
                }
                uploaded = bitmap
            }
            drawQuad(syntheticProgram)
        } else {
            uploaded = null
            texture.getTransformMatrix(transform)
            glBindTexture(GL_TEXTURE_EXTERNAL_OES, real)
            glUseProgram(realProgram.id)
            glUniformMatrix4fv(realProgram.transform, 1, false, transform, 0)
            drawQuad(realProgram)
        }
        EGLExt.eglPresentationTimeANDROID(display, target, timestamp)
        check(EGL14.eglSwapBuffers(display, target))
        onOutput.get()?.accept(if (replacement != null) "preview_synthetic" else "preview_live")
    }

    private fun drawQuad(program: Program) {
        glUseProgram(program.id)
        val position = program.position
        val coordinate = program.coordinate
        glEnableVertexAttribArray(position)
        glEnableVertexAttribArray(coordinate)
        glVertexAttribPointer(position, 2, GL_FLOAT, false, 16, vertices.position(0))
        glVertexAttribPointer(coordinate, 2, GL_FLOAT, false, 16, vertices.position(2))
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun newTexture(): Int {
        val id = IntArray(1)
        glGenTextures(1, id, 0)
        return id[0]
    }

    private fun configureTexture(type: Int, id: Int) {
        glBindTexture(type, id)
        glTexParameteri(type, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(type, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(type, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(type, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    }

    private fun program(fragment: String): Program {
        val vertex = compileShader(GL_VERTEX_SHADER, VERTEX)
        val pixel = compileShader(GL_FRAGMENT_SHADER, fragment)
        val program = glCreateProgram()
        glAttachShader(program, vertex)
        glAttachShader(program, pixel)
        glLinkProgram(program)
        glDeleteShader(vertex)
        glDeleteShader(pixel)
        val status = IntArray(1)
        glGetProgramiv(program, GL_LINK_STATUS, status, 0)
        check(status[0] == GL_TRUE) { glGetProgramInfoLog(program) }
        return Program(program)
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = glCreateShader(type)
        glShaderSource(shader, source)
        glCompileShader(shader)
        val status = IntArray(1)
        glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0)
        check(status[0] == GL_TRUE) { glGetShaderInfoLog(shader) }
        return shader
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        frame.set(null)
        onOutput.set(null)
        handler.post {
            texture.setOnFrameAvailableListener(null)
            texture.release()
            input.release()
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (target != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, target)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
            EGL14.eglReleaseThread()
            thread.quit()
        }
    }

    private companion object {
        const val VERTEX = """
            attribute vec4 position;
            attribute vec2 coordinate;
            varying vec2 uv;
            void main() { gl_Position = position; uv = coordinate; }
        """
        const val REAL_FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES image;
            uniform mat4 transform;
            varying vec2 uv;
            void main() { gl_FragColor = texture2D(image, (transform * vec4(uv, 0.0, 1.0)).xy); }
        """
        const val SYNTHETIC_FRAGMENT = """
            precision mediump float;
            uniform sampler2D image;
            varying vec2 uv;
            void main() { gl_FragColor = texture2D(image, vec2(uv.x, 1.0 - uv.y)); }
        """
    }
}
