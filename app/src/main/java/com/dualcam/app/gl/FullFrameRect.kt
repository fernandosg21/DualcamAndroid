package com.dualcam.app.gl

import android.opengl.GLES11Ext
import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Full-screen quad geometry for rendering camera frames.
 * Manages vertex/texcoord buffers and OES texture creation.
 */
class FullFrameRect {

    val vertexBuffer: FloatBuffer
    val texCoordBuffer: FloatBuffer
    val vertexCount = 4

    private var textureId = -1

    init {
        vertexBuffer = createFloatBuffer(FULL_RECTANGLE_COORDS)
        texCoordBuffer = createFloatBuffer(FULL_RECTANGLE_TEX_COORDS)
    }

    fun createOesTexture(): Int {
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]

        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MIN_FILTER,
            GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MAG_FILTER,
            GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_S,
            GLES20.GL_CLAMP_TO_EDGE
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_T,
            GLES20.GL_CLAMP_TO_EDGE
        )
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)

        return textureId
    }

    fun release() {
        if (textureId >= 0) {
            GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
            textureId = -1
        }
    }

    companion object {
        private val FULL_RECTANGLE_COORDS = floatArrayOf(
            -1.0f, -1.0f, // bottom-left
             1.0f, -1.0f, // bottom-right
            -1.0f,  1.0f, // top-left
             1.0f,  1.0f  // top-right
        )

        private val FULL_RECTANGLE_TEX_COORDS = floatArrayOf(
            0.0f, 0.0f, // bottom-left
            1.0f, 0.0f, // bottom-right
            0.0f, 1.0f, // top-left
            1.0f, 1.0f  // top-right
        )

        fun createFloatBuffer(coords: FloatArray): FloatBuffer {
            val buffer = ByteBuffer.allocateDirect(coords.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            buffer.put(coords)
            buffer.position(0)
            return buffer
        }
    }
}
