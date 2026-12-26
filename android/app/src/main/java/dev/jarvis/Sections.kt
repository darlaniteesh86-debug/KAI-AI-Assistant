package dev.jarvis

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun Sections(vm: AssistantModel) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val threads by vm.threads.collectAsStateWithLifecycle()
    when (vm.page) {
        Page.Conversations -> {
            if (vm.cloud) Panel {
                Text("Cloud conversation")
                Text("The upgrade Worker has one shared history. Switch to standard mode in Settings to view local chats.", color = Mist)
                Button({ vm.page = Page.Home }) { Text("Return to chat") }
            } else {
                Button({ vm.reset(); vm.page = Page.Home }, enabled = !vm.busy) { Text("New conversation") }
                if (threads.isEmpty()) Text("No saved chats. Turn on local history in Memory to keep future replies.", color = Mist)
                threads.forEach { item ->
                    Panel {
                        Text(item.question, maxLines = 2)
                        Row {
                            TextButton({ vm.open(item) }, enabled = !vm.busy) { Text("Open") }
                            Remove(vm, item.thread)
                        }
                    }
                }
            }
        }
        Page.Automation -> {
            Panel {
                Text("Current activity", color = Ice)
                Text(vm.pending.ifEmpty { vm.notice.ifEmpty { vm.state.label } }, maxLines = 4)
                if (vm.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Button(vm::stop) { Text("Stop request") }
                } else if (vm.state == ActivityState.Error) {
                    TextButton({ vm.page = if (vm.cloud && !vm.signedIn) Page.Settings else Page.Home }) {
                        Text("Review and retry")
                    }
                }
            }
            Panel {
                Text("Routines unavailable", color = Violet)
                Text("No device actions, schedules or screen access in this build. Task plans and confirmation checkpoints will appear here when supported.", color = Mist)
            }
        }
        Page.Memory -> {
            Panel {
                Setting("Save local chats", prefs?.get(saveHistory) == true, !vm.busy && !vm.cloud && prefs != null) {
                    vm.preference(false, it)
                }
                Text("Standard mode only. Changing this starts a fresh chat. Saved chats stay in the app’s private database until deleted.", color = Mist)
                Text("${threads.size} saved conversations")
                Remove(vm, null)
            }
            Panel {
                Text("Cloud memory", color = Ice)
                Text("The authenticated Worker can store history and ‘remember’ requests. Local deletion does not erase cloud data. The existing server has no edit or delete API.", color = Mist)
            }
        }
        Page.Settings -> {
            Panel {
                Text("Cloudflare Worker", color = Ice)
                Setting("Authenticated mode", vm.cloud, !vm.busy) { vm.mode(it) }
                Text("Standard uses the web app’s messages format. Enable sign-in only for the upgraded Worker. Switching clears the open chat and draft.", color = Mist)
                if (vm.signedIn) {
                    Button({ vm.mode(true) }) { Text("Sign out on this device") }
                } else if (vm.cloud) {
                    var password by remember { mutableStateOf("") }
                    OutlinedTextField(password, { password = it }, label = { Text("Worker password") },
                        singleLine = true, enabled = !vm.busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation())
                    Button({ vm.login(password); password = "" }, enabled = password.isNotBlank() && !vm.busy) {
                        Text("Sign in")
                    }
                }
            }
            Panel {
                Setting("Reduce motion", prefs?.get(reduceMotion) == true, prefs != null) { vm.preference(true, it) }
                Text("JARVIS 0.1  ·  Phase 1", color = Ice)
                Text("Text only. Microphone and screen access are off. The only requested permission is Internet.", color = Mist)
            }
        }
        Page.Home -> Unit
    }
}

@Composable
private fun Setting(title: String, value: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(value, change, enabled = enabled)
    }
}

@Composable
private fun Remove(vm: AssistantModel, key: String?) {
    var prompt by remember(key) { mutableStateOf(false) }
    val label = if (key == null) "Delete all local chats" else "Delete chat"
    TextButton({ prompt = true }, enabled = !vm.busy) { Text(label, color = MaterialTheme.colorScheme.error) }
    if (prompt) AlertDialog(onDismissRequest = { prompt = false },
        title = { Text("$label?") }, text = { Text("This permanently removes the selected local data.") },
        confirmButton = { TextButton({ prompt = false; vm.delete(key) }) { Text("Delete") } },
        dismissButton = { TextButton({ prompt = false }) { Text("Cancel") } })
}
