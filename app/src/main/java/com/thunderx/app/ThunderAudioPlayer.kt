package com.thunderx.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.net.Uri
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Own-file playback path: decode audio to PCM, process it in ThunderPcmDsp,
 * then write processed PCM to AudioTrack. This does not process other apps.
 */
class ThunderAudioPlayer(private val context: Context) {
    private class PlaybackSession {
        val cancelled = AtomicBoolean(false)
        @Volatile var dsp: ThunderPcmProcessor? = null
        @Volatile var track: AudioTrack? = null
        @Volatile var worker: Thread? = null
    }

    @Volatile private var activeSession: PlaybackSession? = null
    private val savedBandGainsDb = FloatArray(16)
    private val savedParametricGainsDb = FloatArray(ThunderParametricEq64.BAND_COUNT)
    private val savedParametricFrequenciesHz = IntArray(ThunderParametricEq64.BAND_COUNT)
    private val savedParametricQ = FloatArray(ThunderParametricEq64.BAND_COUNT) { 1f }
    private var useParametricEq64 = false
    private var savedPreampDb = 0f
    @Volatile private var dspEnabled = true

    @Synchronized
    fun play(uri: Uri, onStatus: (String) -> Unit = {}) {
        stop()
        val session = PlaybackSession()
        activeSession = session
        session.worker = thread(name = "ThunderX-Audio", start = true) {
            var extractor: MediaExtractor? = null
            var decoder: MediaCodec? = null
            var audioTrack: AudioTrack? = null
            try {
                extractor = MediaExtractor()
                extractor.setDataSource(context, uri, null)
                var audioMime: String? = null
                var selectedTrack = -1
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        audioMime = mime
                        selectedTrack = i
                        break
                    }
                }
                require(selectedTrack >= 0 && audioMime != null) { "या फाइलमध्ये ऑडिओ ट्रॅक सापडला नाही." }
                extractor.selectTrack(selectedTrack)
                decoder = MediaCodec.createDecoderByType(audioMime!!)
                decoder.configure(extractor.getTrackFormat(selectedTrack), null, null, 0)
                decoder.start()

                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var sampleRate = 44_100
                var channels = 2
                var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

                while (!outputDone && !session.cancelled.get()) {
                    if (!inputDone) {
                        val inputIndex = decoder.dequeueInputBuffer(10_000)
                        if (inputIndex >= 0) {
                            val inputBuffer = decoder.getInputBuffer(inputIndex)!!
                            val size = extractor.readSampleData(inputBuffer, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    when (val outputIndex = decoder.dequeueOutputBuffer(info, 10_000)) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val format = decoder.outputFormat
                            sampleRate = format.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
                            channels = format.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                            require(channels in 1..2) { "या फाइलमध्ये mono/stereo ऑडिओच सपोर्ट आहे." }
                            if (format.containsKey(android.media.MediaFormat.KEY_PCM_ENCODING)) {
                                pcmEncoding = format.getInteger(android.media.MediaFormat.KEY_PCM_ENCODING)
                            }
                            require(pcmEncoding == AudioFormat.ENCODING_PCM_16BIT ||
                                pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) { "या PCM फॉरमॅटला अजून सपोर्ट नाही." }
                            if (session.cancelled.get()) break
                            val newDsp = synchronized(this@ThunderAudioPlayer) {
                                val processor: ThunderPcmProcessor = if (useParametricEq64) {
                                    ThunderParametricEq64(channels, sampleRate).also { engine ->
                                        engine.setPreampDb(savedPreampDb)
                                        savedParametricGainsDb.forEachIndexed { index, gain ->
                                            engine.setBandGainDb(index, gain)
                                        }
                                        savedParametricFrequenciesHz.forEachIndexed { index, frequency ->
                                            if (frequency > 0) engine.setBandFrequencyHz(index, frequency)
                                        }
                                        savedParametricQ.forEachIndexed { index, q ->
                                            engine.setBandQ(index, q)
                                        }
                                    }
                                } else {
                                    ThunderPcmDsp(channels, sampleRate).also { engine ->
                                        engine.setPreampDb(savedPreampDb)
                                        savedBandGainsDb.forEachIndexed { index, gain ->
                                            engine.setBandGainDb(index, gain)
                                        }
                                    }
                                }
                                session.dsp = processor
                                processor
                            }
                            // A decoder may report a changed output format more than once.
                            // Release the previous track before creating its replacement.
                            audioTrack?.let { previousTrack ->
                                try { previousTrack.pause() } catch (_: Throwable) {}
                                try { previousTrack.flush() } catch (_: Throwable) {}
                                try { previousTrack.stop() } catch (_: Throwable) {}
                                try { previousTrack.release() } catch (_: Throwable) {}
                            }
                            audioTrack = null
                            session.track = null

                            val channelMask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
                            val minBytes = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
                            require(minBytes > 0) { "फोनचा ऑडिओ आउटपुट सुरू करता आला नाही." }
                            audioTrack = AudioTrack.Builder()
                                .setAudioAttributes(
                                    AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_MEDIA)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                        .build()
                                )
                                .setAudioFormat(
                                    AudioFormat.Builder()
                                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                        .setSampleRate(sampleRate)
                                        .setChannelMask(channelMask)
                                        .build()
                                )
                                .setBufferSizeInBytes(minBytes * 2)
                                .setTransferMode(AudioTrack.MODE_STREAM)
                                .build()
                            session.track = audioTrack
                            if (session.cancelled.get()) {
                                try { audioTrack?.pause() } catch (_: Throwable) {}
                                break
                            }
                            val started = synchronized(this@ThunderAudioPlayer) {
                                if (session.cancelled.get()) {
                                    false
                                } else {
                                    audioTrack!!.play()
                                    true
                                }
                            }
                            if (!started) break
                            if (activeSession === session && !session.cancelled.get()) {
                                onStatus("Thunder X प्लेयर सुरू आहे")
                            }
                        }
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        else -> if (outputIndex >= 0) {
                            val outputBuffer = decoder.getOutputBuffer(outputIndex)!!
                            if (info.size > 0 && audioTrack != null && !session.cancelled.get()) {
                                outputBuffer.position(info.offset)
                                outputBuffer.limit(info.offset + info.size)
                                val bytes = outputBuffer.slice().order(ByteOrder.LITTLE_ENDIAN)
                                if (pcmEncoding == AudioFormat.ENCODING_PCM_16BIT) {
                                    val sampleCount = bytes.remaining() / 2
                                    val samples = FloatArray(sampleCount) { (bytes.short / 32768f).coerceIn(-1f, 1f) }
                                    val frameCount = samples.size / channels
                                    if (dspEnabled) session.dsp?.process(samples, frameCount)
                                    val pcm = ShortArray(frameCount * channels) { i ->
                                        (samples[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                                    }
                                    writePcm(audioTrack!!, pcm, session)
                                } else {
                                    val sampleCount = bytes.remaining() / 4
                                    val samples = FloatArray(sampleCount) { bytes.float.coerceIn(-1f, 1f) }
                                    val frameCount = samples.size / channels
                                    if (dspEnabled) session.dsp?.process(samples, frameCount)
                                    val pcm = ShortArray(frameCount * channels) { i ->
                                        (samples[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                                    }
                                    writePcm(audioTrack!!, pcm, session)
                                }
                            }
                            outputDone = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            decoder.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }
                if (!session.cancelled.get() && activeSession === session) onStatus("प्ले पूर्ण झाले")
            } catch (error: Throwable) {
                if (!session.cancelled.get() && activeSession === session) {
                    onStatus("प्लेयर त्रुटी: " + (error.message ?: "अज्ञात त्रुटी"))
                }
            } finally {
                try { audioTrack?.stop() } catch (_: Throwable) {}
                try { audioTrack?.release() } catch (_: Throwable) {}
                session.track = null
                try { decoder?.stop() } catch (_: Throwable) {}
                try { decoder?.release() } catch (_: Throwable) {}
                try { extractor?.release() } catch (_: Throwable) {}
                session.dsp = null
                synchronized(this@ThunderAudioPlayer) {
                    if (activeSession === session) activeSession = null
                }
            }
        }
    }


    private fun writePcm(track: AudioTrack, pcm: ShortArray, session: PlaybackSession) {
        var offset = 0
        while (offset < pcm.size && !session.cancelled.get()) {
            val written = track.write(pcm, offset, pcm.size - offset, AudioTrack.WRITE_BLOCKING)
            if (written <= 0) {
                if (session.cancelled.get()) return
                throw IllegalStateException("ऑडिओ आउटपुटमध्ये डेटा लिहिता आला नाही (code $written).")
            }
            offset += written
        }
    }

    @Synchronized
    fun setDspEnabled(enabled: Boolean) {
        dspEnabled = enabled
    }

    /** Selects the engine for the next playback session; current playback is unchanged. */
    @Synchronized
    fun setParametricEq64Enabled(enabled: Boolean) {
        useParametricEq64 = enabled
    }

    @Synchronized
    fun setParametricBandGainDb(band: Int, gainDb: Int) {
        if (band !in savedParametricGainsDb.indices) return
        val gain = gainDb.coerceIn(-15, 15).toFloat()
        savedParametricGainsDb[band] = gain
        (activeSession?.dsp as? ThunderParametricEq64)?.setBandGainDb(band, gain)
    }

    @Synchronized
    fun setParametricBandFrequencyHz(band: Int, frequencyHz: Int) {
        if (band !in savedParametricFrequenciesHz.indices) return
        val frequency = frequencyHz.coerceAtLeast(20)
        savedParametricFrequenciesHz[band] = frequency
        (activeSession?.dsp as? ThunderParametricEq64)?.setBandFrequencyHz(band, frequency)
    }

    @Synchronized
    fun setParametricBandQ(band: Int, q: Float) {
        if (band !in savedParametricQ.indices) return
        val safeQ = if (q.isFinite()) q.coerceIn(0.1f, 10f) else 1f
        savedParametricQ[band] = safeQ
        (activeSession?.dsp as? ThunderParametricEq64)?.setBandQ(band, safeQ)
    }

    @Synchronized
    fun setBandGainDb(band: Int, gainDb: Int) {
        if (band !in savedBandGainsDb.indices) return
        val gain = gainDb.coerceIn(-15, 15).toFloat()
        savedBandGainsDb[band] = gain
        activeSession?.dsp?.setBandGainDb(band, gain)
    }

    @Synchronized
    fun setPreampDb(gainDb: Int) {
        val gain = gainDb.coerceIn(-15, 15).toFloat()
        savedPreampDb = gain
        activeSession?.dsp?.setPreampDb(gain)
    }

    @Synchronized
    fun resetEq() {
        savedPreampDb = 0f
        savedBandGainsDb.fill(0f)
        savedParametricGainsDb.fill(0f)
        savedParametricFrequenciesHz.fill(0)
        savedParametricQ.fill(1f)
        activeSession?.dsp?.reset()
    }

    @Synchronized
    fun stop() {
        val session = activeSession ?: return
        session.cancelled.set(true)
        try { session.track?.pause() } catch (_: Throwable) {}
        try { session.track?.flush() } catch (_: Throwable) {}
        activeSession = null
    }
}
