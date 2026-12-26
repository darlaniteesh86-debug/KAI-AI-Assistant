package dev.jarvis

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

val telugu = booleanPreferencesKey("telugu")
val autoSend = booleanPreferencesKey("autoSend")
val readReplies = booleanPreferencesKey("readReplies")
val speed = stringPreferencesKey("speechRate")

fun shouldSubmit(handsFree: Boolean, auto: Boolean, draft: String) =
    draft.isBlank() && (handsFree || auto)

fun endConversation(text: String) = text.trim().trimEnd('.', '!', '?').lowercase() in
    setOf("stop listening", "end conversation", "stop jarvis", "జార్విస్ ఆపు", "ఆపు")

fun spokenText(text: String) = text
    .replace(Regex("```[\\s\\S]*?(?:```|$)"), " ")
    .replace(Regex("""!?\[([^]]+)]\([^)]+\)"""), "$1")
    .replace(Regex("""https?://\S+|www\.\S+|\[\d+]"""), " ")
    .replace(Regex("""(?m)^\s*(?:\d+[.)]|[-+>•])\s+"""), " ")
    .replace(Regex("[*`#_~|＊]"), " ")
    .replace(Regex("""\s+"""), " ").trim()

fun chunks(text: String, limit: Int = 500): List<String> {
    require(limit > 1)
    val result = mutableListOf<String>()
    var start = 0
    while (start < text.length) {
        var end = minOf(start + limit, text.length)
        if (end < text.length) {
            val boundary = text.lastIndexOfAny(charArrayOf('.', '?', '!', '।'), end - 1)
            val gap = text.lastIndexOf(' ', end - 1)
            if (boundary >= start + limit / 2) end = boundary + 1
            else if (gap > start) end = gap + 1
            else if (text[end - 1].isHighSurrogate()) end--
        }
        result.add(text.substring(start, end))
        start = end
    }
    return result
}
