package com.thunderx.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThunderParametricEq64Test {

    @Test
    fun exposes64AscendingLogSpacedBands() {
        val eq = ThunderParametricEq64(channelCount = 2, sampleRate = 48_000)
        val frequencies = IntArray(ThunderParametricEq64.BAND_COUNT) {
            eq.getBandFrequencyHz(it)
        }

        assertEquals(64, frequencies.size)
        assertEquals(20, frequencies.first())
        assertTrue(frequencies.last() <= 20_000)
        for (index in 1 until frequencies.size) {
            assertTrue(frequencies[index] > frequencies[index - 1])
        }
    }

    @Test
    fun zeroGainLeavesNormalPcmUnchanged() {
        val eq = ThunderParametricEq64(channelCount = 2, sampleRate = 48_000)
        val pcm = floatArrayOf(0.2f, -0.3f, 0.4f, -0.1f)

        eq.process(pcm)

        val expected = floatArrayOf(0.2f, -0.3f, 0.4f, -0.1f)
        expected.indices.forEach { assertEquals(expected[it], pcm[it], 0.00001f) }
    }

    @Test
    fun gainAndPreampAreClampedAndNonFiniteValuesAreNeutral() {
        val eq = ThunderParametricEq64(channelCount = 1, sampleRate = 44_100)
        eq.setPreampDb(Float.NaN)
        eq.setBandGainDb(12, Float.POSITIVE_INFINITY)
        eq.setBandGainDb(13, 100f)
        eq.setBandGainDb(14, -100f)

        assertEquals(0f, eq.getBandGainDb(12), 0f)
        assertEquals(15f, eq.getBandGainDb(13), 0f)
        assertEquals(-15f, eq.getBandGainDb(14), 0f)
    }

    @Test
    fun frequencyAndQAreClampedToSafeRanges() {
        val eq = ThunderParametricEq64(channelCount = 1, sampleRate = 44_100)
        eq.setBandFrequencyHz(0, 1)
        eq.setBandQ(0, 0f)
        assertEquals(20, eq.getBandFrequencyHz(0))
        assertEquals(ThunderParametricEq64.MIN_Q, eq.getBandQ(0), 0f)

        eq.setBandFrequencyHz(1, 100_000)
        eq.setBandQ(1, 100f)
        assertTrue(eq.getBandFrequencyHz(1) <= 20_000)
        assertEquals(ThunderParametricEq64.MAX_Q, eq.getBandQ(1), 0f)

        eq.setBandQ(2, Float.NaN)
        assertEquals(1f, eq.getBandQ(2), 0f)
    }

    @Test
    fun stereoChannelsKeepIndependentFilterState() {
        val eq = ThunderParametricEq64(channelCount = 2, sampleRate = 48_000)
        eq.setBandGainDb(20, 12f)
        val pcm = FloatArray(512)
        pcm[0] = 0.5f

        eq.process(pcm)

        assertTrue(pcm.filterIndexed { index, _ -> index % 2 == 1 }.all { it == 0f })
        assertTrue(pcm.filterIndexed { index, _ -> index % 2 == 0 }.any { kotlin.math.abs(it) > 0.0001f })
    }

    @Test
    fun resetRestoresAll64BandsToDefault() {
        val eq = ThunderParametricEq64(channelCount = 1, sampleRate = 44_100)
        val defaults = IntArray(64) { eq.getBandFrequencyHz(it) }
        eq.setPreampDb(12f)
        for (band in 0 until 64) {
            eq.setBandFrequencyHz(band, 100 + band)
            eq.setBandGainDb(band, 10f)
            eq.setBandQ(band, 4f)
        }

        eq.reset()

        for (band in 0 until 64) {
            assertEquals(defaults[band], eq.getBandFrequencyHz(band))
            assertEquals(0f, eq.getBandGainDb(band), 0f)
            assertEquals(1f, eq.getBandQ(band), 0f)
        }
    }

    @Test
    fun nonFinitePcmIsReplacedAndOutputRemainsLimited() {
        val eq = ThunderParametricEq64(channelCount = 1, sampleRate = 48_000)
        eq.setPreampDb(15f)
        eq.setBandGainDb(30, 15f)
        val pcm = floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, 1f, -1f)

        eq.process(pcm)

        assertTrue(pcm.all { it.isFinite() && kotlin.math.abs(it) <= 0.98f })
        assertEquals(0f, pcm[0], 0f)
        assertEquals(0f, pcm[1], 0f)
    }

    @Test
    fun invalidBandAndUnsupportedChannelsAreRejected() {
        val eq = ThunderParametricEq64(channelCount = 1, sampleRate = 44_100)
        var invalidBandRejected = false
        try {
            eq.setBandGainDb(64, 3f)
        } catch (_: IllegalArgumentException) {
            invalidBandRejected = true
        }
        assertTrue(invalidBandRejected)

        var channelCountRejected = false
        try {
            ThunderParametricEq64(channelCount = 3, sampleRate = 44_100)
        } catch (_: IllegalArgumentException) {
            channelCountRejected = true
        }
        assertTrue(channelCountRejected)

        var sampleRateRejected = false
        try {
            ThunderParametricEq64(channelCount = 1, sampleRate = 7_999)
        } catch (_: IllegalArgumentException) {
            sampleRateRejected = true
        }
        assertTrue(sampleRateRejected)
    }
}
