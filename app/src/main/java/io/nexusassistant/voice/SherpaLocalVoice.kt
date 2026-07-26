/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.Process
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fully local Russian speech recognition.
 *
 * Silero VAD cuts the microphone stream into utterances and the Russian
 * Zipformer transcribes only the finished utterance. No network permission is
 * present in the application manifest.
 */
class SherpaRussianSpeechInput(context: Context) : LocalSpeechInput {
    private val appContext = context.applicationContext
    private val voicePack = VoicePackStore(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "nexus-local-asr").apply { isDaemon = true }
    }
    private val listening = AtomicBoolean(false)

    @Volatile
    private var destroyed = false

    @Volatile
    private var activeRecorder: AudioRecord? = null

    private var recognizer: OfflineRecognizer? = null
    private var vad: Vad? = null

    override val isAvailable: Boolean
        get() = voicePack.isInstalled

    override fun listen(
        onText: (String) -> Unit,
        reportError: (String) -> Unit,
        onReady: () -> Unit,
        onPartial: (String) -> Unit,
        onFinished: () -> Unit,
    ) {
        if (!isAvailable) {
            reportError("Локальная русская модель речи не установлена.")
            onFinished()
            return
        }
        if (appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            reportError("Нет разрешения на микрофон.")
            onFinished()
            return
        }
        if (!listening.compareAndSet(false, true)) {
            reportError("Микрофон уже слушает.")
            onFinished()
            return
        }

        worker.execute {
            var deliveredResult = false
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                ensureModels()
                if (destroyed) return@execute

                val recorder = createRecorder()
                activeRecorder = recorder
                vad?.reset()
                recorder.startRecording()
                post(onReady)

                val buffer = ShortArray(VAD_WINDOW_SAMPLES)
                val deadline = System.currentTimeMillis() + LISTEN_TIMEOUT_MS
                while (!destroyed && listening.get() && System.currentTimeMillis() < deadline) {
                    val count = recorder.read(buffer, 0, buffer.size)
                    if (count <= 0) continue

                    val samples = FloatArray(count) { index -> buffer[index] / 32768f }
                    val detector = requireNotNull(vad)
                    detector.acceptWaveform(samples)
                    if (!detector.empty()) {
                        val segment = detector.front()
                        detector.pop()
                        val text = recognize(segment.samples).trim()
                        if (text.isBlank()) post { reportError("Я ничего не расслышал.") }
                        else {
                            deliveredResult = true
                            post { onPartial(text) }
                            post { onText(text) }
                        }
                        break
                    }
                }
                if (!deliveredResult && !destroyed) {
                    post { reportError("Пока тихо. Я продолжаю слушать.") }
                }
            } catch (error: Throwable) {
                if (!destroyed) {
                    post {
                        reportError(
                            "Локальный голос временно не запустился: " +
                                (error.message ?: error.javaClass.simpleName),
                        )
                    }
                }
            } finally {
                stopRecorder()
                listening.set(false)
                post(onFinished)
            }
        }
    }

    override fun destroy() {
        destroyed = true
        listening.set(false)
        stopRecorder()
        worker.execute {
            vad?.release()
            vad = null
            recognizer?.release()
            recognizer = null
        }
        worker.shutdown()
    }

    private fun ensureModels() {
        if (vad == null) {
            vad = Vad(
                config = VadModelConfig(
                    sileroVadModelConfig = SileroVadModelConfig(
                        model = voicePack.modelPath("$ASR_DIR/silero_vad.onnx"),
                        threshold = 0.5f,
                        minSilenceDuration = 0.65f,
                        minSpeechDuration = 0.2f,
                        windowSize = VAD_WINDOW_SAMPLES,
                        maxSpeechDuration = 12f,
                    ),
                    sampleRate = SAMPLE_RATE,
                    numThreads = 1,
                    provider = "cpu",
                ),
            )
        }
        if (recognizer == null) {
            recognizer = OfflineRecognizer(
                config = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = OfflineModelConfig(
                        transducer = OfflineTransducerModelConfig(
                            encoder = voicePack.modelPath("$ASR_DIR/encoder.int8.onnx"),
                            decoder = voicePack.modelPath("$ASR_DIR/decoder.onnx"),
                            joiner = voicePack.modelPath("$ASR_DIR/joiner.int8.onnx"),
                        ),
                        numThreads = 2,
                        provider = "cpu",
                        tokens = voicePack.modelPath("$ASR_DIR/tokens.txt"),
                    ),
                    decodingMethod = "greedy_search",
                    maxActivePaths = 4,
                ),
            )
        }
    }

    private fun recognize(samples: FloatArray): String {
        val engine = requireNotNull(recognizer)
        val stream = engine.createStream()
        return try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            engine.decode(stream)
            engine.getResult(stream).text
        } finally {
            stream.release()
        }
    }

    private fun createRecorder(): AudioRecord {
        val minimum = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        check(minimum > 0) { "Устройство не открыло микрофон 16 кГц." }
        return AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minimum * 2, VAD_WINDOW_SAMPLES * 4),
        ).also {
            check(it.state == AudioRecord.STATE_INITIALIZED) {
                "Микрофон не инициализировался."
            }
        }
    }

    private fun stopRecorder() {
        val recorder = activeRecorder ?: return
        activeRecorder = null
        runCatching {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
        }
        runCatching { recorder.release() }
    }

    private fun post(action: () -> Unit) {
        mainHandler.post(action)
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val VAD_WINDOW_SAMPLES = 512
        const val LISTEN_TIMEOUT_MS = 12_000L
        const val ASR_DIR = "asr"
    }
}

