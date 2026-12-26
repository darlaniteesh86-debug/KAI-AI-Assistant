package dev.jarvis

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ConversationTest {
    @Test fun localStop() {
        assertEquals(Interruption.Resume, interruption("STOP!"))
        assertEquals(Interruption.Resume, interruption("Jarvis, stop."))
        assertEquals(Interruption.Resume, interruption("ఆపు"))
        assertEquals(Interruption.End, interruption("Stop listening."))
        assertEquals(Interruption.End, interruption("End conversation"))
    }

    @Test fun standaloneStopHasPriorityOverEchoFilter() {
        assertEquals(Interruption.Resume, interruption("stop", "The bus stop is nearby."))
        assertEquals(Interruption.Resume, interruption("bus stop", "Take the bus"))
        assertNull(interruption("bus stop", "The bus stop is nearby."))
    }

    @Test fun unavailableDetectorDoesNotAbortSpeech() = runBlocking {
        val voice = object : VoicePort by FakeVoice(null) {
            var played = false
            override suspend fun monitorStop(ready: () -> Unit, detect: (String) -> Boolean): String =
                throw IllegalStateException("busy")
            override suspend fun speak(text: String, language: String, rate: Float, style: SpeechStyle) {
                played = true
            }
        }
        withTimeout(1000) {
            assertNull(voice.converse("test", "en-IN", 1f, SpeechStyle(), {}, {}))
        }
        assertTrue(voice.played)
    }

    @Test fun preservesQuestion() {
        assertEquals(Interruption.Question("What time is it?"), interruption("Stop, What time is it?"))
        assertEquals(Interruption.Question("ఇప్పుడు సమయం ఎంత?"), interruption("ఆపు ఇప్పుడు సమయం ఎంత?"))
    }

    @Test fun ignoreAmbientAudioAndEcho() {
        assertNull(interruption("Where is the bus stop?"))
        assertNull(interruption("Stopwatch"))
        assertNull(interruption("Stop talking", "You asked me to stop talking."))
    }

    private class FakeVoice(val final: String?, val hint: String = "") : VoicePort {
        val finished = CompletableDeferred<Unit>()
        var released = false
        var muted = false
        override suspend fun speak(text: String, language: String, rate: Float, style: SpeechStyle) {
            try { finished.await() } finally { muted = true }
        }
        override suspend fun listen(language: String, meter: (Float) -> Unit, partial: (String) -> Unit): String =
            error("Dictation must never compete with playback")
        override suspend fun monitorStop(ready: () -> Unit, detect: (String) -> Boolean): String {
            ready()
            yield()
            try {
                if (hint.isNotEmpty()) detect(hint)
                if (final == null) {
                    finished.complete(Unit)
                    awaitCancellation()
                }
                yield()
                return final
            } finally { released = true }
        }
    }

    private fun simulate(final: String?, hint: String, expected: Interruption?) = runBlocking {
        val voice = FakeVoice(final, hint)
        var mic = false
        var cuts = 0
        val result = withTimeout(1500) {
            voice.converse("A long answer", "en-IN", 1f, SpeechStyle(), { mic = it }, { cuts++ })
        }
        assertEquals(expected, result)
        assertEquals(if (expected == null) 0 else 1, cuts)
        assertTrue(voice.muted && voice.released && !mic)
    }

    @Test fun interruptAndContinue() = simulate("Stop", "Stop", Interruption.Resume)
    @Test fun onlySendFinalQuestion() =
        simulate("Stop, define gravity", "Stop, define", Interruption.Question("define gravity"))
    @Test fun noPartialResults() = simulate("stop listening", "", Interruption.End)
    @Test fun normalCompletionReleasesMic() = simulate(null, "", null)
    @Test fun revisedTranscriptIsNotSubmitted() = simulate("stock prices", "stop", Interruption.Resume)
}
