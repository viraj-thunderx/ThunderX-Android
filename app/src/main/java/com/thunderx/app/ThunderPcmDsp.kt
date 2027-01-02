package com.thunderx.app

import kotlin.math.abs
import kotlin.math.pow

/**
 * In-app PCM DSP core.
 *
 * Processes interleaved float PCM supplied by Thunder X's own playback pipeline.
 * It does not capture or modify audio from other apps.
 */
class ThunderPcmDsp(
    override val channelCount: Int = 2,
    private val sampleRate: Int = 44_100
) : ThunderPcmProcessor {
    companion object {
        val CENTER_FREQUENCIES_HZ = intArrayOf(
            25, 40, 63, 100, 160, 250, 400, 630,
            1_000, 1_600, 2_500, 4_000, 6_300, 10_000, 12_500, 16_000
        )
        private const val MAX_GAIN_DB = 15f
        private const val MIN_GAIN_DB = -15f
        private const val LIMITER_CEILING = 0.98f
    }

    private data class Coefficients(
        val b0: Float, val b1: Float, val b2: Float,
        val a1: Float, val a2: Float
    )

    private data class State(var z1: Float = 0f, var z2: Float = 0f)

    private val gainsDb = FloatArray(CENTER_FREQUENCIES_HZ.size)
    private val coefficients = Array(CENTER_FREQUENCIES_HZ.size) { index ->
        peakingCoefficients(CENTER_FREQUENCIES_HZ[index], 0f)
    }
    private val states = Array(CENTER_FREQUENCIES_HZ.size) {
        Array(channelCount.coerceAtLeast(1)) { State() }
    }
    private var preampDb = 0f
    private var limiterGain = 1f

    init {
        require(channelCount in 1..2) { "Only mono and stereo PCM are supported" }
        require(sampleRate >= 8_000) { "Sample rate is too low" }
    }

    @Synchronized
    override fun setPreampDb(value: Float) {
        preampDb = (if (value.isFinite()) value else 0f).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
    }

    @Synchronized
    fun setBandGainDb(band: Int, value: Float) {
        require(band in CENTER_FREQUENCIES_HZ.indices)
        val gain = (if (value.isFinite()) value else 0f).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        gainsDb[band] = gain
        coefficients[band] = peakingCoefficients(CENTER_FREQUENCIES_HZ[band], gain)
    }

    @Synchronized
    override fun reset() {
        preampDb = 0f
        for (i in gainsDb.indices) {
            gainsDb[i] = 0f
            coefficients[i] = peakingCoefficients(CENTER_FREQUENCIES_HZ[i], 0f)
            for (state in states[i]) {
                state.z1 = 0f
                state.z2 = 0f
            }
        }
        limiterGain = 1f
    }

    /**
     * Processes interleaved mono/stereo float PCM in place.
     * Input/output should normally be normalized to [-1.0, 1.0].
     */
    @Synchronized
    override fun process(buffer: FloatArray, frameCount: Int) {
        require(frameCount >= 0 && frameCount * channelCount <= buffer.size)
        val preamp = 10.0.pow((preampDb / 20.0).toDouble()).toFloat()
        val release = 0.0025f

        for (frame in 0 until frameCount) {
            val base = frame * channelCount
            var framePeak = 0f
            for (channel in 0 until channelCount) {
                val sampleIndex = base + channel
                var sample = buffer[sampleIndex]
                if (!sample.isFinite()) {
                    sample = 0f
                    for (band in states.indices) {
                        states[band][channel].z1 = 0f
                        states[band][channel].z2 = 0f
                    }
                }
                sample *= preamp
                for (band in coefficients.indices) {
                    val c = coefficients[band]
                    val s = states[band][channel]
                    val output = c.b0 * sample + s.z1
                    if (output.isFinite()) {
                        s.z1 = c.b1 * sample - c.a1 * output + s.z2
                        s.z2 = c.b2 * sample - c.a2 * output
                        sample = output
                    } else {
                        s.z1 = 0f
                        s.z2 = 0f
                        sample = 0f
                    }
                }
                if (!sample.isFinite()) sample = 0f
                buffer[sampleIndex] = sample
                framePeak = maxOf(framePeak, abs(sample))
            }

            val targetGain = if (framePeak > LIMITER_CEILING) LIMITER_CEILING / framePeak else 1f
            // Reduce gain immediately on peaks; smooth only the recovery.
            // This avoids relying on hard clipping during the attack phase.
            if (targetGain < limiterGain) {
                limiterGain = targetGain
            } else {
                limiterGain += (targetGain - limiterGain) * release
            }
            for (channel in 0 until channelCount) {
                buffer[base + channel] = (buffer[base + channel] * limiterGain)
                    .coerceIn(-LIMITER_CEILING, LIMITER_CEILING)
            }
        }
    }

    private fun peakingCoefficients(frequencyHz: Int, gainDb: Float): Coefficients {
        val frequency = frequencyHz.coerceIn(20, (sampleRate / 2) - 100).toDouble()
        val a = 10.0.pow(gainDb.toDouble() / 40.0)
        val omega = 2.0 * Math.PI * frequency / sampleRate
        val cosine = kotlin.math.cos(omega)
        val sine = kotlin.math.sin(omega)
        val q = 1.0
        val alpha = sine / (2.0 * q)
        val a0 = 1.0 + alpha / a
        return Coefficients(
            ((1.0 + alpha * a) / a0).toFloat(),
            ((-2.0 * cosine) / a0).toFloat(),
            ((1.0 - alpha * a) / a0).toFloat(),
            ((-2.0 * cosine) / a0).toFloat(),
            ((1.0 - alpha / a) / a0).toFloat()
        )
    }
}
