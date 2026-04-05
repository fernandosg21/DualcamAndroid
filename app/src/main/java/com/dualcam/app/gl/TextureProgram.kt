package com.dualcam.app.gl

import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * GLSL program that renders an OES external texture with a crop transform.
 * Used to render camera frames with different crop rectangles for landscape/portrait outputs.
 */
class TextureProgram {

    private var programHandle = 0
    private var aPositionLoc = 0
    private var aTextureCoordLoc = 0
    private var uSTMatrixLoc = 0
    private var uCropMatrixLoc = 0
    private var uTextureLoc = 0

    init {
        programHandle = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        aPositionLoc = GLES20.glGetAttribLocation(programHandle, "aPosition")
        aTextureCoordLoc = GLES20.glGetAttribLocation(programHandle, "aTextureCoord")
        uSTMatrixLoc = GLES20.glGetUniformLocation(programHandle, "uSTMatrix")
        uCropMatrixLoc = GLES20.glGetUniformLocation(programHandle, "uCropMatrix")
        uTextureLoc = GLES20.glGetUniformLocation(programHandle, "sTexture")
    }

    fun draw(
        textureId: Int,
        stMatrix: FloatArray,
        cropMatrix: FloatArray,
        vertexBuffer: FloatBuffer,
        texCoordBuffer: FloatBuffer,
        vertexCount: Int
    ) {
        GLES20.glUseProgram(programHandle)
        checkGlError("glUseProgram")

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glUniform1i(uTextureLoc, 0)

        GLES20.glUniformMatrix4fv(uSTMatrixLoc, 1, false, stMatrix, 0)
        GLES20.glUniformMatrix4fv(uCropMatrixLoc, 1, false, cropMatrix, 0)

        GLES20.glEnableVertexAttribArray(aPositionLoc)
        GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 8, vertexBuffer)

        GLES20.glEnableVertexAttribArray(aTextureCoordLoc)
        GLES20.glVertexAttribPointer(aTextureCoordLoc, 2, GLES20.GL_FLOAT, false, 8, texCoordBuffer)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, vertexCount)
        checkGlError("glDrawArrays")

        GLES20.glDisableVertexAttribArray(aPositionLoc)
        GLES20.glDisableVertexAttribArray(aTextureCoordLoc)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
        GLES20.glUseProgram(0)
    }

    fun release() {
        if (programHandle != 0) {
            GLES20.glDeleteProgram(programHandle)
            programHandle = 0
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
            uniform mat4 uSTMatrix;
            uniform mat4 uCropMatrix;
            attribute vec4 aPosition;
            attribute vec4 aTextureCoord;
            varying vec2 vTextureCoord;
            void main() {
                gl_Position = aPosition;
                vTextureCoord = (uCropMatrix * uSTMatrix * aTextureCoord).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTextureCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, vTextureCoord);
            }
        """

        fun createProgram(vertexSource: String, fragmentSource: String): Int {
            val vertexShader = loadShader(GLES20.GL_VERTEX_SHADER, vertexSource)
            val fragmentShader = loadShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
            val program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, vertexShader)
            GLES20.glAttachShader(program, fragmentShader)
            GLES20.glLinkProgram(program)
            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] != GLES20.GL_TRUE) {
                val log = GLES20.glGetProgramInfoLog(program)
                GLES20.glDeleteProgram(program)
                throw RuntimeException("Could not link program: $log")
            }
            GLES20.glDeleteShader(vertexShader)
            GLES20.glDeleteShader(fragmentShader)
            return program
        }

        private fun loadShader(shaderType: Int, source: String): Int {
            val shader = GLES20.glCreateShader(shaderType)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val compiled = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
            if (compiled[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(shader)
                GLES20.glDeleteShader(shader)
                throw RuntimeException("Could not compile shader $shaderType: $log")
            }
            return shader
        }

        private fun checkGlError(op: String) {
            val error = GLES20.glGetError()
            if (error != GLES20.GL_NO_ERROR) {
                throw RuntimeException("$op: glError 0x${Integer.toHexString(error)}")
            }
        }

        /**
         * Creates a crop matrix that transforms texture coordinates to crop a specific
         * aspect ratio from the center of the camera frame.
         *
         * @param sourceWidth camera frame width
         * @param sourceHeight camera frame height
         * @param targetAspect desired output aspect ratio (width/height)
         */
        fun createCropMatrix(sourceWidth: Int, sourceHeight: Int, targetAspect: Float): FloatArray {
            val sourceAspect = sourceWidth.toFloat() / sourceHeight.toFloat()
            val cropMatrix = FloatArray(16)
            Matrix.setIdentityM(cropMatrix, 0)

            if (targetAspect > sourceAspect) {
                // Target is wider — crop top/bottom
                val scale = sourceAspect / targetAspect
                val offset = (1f - scale) / 2f
                Matrix.scaleM(cropMatrix, 0, 1f, scale, 1f)
                Matrix.translateM(cropMatrix, 0, 0f, offset / scale, 0f)
            } else {
                // Target is taller — crop left/right
                val scale = targetAspect / sourceAspect
                val offset = (1f - scale) / 2f
                Matrix.scaleM(cropMatrix, 0, scale, 1f, 1f)
                Matrix.translateM(cropMatrix, 0, offset / scale, 0f, 0f)
            }

            return cropMatrix
        }
    }
}
