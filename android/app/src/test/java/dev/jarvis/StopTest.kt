package dev.jarvis

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class StopTest {
    @Test fun separateKeywordFromEcho() {
        assertEquals("stop", stopSignal("[unk] stop [unk]"))
        assertEquals("stop", stopSignal("stop listening"))
        assertEquals("end conversation", stopSignal("[unk] end conversation"))
        assertNull(stopSignal("stopwatch"))
        assertNull(stopSignal("[unk] shop"))
    }

    @Test fun retriesAreNotQuestions() {
        assertEquals(Interruption.Resume, interruption("stop stop stop"))
        assertEquals(Interruption.End, interruption("stop, stop listening"))
        assertEquals(Interruption.Question("what time is it"), interruption("stop stop what time is it"))
    }

    @Test fun audioHistoryIsBoundedAndOrdered() {
        val ring = StopWindow(5)
        ring.append(shortArrayOf(1,2,3,4), 3)
        assertArrayEquals(shortArrayOf(1,2,3), ring.recent())
        ring.append(shortArrayOf(4,5,6,7), 4)
        assertArrayEquals(shortArrayOf(3,4,5,6,7), ring.recent())
        assertTrue(StopWindow().recent().isEmpty())
    }

    @Test fun twelveTurnsOnOnePort() = runBlocking {
        var open = false
        var releases = 0
        var stops = 0
        var mic = false
        var cuts = 0
        val port = object : VoicePort {
            override suspend fun listen(language: String, meter: (Float) -> Unit, partial: (String) -> Unit): String =
                error("No dictation during speech")
            override suspend fun speak(text: String, language: String, rate: Float, style: SpeechStyle) {
                assertTrue(mic)
                try { awaitCancellation() } finally { stops++ }
            }
            override suspend fun monitorStop(ready: () -> Unit, detect: (String) -> Boolean): String {
                check(!open)
                open = true
                try {
                    ready()
                    yield()
                    assertTrue(detect(stopSignal("[unk] stop")!!))
                    return "stop"
                } finally { open = false; releases++ }
            }
        }
        repeat(12) { n ->
            val result = withTimeout(2000) {
                port.converse("Reply $n", "en-IN", 1f, SpeechStyle(), { mic = it }, { cuts++ })
            }
            assertEquals(Interruption.Resume, result)
            assertFalse(open || mic)
            assertEquals(n+1, releases)
            assertEquals(n+1, stops)
            assertEquals(n+1, cuts)
        }
    }
}
