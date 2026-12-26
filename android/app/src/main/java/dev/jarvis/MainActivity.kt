package dev.jarvis

import android.os.Bundle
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalTime

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MaterialTheme(colorScheme = Night) { App() } }
    }
}

@Composable
private fun App(vm: AssistantModel = viewModel()) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val keyboard = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val destinations = listOf(Icons.Default.Home, Icons.Default.List, Icons.Default.PlayArrow,
        Icons.Default.Star, Icons.Default.Settings)
    Scaffold(bottomBar = {
        if (!keyboard) NavigationBar(containerColor = Color(0xff050914)) {
            Page.entries.forEachIndexed { index, page ->
                NavigationBarItem(vm.page == page, { vm.page = page },
                    icon = { Icon(destinations[index], page.name) },
                    label = { Text(listOf("Home", "Chats", "Tasks", "Memory", "Settings")[index],
                        fontSize = 11.sp, maxLines = 1) },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Ice,
                        selectedTextColor = Ice, indicatorColor = Color(0xff122940)))
            }
        }
    }) { padding ->
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
            Color(0xff071226), Color.Black, Color.Black))).padding(padding).imePadding(),
            contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxSize().padding(horizontal = 18.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("JARVIS", letterSpacing = 4.sp, fontWeight = FontWeight.Bold, color = Ice)
                    Spacer(Modifier.weight(1f))
                    if (vm.busy) TextButton(onClick = vm::stop) { Text("Stop") }
                    else Text(if (vm.signedIn) "Signed in" else if (vm.cloud) "Sign in required"
                        else "Text  ·  Mic off", color = Mist, fontSize = 13.sp)
                }
                if (vm.notice.isNotEmpty()) Text(vm.notice, Modifier.padding(bottom = 8.dp),
                    color = if (vm.state == ActivityState.Error) MaterialTheme.colorScheme.error else Ice)
                if (vm.page == Page.Home) {
                    Home(vm, prefs?.get(reduceMotion) ?: false)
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
private fun ColumnScope.Home(vm: AssistantModel, still: Boolean) {
    val list = rememberLazyListState()
    val count = vm.turns.size
    LaunchedEffect(count, vm.pending) {
        if (count > 0 || vm.pending.isNotEmpty()) list.scrollToItem(count + 1)
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list,
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Orb(vm.state, still, count > 0 || vm.busy)
                Text(vm.state.label, color = Ice, style = MaterialTheme.typography.labelLarge)
                if (count == 0 && !vm.busy) {
                    val greeting = when (LocalTime.now().hour) {
                        in 5..11 -> "Good morning"
                        in 12..16 -> "Good afternoon"
                        else -> "Good evening"
                    }
                    Text(greeting, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.headlineMedium)
                    Text("What’s on your mind?", color = Mist, modifier = Modifier.padding(vertical = 6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        mapOf("Plan my day" to "Help me plan today. Ask about my priorities.",
                            "Explain" to "Explain this in simple terms: ",
                            "Brainstorm" to "Give me five ideas for ").forEach { (label, prompt) ->
                            OutlinedButton({ vm.draft = prompt }) { Text(label) }
                        }
                    }
                    Text("Messages go to your Cloudflare Worker.", color = Mist, fontSize = 12.sp)
                }
            }
        }
        items(vm.turns) { turn ->
            Column(Modifier.fillMaxWidth()) {
                Question(turn.question)
                Text("JARVIS", Modifier.padding(top = 18.dp, bottom = 6.dp), color = Ice,
                    style = MaterialTheme.typography.labelMedium, letterSpacing = 2.sp)
                SelectionContainer { Text(turn.answer, lineHeight = 24.sp) }
            }
        }
        item {
            if (vm.pending.isNotEmpty()) Question(vm.pending)
            Spacer(Modifier.height(12.dp))
        }
    }
    if (vm.cloud && !vm.signedIn) {
        Button({ vm.page = Page.Settings }, Modifier.fillMaxWidth()) { Text("Open sign-in") }
    } else {
        var voice by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(vm.draft, { if (it.length <= 8000) vm.draft = it },
                Modifier.weight(1f), enabled = !vm.busy, shape = Glass, maxLines = 4,
                placeholder = { Text("Ask JARVIS") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { vm.send() }),
                trailingIcon = {
                    IconButton({ voice = true }) {
                        Canvas(Modifier.size(24.dp).semantics { contentDescription = "Voice unavailable. Show details" }) {
                            val w = size.width
                            drawRoundRect(Mist, androidx.compose.ui.geometry.Offset(w*.37f,w*.08f),
                                androidx.compose.ui.geometry.Size(w*.26f,w*.52f), androidx.compose.ui.geometry.CornerRadius(w*.15f))
                            drawArc(Mist, 0f,180f,false, androidx.compose.ui.geometry.Offset(w*.22f,w*.17f),
                                androidx.compose.ui.geometry.Size(w*.56f,w*.56f), style = androidx.compose.ui.graphics.drawscope.Stroke(w*.07f))
                            drawLine(Mist, center.copy(y=w*.73f), center.copy(y=w*.9f), w*.07f)
                            drawLine(Mist, center.copy(x=w*.08f,y=w*.08f), center.copy(x=w*.92f,y=w*.92f), w*.07f)
                        }
                    }
                })
            Spacer(Modifier.width(8.dp))
            FilledIconButton({ if (vm.busy) vm.stop() else vm.send() },
                modifier = Modifier.size(50.dp), enabled = vm.busy || vm.draft.isNotBlank()) {
                if (vm.busy) Icon(Icons.Default.Close, "Stop request") else Icon(Icons.Default.Send, "Send")
            }
        }
        if (voice) AlertDialog(onDismissRequest = { voice = false },
            title = { Text("Microphone off") },
            text = { Text("Voice arrives in Phase 2. You can use your keyboard’s dictation now.") },
            confirmButton = { TextButton({ voice = false }) { Text("Got it") } })
    }
}

@Composable
private fun Question(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        SelectionContainer {
            Text(text, Modifier.fillMaxWidth(.86f).background(Color(0xff162744), RoundedCornerShape(20.dp))
                .padding(16.dp), textAlign = TextAlign.Start)
        }
    }
}
