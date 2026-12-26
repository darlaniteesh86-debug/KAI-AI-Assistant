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

/** Foreground speech and recognition may overlap in hands-free mode. Cancelling releases it on Main. */
class AndroidVoice(private val app: Context) : VoicePort {
    private val stopListener = StopListener(app)
    suspend fun releaseDetector() = stopListener.release()
    override suspend fun monitorStop(ready: () -> Unit, detect: (String) -> Boolean) =
        stopListener.watch(ready, detect)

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
                    if (error == 6 || error == 7) {
                        result.completeExceptionally(QuietRecognition())
                        return
                    }
                    result.completeExceptionally(VoiceFailure(when (error) {
                        1, 2 -> "Speech service offline. Check your connection or type."
                        3, 8 -> "Microphone busy. Close other audio apps and retry."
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

    suspend fun choices(): List<VoiceChoice> {
        val ready = CompletableDeferred<Int>()
        val tts = TextToSpeech(app) { ready.complete(it) }
        return try {
            if (withTimeout(8000) { ready.await() } != TextToSpeech.SUCCESS) emptyList()
            else tts.voices.orEmpty().filter { it.locale.language in setOf("en", "te") &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
                .map { VoiceChoice(it.name, it.locale.toLanguageTag(), it.isNetworkConnectionRequired) }
                .sortedWith(compareBy({ it.online }, { !it.locale.endsWith("-IN") }, { it.name }))
        } finally { tts.shutdown() }
    }

    override suspend fun speak(text: String, language: String, rate: Float, style: SpeechStyle) {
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
                // A duck request is not a cancellation. Yield to calls and other exclusive users.
                if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
                    done.completeExceptionally(VoiceFailure("Another app took audio focus. Tap Read aloud to replay."))
            }.build()
        try {
            if (withTimeout(10000) { init.await() } != TextToSpeech.SUCCESS)
                throw VoiceFailure("Enable a text-to-speech engine in Android settings.")
            if (engine.setLanguage(Locale.forLanguageTag(language)) < 0)
                throw VoiceFailure("Voice unavailable. Install the selected Android voice pack.")
            val options = engine.voices.orEmpty().filter {
                it.locale.language == language.substringBefore("-") &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
            }
            val selected = if (style.name.isEmpty()) {
                options.filter { !it.isNetworkConnectionRequired && it.locale.toLanguageTag() == language &&
                    it.name != engine.voice?.name }.maxByOrNull { it.quality }
            } else options.firstOrNull { it.name == style.name }
            if (selected != null) engine.setVoice(selected)
            engine.setPitch(style.pitch)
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
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, style.volume)
            }
            parts.forEachIndexed { index, part ->
                if (engine.speak(part, TextToSpeech.QUEUE_ADD, params, index.toString()) == TextToSpeech.ERROR)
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
