package com.dualcam.app.encoder

import android.media.MediaFormat

data class EncoderConfig(
    val width: Int,
    val height: Int,
    val bitRate: Int = 10_000_000,
    val frameRate: Int = 30,
    val iFrameInterval: Int = 1,
    val mimeType: String = MediaFormat.MIMETYPE_VIDEO_AVC
) {
    fun toMediaFormat(): MediaFormat {
        return MediaFormat.createVideoFormat(mimeType, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT,
                android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, iFrameInterval)
        }
    }

    companion object {
        fun landscape(bitRate: Int = 10_000_000) = EncoderConfig(
            width = 1920,
            height = 1080,
            bitRate = bitRate
        )

        fun portrait(bitRate: Int = 10_000_000) = EncoderConfig(
            width = 1080,
            height = 1920,
            bitRate = bitRate
        )
    }
}
