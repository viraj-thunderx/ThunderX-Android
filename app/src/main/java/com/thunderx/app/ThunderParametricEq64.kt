package com.thunderx.app

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/**
 * Separate 64-band parametric EQ engine.
 *
 * This engine is intentionally independent from the 16-band Advanced EQ.
 * The app can select one EQ engine at a time; callers should not run both
 * engines in series unless that is an explicitly designed audio mode.
 */
class ThunderParametricEq64(
    override val channelCount: Int = 2,
    private val sampleRate: Int = 44_100
) : ThunderPcmProcessor {
    companion object {
        const val BAND_COUNT = 64
        const val MIN_GAIN_DB = -15f
        const val MAX_GAIN_DB = 15f
        const val MIN_Q = 0.1f
        const val MAX_Q = 10f
        private const val MIN_FREQUENCY_HZ = 20
        private const val LIMITER_CEILING = 0.98f
        private const val LIMITER_RELEASE = 0.0025f

        private fun supportedMaxFrequency(sampleRate: Int): Int {
            require(sampleRate >= 8_000) { "Sample rate is too low" }
            return minOf(20_000, (sampleRate * 0.45f).toInt()).also {
                require(it > MIN_FREQUENCY_HZ) { "Sample rate cannot support the EQ frequency range" }
            }
        }
    }

    private data class Coefficients(
        val b0: Float, val b1: Float, val b2: Float,
        val a1: Float, val a2: Float
    )

    private data class State(var z1: Float = 0f, var z2: Float = 0f)

    private val maxFrequencyHz = supportedMaxFrequency(sampleRate)
    private val frequenciesHz = IntArray(BAND_COUNT) { index ->
        val ratio = index.toDouble() / (BAND_COUNT - 1).toDouble()
        (MIN_FREQUENCY_HZ * (maxFrequencyHz.toDouble() / MIN_FREQUENCY_HZ).pow(ratio))
            .toInt().coerceIn(MIN_FREQUENCY_HZ, maxFrequencyHz)
    }
    private val gainsDb = FloatArray(BAND_COUNT)
    private val qValues = FloatArray(BAND_COUNT) { 1f }
    private val coefficients = Array(BAND_COUNT) { index ->
        peakingCoefficients(frequenciesHz[index], gainsDb[index], qValues[index])
    }
    private val states = Array(BAND_COUNT) {
        Array(channelCount.coerceAtLeast(1)) { State() }
    }

    private var preampDb = 0f
    private var limiterGain = 1f

    init {
        require(channelCount in 1..2) { "Only mono and stereo PCM are supported" }
    }

    @Synchronized
    fun getBandFrequencyHz(band: Int): Int {
        require(band in 0 until BAND_COUNT)
        return frequenciesHz[band]
    }

    @Synchronized
    fun getBandGainDb(band: Int): Float {
        require(band in 0 until BAND_COUNT)
        return gainsDb[band]
    }

    @Synchronized
    fun getBandQ(band: Int): Float {
        require(band in 0 until BAND_COUNT)
        return qValues[band]
    }

    @Synchronized
    override fun setPreampDb(value: Float) {
        preampDb = finiteOrZero(value).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
    }

    @Synchronized
    fun setBandGainDb(band: Int, value: Float) {
        require(band in 0 until BAND_COUNT)
        gainsDb[band] = finiteOrZero(value).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        updateCoefficients(band)
    }

    @Synchronized
    fun setBandFrequencyHz(band: Int, value: Int) {
        require(band in 0 until BAND_COUNT)
        frequenciesHz[band] = value.coerceIn(MIN_FREQUENCY_HZ, maxFrequencyHz)
        updateCoefficients(band)
    }

    @Synchronized
    fun setBandQ(band: Int, value: Float) {
        require(band in 0 until BAND_COUNT)
        qValues[band] = (if (value.isFinite()) value else 1f).coerceIn(MIN_Q, MAX_Q)
        updateCoefficients(band)
    }

    @Synchronized
    override fun reset() {
        preampDb = 0f
        limiterGain = 1f
        for (band in 0 until BAND_COUNT) {
            frequenciesHz[band] = defaultFrequencyHz(band)
            gainsDb[band] = 0f
            qValues[band] = 1f
            coefficients[band] = peakingCoefficients(frequenciesHz[band], 0f, 1f)
            for (state in states[band]) {
                state.z1 = 0f
                state.z2 = 0f
            }
        }
    }

    /** Processes interleaved mono/stereo float PCM in place. */
    @Synchronized
    override fun process(buffer: FloatArray, frameCount: Int) {
        require(frameCount >= 0 && frameCount.toLong() * channelCount <= buffer.size.toLong())
        val preamp = 10.0.pow((preampDb / 20.0).toDouble()).toFloat()

        for (frame in 0 until frameCount) {
            val base = frame * channelCount
            var framePeak = 0f
            for (channel in 0 until channelCount) {
                val sampleIndex = base + channel
                var sample = buffer[sampleIndex]
                if (!sample.isFinite()) {
                    sample = 0f
                    for (band in 0 until BAND_COUNT) {
                        states[band][channel].z1 = 0f
                        states[band][channel].z2 = 0f
                    }
                }

                sample *= preamp
                for (band in 0 until BAND_COUNT) {
                    val c = coefficients[band]
                    val state = states[band][channel]
                    val output = c.b0 * sample + state.z1
                    if (output.isFinite()) {
                        state.z1 = c.b1 * sample - c.a1 * output + state.z2
                        state.z2 = c.b2 * sample - c.a2 * output
                        sample = output
                    } else {
                        state.z1 = 0f
                        state.z2 = 0f
                        sample = 0f
                    }
                }

                if (!sample.isFinite()) sample = 0f
                buffer[sampleIndex] = sample
                framePeak = maxOf(framePeak, abs(sample))
            }

            val targetGain = if (framePeak > LIMITER_CEILING) LIMITER_CEILING / framePeak else 1f
            limiterGain = if (targetGain < limiterGain) {
                targetGain
            } else {
                limiterGain + (targetGain - limiterGain) * LIMITER_RELEASE
            }
            for (channel in 0 until channelCount) {
                buffer[base + channel] = (buffer[base + channel] * limiterGain)
                    .coerceIn(-LIMITER_CEILING, LIMITER_CEILING)
            }
        }
    }

    private fun updateCoefficients(band: Int) {
        coefficients[band] = peakingCoefficients(
            frequenciesHz[band], gainsDb[band], qValues[band]
        )
    }

    private fun defaultFrequencyHz(band: Int): Int {
        val ratio = band.toDouble() / (BAND_COUNT - 1).toDouble()
        return (MIN_FREQUENCY_HZ * (maxFrequencyHz.toDouble() / MIN_FREQUENCY_HZ).pow(ratio))
            .toInt().coerceIn(MIN_FREQUENCY_HZ, maxFrequencyHz)
    }

    private fun peakingCoefficients(frequencyHz: Int, gainDb: Float, q: Float): Coefficients {
        val frequency = frequencyHz.coerceIn(MIN_FREQUENCY_HZ, maxFrequencyHz).toDouble()
        val amplitude = 10.0.pow(gainDb.toDouble() / 40.0)
        val omega = 2.0 * Math.PI * frequency / sampleRate
        val cosine = kotlin.math.cos(omega)
        val sine = kotlin.math.sin(omega)
        val alpha = sine / (2.0 * q.toDouble())
        val a0 = 1.0 + alpha / amplitude
        return Coefficients(
            ((1.0 + alpha * amplitude) / a0).toFloat(),
            ((-2.0 * cosine) / a0).toFloat(),
            ((1.0 - alpha * amplitude) / a0).toFloat(),
            ((-2.0 * cosine) / a0).toFloat(),
            ((1.0 - alpha / amplitude) / a0).toFloat()
        )
    }

    private fun finiteOrZero(value: Float): Float = if (value.isFinite()) value else 0f
}
