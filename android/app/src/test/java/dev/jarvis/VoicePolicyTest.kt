package dev.jarvis

import org.junit.Assert.*
import org.junit.Test

class VoicePolicyTest {
    @Test fun reviewByDefault() = assertFalse(shouldSubmit(false, false, ""))
    @Test fun explicitAutoSend() = assertTrue(shouldSubmit(false, true, ""))
    @Test fun handsFreeSends() = assertTrue(shouldSubmit(true, false, ""))
    @Test fun preserveDraft() = assertFalse(shouldSubmit(true, true, "personal draft"))
    @Test fun stopPhrases() {
        assertTrue(endConversation(" Stop listening! "))
        assertTrue(endConversation("ఆపు"))
        assertFalse(endConversation("How do I stop listening?"))
    }
    @Test fun cleanupForSpeech() {
        assertEquals("Hello తెలుగు", spokenText("**Hello** [తెలుగు](https://example.org) [1]\n```kt\nx\n```"))
        assertEquals("Answer", spokenText("# Answer\nhttps://example.org"))
    }
    @Test fun skipCodeOnly() = assertTrue(spokenText("```code```").isEmpty())
    @Test fun splitWithoutLosingWords() {
        val input = "Hello తెలుగు. ".repeat(100) + "😀".repeat(45)
        val pieces = chunks(input, 31)
        assertTrue(pieces.all { it.length in 1..31 && !it.last().isHighSurrogate() })
        assertEquals(input, pieces.joinToString(""))
    }
}
