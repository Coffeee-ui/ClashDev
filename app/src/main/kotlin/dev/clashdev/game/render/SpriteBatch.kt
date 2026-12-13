package dev.clashdev.game.render

import android.opengl.GLES30
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * OpenGL ES 3.0 batched colored primitive renderer (DESIGN §7).
 */
class SpriteBatch {
    private var programId: Int = 0
    private var uProjLoc: Int = -1
    private var vboId: Int = 0
    private var vaoId: Int = 0

    private val projMatrix = FloatArray(16)
    private val vertices = FloatArray(MAX_VERTICES * FLOATS_PER_VERTEX)
    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(MAX_VERTICES * FLOATS_PER_VERTEX * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private var vertexCount: Int = 0

    fun init() {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        programId = GLES30.glCreateProgram()
        GLES30.glAttachShader(programId, vs)
        GLES30.glAttachShader(programId, fs)
        GLES30.glLinkProgram(programId)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        uProjLoc = GLES30.glGetUniformLocation(programId, "uProjection")

        val vaos = IntArray(1)
        val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        vaoId = vaos[0]
        vboId = vbos[0]

        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            vertices.size * 4,
            null,
            GLES30.GL_DYNAMIC_DRAW,
        )
        val stride = FLOATS_PER_VERTEX * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, stride, 8)
        GLES30.glBindVertexArray(0)
    }

    fun begin(width: Int, height: Int) {
        Matrix.orthoM(projMatrix, 0, 0f, width.toFloat(), height.toFloat(), 0f, -1f, 1f)
        vertexCount = 0
    }

    fun drawTriangle(
        x0: Float, y0: Float,
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        if (vertexCount + 3 > MAX_VERTICES) {
            flush()
        }
        pushVertex(x0, y0, r, g, b, a)
        pushVertex(x1, y1, r, g, b, a)
        pushVertex(x2, y2, r, g, b, a)
    }

    fun drawQuad(
        x0: Float, y0: Float,
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        x3: Float, y3: Float,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        drawTriangle(x0, y0, x1, y1, x2, y2, r, g, b, a)
        drawTriangle(x0, y0, x2, y2, x3, y3, r, g, b, a)
    }

    fun drawRect(
        x: Float, y: Float, w: Float, h: Float,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        drawQuad(x, y, x + w, y, x + w, y + h, x, y + h, r, g, b, a)
    }

    fun drawLine(
        x0: Float, y0: Float,
        x1: Float, y1: Float,
        thickness: Float,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = kotlin.math.sqrt(dx * dx + dy * dy)
        if (len < 0.001f) return
        val nx = (-dy / len) * (thickness * 0.5f)
        val ny = (dx / len) * (thickness * 0.5f)
        drawQuad(
            x0 + nx, y0 + ny,
            x1 + nx, y1 + ny,
            x1 - nx, y1 - ny,
            x0 - nx, y0 - ny,
            r, g, b, a,
        )
    }

    fun flush() {
        if (vertexCount == 0) return
        GLES30.glUseProgram(programId)
        GLES30.glUniformMatrix4fv(uProjLoc, 1, false, projMatrix, 0)
        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        vertexBuffer.clear()
        vertexBuffer.put(vertices, 0, vertexCount * FLOATS_PER_VERTEX)
        vertexBuffer.flip()
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, vertexCount * FLOATS_PER_VERTEX * 4, vertexBuffer)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        GLES30.glBindVertexArray(0)
        vertexCount = 0
    }

    private fun pushVertex(x: Float, y: Float, r: Float, g: Float, b: Float, a: Float) {
        val idx = vertexCount * FLOATS_PER_VERTEX
        vertices[idx + 0] = x
        vertices[idx + 1] = y
        vertices[idx + 2] = r
        vertices[idx + 3] = g
        vertices[idx + 4] = b
        vertices[idx + 5] = a
        vertexCount++
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, src)
        GLES30.glCompileShader(id)
        return id
    }

    companion object {
        private const val FLOATS_PER_VERTEX = 6
        private const val MAX_VERTICES = 16384

        private const val VERTEX_SHADER = """#version 300 es
            layout(location = 0) in vec2 aPos;
            layout(location = 1) in vec4 aColor;
            uniform mat4 uProjection;
            out vec4 vColor;
            void main() {
                vColor = aColor;
                gl_Position = uProjection * vec4(aPos, 0.0, 1.0);
            }
        """

        private const val FRAGMENT_SHADER = """#version 300 es
            precision mediump float;
            in vec4 vColor;
            out vec4 fragColor;
            void main() {
                fragColor = vColor;
            }
        """
    }
}