/**
 * Natural Russian speech generated entirely on the device by Supertonic 3.
 */
class SherpaRussianTts(context: Context) {
    private val appContext = context.applicationContext
    private val voicePack = VoicePackStore(appContext)
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "nexus-local-tts").apply { isDaemon = true }
    }

    @Volatile
    private var destroyed = false

    @Volatile
    private var activeTrack: AudioTrack? = null

    private var engine: OfflineTts? = null

    val isAvailable: Boolean
        get() = voicePack.isInstalled

    fun speak(text: String): Boolean {
        if (!isAvailable || text.isBlank() || destroyed) return false
        worker.execute {
            try {
                val tts = ensureEngine()
                val audio = tts.generateWithConfig(
                    text = text,
                    config = GenerationConfig(
                        speed = 0.96f,
                        sid = NEXUS_SPEAKER_ID,
                        numSteps = 8,
                        extra = mapOf("lang" to "ru"),
                    ),
                )
                if (!destroyed && audio.samples.isNotEmpty()) {
                    play(audio.samples, audio.sampleRate)
                }
            } catch (_: Throwable) {
                // AndroidLocalTts remains the last-resort fallback for devices
                // whose native runtime cannot be loaded.
            }
        }
        return true
    }

    fun destroy() {
        destroyed = true
        stopTrack()
        worker.execute {
            engine?.release()
            engine = null
        }
        worker.shutdown()
    }

    private fun ensureEngine(): OfflineTts {
        engine?.let { return it }
        val model = OfflineTtsSupertonicModelConfig(
            durationPredictor = voicePack.modelPath("$TTS_DIR/duration_predictor.int8.onnx"),
            textEncoder = voicePack.modelPath("$TTS_DIR/text_encoder.int8.onnx"),
            vectorEstimator = voicePack.modelPath("$TTS_DIR/vector_estimator.int8.onnx"),
            vocoder = voicePack.modelPath("$TTS_DIR/vocoder.int8.onnx"),
            ttsJson = voicePack.modelPath("$TTS_DIR/tts.json"),
            unicodeIndexer = voicePack.modelPath("$TTS_DIR/unicode_indexer.bin"),
            voiceStyle = voicePack.modelPath("$TTS_DIR/voice.bin"),
        )
        return OfflineTts(
            config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    supertonic = model,
                    numThreads = 2,
                    provider = "cpu",
                ),
                maxNumSentences = 2,
                silenceScale = 0.18f,
            ),
        ).also { engine = it }
    }

    private fun play(samples: FloatArray, sampleRate: Int) {
        stopTrack()
        val minimum = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
        )
        val bufferSize = maxOf(minimum, samples.size * Float.SIZE_BYTES)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bufferSize.coerceAtMost(MAX_AUDIO_BUFFER_BYTES))
            .build()
        activeTrack = track
        track.play()
        track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        track.stop()
        track.release()
        if (activeTrack === track) activeTrack = null
    }

    private fun stopTrack() {
        val track = activeTrack ?: return
        activeTrack = null
        runCatching { track.pause() }
        runCatching { track.flush() }
        runCatching { track.stop() }
        runCatching { track.release() }
    }

    private companion object {
        const val TTS_DIR = "tts"
        const val NEXUS_SPEAKER_ID = 5
        const val MAX_AUDIO_BUFFER_BYTES = 2 * 1024 * 1024
    }
}
