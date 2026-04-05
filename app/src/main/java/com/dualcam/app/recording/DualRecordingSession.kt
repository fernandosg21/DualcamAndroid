package com.dualcam.app.recording

import android.content.ContentValues
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import com.dualcam.app.camera.CameraHelper
import com.dualcam.app.camera.DualCameraManager
import com.dualcam.app.encoder.EncoderConfig
import com.dualcam.app.encoder.VideoEncoder
import com.dualcam.app.gl.EglCore
import com.dualcam.app.gl.FullFrameRect
import com.dualcam.app.gl.TextureProgram
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/**
 * Orchestrates the full recording pipeline:
 * Camera2 → SurfaceTexture → OpenGL (crop) → 2x MediaCodec → 2x MP4
 *
 * Also renders a preview to an optional preview Surface.
 */
class DualRecordingSession(private val context: Context) {

    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null

    private var eglCore: EglCore? = null
    private var program: TextureProgram? = null
    private var fullRect: FullFrameRect? = null

    private var surfaceTexture: SurfaceTexture? = null
    private var textureId = -1
    private val stMatrix = FloatArray(16)

    private var landscapeEncoder: VideoEncoder? = null
    private var portraitEncoder: VideoEncoder? = null
    private var landscapeEglSurface: android.opengl.EGLSurface? = null
    private var portraitEglSurface: android.opengl.EGLSurface? = null

    private var previewSurface: Surface? = null
    private var previewEglSurface: android.opengl.EGLSurface? = null

    private var offscreenSurface: android.opengl.EGLSurface? = null

    private var cameraManager: DualCameraManager? = null
    private var isRecording = false
    private var isPreviewActive = false

    private var landscapeCropMatrix = FloatArray(16)
    private var portraitCropMatrix = FloatArray(16)
    private val identityMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    private var landscapeFile: File? = null
    private var portraitFile: File? = null

    interface Callback {
        fun onPreviewStarted()
        fun onRecordingStarted()
        fun onRecordingStopped(landscapePath: String, portraitPath: String)
        fun onError(message: String)
    }

    var callback: Callback? = null

    /**
     * Start preview only (no recording). Must be called before startRecording.
     */
    fun startPreview(preview: Surface?) {
        previewSurface = preview

        glThread = HandlerThread("GLThread").also { it.start() }
        glHandler = Handler(glThread!!.looper)

        glHandler?.post {
            try {
                initGl()
                initCamera()
            } catch (e: Exception) {
                Log.e(TAG, "Error starting preview", e)
                callback?.onError("Failed to start preview: ${e.message}")
            }
        }
    }

    private fun initGl() {
        eglCore = EglCore()

        // Create offscreen surface for initial GL context
        offscreenSurface = eglCore!!.createOffscreenSurface(1, 1)
        eglCore!!.makeCurrent(offscreenSurface!!)

        program = TextureProgram()
        fullRect = FullFrameRect()
        textureId = fullRect!!.createOesTexture()

        // Create preview EGL surface if preview surface provided
        previewSurface?.let { surface ->
            previewEglSurface = eglCore!!.createWindowSurface(surface)
        }

        surfaceTexture = SurfaceTexture(textureId).apply {
            setOnFrameAvailableListener({ onFrameAvailable() }, glHandler)
        }
    }

    private fun initCamera() {
        cameraManager = DualCameraManager(context)
        cameraManager!!.start(surfaceTexture!!) {
            val info = cameraManager!!.cameraInfo!!
            computeCropMatrices(info.maxResolution.width, info.maxResolution.height)
            isPreviewActive = true
            callback?.onPreviewStarted()
            Log.d(TAG, "Preview started, camera: ${info.maxResolution}")
        }
    }

    private fun computeCropMatrices(cameraWidth: Int, cameraHeight: Int) {
        // Camera sensor is typically landscape (e.g., 4032x3024)
        landscapeCropMatrix = TextureProgram.createCropMatrix(
            cameraWidth, cameraHeight, 16f / 9f
        )
        portraitCropMatrix = TextureProgram.createCropMatrix(
            cameraWidth, cameraHeight, 9f / 16f
        )
    }

    fun startRecording() {
        if (isRecording) return

        glHandler?.post {
            try {
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val dir = getOutputDirectory()

                landscapeFile = File(dir, "DUAL_L_$timestamp.mp4")
                portraitFile = File(dir, "DUAL_P_$timestamp.mp4")

                val landscapeConfig = EncoderConfig.landscape()
                val portraitConfig = EncoderConfig.portrait()

                landscapeEncoder = VideoEncoder(landscapeConfig, landscapeFile!!).also { it.start() }
                portraitEncoder = VideoEncoder(portraitConfig, portraitFile!!).also { it.start() }

                landscapeEglSurface = eglCore!!.createWindowSurface(landscapeEncoder!!.surface)
                portraitEglSurface = eglCore!!.createWindowSurface(portraitEncoder!!.surface)

                isRecording = true
                callback?.onRecordingStarted()
                Log.d(TAG, "Recording started")
            } catch (e: Exception) {
                Log.e(TAG, "Error starting recording", e)
                callback?.onError("Failed to start recording: ${e.message}")
            }
        }
    }

