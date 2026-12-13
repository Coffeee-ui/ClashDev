package dev.clashdev.game.render

import android.opengl.GLES30
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin

/**
 * OpenGL ES 3.0 textured + flat primitive SpriteBatch with premultiplied alpha blending
 * (`GL_ONE, GL_ONE_MINUS_SRC_ALPHA`) and per-vertex multiply + additive hit-flash tint.
 */
class SpriteBatch {
    private var programId: Int = 0
    private var uProjLoc: Int = -1
    private var uTexLoc: Int = -1
    private var vboId: Int = 0
    private var vaoId: Int = 0
    private var whiteTexId: Int = 0

    private var currentTexId: Int = 0
    var drawCallCount: Int = 0
        private set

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
        uTexLoc = GLES30.glGetUniformLocation(programId, "uTexture")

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
        // aPos (2 floats)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, stride, 0)
        // aUv (2 floats)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, 8)
        // aTintMul (4 floats)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, stride, 16)
        // aTintAdd (4 floats)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, stride, 32)
        GLES30.glBindVertexArray(0)

        // 1x1 white RGBA texture for untextured primitives
        val texs = IntArray(1)
        GLES30.glGenTextures(1, texs, 0)
        whiteTexId = texs[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, whiteTexId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        val whitePx = ByteBuffer.allocateDirect(4).apply {
            put(-1) // 0xFF
            put(-1)
            put(-1)
            put(-1)
            flip()
        }
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, whitePx)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        currentTexId = whiteTexId
    }

    fun begin(width: Int, height: Int) {
        Matrix.orthoM(projMatrix, 0, 0f, width.toFloat(), height.toFloat(), 0f, -1f, 1f)
        vertexCount = 0
        drawCallCount = 0
        currentTexId = whiteTexId
    }

    private fun ensureTextureAndSpace(texId: Int, vertsNeeded: Int) {
        if (currentTexId != texId && vertexCount > 0) {
            flush()
        }
        currentTexId = texId
        if (vertexCount + vertsNeeded > MAX_VERTICES) {
            flush()
        }
    }

    fun drawTexturedQuad(
        texId: Int,
        x0: Float, y0: Float,
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        x3: Float, y3: Float,
        u0: Float, v0: Float,
        u1: Float, v1: Float,
        alpha: Float = 1f,
        mulR: Float = 1f, mulG: Float = 1f, mulB: Float = 1f,
        addR: Float = 0f, addG: Float = 0f, addB: Float = 0f,
    ) {
        ensureTextureAndSpace(texId, 6)
        val ma = alpha.coerceIn(0f, 1f)
        val mr = mulR * ma
        val mg = mulG * ma
        val mb = mulB * ma
        pushVertex(x0, y0, u0, v0, mr, mg, mb, ma, addR * ma, addG * ma, addB * ma, 0f)
        pushVertex(x1, y1, u1, v0, mr, mg, mb, ma, addR * ma, addG * ma, addB * ma, 0f)
        pushVertex(x2, y2, u1, v1, mr, mg, mb, ma, addR * ma, addG * ma, addB * ma, 0f)

        pushVertex(x0, y0, u0, v0, mr, mg, mb, ma, addR * ma, addG * ma, addB * ma, 0f)
        pushVertex(x2, y2, u1, v1, mr, mg, mb, ma, addR * ma, addG * ma, addB * ma, 0f)
        pushVertex(x3, y3, u0, v1, mr, mg, mb, ma, addR * ma, addG * ma, addB * ma, 0f)
    }

    fun drawRegion(
        texId: Int,
        region: SpriteRegion,
        anchorScreenX: Float,
        anchorScreenY: Float,
        scale: Float,
        flipX: Boolean = false,
        rotationRad: Float = 0f,
        alpha: Float = 1f,
        mulR: Float = 1f, mulG: Float = 1f, mulB: Float = 1f,
        addR: Float = 0f, addG: Float = 0f, addB: Float = 0f,
    ) {
        val localLeft = if (!flipX) {
            (region.trimX - region.pivotX) * scale
        } else {
            (region.srcW - region.trimX - region.w - (region.srcW - region.pivotX)) * scale
        }
        val localTop = (region.trimY - region.pivotY) * scale
        val wPx = region.w * scale
        val hPx = region.h * scale
        val u0 = if (flipX) region.u1 else region.u0
        val u1 = if (flipX) region.u0 else region.u1

        if (rotationRad == 0f) {
            val left = anchorScreenX + localLeft
            val top = anchorScreenY + localTop
            val right = left + wPx
            val bottom = top + hPx
            drawTexturedQuad(
                texId,
                left, top,
                right, top,
                right, bottom,
                left, bottom,
                u0, region.v0,
                u1, region.v1,
                alpha, mulR, mulG, mulB, addR, addG, addB,
            )
        } else {
            val c = cos(rotationRad)
            val s = sin(rotationRad)
            val lx0 = localLeft
            val ly0 = localTop
            val lx1 = localLeft + wPx
            val ly1 = localTop + hPx
            val x0 = anchorScreenX + lx0 * c - ly0 * s
            val y0 = anchorScreenY + lx0 * s + ly0 * c
            val x1 = anchorScreenX + lx1 * c - ly0 * s
            val y1 = anchorScreenY + lx1 * s + ly0 * c
            val x2 = anchorScreenX + lx1 * c - ly1 * s
            val y2 = anchorScreenY + lx1 * s + ly1 * c
            val x3 = anchorScreenX + lx0 * c - ly1 * s
            val y3 = anchorScreenY + lx0 * s + ly1 * c
            drawTexturedQuad(
                texId,
                x0, y0, x1, y1, x2, y2, x3, y3,
                u0, region.v0, u1, region.v1,
                alpha, mulR, mulG, mulB, addR, addG, addB,
            )
        }
    }

    fun drawTriangle(
        x0: Float, y0: Float,
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        ensureTextureAndSpace(whiteTexId, 3)
        val pr = r * a
        val pg = g * a
        val pb = b * a
        pushVertex(x0, y0, 0.5f, 0.5f, pr, pg, pb, a, 0f, 0f, 0f, 0f)
        pushVertex(x1, y1, 0.5f, 0.5f, pr, pg, pb, a, 0f, 0f, 0f, 0f)
        pushVertex(x2, y2, 0.5f, 0.5f, pr, pg, pb, a, 0f, 0f, 0f, 0f)
    }

    fun drawQuad(
        x0: Float, y0: Float,
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        x3: Float, y3: Float,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        ensureTextureAndSpace(whiteTexId, 6)
        val pr = r * a
        val pg = g * a
        val pb = b * a
        pushVertex(x0, y0, 0.5f, 0.5f, pr, pg, pb, a, 0f, 0f, 0f, 0f)
        pushVertex(x1, y1, 0.5f, 0.5f, pr, pg, pb, a, 0f, 0f, 0f, 0f)
        pushVertex(x2, y2, 0.5f, 0.5f, pr, pg, pb, a, 0f, 0f, 0f, 0f)
        pushVertex(x0, y0, 0.5f, 0.5f, pr, pg, pb, a, 0f, 0f, 0f, 0f)
        pushVertex(x2, y2, 0.5f, 0.5f, pr, pg, pb, a, 0f, 0f, 0f, 0f)
        pushVertex(x3, y3, 0.5f, 0.5f, pr, pg, pb, a, 0f, 0f, 0f, 0f)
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
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, currentTexId)
        GLES30.glUniform1i(uTexLoc, 0)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        vertexBuffer.clear()
        vertexBuffer.put(vertices, 0, vertexCount * FLOATS_PER_VERTEX)
        vertexBuffer.flip()
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, vertexCount * FLOATS_PER_VERTEX * 4, vertexBuffer)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        drawCallCount++
        GLES30.glBindVertexArray(0)
        vertexCount = 0
    }

    private fun pushVertex(
        x: Float, y: Float,
        u: Float, v: Float,
        mr: Float, mg: Float, mb: Float, ma: Float,
        ar: Float, ag: Float, ab: Float, aa: Float,
    ) {
        val idx = vertexCount * FLOATS_PER_VERTEX
        vertices[idx + 0] = x
        vertices[idx + 1] = y
        vertices[idx + 2] = u
        vertices[idx + 3] = v
        vertices[idx + 4] = mr
        vertices[idx + 5] = mg
        vertices[idx + 6] = mb
        vertices[idx + 7] = ma
        vertices[idx + 8] = ar
        vertices[idx + 9] = ag
        vertices[idx + 10] = ab
        vertices[idx + 11] = aa
        vertexCount++
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, src)
        GLES30.glCompileShader(id)
        return id
    }

    companion object {
        private const val FLOATS_PER_VERTEX = 12
        private const val MAX_VERTICES = 16384

        private const val VERTEX_SHADER = """#version 300 es
            layout(location = 0) in vec2 aPos;
            layout(location = 1) in vec2 aUv;
            layout(location = 2) in vec4 aTintMul;
            layout(location = 3) in vec4 aTintAdd;
            uniform mat4 uProjection;
            out vec2 vUv;
            out vec4 vTintMul;
            out vec4 vTintAdd;
            void main() {
                vUv = aUv;
                vTintMul = aTintMul;
                vTintAdd = aTintAdd;
                gl_Position = uProjection * vec4(aPos, 0.0, 1.0);
            }
        """

        private const val FRAGMENT_SHADER = """#version 300 es
            precision mediump float;
            uniform sampler2D uTexture;
            in vec2 vUv;
            in vec4 vTintMul;
            in vec4 vTintAdd;
            out vec4 outColor;
            void main() {
                vec4 tex = texture(uTexture, vUv);
                vec4 c = tex * vTintMul;
                outColor = vec4(c.rgb + vTintAdd.rgb * tex.a, c.a);
            }
        """
    }
}
