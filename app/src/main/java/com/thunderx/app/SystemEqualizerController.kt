package com.thunderx.app

import android.media.audiofx.Equalizer
import kotlin.math.abs

/**
 * Best-effort Android output-mix equalizer.
 * Android devices may reject session 0 or expose a different number of bands.
 * This is not a guaranteed 16-band DSP implementation.
 */
class SystemEqualizerController {
    private var effect: Equalizer? = null

    fun open(): Boolean {
        return try {
            effect = Equalizer(0, 0).apply { enabled = true }
            true
        } catch (_: Throwable) {
            effect = null
            false
        }
    }

    fun isAvailable(): Boolean = effect != null

    fun bandCount(): Int = try {
        effect?.numberOfBands?.toInt() ?: 0
    } catch (_: Throwable) {
        0
    }

    fun setGainForFrequency(frequencyHz: Int, gainDb: Int): Boolean {
        return try {
            val eq = effect ?: return false
            val count = eq.numberOfBands.toInt()
            if (count <= 0) return false
            var nearest: Short = 0
            var distance = Int.MAX_VALUE
            for (i in 0 until count) {
                val range = eq.getBandFreqRange(i.toShort())
                val centerHz = ((range[0].toInt() + range[1].toInt()) / 2) / 1000
                val delta = abs(centerHz - frequencyHz)
                if (delta < distance) {
                    distance = delta
                    nearest = i.toShort()
                }
            }
            val limits = eq.bandLevelRange
            val requestedMb = gainDb * 100
            val clamped = requestedMb.coerceIn(limits[0].toInt(), limits[1].toInt()).toShort()
            eq.setBandLevel(nearest, clamped)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun close() {
        try {
            effect?.release()
        } catch (_: Throwable) {
        }
        effect = null
    }
}
