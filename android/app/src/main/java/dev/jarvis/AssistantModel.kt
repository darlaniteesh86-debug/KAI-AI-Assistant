package dev.jarvis

import android.app.Application
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.edit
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

    fun preference(motion: Boolean, enabled: Boolean) {
        viewModelScope.launch {
            try {
                store.edit { it[if (motion) reduceMotion else saveHistory] = enabled }
                if (!motion) reset()
            } catch (_: IOException) { fail("Could not save settings.") }
        }
    }

    fun stop() {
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
        pending = input
        draft = ""
        val save = !cloud && prefs.value?.get(saveHistory) == true
        runTask("Waiting for the Worker") {
            val turn = Turn(thread, input, worker.chat(input, turns, session))
            turns = turns + turn
            if (save) dao.add(turn)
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
        db.close()
    }
}
