package com.cadflow.nativecad.rendering

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import com.cadflow.nativecad.domain.model.CameraProjection
import com.cadflow.nativecad.domain.model.Mesh3DData
import com.cadflow.nativecad.domain.model.ViewMode3D
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

data class Orbit3DState(
    val yawDeg: Float = 38f,
    val pitchDeg: Float = 32f,
    val distanceScale: Float = 2.4f,
    val sectionCutRatio: Float = 1.0f // 0.0..1.0 Z-height clip
)

@Composable
fun Cad3DGlSurface(
    mesh: Mesh3DData,
    orbit: Orbit3DState,
    viewMode: ViewMode3D,
    projection: CameraProjection,
    sunlightMode: Boolean,
    onOrbitChange: (Orbit3DState) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestOrbit by rememberUpdatedState(orbit)
    val renderer = remember { CadGlRenderer() }

    LaunchedEffect(mesh, orbit, viewMode, projection, sunlightMode) {
        renderer.updateScene(mesh, orbit, viewMode, projection, sunlightMode)
    }

    AndroidView(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val o = latestOrbit
                    onOrbitChange(
                        o.copy(
                            yawDeg = (o.yawDeg + pan.x * 0.35f) % 360f,
                            pitchDeg = (o.pitchDeg + pan.y * 0.35f).coerceIn(-85f, 85f),
                            distanceScale = (o.distanceScale / zoom).coerceIn(0.4f, 12f)
                        )
                    )
                }
            },
        factory = { ctx ->
            GLSurfaceView(ctx).apply {
                setEGLContextClientVersion(3)
                setRenderer(renderer)
                renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            }
        }
    )
}

private class CadGlRenderer : GLSurfaceView.Renderer {
    private var program = 0
    private var vertexBuffer: FloatBuffer? = null
    private var normalBuffer: FloatBuffer? = null
    private var vertexCount = 0

    @Volatile private var meshRef: Mesh3DData? = null
    @Volatile private var meshDirty = false
    @Volatile private var orbit = Orbit3DState()
    @Volatile private var viewMode = ViewMode3D.SHADED
    @Volatile private var projection = CameraProjection.PERSPECTIVE
    @Volatile private var sunlight = false

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private var aspect = 1f

    fun updateScene(m: Mesh3DData, o: Orbit3DState, vm: ViewMode3D, pr: CameraProjection, sun: Boolean) {
        if (meshRef !== m) {
            meshRef = m
            meshDirty = true
        }
        orbit = o
        viewMode = vm
        projection = pr
        sunlight = sun
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
    }

    override fun onDrawFrame(gl: GL10?) {
        if (sunlight) GLES30.glClearColor(0.96f, 0.97f, 0.98f, 1f)
        else GLES30.glClearColor(0.043f, 0.055f, 0.078f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val m = meshRef ?: return
        if (meshDirty) {
            vertexBuffer = toFloatBuffer(m.vertices)
            normalBuffer = toFloatBuffer(m.normals)
            vertexCount = m.vertices.size / 3
            meshDirty = false
        }
        if (vertexCount == 0 || program == 0) return

        val dist = m.radius * orbit.distanceScale
        val yawRad = Math.toRadians(orbit.yawDeg.toDouble())
        val pitchRad = Math.toRadians(orbit.pitchDeg.toDouble())
        val eyeX = m.center.x + (dist * cos(pitchRad) * sin(yawRad)).toFloat()
        val eyeY = m.center.y - (dist * cos(pitchRad) * cos(yawRad)).toFloat()
        val eyeZ = m.center.z + (dist * sin(pitchRad)).toFloat()

        Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, m.center.x, m.center.y, m.center.z, 0f, 0f, 1f)
        if (projection == CameraProjection.PERSPECTIVE) {
            Matrix.perspectiveM(projMatrix, 0, 45f, aspect, (m.radius * 0.02f).coerceAtLeast(0.05f), m.radius * 60f)
        } else {
            val s = dist * 0.6f
            Matrix.orthoM(projMatrix, 0, -s * aspect, s * aspect, -s, s, -m.radius * 20f, m.radius * 40f)
        }
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program, "uMvp"), 1, false, mvpMatrix, 0)

        val alpha = if (viewMode == ViewMode3D.XRAY) 0.35f else 1.0f
        if (sunlight) GLES30.glUniform4f(GLES30.glGetUniformLocation(program, "uColor"), 0.06f, 0.45f, 0.48f, alpha)
        else GLES30.glUniform4f(GLES30.glGetUniformLocation(program, "uColor"), 0.18f, 0.83f, 0.75f, alpha)

        val clipZ = m.center.z - m.radius + (m.radius * 2.2f * orbit.sectionCutRatio)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uClipZ"), clipZ)

        val posLoc = GLES30.glGetAttribLocation(program, "aPos")
        val normLoc = GLES30.glGetAttribLocation(program, "aNormal")
        GLES30.glEnableVertexAttribArray(posLoc)
        GLES30.glEnableVertexAttribArray(normLoc)
        GLES30.glVertexAttribPointer(posLoc, 3, GLES30.GL_FLOAT, false, 0, vertexBuffer)
        GLES30.glVertexAttribPointer(normLoc, 3, GLES30.GL_FLOAT, false, 0, normalBuffer)

        val drawMode = if (viewMode == ViewMode3D.WIREFRAME) GLES30.GL_LINES else GLES30.GL_TRIANGLES
        GLES30.glDrawArrays(drawMode, 0, vertexCount)

        GLES30.glDisableVertexAttribArray(posLoc)
        GLES30.glDisableVertexAttribArray(normLoc)
    }

    private fun toFloatBuffer(arr: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(arr.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(arr); position(0)
        }

    private fun buildProgram(vs: String, fs: String): Int {
        fun compile(type: Int, src: String): Int = GLES30.glCreateShader(type).also {
            GLES30.glShaderSource(it, src); GLES30.glCompileShader(it)
        }
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, compile(GLES30.GL_VERTEX_SHADER, vs))
        GLES30.glAttachShader(p, compile(GLES30.GL_FRAGMENT_SHADER, fs))
        GLES30.glLinkProgram(p)
        return p
    }

    companion object {
        private const val VERTEX_SHADER = """
            #version 300 es
            uniform mat4 uMvp;
            in vec3 aPos;
            in vec3 aNormal;
            out vec3 vNormal;
            out float vWorldZ;
            void main() {
                vNormal = aNormal;
                vWorldZ = aPos.z;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """
        private const val FRAGMENT_SHADER = """
            #version 300 es
            precision mediump float;
            uniform vec4 uColor;
            uniform float uClipZ;
            in vec3 vNormal;
            in float vWorldZ;
            out vec4 fragColor;
            void main() {
                if (vWorldZ > uClipZ) discard;
                vec3 lightDir = normalize(vec3(0.45, 0.65, 0.85));
                float diff = abs(dot(normalize(vNormal), lightDir));
                float lit = 0.35 + 0.65 * diff;
                fragColor = vec4(uColor.rgb * lit, uColor.a);
            }
        """
    }
}
