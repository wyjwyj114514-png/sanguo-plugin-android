package com.sanguo.plugin

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal data class ProbeResult(
    val ok: Boolean,
    val latencyMs: Long,
    val model: String,
    val replyPreview: String,
    val message: String
)

internal object LlmClient {
    fun probeConnection(
        apiUrl: String,
        apiKey: String,
        model: String
    ): ProbeResult {
        val url = apiUrl.trim().ifBlank { DEFAULT_API_URL }
        val key = apiKey.trim()
        val resolvedModel = effectiveModel(url, model)

        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return ProbeResult(false, 0, resolvedModel, "", "接口地址格式不正确，请检查是否以 https:// 开头")
        }
        val scheme = uri.scheme?.lowercase().orEmpty()
        if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
            return ProbeResult(false, 0, resolvedModel, "", "接口地址必须以 http:// 或 https:// 开头")
        }
        if (key.isEmpty()) {
            return ProbeResult(false, 0, resolvedModel, "", "请先填写 API Key")
        }

        val startNs = System.nanoTime()
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Authorization", "Bearer $key")
            }

            val payload = JSONObject().apply {
                put("model", resolvedModel)
                if (uri.host.equals("api.deepseek.com", ignoreCase = true) && resolvedModel == DEFAULT_MODEL) {
                    put("thinking", JSONObject().put("type", "disabled"))
                }
                put("temperature", 0)
                put("max_tokens", 16)
                put("messages", JSONArray().apply {
                    put(JSONObject().put("role", "user").put("content", "回复：通"))
                })
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() }
            }.orEmpty()

            if (code !in 200..299) {
                val detail = extractErrorDetail(body)
                return ProbeResult(false, latencyMs, resolvedModel, "", diagnoseHttpError(code, detail))
            }

            val json = JSONObject(body)
            val content = json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
                .replace(Regex("\\s+"), " ")
                .trim()
            val preview = if (content.length > 30) content.take(30) + "…" else content
            val msg = if (preview.isNotEmpty()) {
                "连通正常（${latencyMs} ms · 模型：$resolvedModel · 返回：$preview）"
            } else {
                "连通正常（${latencyMs} ms · 模型：$resolvedModel）"
            }
            ProbeResult(true, latencyMs, resolvedModel, preview, msg)
        } catch (_: SocketTimeoutException) {
            val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
            ProbeResult(false, latencyMs, resolvedModel, "", "连接超时（>15s），请检查网络或代理设置")
        } catch (_: UnknownHostException) {
            val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
            ProbeResult(false, latencyMs, resolvedModel, "", "域名解析失败，请检查接口地址和网络")
        } catch (e: SSLException) {
            val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
            ProbeResult(false, latencyMs, resolvedModel, "", "HTTPS/TLS 握手失败：${e.message ?: "请检查网络或证书"}")
        } catch (e: Exception) {
            val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
            ProbeResult(false, latencyMs, resolvedModel, "", "检测失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun extractErrorDetail(responseBody: String): String {
        val parsed = try {
            JSONObject(responseBody).optJSONObject("error")?.optString("message").orEmpty()
        } catch (_: Exception) {
            ""
        }
        return parsed.ifBlank { responseBody.replace(Regex("\\s+"), " ").trim().take(120) }
    }

    private fun diagnoseHttpError(code: Int, detail: String): String {
        val reason = when (code) {
            401 -> "API Key 无效或未授权"
            402 -> "账户余额不足"
            429 -> "账户余额不足或触发限流"
            404 -> "接口地址或模型名不存在，请检查是否包含 /chat/completions"
            else -> "请求失败（HTTP $code）"
        }
        val suffix = if (detail.isNotBlank()) "（$detail）" else ""
        return "HTTP $code：$reason$suffix"
    }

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