    fun stopRecording() {
        if (!isRecording) return

        glHandler?.post {
            try {
                isRecording = false

                landscapeEncoder?.stop()
                portraitEncoder?.stop()

                landscapeEglSurface?.let { eglCore?.releaseSurface(it) }
                portraitEglSurface?.let { eglCore?.releaseSurface(it) }
                landscapeEglSurface = null
                portraitEglSurface = null

                landscapeEncoder = null
                portraitEncoder = null

                // Register files with MediaStore
                val lPath = landscapeFile?.absolutePath ?: ""
                val pPath = portraitFile?.absolutePath ?: ""

                registerWithMediaStore(landscapeFile)
                registerWithMediaStore(portraitFile)

                callback?.onRecordingStopped(lPath, pPath)
                Log.d(TAG, "Recording stopped: $lPath, $pPath")
            } catch (e: Exception) {
                Log.e(TAG, "Error stopping recording", e)
                callback?.onError("Failed to stop recording: ${e.message}")
            }
        }
    }

    private fun onFrameAvailable() {
        if (!isPreviewActive) return

        try {
            surfaceTexture?.updateTexImage()
            surfaceTexture?.getTransformMatrix(stMatrix)

            // Render to preview
            previewEglSurface?.let { surface ->
                eglCore?.makeCurrent(surface)
                GLES20.glViewport(0, 0, PREVIEW_WIDTH, PREVIEW_HEIGHT)
                GLES20.glClearColor(0f, 0f, 0f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                program?.draw(
                    textureId, stMatrix, identityMatrix,
                    fullRect!!.vertexBuffer, fullRect!!.texCoordBuffer, fullRect!!.vertexCount
                )
                eglCore?.swapBuffers(surface)
            }

            if (isRecording) {
                val timestamp = surfaceTexture?.timestamp ?: System.nanoTime()

                // Render landscape crop to landscape encoder
                landscapeEglSurface?.let { surface ->
                    eglCore?.makeCurrent(surface)
                    GLES20.glViewport(0, 0, 1920, 1080)
                    GLES20.glClearColor(0f, 0f, 0f, 1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    program?.draw(
                        textureId, stMatrix, landscapeCropMatrix,
                        fullRect!!.vertexBuffer, fullRect!!.texCoordBuffer, fullRect!!.vertexCount
                    )
                    eglCore?.setPresentationTime(surface, timestamp)
                    eglCore?.swapBuffers(surface)
                    landscapeEncoder?.drainEncoder(false)
                }

                // Render portrait crop to portrait encoder
                portraitEglSurface?.let { surface ->
                    eglCore?.makeCurrent(surface)
                    GLES20.glViewport(0, 0, 1080, 1920)
                    GLES20.glClearColor(0f, 0f, 0f, 1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    program?.draw(
                        textureId, stMatrix, portraitCropMatrix,
                        fullRect!!.vertexBuffer, fullRect!!.texCoordBuffer, fullRect!!.vertexCount
                    )
                    eglCore?.setPresentationTime(surface, timestamp)
                    eglCore?.swapBuffers(surface)
                    portraitEncoder?.drainEncoder(false)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error rendering frame", e)
        }
    }

    fun release() {
        if (isRecording) {
            stopRecording()
        }

        glHandler?.post {
            isPreviewActive = false

            cameraManager?.stop()
            cameraManager = null

            surfaceTexture?.release()
            surfaceTexture = null

            program?.release()
            fullRect?.release()

            previewEglSurface?.let { eglCore?.releaseSurface(it) }
            offscreenSurface?.let { eglCore?.releaseSurface(it) }

            eglCore?.release()
            eglCore = null

            glThread?.quitSafely()
            glThread = null
            glHandler = null
        }
    }

    private fun getOutputDirectory(): File {
        val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "DualCam")
        } else {
            File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "DualCam"
            )
        }
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun registerWithMediaStore(file: File?) {
        file ?: return
        if (!file.exists()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/DualCam")
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        }
    }

    companion object {
        private const val TAG = "DualRecordingSession"
        private const val PREVIEW_WIDTH = 1080
        private const val PREVIEW_HEIGHT = 1920
    }
}
