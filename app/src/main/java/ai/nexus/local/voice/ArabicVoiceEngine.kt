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
import java.io.File

/** Fully offline Arabic ASR (Moonshine v2) and Arabic TTS (Supertonic 3). */
class ArabicVoiceEngine(context: Context) {
    private val appContext = context.applicationContext

    @Volatile private var activeRecorder: AudioRecord? = null
    @Volatile private var activeTrack: AudioTrack? = null

    /*
     * sherpa-onnx v2.0.4 Java API loads models from filesystem paths.
     * Copy bundled assets once into app-private storage before creating engines.
     */
    private suspend fun materializeAssetTree(assetPath: String): File =
        withContext(Dispatchers.IO) {
            val target = File(appContext.filesDir, assetPath)
            copyAssetDirectoryIfNeeded(assetPath, target)
            check(target.exists() && target.isDirectory) {
                "تعذر تجهيز ملفات النموذج الصوتي: $assetPath"
            }
            target
        }

    private fun copyAssetDirectoryIfNeeded(assetPath: String, target: File) {
        val children = appContext.assets.list(assetPath) ?: emptyArray()
        if (children.isNotEmpty()) {
            if (!target.exists()) check(target.mkdirs() || target.isDirectory) {
                "تعذر إنشاء مجلد ملفات الصوت"
            }
            for (child in children) {
                val childAsset = "$assetPath/$child"
                copyAssetDirectoryIfNeeded(childAsset, File(target, child))
            }
        } else {
            if (target.isFile && target.length() > 0L) return
            target.parentFile?.let {
                check(it.exists() || it.mkdirs()) { "تعذر إنشاء مجلد ملفات الصوت" }
            }
            appContext.assets.open(assetPath).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            check(target.isFile && target.length() > 0L) {
                "ملف صوتي ناقص أو فارغ: $assetPath"
            }
        }
    }

    suspend fun captureAndTranscribe(): String? = withContext(Dispatchers.IO) {
        val samples = captureUtterance() ?: return@withContext null
        currentCoroutineContext().ensureActive()

        val rootName = "audio_models/sherpa-onnx-moonshine-base-ar-quantized-2026-02-27"
        val root = materializeAssetTree(rootName)
        val encoder = File(root, "encoder_model.ort")
        val decoder = File(root, "decoder_model_merged.ort")
        val tokens = File(root, "tokens.txt")
        check(encoder.isFile && decoder.isFile && tokens.isFile) {
            "ملفات نموذج التعرف على الكلام العربي غير مكتملة"
        }

        val moonshine = OfflineMoonshineModelConfig.builder()
            .setEncoder(encoder.absolutePath)
            .setMergedDecoder(decoder.absolutePath)
            .build()

        val modelConfig = OfflineModelConfig.builder()
            .setMoonshine(moonshine)
            .setTokens(tokens.absolutePath)
            .setNumThreads(2)
            .setProvider("cpu")
            .build()

        val config = OfflineRecognizerConfig.builder()
            .setOfflineModelConfig(modelConfig)
            .setDecodingMethod("greedy_search")
            .build()

        val recognizer = OfflineRecognizer(config)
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
                    if (quietSamples >= END_SILENCE_SAMPLES ||
                        collected.size >= MAX_UTTERANCE_SAMPLES
                    ) break
                }
            }
            if (!speechStarted || collected.size < MIN_UTTERANCE_SAMPLES) null
            else collected.toFloatArray()
        } finally {
            runCatching {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
            }
            recorder.release()
            if (activeRecorder === recorder) activeRecorder = null
        }
    }

    suspend fun speakArabic(text: String) = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext

        val rootName = "audio_models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11"
        val root = materializeAssetTree(rootName)

        fun modelFile(name: String) = File(root, name).absolutePath

        val supertonic = OfflineTtsSupertonicModelConfig.builder()
            .setDurationPredictor(modelFile("duration_predictor.int8.onnx"))
            .setTextEncoder(modelFile("text_encoder.int8.onnx"))
            .setVectorEstimator(modelFile("vector_estimator.int8.onnx"))
            .setVocoder(modelFile("vocoder.int8.onnx"))
            .setTtsJson(modelFile("tts.json"))
            .setUnicodeIndexer(modelFile("unicode_indexer.bin"))
            .setVoiceStyle(modelFile("voice.bin"))
            .build()

        val modelConfig = OfflineTtsModelConfig.builder()
            .setSupertonic(supertonic)
            .setNumThreads(2)
            .setDebug(false)
            .setProvider("cpu")
            .build()

        val config = OfflineTtsConfig.builder()
            .setModel(modelConfig)
            .build()

        val requiredFiles = listOf(
            "duration_predictor.int8.onnx",
            "text_encoder.int8.onnx",
            "vector_estimator.int8.onnx",
            "vocoder.int8.onnx",
            "tts.json",
            "unicode_indexer.bin",
            "voice.bin"
        )
        check(requiredFiles.all { File(root, it).isFile }) {
            "ملفات النطق العربي غير مكتملة"
        }

        val tts = OfflineTts(config)
        try {
            currentCoroutineContext().ensureActive()
            val generation = GenerationConfig().apply {
                setSid(0)
                setSpeed(1.0f)
                setNumSteps(8)
                setExtra(mapOf("lang" to "ar"))
            }
            val generated = tts.generateWithConfig(text.take(1800), generation)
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
                track.playbackHeadPosition < pcm.size
            ) {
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
        private const val FRAME_SAMPLES = 320
        private const val SPEECH_THRESHOLD = 0.014f
        private const val SILENCE_THRESHOLD = 0.010f
        private const val END_SILENCE_SAMPLES = SAMPLE_RATE * 9 / 10
        private const val MAX_WAIT_SAMPLES = SAMPLE_RATE * 12
        private const val MAX_UTTERANCE_SAMPLES = SAMPLE_RATE * 18
        private const val MIN_UTTERANCE_SAMPLES = SAMPLE_RATE / 3
    }
}
