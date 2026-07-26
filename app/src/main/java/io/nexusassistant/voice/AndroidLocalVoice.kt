/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale

interface LocalSpeechInput {
    val isAvailable: Boolean

    fun listen(
        onText: (String) -> Unit,
        reportError: (String) -> Unit,
        onReady: () -> Unit = {},
        onPartial: (String) -> Unit = {},
        onFinished: () -> Unit = {},
    )

    fun destroy()
}

class NexusLocalSpeechInput(context: Context) : LocalSpeechInput {
    private val neural = SherpaRussianSpeechInput(context)
    private val system = AndroidOnDeviceSpeechInput(context)

    override val isAvailable: Boolean
        get() = neural.isAvailable || system.isAvailable

    override fun listen(
        onText: (String) -> Unit,
        reportError: (String) -> Unit,
        onReady: () -> Unit,
        onPartial: (String) -> Unit,
        onFinished: () -> Unit,
    ) {
        val delegate = if (neural.isAvailable) neural else system
        delegate.listen(onText, reportError, onReady, onPartial, onFinished)
    }

    override fun destroy() {
        neural.destroy()
        system.destroy()
    }
}

class AndroidOnDeviceSpeechInput(private val context: Context) : LocalSpeechInput {
    private var recognizer: SpeechRecognizer? = null

    override val isAvailable: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    override fun listen(
        onText: (String) -> Unit,
        reportError: (String) -> Unit,
        onReady: () -> Unit,
        onPartial: (String) -> Unit,
        onFinished: () -> Unit,
    ) {
        if (!isAvailable) {
            reportError("На устройстве пока нет локальной модели распознавания речи.")
            onFinished()
            return
        }

        recognizer?.destroy()
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = onReady()
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit

                override fun onError(error: Int) {
                    reportError("Не получилось расслышать. Код: $error")
                    onFinished()
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults.firstResult()?.let(onPartial)
                }

                override fun onResults(results: Bundle?) {
                    val text = results.firstResult()
                    if (text.isNullOrBlank()) reportError("Я ничего не расслышал.")
                    else onText(text)
                    onFinished()
                }
            })
            startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                },
            )
        }
    }

    override fun destroy() {
        recognizer?.destroy()
        recognizer = null
    }

    private fun Bundle?.firstResult(): String? = this
        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        ?.firstOrNull()
}

class AndroidLocalTts(
    context: Context,
    private val onReadyChanged: (Boolean) -> Unit = {},
) {
    private val neuralTts = SherpaRussianTts(context)
    private var ready = false
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context) { status ->
            val engine = tts
            if (status != TextToSpeech.SUCCESS || engine == null) {
                onReadyChanged(false)
                return@TextToSpeech
            }
            val localRussianVoice = engine.voices
                ?.filter { !it.isNetworkConnectionRequired && it.locale.language == "ru" }
                ?.maxByOrNull { it.quality }
            ready = neuralTts.isAvailable || localRussianVoice != null
            localRussianVoice?.let(engine::setVoice)
            engine.setSpeechRate(0.9f)
            onReadyChanged(ready)
        }
    }

    fun speak(text: String): Boolean {
        if (neuralTts.speak(text)) return true
        if (!ready) return false
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nexus-reply")
        return true
    }

    fun destroy() {
        neuralTts.destroy()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
