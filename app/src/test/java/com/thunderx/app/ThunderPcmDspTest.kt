package com.thunderx.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThunderPcmDspTest {

    @Test
    fun zeroGainLeavesNormalPcmUnchanged() {
        val dsp = ThunderPcmDsp(channelCount = 2, sampleRate = 48_000)
        val pcm = floatArrayOf(0.25f, -0.5f, 0.75f, -0.125f)

        dsp.process(pcm)

        val expected = floatArrayOf(0.25f, -0.5f, 0.75f, -0.125f)
        expected.indices.forEach { assertEquals(expected[it], pcm[it], 0.00001f) }
    }

    @Test
    fun nonFiniteInputIsReplacedWithFiniteOutput() {
        val dsp = ThunderPcmDsp(channelCount = 1, sampleRate = 44_100)
        val pcm = floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 0.2f)

        dsp.process(pcm)

        assertTrue(pcm.all { it.isFinite() })
        assertEquals(0f, pcm[0], 0f)
        assertEquals(0f, pcm[1], 0f)
        assertEquals(0f, pcm[2], 0f)
        assertEquals(0.2f, pcm[3], 0.00001f)
    }

    @Test
    fun limiterKeepsOutputInsideCeiling() {
        val dsp = ThunderPcmDsp(channelCount = 2, sampleRate = 48_000)
        dsp.setPreampDb(15f)
        val pcm = FloatArray(2_000) { if (it % 2 == 0) 1f else -1f }

        dsp.process(pcm)

        assertTrue(pcm.all { it.isFinite() && kotlin.math.abs(it) <= 0.98f })
    }

    @Test
    fun resetRestoresFlatPcmProcessing() {
        val dsp = ThunderPcmDsp(channelCount = 1, sampleRate = 44_100)
        dsp.setPreampDb(12f)
        dsp.setBandGainDb(4, 10f)
        dsp.reset()
        val pcm = floatArrayOf(0.3f, -0.4f, 0.1f)

        dsp.process(pcm)

        assertEquals(0.3f, pcm[0], 0.00001f)
        assertEquals(-0.4f, pcm[1], 0.00001f)
        assertEquals(0.1f, pcm[2], 0.00001f)
    }

    @Test
    fun processingOnlyTouchesRequestedFrames() {
        val dsp = ThunderPcmDsp(channelCount = 2, sampleRate = 44_100)
        val pcm = floatArrayOf(0.1f, -0.2f, 0.3f, -0.4f, 0.7f)

        dsp.process(pcm, frameCount = 2)

        assertEquals(0.7f, pcm[4], 0f)
    }

    @Test
    fun unsupportedChannelCountIsRejected() {
        var rejected = false
        try {
            ThunderPcmDsp(channelCount = 3, sampleRate = 44_100)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertFalse(!rejected)
    }
}
