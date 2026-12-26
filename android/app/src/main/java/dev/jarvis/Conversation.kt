package dev.jarvis

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.*

val voiceEnglish = stringPreferencesKey("voiceEn")
val voiceTelugu = stringPreferencesKey("voiceTe")
val interruptible = booleanPreferencesKey("interruptible")
val tone = stringPreferencesKey("tone")

data class SpeechStyle(val name: String = "", val pitch: Float = .86f, val volume: Float = 1f)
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
    // Collapse retries so "stop stop" never becomes a question sent to the Worker.
    val phrase = raw.trim().replace(Regex("""(?i)^(?:stop[\s,.:;!?—-]+)+(?=stop\b)"""), "")
    // The mic may first decode the tail of our own reply, then the user's command.
    val tail = Regex("""(?i)\bstop(?: listening)?[.!?]*$""").find(phrase)
    val text = if (reply.isNotBlank() && tail != null && tail.range.first > 0 &&
        reply.contains(phrase.take(tail.range.first).trim(), ignoreCase = true) &&
        !reply.contains(phrase, ignoreCase = true)) tail.value else phrase
    if (text.trimEnd('.', '?', '!').lowercase() in setOf("stop", "jarvis stop", "hey jarvis stop"))
        return Interruption.Resume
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

/** Start only one recorder. Android dictation resumes after this scope has released it. */
suspend fun VoicePort.converse(
    answer: String, output: String, rate: Float, style: SpeechStyle,
    monitoring: (Boolean) -> Unit, cut: () -> Unit
): Interruption? = coroutineScope {
    val reply = spokenText(answer)
    val ready = CompletableDeferred<Unit>()
    var interrupted = false
    val speaker = launch {
        ready.await()
        speak(answer, output, rate, style.copy(volume = .60f))
    }
    val listener = async {
        fun detect(phrase: String): Boolean {
            if (interruption(phrase, reply) == null) return false
            if (!interrupted) {
                interrupted = true
                speaker.cancel()
                cut()
            }
            return true
        }
        try {
            val final = monitorStop({
                monitoring(true)
                ready.complete(Unit)
            }, ::detect)
            if (detect(final)) interruption(final, reply) else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null // Mic unavailable. Leave playback and manual interruption usable.
        } catch (_: LinkageError) {
            null // Native recognizer unavailable on this ABI.
        } finally {
            monitoring(false)
            ready.complete(Unit)
        }
    }
    try {
        speaker.join()
        if (interrupted) listener.await() ?: Interruption.Resume else null
    } finally {
        listener.cancelAndJoin()
        monitoring(false)
    }
}
