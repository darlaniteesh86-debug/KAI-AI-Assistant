package dev.jarvis

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.*

val voiceEnglish = stringPreferencesKey("voiceEn")
val voiceTelugu = stringPreferencesKey("voiceTe")
val interruptible = booleanPreferencesKey("interruptible")
val tone = stringPreferencesKey("tone")

data class SpeechStyle(val name: String = "", val pitch: Float = .86f)
data class VoiceChoice(val name: String, val locale: String, val online: Boolean)

sealed interface Interruption {
    data object End : Interruption
    data object Resume : Interruption
    data class Question(val text: String) : Interruption
}

private val stopPrefix = Regex(
    """^(?:(?:hey\s+)?jarvis[, ]+)?(?:stop|ఆపు|స్టాప్)(?=$|[\s,.:;!?।—-])[\s,.:;!?।—-]*""",
    RegexOption.IGNORE_CASE
)

fun interruption(raw: String, reply: String = ""): Interruption? {
    val text = raw.trim()
    val stop = stopPrefix.find(text)
    if (stop == null && !endConversation(text)) return null
    // Reject likely speaker echo, especially when reading instructions that contain "stop".
    fun words(s: String) = s.lowercase().replace(Regex("""[\s,.:;!?।—-]+"""), " ").trim()
    if (" " + words(text) + " " in " " + words(reply) + " ") return null
    if (endConversation(text) && text.trimEnd('.', '!', '?') != "ఆపు") return Interruption.End
    val rest = text.drop(stop?.value?.length ?: return null).trim()
    return when {
        rest.isBlank() -> Interruption.Resume
        rest.trimEnd('.', '!', '?').equals("listening", true) -> Interruption.End
        else -> Interruption.Question(rest)
    }
}

class QuietRecognition : Exception()

/** Partial recognition may silence playback. Only a final command can submit a new turn. */
suspend fun VoicePort.converse(
    answer: String, output: String, rate: Float, style: SpeechStyle, input: String,
    monitoring: (Boolean) -> Unit, cut: () -> Unit
): Interruption? = coroutineScope {
    val reply = spokenText(answer)
    var interrupted = false
    val speaker = launch { speak(answer, output, rate, style) }
    val listener = async {
        fun interrupt() {
            if (interrupted) return
            interrupted = true
            speaker.cancel()
            cut()
        }
        while (speaker.isActive) {
            monitoring(true)
            try {
                val final = listen(input, {}, { phrase ->
                    if (interruption(phrase, reply) != null) interrupt()
                })
                val command = interruption(final, reply)
                if (command != null) {
                    interrupt()
                    return@async command
                }
            } catch (_: QuietRecognition) {
                // Android ends an utterance after silence. Re-arm only while speaking.
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
            } catch (_: Exception) {
                break // Unsupported simultaneous recognition. Keep tap-to-interrupt.
            } finally {
                monitoring(false)
            }
            if (interrupted) break
            delay(350)
        }
        null
    }
    try {
        speaker.join()
        if (interrupted) listener.await() ?: Interruption.Resume else null
    } finally {
        listener.cancelAndJoin()
        monitoring(false)
    }
}
