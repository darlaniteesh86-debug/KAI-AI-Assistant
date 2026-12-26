package dev.jarvis
import androidx.lifecycle.withResumed
import kotlinx.coroutines.launch

import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.AnnotatedString
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalTime

class MainActivity : ComponentActivity() {
    private val assistant by viewModels<AssistantModel>()
    override fun onResume() { super.onResume(); assistant.visible(true) }
    override fun onPause() { assistant.visible(false); super.onPause() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MaterialTheme(colorScheme = Night) { App(assistant) } }
    }
}

@Composable
private fun App(vm: AssistantModel) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val keyboard = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val destinations = listOf(Icons.Default.Home, Icons.AutoMirrored.Filled.List, Icons.Default.PlayArrow,
        Icons.Default.Star, Icons.Default.Settings)
    Scaffold(bottomBar = {
        if (!keyboard) NavigationBar(containerColor = Color(0xff050914)) {
            Page.entries.forEachIndexed { index, page ->
                NavigationBarItem(vm.page == page, { vm.silence(); vm.page = page },
                    icon = { Icon(destinations[index], page.name) },
                    label = { Text(listOf("Home", "Chats", "Tasks", "Memory", "Settings")[index],
                        fontSize = 11.sp, maxLines = 1) },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Ice,
                        selectedTextColor = Ice, indicatorColor = Color(0xff122940)))
            }
        }
    }) { padding ->
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
            Color(0xff081326), Color(0xff02060e), Color.Black))).padding(padding).imePadding(),
            contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxSize().padding(horizontal = 18.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("JARVIS", letterSpacing = 4.sp, fontWeight = FontWeight.Bold, color = Ice)
                    Spacer(Modifier.weight(1f))
                    if (vm.busy || vm.vocal) TextButton(onClick = vm::stop) { Text("Stop") }
                    else if (vm.page == Page.Home) {
                        val enabled = prefs?.get(readReplies) == true
                        TextButton({ vm.setOption(readReplies, !enabled) }) {
                            Text(if (enabled) "Sound on" else "Sound off", color = if (enabled) Ice else Mist)
                        }
                    } else Text(if (vm.signedIn) "Signed in" else "Mic off", color = Mist)
                }
                if (vm.notice.isNotEmpty() && (vm.page != Page.Home || !vm.busy)) Text(vm.notice, Modifier.padding(bottom = 8.dp),
                    color = if (vm.state == ActivityState.Error) MaterialTheme.colorScheme.error else Ice)
                if (vm.page == Page.Home) {
                    Home(vm, prefs?.get(reduceMotion) ?: false, keyboard)
                } else {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(vm.page.name, style = MaterialTheme.typography.headlineMedium)
                        Sections(vm)
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Home(vm: AssistantModel, still: Boolean, keyboard: Boolean) {
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val keys = LocalSoftwareKeyboardController.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    var loop by remember { mutableStateOf(false) }
    var explain by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch {
            lifecycle.withResumed { vm.listen(loop) }
        } else vm.denied()
    }
    fun start(handsFree: Boolean) {
        keys?.hide()
        vm.silence()
        loop = handsFree
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            vm.listen(loop)
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    val listening = vm.state == ActivityState.Listening
    val canChat = !vm.cloud || vm.signedIn
    val list = rememberLazyListState()
    val count = vm.turns.size
    LaunchedEffect(count, vm.pending, keyboard) {
        if (vm.pending.isNotEmpty()) list.scrollToItem(count)
        else if (count > 0) list.scrollToItem(count - 1)
    }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val small = maxHeight < 340.dp || keyboard
        val available = maxHeight.value
        val empty = count == 0 && vm.pending.isEmpty()
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!small) {
                val extent = if (empty) minOf(available.toInt() / 2, 268)
                    else (available * .32f).toInt().coerceIn(106, 190)
                Orb(vm.state, still, extent, vm.level)
            }
            if (vm.vocal || vm.busy || vm.handsFree) {
                Text(when {
                    listening -> if (vm.handsFree) "Listening  ·  Hands-free" else "Listening…"
                    vm.monitoring -> "Mic on  ·  Say “Stop” to interrupt"
                    vm.state == ActivityState.Speaking -> "Speaking  ·  Tap mic to interrupt"
                    else -> vm.notice
                }, color = Ice, style = MaterialTheme.typography.labelLarge)
                if (vm.partial.isNotBlank()) Text(vm.partial, maxLines = 2, color = Mist)
            }
            if (empty && !vm.vocal && !small) {
                val greeting = when (LocalTime.now().hour) {
                    in 5..11 -> "Good morning"
                    in 12..16 -> "Good afternoon"
                    else -> "Good evening"
                }
                Text(greeting, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
                Text("What’s on your mind?", color = Mist, modifier = Modifier.padding(top = 6.dp))
            }
            if (empty) {
                Spacer(Modifier.weight(1f))
                if (!vm.vocal && !small && canChat) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        mapOf("Plan my day" to "Help me plan my day. Ask about my priorities.",
                            "Explain" to "Explain in simple terms: ", "Ideas" to "Give me five ideas for ").forEach { (label, prompt) ->
                            OutlinedButton({ vm.draft = prompt }) { Text(label) }
                        }
                    }
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list,
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.Bottom)) {
                    items(vm.turns) { turn ->
                        Column {
                            Question(turn.question)
                            Spacer(Modifier.height(14.dp))
                            Panel {
                                Text("JARVIS", color = Ice, letterSpacing = 2.sp,
                                    style = MaterialTheme.typography.labelMedium)
                                SelectionContainer { Text(turn.answer, lineHeight = 25.sp) }
                                val clipboard = LocalClipboardManager.current
                                Row {
                                    TextButton({ vm.play(turn.answer) }, enabled = !vm.busy && !vm.vocal) { Text("Read aloud") }
                                    TextButton({ clipboard.setText(AnnotatedString(turn.answer)) }) { Text("Copy", color = Mist) }
                                }
                            }
                        }
                    }
                    if (vm.pending.isNotEmpty()) item { Question(vm.pending) }
                }
            }
        }
    }
    if (!canChat) {
        Button({ vm.page = Page.Settings }, Modifier.fillMaxWidth()) { Text("Open sign-in") }
    } else {
        if (!keyboard && !vm.busy) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (listening || vm.monitoring) "Mic on" else if (vm.handsFree) "Hands-free" else
                if (prefs?.get(telugu) == true) "తెలుగు  ·  Mic off" else "English  ·  Mic off",
                Modifier.weight(1f), color = if (listening) Ice else Mist, fontSize = 13.sp)
            if (vm.handsFree) TextButton(vm::stop) { Text("End session") }
            else if (!vm.vocal && vm.draft.isBlank()) TextButton({ explain = true }) { Text("Hands-free", color = Violet) }
            else if (vm.state == ActivityState.Speaking) TextButton(vm::stop) { Text("Stop speech") }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(vm.draft, { if (it.length <= 8000) vm.draft = it },
                Modifier.weight(1f), enabled = !vm.busy && !listening && !vm.handsFree, shape = Glass, maxLines = 3,
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Ink,
                    focusedContainerColor = Ink, unfocusedBorderColor = Color(0xff243956)),
                placeholder = { Text(if (listening) "Listening…" else "Ask JARVIS") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { keys?.hide(); vm.send() }))
            Spacer(Modifier.width(10.dp))
            val stop = vm.busy || listening
            val send = vm.draft.isNotBlank()
            FilledIconButton({
                when {
                    stop -> vm.stop()
                    send -> { keys?.hide(); vm.send() }
                    else -> start(vm.handsFree)
                }
            }, modifier = Modifier.size(56.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor =
                    if (stop) Color(0xffffa6b3) else Ice, contentColor = Ink)) {
                when {
                    stop -> Icon(Icons.Default.Close, "Stop")
                    send -> Icon(Icons.AutoMirrored.Filled.Send, "Send")
                    else -> Mic()
                }
            }
        }
    }
    if (explain) AlertDialog(onDismissRequest = { explain = false },
        title = { Text("Start hands-free chat?") },
        text = { Text("JARVIS sends your questions to the Worker. Android may process audio online. With voice interruption enabled, a local English recognizer listens for Stop during replies. Say “Stop” to ask another question or “Stop listening” to finish. Leaving Home ends voice.") },
        confirmButton = { TextButton({ explain = false; start(true) }) { Text("Start") } },
        dismissButton = { TextButton({ explain = false }) { Text("Cancel") } })
}

@Composable
private fun Mic() {
    Canvas(Modifier.size(26.dp).semantics { contentDescription = "Start microphone" }) {
        val w = size.width
        drawRoundRect(Ink, androidx.compose.ui.geometry.Offset(w*.37f,w*.08f),
            androidx.compose.ui.geometry.Size(w*.26f,w*.52f), androidx.compose.ui.geometry.CornerRadius(w*.15f))
        drawArc(Ink, 0f,180f,false, androidx.compose.ui.geometry.Offset(w*.22f,w*.17f),
            androidx.compose.ui.geometry.Size(w*.56f,w*.56f), style = androidx.compose.ui.graphics.drawscope.Stroke(w*.07f))
        drawLine(Ink, center.copy(y=w*.73f), center.copy(y=w*.9f), w*.07f)
    }
}

@Composable
private fun Question(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        SelectionContainer {
            Text(text, Modifier.widthIn(max = 300.dp).background(
                Brush.linearGradient(listOf(Color(0xff183655), Color(0xff252849))),
                RoundedCornerShape(22.dp, 22.dp, 5.dp, 22.dp)).padding(horizontal = 18.dp, vertical = 13.dp))
        }
    }
}
