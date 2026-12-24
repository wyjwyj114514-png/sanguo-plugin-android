package com.sanguo.plugin

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

internal object LlmClient {
    fun callLlmApi(
        apiUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userText: String
    ): String {
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer $apiKey")
        }

        val payload = JSONObject().apply {
            put("model", model)
            if (URL(apiUrl).host == "api.deepseek.com" && model == DEFAULT_MODEL) {
                put("thinking", JSONObject().put("type", "disabled"))
            }
            put("temperature", 0.8)
            put("frequency_penalty", 0.3)
            put("presence_penalty", 0.2)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
                put(JSONObject().put("role", "user").put("content", userText))
            })
        }

        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseBody = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() }
            }.orEmpty()

            if (code !in 200..299) {
                val detail = try {
                    JSONObject(responseBody).optJSONObject("error")?.optString("message").orEmpty()
                } catch (_: Exception) {
                    ""
                }.ifBlank { responseBody.replace(Regex("\\s+"), " ").trim().take(120) }
                val suffix = if (detail.isNotBlank()) "：$detail" else ""
                throw RuntimeException("HTTP $code$suffix")
            }

            val json = JSONObject(responseBody)
            val choice = json.getJSONArray("choices").getJSONObject(0)
            check(choice.optString("finish_reason", "") in listOf("", "stop", "null")) {
                "模型输出被截断，原稿未变"
            }
            val content = SanguoRewriter.stripOuterQuotesSafe(
                choice
                    .getJSONObject("message")
                    .getString("content")
                    .trim()
            )

            if (content.isEmpty()) {
                throw RuntimeException("模型返回内容为空")
            }

            return content
        } finally {
            conn.disconnect()
        }
    }
}
