package dev.jarvis

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.*
import android.os.*
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.*
import java.util.Locale

class VoiceFailure(message: String) : Exception(message)

/** One foreground turn owns the recognizer or synthesizer. Cancelling releases it on Main. */
class AndroidVoice(private val app: Context) : VoicePort {
    override suspend fun listen(language: String, meter: (Float) -> Unit, partial: (String) -> Unit): String {
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            throw VoiceFailure("Allow microphone access in App info → Permissions, or type instead.")
        if (!SpeechRecognizer.isRecognitionAvailable(app))
            throw VoiceFailure("No Android speech service. Enable a recognition service or type instead.")
        val recognizer = SpeechRecognizer.createSpeechRecognizer(app)
        val result = CompletableDeferred<String>()
        fun transcript(bundle: Bundle?) = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()?.trim().orEmpty()
        try {
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onEndOfSpeech() = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
                override fun onRmsChanged(rmsdB: Float) {
                    if (result.isActive && rmsdB.isFinite()) meter(((rmsdB + 2) / 12).coerceIn(0f, 1f))
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    if (result.isActive) partial(transcript(partialResults))
                }
                override fun onResults(results: Bundle?) {
                    val phrase = transcript(results)
                    if (phrase.isEmpty()) onError(SpeechRecognizer.ERROR_NO_MATCH)
                    else result.complete(phrase)
                }
                override fun onError(error: Int) {
                    result.completeExceptionally(VoiceFailure(when (error) {
                        1, 2 -> "Speech service offline. Check your connection or type."
                        3, 8 -> "Microphone busy. Close other audio apps and retry."
                        6, 7 -> "I didn’t catch that. Tap the mic to try again."
                        9 -> "Microphone access denied. Check Android permissions."
                        12, 13 -> "Install this speech language or switch languages in Settings."
                        else -> "Recognition stopped ($error). Tap the mic to retry."
                    }))
                }
            })
            recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            })
            return withTimeout(35000) { result.await() }
        } finally {
            result.cancel()
            recognizer.cancel()
            recognizer.destroy()
        }
    }

    override suspend fun speak(text: String, language: String, rate: Float) {
        val parts = chunks(spokenText(text))
        if (parts.isEmpty()) throw VoiceFailure("This reply has no readable speech.")
        val init = CompletableDeferred<Int>()
        val done = CompletableDeferred<Unit>()
        val engine = TextToSpeech(app) { init.complete(it) }
        val audio = app.getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs).setOnAudioFocusChangeListener {
                if (it < 0) done.completeExceptionally(VoiceFailure("Playback interrupted."))
            }.build()
        try {
            if (withTimeout(10000) { init.await() } != TextToSpeech.SUCCESS)
                throw VoiceFailure("Enable a text-to-speech engine in Android settings.")
            if (engine.setLanguage(Locale.forLanguageTag(language)) < 0)
                throw VoiceFailure("Voice unavailable. Install the selected Android voice pack.")
            engine.setSpeechRate(rate)
            engine.setAudioAttributes(attrs)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) {
                    if (id == parts.lastIndex.toString()) done.complete(Unit)
                }
                @Deprecated("Android callback")
                override fun onError(id: String?) {
                    done.completeExceptionally(VoiceFailure("Playback failed. Check the Android voice pack."))
                }
            })
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
                throw VoiceFailure("Audio busy. Try playback later.")
            parts.forEachIndexed { index, part ->
                if (engine.speak(part, TextToSpeech.QUEUE_ADD, null, index.toString()) == TextToSpeech.ERROR)
                    throw VoiceFailure("Could not play this reply.")
            }
            withTimeout(15000L + text.length * 200L) { done.await() }
        } finally {
            engine.stop()
            engine.shutdown()
            audio.abandonAudioFocusRequest(focus)
        }
    }
}
