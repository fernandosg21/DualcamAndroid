package com.dualcam.app.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Size

/**
 * Utility to query camera capabilities: max resolution, sensor orientation, etc.
 */
object CameraHelper {

    data class CameraInfo(
        val cameraId: String,
        val maxResolution: Size,
        val sensorOrientation: Int
    )

    fun getBackCameraInfo(context: Context): CameraInfo {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

        for (cameraId in manager.cameraIdList) {
            val characteristics = manager.getCameraCharacteristics(cameraId)
            val facing = characteristics.get(CameraCharacteristics.LENS_FACING)

            if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                val map = characteristics.get(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP
                ) ?: continue

                val sizes = map.getOutputSizes(android.graphics.SurfaceTexture::class.java)
                val maxSize = sizes.maxByOrNull { it.width * it.height }
                    ?: throw RuntimeException("No output sizes found for camera $cameraId")

                val sensorOrientation = characteristics.get(
                    CameraCharacteristics.SENSOR_ORIENTATION
                ) ?: 0

                return CameraInfo(
                    cameraId = cameraId,
                    maxResolution = maxSize,
                    sensorOrientation = sensorOrientation
                )
            }
        }

        throw RuntimeException("No back-facing camera found")
    }
}
