package com.reyt.vrboxcamera

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.Surface
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.core.content.ContextCompat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * One CameraX preview surface rendered twice by OpenGL ES.
 * Each half of the display receives the same camera frame, clipped to a VR lens circle.
 */
class StereoPreviewView(context: Context) : GLSurfaceView(context), GLSurfaceView.Renderer {
    @Volatile private var pendingRequest: SurfaceRequest? = null
    private var cameraSurface: Surface? = null
    private var cameraTexture: SurfaceTexture? = null
    private var textureId = 0
    private var program = 0
    private var positionHandle = 0
    private var texCoordHandle = 0
    private var matrixHandle = 0
    private var cropHandle = 0
    private var aspectHandle = 0
    private var rotationHandle = 0
    private var fitHandle = 0
    @Volatile private var rotationDegrees = 0
    private var viewWidth = 1
    private var viewHeight = 1
    private var bufferWidth = 1
    private var bufferHeight = 1
    private val textureMatrix = FloatArray(16)
    private val vertices: FloatBuffer = ByteBuffer.allocateDirect(20 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(
                -1f, -1f, 0f, 0f, 1f,
                 1f, -1f, 0f, 1f, 1f,
                -1f,  1f, 0f, 0f, 0f,
                 1f,  1f, 0f, 1f, 0f
            ))
            position(0)
        }

    init {
        setEGLContextClientVersion(2)
        setRenderer(this)
        // Render only when CameraX delivers a new frame; avoids wasting GPU time
        // continuously redrawing an unchanged camera texture.
        renderMode = RENDERMODE_WHEN_DIRTY
        preserveEGLContextOnPause = true
    }

    val surfaceProvider: Preview.SurfaceProvider = Preview.SurfaceProvider { request ->
        pendingRequest = request
        queueEvent { attachPendingSurface() }
    }

    // Supplies the same OpenGL texture surface directly to Camera2 for hidden vendor IDs.
    fun camera2Surface(callback: (Surface) -> Unit) {
        queueEvent {
            val st = cameraTexture ?: return@queueEvent
            try {
                bufferWidth = 1280
                bufferHeight = 720
                rotationDegrees = 90
                st.setDefaultBufferSize(bufferWidth, bufferHeight)
                cameraSurface?.release()
                val surface = Surface(st)
                cameraSurface = surface
                callback(surface)
            } catch (_: Exception) {}
        }
    }

    fun releaseCamera2Surface() {
        queueEvent {
            try { cameraSurface?.release() } catch (_: Exception) {}
            cameraSurface = null
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
        texCoordHandle = GLES20.glGetAttribLocation(program, "aTexCoord")
        matrixHandle = GLES20.glGetUniformLocation(program, "uTexMatrix")
        cropHandle = GLES20.glGetUniformLocation(program, "uCrop")
        aspectHandle = GLES20.glGetUniformLocation(program, "uAspect")
        rotationHandle = GLES20.glGetUniformLocation(program, "uRotation")
        fitHandle = GLES20.glGetUniformLocation(program, "uFit")

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        cameraTexture = SurfaceTexture(textureId).apply {
            setOnFrameAvailableListener { requestRender() }
        }
        attachPendingSurface()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewWidth, viewHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        val st = cameraTexture
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (st == null) return
        try {
            st.updateTexImage()
            st.getTransformMatrix(textureMatrix)
        } catch (_: RuntimeException) {
            return
        }

        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glUniformMatrix4fv(matrixHandle, 1, false, textureMatrix, 0)

        val targetAspect = (viewWidth / 2f) / viewHeight
        // The camera frame is rotated 90 degrees for the phone's portrait sensor orientation.
        val rotated = rotationDegrees % 180 != 0
        val sourceAspect = if (rotated) bufferHeight.toFloat() / bufferWidth.toFloat() else bufferWidth.toFloat() / bufferHeight.toFloat()
        // FIT (not FILL): preserve the camera frame's aspect ratio.
        // Empty areas are rendered black instead of squeezing/cropping 16:9 into each eye.
        val fitX: Float
        val fitY: Float
        if (targetAspect > sourceAspect) {
            fitX = 1f
            fitY = sourceAspect / targetAspect
        } else {
            fitX = targetAspect / sourceAspect
            fitY = 1f
        }
        GLES20.glUniform2f(fitHandle, fitX, fitY)
        GLES20.glUniform1f(aspectHandle, targetAspect)
        // The current device preview is upside down in landscape; apply a consistent 180-degree correction to every lens.
        GLES20.glUniform1f(rotationHandle, Math.toRadians((rotationDegrees + 180).toDouble()).toFloat())

        vertices.position(0)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 20, vertices)
        vertices.position(3)
        GLES20.glEnableVertexAttribArray(texCoordHandle)
        GLES20.glVertexAttribPointer(texCoordHandle, 2, GLES20.GL_FLOAT, false, 20, vertices)

        // Left and right eye: the exact same camera texture is drawn into both viewports.
        GLES20.glViewport(0, 0, viewWidth / 2, viewHeight)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glViewport(viewWidth / 2, 0, viewWidth - viewWidth / 2, viewHeight)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(positionHandle)
        GLES20.glDisableVertexAttribArray(texCoordHandle)
        GLES20.glViewport(0, 0, viewWidth, viewHeight)
    }

    private fun attachPendingSurface() {
        val request = pendingRequest ?: return
        val st = cameraTexture ?: return
        if (cameraSurface != null) return
        pendingRequest = null
        val size = request.resolution
        bufferWidth = size.width.coerceAtLeast(1)
        bufferHeight = size.height.coerceAtLeast(1)
        st.setDefaultBufferSize(bufferWidth, bufferHeight)
        val surface = Surface(st)
        cameraSurface = surface
        val executor: Executor = ContextCompat.getMainExecutor(context)
        request.setTransformationInfoListener(executor) { info ->
            rotationDegrees = (info.rotationDegrees - 90 + 360) % 360
            requestRender()
        }
        request.provideSurface(surface, executor) {
            queueEvent {
                cameraSurface?.release()
                cameraSurface = null
                attachPendingSurface()
            }
        }
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        return GLES20.glCreateProgram().also { p ->
            GLES20.glAttachShader(p, vertex)
            GLES20.glAttachShader(p, fragment)
            GLES20.glLinkProgram(p)
            val status = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                val error = GLES20.glGetProgramInfoLog(p)
                GLES20.glDeleteProgram(p)
                throw IllegalStateException("OpenGL link failed: $error")
            }
            GLES20.glDeleteShader(vertex)
            GLES20.glDeleteShader(fragment)
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val error = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("OpenGL shader failed: $error")
        }
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uTexMatrix;
            uniform vec2 uFit;
            varying vec2 vTexCoord;
            varying vec2 vPosition;
            void main() {
                // Shrink the video quad inside each eye to preserve source proportions.
                // The eye mask remains fixed, so the unused area is naturally black.
                gl_Position = vec4(aPosition.xy * uFit, aPosition.zw);
                vPosition = aPosition.xy;
                vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES sTexture;
            uniform vec2 uCrop;
            uniform float uAspect;
            uniform float uRotation;
            varying vec2 vTexCoord;
            varying vec2 vPosition;
            void main() {
                // Correct clip-space X for each half-screen aspect so both lens masks stay circular.
                vec2 lensPosition = vPosition;
                if (uAspect >= 1.0) {
                    lensPosition.x *= uAspect;
                } else {
                    lensPosition.y /= max(uAspect, 0.001);
                }
                float radius = length(lensPosition);
                if (radius > 0.96) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                } else {
                    vec2 centered = vTexCoord - 0.5;
                    float c = cos(uRotation);
                    float s = sin(uRotation);
                    vec2 rotated = vec2(c * centered.x - s * centered.y, s * centered.x + c * centered.y);
                    // Correct the unintended horizontal mirror while preserving rotation.
                    rotated.x = -rotated.x;
                    vec2 uv = rotated + 0.5;
                    gl_FragColor = texture2D(sTexture, uv);
                }
            }
        """
    }
}
