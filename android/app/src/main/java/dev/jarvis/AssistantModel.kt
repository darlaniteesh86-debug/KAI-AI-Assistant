package dev.jarvis

import android.app.Application
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.IOException
import java.util.UUID

enum class Page { Home, Conversations, Automation, Memory, Settings }

class AssistantModel(app: Application) : AndroidViewModel(app) {
    private val store = app.preferences
    private val db = Room.databaseBuilder(app, Journal::class.java, "journal.db").build()
    private val dao = db.history()
    private val worker: Assistant = Worker()
    private var session: String? = null
    private var thread = UUID.randomUUID().toString()
    private var request: Job? = null
    val threads = dao.threads().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val prefs = store.data.catch { if (it !is IOException) throw it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    var page by mutableStateOf(Page.Home)
    var draft by mutableStateOf("")
    var cloud by mutableStateOf(false)
        private set
    var signedIn by mutableStateOf(false)
        private set
    var turns by mutableStateOf(emptyList<Turn>())
        private set
    var state by mutableStateOf(ActivityState.Idle)
        private set
    var pending by mutableStateOf("")
        private set
    var notice by mutableStateOf("")
        private set
    val busy get() = state == ActivityState.Thinking || state == ActivityState.Executing

    private val voice = AndroidVoice(app)
    private var voiceJob: Job? = null
    private var foreground = false
    private var playNext = false
    var monitoring by mutableStateOf(false)
        private set
    var choices by mutableStateOf(emptyList<VoiceChoice>())
        private set

    suspend fun loadVoices() {
        try { choices = voice.choices() }
        catch (_: TimeoutCancellationException) { choices = emptyList() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { choices = emptyList() }
    }

    private fun style(locale: String): SpeechStyle {
        val selection = if (locale == "te-IN") voiceTelugu else voiceEnglish
        return SpeechStyle(prefs.value?.get(selection).orEmpty(),
            prefs.value?.get(tone)?.toFloatOrNull() ?: .86f)
    }

    fun preview() {
        if (!foreground || busy || vocal || page != Page.Settings) return
        state = ActivityState.Speaking
        notice = ""
        audioTask {
            val hello = if (language == "te-IN") "నమస్కారం. నేను జార్విస్. మీకు ఎలా సహాయం చేయగలను?"
                else "Hi, I’m Jarvis. What would you like to explore today?"
            voice.speak(hello, language, prefs.value?.get(speed)?.toFloatOrNull() ?: 1f, style(language))
            silence()
        }
    }

    var handsFree by mutableStateOf(false)
        private set
    var partial by mutableStateOf("")
        private set
    var level by mutableFloatStateOf(0f)
        private set
    val vocal get() = state == ActivityState.Listening || state == ActivityState.Speaking
    private val language get() = if (prefs.value?.get(telugu) == true) "te-IN" else "en-IN"

    fun <T> setOption(key: Preferences.Key<T>, value: T) {
        viewModelScope.launch {
            try { store.edit { it[key] = value } }
            catch (_: IOException) { notice = "Could not save the preference." }
        }
    }

    fun visible(active: Boolean) {
        foreground = active
        if (!active) {
            silence()
            viewModelScope.launch { voice.releaseDetector() }
        }
    }

    fun silence() {
        voiceJob?.cancel()
        voiceJob = null
        monitoring = false
        handsFree = false
        playNext = false
        partial = ""
        level = 0f
        if (vocal) {
            state = ActivityState.Idle
            notice = ""
        }
    }

    fun denied() {
        silence()
        if (!busy) fail("Microphone off. Allow it in App info → Permissions or keep typing.")
    }

    private fun audioTask(operation: suspend () -> Unit) {
        voiceJob = viewModelScope.launch {
            try { operation() }
            catch (_: QuietRecognition) { fail("I didn’t catch that. Tap the mic to retry.") }
            catch (_: TimeoutCancellationException) { silence(); fail("Voice timed out. Tap to retry.") }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                ensureActive()
                silence()
                fail((e as? VoiceFailure)?.message ?: "Voice unavailable. Try typing instead.")
            }
        }
    }

    fun listen(loop: Boolean) {
        if (busy || !foreground || page != Page.Home || (cloud && !signedIn)) return
        silence()
        handsFree = loop && draft.isBlank()
        state = ActivityState.Listening
        notice = ""
        audioTask {
            val result = voice.listen(language, { level = it }, { partial = it })
            partial = ""
            level = 0f
            state = ActivityState.Idle
            val command = if (handsFree) interruption(result) else null
            if (command == Interruption.End) {
                silence()
                return@audioTask
            }
            if (command == Interruption.Resume) {
                delay(300)
                listen(true)
                return@audioTask
            }
            val question = (command as? Interruption.Question)?.text ?: result
            val submit = shouldSubmit(handsFree, prefs.value?.get(autoSend) == true, draft)
            val combined = (draft.trimEnd() + " " + question).trim()
            if (combined.length > 8000) throw VoiceFailure("Dictation too long. Shorten the message.")
            draft = combined
            if (submit) send()
        }
    }

    fun play(answer: String, loop: Boolean = false) {
        if (busy || !foreground || page != Page.Home) return
        silence()
        handsFree = loop
        state = ActivityState.Speaking
        notice = ""
        audioTask {
            val rate = prefs.value?.get(speed)?.toFloatOrNull() ?: 1f
            val locale = if (answer.any { it.code in 0xC00..0xC7F }) "te-IN" else "en-IN"
            val command = if (loop && prefs.value?.get(interruptible) != false) {
                voice.converse(answer, locale, rate, style(locale),
                    { monitoring = it }, { state = ActivityState.Listening })
            } else {
                voice.speak(answer, locale, rate, style(locale))
                null
            }
            currentCoroutineContext().ensureActive()
            when {
                !handsFree || command == Interruption.End -> silence()
                command is Interruption.Question -> {
                    if (command.text.length > 8000) throw VoiceFailure("Question too long.")
                    state = ActivityState.Idle
                    draft = command.text
                    send()
                }
                else -> {
                    delay(if (command == null) 550L else 250L)
                    listen(true)
                }
            }
        }
    }

    fun preference(motion: Boolean, enabled: Boolean) {
        viewModelScope.launch {
            try {
                store.edit { it[if (motion) reduceMotion else saveHistory] = enabled }
                if (!motion) reset()
            } catch (_: IOException) { fail("Could not save settings.") }
        }
    }

    fun stop() {
        silence()
        if (!busy) return
        request?.cancel()
        request = null
        if (pending.isNotEmpty()) draft = pending
        pending = ""
        state = ActivityState.Idle
        notice = "Stopped locally. The Worker may still finish the request."
    }

    fun reset() {
        stop()
        thread = UUID.randomUUID().toString()
        draft = ""
        turns = emptyList()
        notice = ""
    }

    fun mode(useCloud: Boolean) {
        reset()
        session = null
        signedIn = false
        cloud = useCloud
    }

    private fun fail(reason: String) {
        silence()
        state = ActivityState.Error
        notice = reason
    }

    private fun runTask(label: String, block: suspend () -> Unit) {
        if (busy) return
        state = if (pending.isEmpty()) ActivityState.Executing else ActivityState.Thinking
        notice = label
        request = viewModelScope.launch {
            try {
                block()
                pending = ""
                state = ActivityState.Completed
                notice = ""
                if (playNext && turns.isNotEmpty()) play(turns.last().answer, handsFree)
                playNext = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                if (pending.isNotEmpty()) draft = pending
                pending = ""
                if (e is ServiceError && e.status == 401 && cloud) mode(true)
                fail(when (e) {
                    is ServiceError -> e.message.orEmpty()
                    is IOException -> "Connection interrupted. Check your network and retry."
                    is org.json.JSONException -> "Invalid Worker response. Check the selected mode."
                    else -> "Could not complete the operation. Check storage and try again."
                })
            }
        }
    }

    fun login(password: String) {
        if (!cloud || password.isBlank()) return
        runTask("Opening your cloud conversation") {
            val token = worker.login(password)
            val history = worker.history(token)
            session = token
            signedIn = true
            turns = history
            page = Page.Home
        }
    }

    fun send() {
        val input = draft.trim()
        if (input.isEmpty() || input.length > 8000 || busy || (cloud && !signedIn)) return
        if (vocal) silence()
        playNext = handsFree || prefs.value?.get(readReplies) == true
        pending = input
        draft = ""
        val save = !cloud && prefs.value?.get(saveHistory) == true
        runTask("Waiting for the Worker") {
            val turn = Turn(thread, input, worker.chat(input, turns, session))
            if (save) dao.add(turn)
            turns = turns + turn
        }
    }

    fun open(item: Turn) {
        if (busy || cloud) return
        runTask("Reading local conversation") {
            val saved = dao.open(item.thread)
            thread = item.thread
            turns = saved
            draft = ""
            page = Page.Home
        }
    }

    fun delete(key: String?) {
        if (busy) return
        if (!cloud && (key == null || thread == key)) reset()
        runTask("Removing local history") {
            if (key == null) dao.clear() else dao.remove(key)
        }
    }

    override fun onCleared() {
        request?.cancel()
        silence()
        db.close()
    }
}
