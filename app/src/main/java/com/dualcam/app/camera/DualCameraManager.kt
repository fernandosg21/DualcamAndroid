package com.dualcam.app.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.core.app.ActivityCompat

/**
 * Manages Camera2 lifecycle: opening the camera, creating a capture session,
 * and starting/stopping the repeating preview request.
 */
class DualCameraManager(private val context: Context) {

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null

    var cameraInfo: CameraHelper.CameraInfo? = null
        private set

    fun start(
        surfaceTexture: SurfaceTexture,
        additionalSurfaces: List<Surface> = emptyList(),
        onReady: () -> Unit = {}
    ) {
        val info = CameraHelper.getBackCameraInfo(context)
        cameraInfo = info

        // Set the SurfaceTexture buffer size to the max camera resolution
        surfaceTexture.setDefaultBufferSize(info.maxResolution.width, info.maxResolution.height)

        cameraThread = HandlerThread("CameraThread").also { it.start() }
        cameraHandler = Handler(cameraThread!!.looper)

        val manager = context.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager

        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "Camera permission not granted")
            return
        }

        val cameraSurface = Surface(surfaceTexture)
        val allSurfaces = listOf(cameraSurface) + additionalSurfaces

        manager.openCamera(info.cameraId, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                cameraDevice = camera
                createCaptureSession(camera, allSurfaces, cameraSurface, onReady)
            }

            override fun onDisconnected(camera: CameraDevice) {
                camera.close()
                cameraDevice = null
            }

            override fun onError(camera: CameraDevice, error: Int) {
                Log.e(TAG, "Camera error: $error")
                camera.close()
                cameraDevice = null
            }
        }, cameraHandler)
    }

    private fun createCaptureSession(
        camera: CameraDevice,
        surfaces: List<Surface>,
        primarySurface: Surface,
        onReady: () -> Unit
    ) {
        camera.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                captureSession = session

                val requestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                // Add all surfaces as targets
                for (surface in surfaces) {
                    requestBuilder.addTarget(surface)
                }
                requestBuilder.set(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                )

                session.setRepeatingRequest(requestBuilder.build(), null, cameraHandler)
                onReady()
                Log.d(TAG, "Camera capture session started")
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                Log.e(TAG, "Capture session configuration failed")
            }
        }, cameraHandler)
    }

    fun stop() {
        captureSession?.apply {
            try {
                stopRepeating()
                abortCaptures()
            } catch (e: CameraAccessException) {
                Log.e(TAG, "Error stopping session", e)
            }
            close()
        }
        captureSession = null

        cameraDevice?.close()
        cameraDevice = null

        cameraThread?.quitSafely()
        try {
            cameraThread?.join()
        } catch (_: InterruptedException) {}
        cameraThread = null
        cameraHandler = null
    }

    companion object {
        private const val TAG = "DualCameraManager"
    }
}
