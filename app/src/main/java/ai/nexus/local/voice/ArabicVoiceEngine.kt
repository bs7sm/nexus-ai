package ai.nexus.local.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/** Fully offline Arabic ASR (Moonshine v2) and Arabic TTS (Supertonic 3). */
class ArabicVoiceEngine(context: Context) {
    private val appContext = context.applicationContext

    @Volatile private var activeRecorder: AudioRecord? = null
    @Volatile private var activeTrack: AudioTrack? = null

    suspend fun captureAndTranscribe(): String? = withContext(Dispatchers.IO) {
        val samples = captureUtterance() ?: return@withContext null
        currentCoroutineContext().ensureActive()

        val root = "audio_models/sherpa-onnx-moonshine-base-ar-quantized-2026-02-27"
        val config = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                moonshine = OfflineMoonshineModelConfig(
                    encoder = "$root/encoder_model.ort",
                    mergedDecoder = "$root/decoder_model_merged.ort"
                ),
                tokens = "$root/tokens.txt",
                numThreads = 2,
                provider = "cpu"
            )
        )

        val recognizer = OfflineRecognizer(appContext.assets, config)
        try {
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples, SAMPLE_RATE)
                recognizer.decode(stream)
                recognizer.getResult(stream).text.trim()
            } finally {
                stream.release()
            }
        } finally {
            recognizer.release()
        }
    }

    private suspend fun captureUtterance(): FloatArray? = withContext(Dispatchers.IO) {
        val minBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        check(minBytes > 0) { "تعذر تهيئة ميكروفون الهاتف" }

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBytes, FRAME_SAMPLES * 4)
        )
        check(recorder.state == AudioRecord.STATE_INITIALIZED) {
            "لم يتمكن التطبيق من فتح الميكروفون"
        }
        activeRecorder = recorder

        val frame = ShortArray(FRAME_SAMPLES)
        val collected = ArrayList<Float>(SAMPLE_RATE * 8)
        var speechStarted = false
        var quietSamples = 0
        var waitingSamples = 0

        try {
            recorder.startRecording()
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = recorder.read(frame, 0, frame.size)
                if (count < 0) throw IllegalStateException("فشل تسجيل الصوت: $count")
                if (count == 0) continue

                var energy = 0.0
                for (i in 0 until count) {
                    val value = frame[i].toFloat() / 32768f
                    energy += value * value
                }
                val rms = sqrt(energy / count).toFloat()

                if (!speechStarted) {
                    waitingSamples += count
                    if (rms >= SPEECH_THRESHOLD) {
                        speechStarted = true
                        for (i in 0 until count) collected.add(frame[i].toFloat() / 32768f)
                    } else if (waitingSamples >= MAX_WAIT_SAMPLES) {
                        return@withContext null
                    }
                } else {
                    for (i in 0 until count) collected.add(frame[i].toFloat() / 32768f)
                    quietSamples = if (rms < SILENCE_THRESHOLD) quietSamples + count else 0
                    if (quietSamples >= END_SILENCE_SAMPLES || collected.size >= MAX_UTTERANCE_SAMPLES) break
                }
            }
            if (!speechStarted || collected.size < MIN_UTTERANCE_SAMPLES) null
            else collected.toFloatArray()
        } finally {
            runCatching { if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop() }
            recorder.release()
            if (activeRecorder === recorder) activeRecorder = null
        }
    }

    suspend fun speakArabic(text: String) = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext
        val root = "audio_models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11"
        val model = OfflineTtsSupertonicModelConfig(
            durationPredictor = "$root/duration_predictor.int8.onnx",
            textEncoder = "$root/text_encoder.int8.onnx",
            vectorEstimator = "$root/vector_estimator.int8.onnx",
            vocoder = "$root/vocoder.int8.onnx",
            ttsJson = "$root/tts.json",
            unicodeIndexer = "$root/unicode_indexer.bin",
            voiceStyle = "$root/voice.bin"
        )
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                supertonic = model,
                numThreads = 2,
                debug = false,
                provider = "cpu"
            )
        )
        val tts = OfflineTts(appContext.assets, config)
        try {
            currentCoroutineContext().ensureActive()
            val generated = tts.generateWithConfig(
                text.take(1800),
                GenerationConfig(
                    sid = 0,
                    speed = 1.0f,
                    numSteps = 8,
                    extra = mapOf("lang" to "ar")
                )
            )
            play(generated.samples, generated.sampleRate)
        } finally {
            tts.release()
        }
    }

    private suspend fun play(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty()) return
        val pcm = ShortArray(samples.size) { i ->
            (samples[i].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        }
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuffer, pcm.size * 2))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        activeTrack = track
        try {
            val written = track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING)
            check(written == pcm.size) { "تعذرت كتابة الصوت الناتج إلى مشغل الهاتف" }
            track.play()
            while (track.playState == AudioTrack.PLAYSTATE_PLAYING &&
                track.playbackHeadPosition < pcm.size) {
                currentCoroutineContext().ensureActive()
                delay(25)
            }
        } finally {
            runCatching { track.stop() }
            track.release()
            if (activeTrack === track) activeTrack = null
        }
    }

    fun interruptPlayback() {
        runCatching { activeTrack?.stop() }
    }

    fun stop() {
        runCatching { activeRecorder?.stop() }
        runCatching { activeTrack?.stop() }
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val FRAME_SAMPLES = 320 // 20 ms
        private const val SPEECH_THRESHOLD = 0.014f
        private const val SILENCE_THRESHOLD = 0.010f
        private const val END_SILENCE_SAMPLES = SAMPLE_RATE * 9 / 10
        private const val MAX_WAIT_SAMPLES = SAMPLE_RATE * 12
        private const val MAX_UTTERANCE_SAMPLES = SAMPLE_RATE * 18
        private const val MIN_UTTERANCE_SAMPLES = SAMPLE_RATE / 3
    }
}
