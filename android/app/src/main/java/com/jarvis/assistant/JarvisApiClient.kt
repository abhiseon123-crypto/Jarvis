package com.jarvis.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class JarvisApiClient(private val apiUrlProvider: () -> String) {
    private val executor = Executors.newSingleThreadExecutor()
    private val history = ArrayList<Pair<String, String>>() // (role, content)

    @Synchronized
    private fun snapshotHistory(): JSONArray {
        val arr = JSONArray()
        for ((role, content) in history) {
            arr.put(JSONObject().put("role", role).put("content", content))
        }
        return arr
    }

    @Synchronized
    private fun appendTurn(userMessage: String, reply: String) {
        history.add("user" to userMessage)
        history.add("assistant" to reply)
        while (history.size > 20) {
            history.removeAt(0)
        }
    }

    fun send(
        message: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                val url = URL(apiUrlProvider())
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 30000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }

                val payload = JSONObject()
                    .put("message", message)
                    .put("history", snapshotHistory())

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val raw = if (stream != null) {
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
                } else {
                    ""
                }

                val json = try {
                    JSONObject(raw)
                } catch (_: Exception) {
                    onError("HTTP $code: ${raw.take(180)}")
                    return@execute
                }

                if (code !in 200..299 || json.has("error")) {
                    val err = json.optString("error").ifBlank { "HTTP $code" }
                    onError(err)
                    return@execute
                }

                val reply = json.optString("reply").trim()
                if (reply.isNotEmpty()) {
                    appendTurn(message, reply)
                }
                onSuccess(reply)
            } catch (e: Exception) {
                onError(e.message ?: "Network error")
            } finally {
                conn?.disconnect()
            }
        }
    }

    fun shutdown() {
        executor.shutdownNow()
    }
}
