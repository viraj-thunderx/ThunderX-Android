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
    fun nonFiniteGainSettingsAreTreatedAsNeutral() {
        val guarded = ThunderPcmDsp(channelCount = 1, sampleRate = 44_100)
        val neutral = ThunderPcmDsp(channelCount = 1, sampleRate = 44_100)
        guarded.setPreampDb(Float.NaN)
        guarded.setBandGainDb(5, Float.NaN)
        val guardedPcm = floatArrayOf(0.2f, -0.3f, 0.1f, 0.4f)
        val neutralPcm = guardedPcm.copyOf()

        guarded.process(guardedPcm)
        neutral.process(neutralPcm)

        guardedPcm.indices.forEach {
            assertEquals(neutralPcm[it], guardedPcm[it], 0.000001f)
        }
    }

    @Test
    fun infiniteGainSettingsAreTreatedAsNeutral() {
        val guarded = ThunderPcmDsp(channelCount = 1, sampleRate = 44_100)
        val neutral = ThunderPcmDsp(channelCount = 1, sampleRate = 44_100)
        guarded.setPreampDb(Float.POSITIVE_INFINITY)
        guarded.setBandGainDb(5, Float.NEGATIVE_INFINITY)
        val guardedPcm = floatArrayOf(0.2f, -0.3f, 0.1f, 0.4f)
        val neutralPcm = guardedPcm.copyOf()

        guarded.process(guardedPcm)
        neutral.process(neutralPcm)

        guardedPcm.indices.forEach {
            assertEquals(neutralPcm[it], guardedPcm[it], 0.000001f)
        }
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
        for (band in ThunderPcmDsp.CENTER_FREQUENCIES_HZ.indices) {
            dsp.setBandGainDb(band, 10f)
        }
        dsp.process(FloatArray(128) { if (it == 0) 0.8f else 0f })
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

    @Test
    fun stereoChannelsKeepIndependentFilterState() {
        val dsp = ThunderPcmDsp(channelCount = 2, sampleRate = 48_000)
        dsp.setBandGainDb(8, 12f)
        val pcm = FloatArray(512)
        pcm[0] = 0.5f

        dsp.process(pcm)

        assertTrue(pcm.filterIndexed { index, _ -> index % 2 == 1 }.all { it == 0f })
        assertTrue(pcm.filterIndexed { index, _ -> index % 2 == 0 }.any { kotlin.math.abs(it) > 0.0001f })
    }

    @Test
    fun positiveGainInputsAreClampedToPlus15Db() {
        val clamped = ThunderPcmDsp(channelCount = 1, sampleRate = 48_000)
        val maximum = ThunderPcmDsp(channelCount = 1, sampleRate = 48_000)
        clamped.setPreampDb(100f)
        maximum.setPreampDb(15f)
        clamped.setBandGainDb(8, 100f)
        maximum.setBandGainDb(8, 15f)
        val a = FloatArray(256) { if (it == 0) 0.1f else 0f }
        val b = a.copyOf()

        clamped.process(a)
        maximum.process(b)

        a.indices.forEach { assertEquals(b[it], a[it], 0.000001f) }
    }

    @Test
    fun negativeGainInputsAreClampedToMinus15Db() {
        val clamped = ThunderPcmDsp(channelCount = 1, sampleRate = 48_000)
        val minimum = ThunderPcmDsp(channelCount = 1, sampleRate = 48_000)
        clamped.setPreampDb(-100f)
        minimum.setPreampDb(-15f)
        clamped.setBandGainDb(8, -100f)
        minimum.setBandGainDb(8, -15f)
        val a = FloatArray(256) { if (it == 0) 0.1f else 0f }
        val b = a.copyOf()

        clamped.process(a)
        minimum.process(b)

        a.indices.forEach { assertEquals(b[it], a[it], 0.000001f) }
    }

    @Test
    fun sampleRateBelowSupportedMinimumIsRejected() {
        var rejected = false
        try {
            ThunderPcmDsp(channelCount = 1, sampleRate = 7_999)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun frameCountLargerThanBufferIsRejected() {
        val dsp = ThunderPcmDsp(channelCount = 2, sampleRate = 48_000)
        var rejected = false
        try {
            dsp.process(floatArrayOf(0.1f, -0.1f), frameCount = 2)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun limiterAttacksImmediatelyAndReleasesGradually() {
        val dsp = ThunderPcmDsp(channelCount = 1, sampleRate = 48_000)
        dsp.setPreampDb(15f)
        val pcm = floatArrayOf(1f, 0.1f, 0.1f)

        dsp.process(pcm)

        assertEquals(0.98f, pcm[0], 0.0001f)
        assertTrue(pcm[1] < 0.11f)
        assertTrue(pcm[2] > pcm[1])
        assertTrue(pcm.all { it.isFinite() && kotlin.math.abs(it) <= 0.98f })
    }
}
