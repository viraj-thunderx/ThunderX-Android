package com.thunderx.app

/**
 * Common contract for Thunder X's mutually exclusive in-app PCM EQ engines.
 * Audio samples are interleaved mono/stereo float PCM and are processed in place.
 */
interface ThunderPcmProcessor {
    val channelCount: Int
    fun setPreampDb(value: Float)
    fun reset()
    fun process(buffer: FloatArray, frameCount: Int = buffer.size / channelCount)
}
