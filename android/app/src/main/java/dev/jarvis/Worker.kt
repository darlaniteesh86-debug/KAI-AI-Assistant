package dev.jarvis

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface Assistant {
    suspend fun login(password: String): String
    suspend fun history(token: String): List<Turn>
    suspend fun chat(question: String, context: List<Turn>, token: String?): String
}

class ServiceError(val status: Int) : IOException(when (status) {
    401 -> "Sign-in required or expired. Check your password or session."
    403 -> "The Worker declined this client. Check the deployed origin policy."
    429 -> "Usage limit reached. Wait before retrying."
    400 -> "Request declined. Check the selected Worker mode."
    0 -> "Unexpected reply. Check the deployed Worker version."
    else -> "Assistant unavailable (HTTP $status). Try again later."
})

internal fun chatBody(input: String, context: List<Turn>, authenticated: Boolean): JSONObject {
    require(input.isNotBlank() && input.length <= 8000)
    if (authenticated) return JSONObject().put("action", "chat").put("message", input)
    val messages = JSONArray()
    fun append(role: String, text: String) {
        messages.put(JSONObject().put("role", role).put("text", text))
    }
    context.takeLast(9).forEach {
        append("user", it.question)
        append("model", it.answer)
    }
    append("user", input)
    return JSONObject().put("messages", messages)
}

internal fun JSONObject.required(key: String) =
    (opt(key) as? String)?.takeIf { it.isNotBlank() } ?: throw ServiceError(0)

internal fun parseHistory(items: JSONArray): List<Turn> {
    val turns = mutableListOf<Turn>()
    var question: String? = null
    for (i in 0 until items.length()) {
        val item = items.getJSONObject(i)
        when (item.optString("role")) {
            "user" -> question = item.required("text")
            "assistant", "model" -> {
                question?.let { turns.add(Turn("cloud", it, item.required("text"))) }
                question = null
            }
        }
    }
    return turns
}

class Worker : Assistant {
    private val http = OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS).connectTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false).retryOnConnectionFailure(false).build()

    override suspend fun login(password: String) =
        post(JSONObject().put("action", "login").put("password", password)).required("token")

    override suspend fun history(token: String) =
        parseHistory(post(JSONObject().put("action", "history"), token).getJSONArray("history"))

    override suspend fun chat(question: String, context: List<Turn>, token: String?) =
        post(chatBody(question, context, token != null), token).required("reply")

    private suspend fun post(body: JSONObject, token: String? = null): JSONObject =
        suspendCancellableCoroutine { continuation ->
            val request = Request.Builder()
                .url("https://jarvis-ai-backend.darlaniteesh86.workers.dev")
                // Existing Worker contract. The bearer session authenticates the user.
                .header("Origin", "https://darlaniteesh86-debug.github.io")
                .apply { if (token != null) header("Authorization", "Bearer $token") }
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            val call = http.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            if (!it.isSuccessful) throw ServiceError(it.code)
                            JSONObject(it.body?.string() ?: throw ServiceError(0))
                        }
                    }
                    continuation.resumeWith(result)
                }
            })
        }
}
