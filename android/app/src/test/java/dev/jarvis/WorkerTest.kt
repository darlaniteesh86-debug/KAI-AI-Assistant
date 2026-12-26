package dev.jarvis

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WorkerTest {
    @Test fun legacyKeepsCompleteTurns() {
        val history = (1..15).map { Turn("one", "Q$it", "A$it") }
        val body = chatBody("next", history, false).getJSONArray("messages")
        assertEquals(19, body.length())
        assertEquals("Q7", body.getJSONObject(0).getString("text"))
        assertEquals("model", body.getJSONObject(17).getString("role"))
        assertEquals("next", body.getJSONObject(18).getString("text"))
    }

    @Test fun authenticatedDoesNotForwardLocalHistory() {
        val body = chatBody("Hi", listOf(Turn("local", "private", "data")), true)
        assertEquals("chat", body.getString("action"))
        assertEquals("Hi", body.getString("message"))
        assertEquals(2, body.length())
    }

    @Test fun cloudHistorySkipsOrphanReplies() {
        val data = JSONArray("""[{"role":"assistant","text":"old"},{"role":"user","text":"Q"},{"role":"assistant","text":"A"}]""")
        assertEquals(listOf(Turn("cloud", "Q", "A")), parseHistory(data))
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsBlank() { chatBody(" ", emptyList(), false) }
    @Test(expected = IllegalArgumentException::class) fun rejectsLong() { chatBody("a".repeat(8001), emptyList(), true) }
    @Test(expected = ServiceError::class) fun rejectsEmptyReply() { JSONObject().put("reply", "").required("reply") }
    @Test(expected = ServiceError::class) fun rejectsActionAsText() {
        JSONObject().put("reply", JSONObject().put("launch", "package")).required("reply")
    }
}
