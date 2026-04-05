package com.dualcam.app.encoder

import android.media.MediaCodec
import android.media.MediaMuxer
import android.util.Log
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer

/**
 * Wraps MediaCodec (H.264 encoder) and MediaMuxer (MP4 writer).
 * Provides an input Surface for OpenGL rendering and drains encoded
 * output into an MP4 file.
 */
class VideoEncoder(
    private val config: EncoderConfig,
    private val outputFile: File
) {
    private var encoder: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var inputSurface: Surface? = null
    private var trackIndex = -1
    private var muxerStarted = false
    private val bufferInfo = MediaCodec.BufferInfo()

    val surface: Surface
        get() = inputSurface ?: throw IllegalStateException("Encoder not started")

    fun start() {
        val format = config.toMediaFormat()
        encoder = MediaCodec.createEncoderByType(config.mimeType).also { codec ->
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = codec.createInputSurface()
            codec.start()
        }
        muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        trackIndex = -1
        muxerStarted = false
        Log.d(TAG, "Encoder started: ${config.width}x${config.height} -> ${outputFile.name}")
    }

    /**
     * Drains all available encoded output. Call this after each frame render,
     * and once more with endOfStream=true when recording stops.
     */
    fun drainEncoder(endOfStream: Boolean) {
        val enc = encoder ?: return

        if (endOfStream) {
            enc.signalEndOfInputStream()
        }

        while (true) {
            val outputIndex = enc.dequeueOutputBuffer(bufferInfo, TIMEOUT_USEC)

            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                    // When draining for EOS, keep polling
                }
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (muxerStarted) {
                        throw RuntimeException("Format changed twice")
                    }
                    val newFormat = enc.outputFormat
                    trackIndex = muxer!!.addTrack(newFormat)
                    muxer!!.start()
                    muxerStarted = true
                    Log.d(TAG, "Muxer started, track=$trackIndex")
                }
                outputIndex >= 0 -> {
                    val outputBuffer = enc.getOutputBuffer(outputIndex)
                        ?: throw RuntimeException("Null output buffer at index $outputIndex")

                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        bufferInfo.size = 0
                    }

                    if (bufferInfo.size > 0 && muxerStarted) {
                        outputBuffer.position(bufferInfo.offset)
                        outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                        muxer!!.writeSampleData(trackIndex, outputBuffer, bufferInfo)
                    }

                    enc.releaseOutputBuffer(outputIndex, false)

                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        Log.d(TAG, "End of stream reached")
                        return
                    }
                }
            }
        }
    }

    fun stop() {
        drainEncoder(endOfStream = true)

        encoder?.apply {
            stop()
            release()
        }
        encoder = null
        inputSurface = null

        if (muxerStarted) {
            muxer?.stop()
        }
        muxer?.release()
        muxer = null

        Log.d(TAG, "Encoder stopped: ${outputFile.name}")
    }

    companion object {
        private const val TAG = "VideoEncoder"
        private const val TIMEOUT_USEC = 10_000L
    }
}
