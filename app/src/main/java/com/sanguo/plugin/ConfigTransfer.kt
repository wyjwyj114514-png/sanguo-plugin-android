package com.sanguo.plugin

import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Base64

internal data class ApiPreset(
    val name: String,
    val apiUrl: String,
    val model: String
)

internal data class ImportedConfig(
    val apiUrl: String,
    val model: String,
    val apiKey: String?,
    val hasApiKey: Boolean
)

internal object ConfigTransfer {
    const val PREFIX = "SANGUO1:"

    val API_PRESETS: List<ApiPreset> = listOf(
        ApiPreset("DeepSeek 官方", "https://api.deepseek.com/chat/completions", "deepseek-flash"),
        ApiPreset("硅基流动 (SiliconFlow)", "https://api.siliconflow.cn/v1/chat/completions", "deepseek-ai/DeepSeek-V3"),
        ApiPreset("火山方舟 / 豆包", "https://ark.cn-beijing.volces.com/api/v3/chat/completions", "doubao-seed-1-6-flash-250615"),
        ApiPreset("智谱 BigModel", "https://open.bigmodel.cn/api/paas/v4/chat/completions", "glm-4-flash"),
        ApiPreset("通义千问 (DashScope)", "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", "qwen-turbo"),
        ApiPreset("月之暗面 (Kimi)", "https://api.moonshot.cn/v1/chat/completions", "moonshot-v1-8k"),
        ApiPreset("OpenAI 官方", "https://api.openai.com/v1/chat/completions", "gpt-4o-mini")
    )

    fun exportConfig(apiUrl: String, model: String?, apiKey: String?, includeKey: Boolean): String {
        val url = apiUrl.trim().ifEmpty { DEFAULT_API_URL }
        val normalizedModel = effectiveModel(url, model)
        val sb = StringBuilder()
        sb.append("{\"v\":1,\"apiUrl\":")
        appendJsonString(sb, url)
        sb.append(",\"model\":")
        appendJsonString(sb, normalizedModel)
        val key = apiKey.orEmpty().trim()
        if (includeKey && key.isNotEmpty()) {
            sb.append(",\"apiKey\":")
            appendJsonString(sb, key)
        }
        sb.append('}')
        val encoded = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(sb.toString().toByteArray(StandardCharsets.UTF_8))
        return PREFIX + encoded
    }

    fun importConfig(raw: String): ImportedConfig {
        val cleaned = unwrapInput(raw)
        if (cleaned.isEmpty()) {
            throw IllegalArgumentException("配置内容为空，请粘贴 SANGUO1: 配置串或 JSON 配置")
        }

        val jsonText = if (cleaned.startsWith(PREFIX, ignoreCase = true)) {
            val payload = cleaned.substring(PREFIX.length).replace(Regex("\\s+"), "")
            if (payload.isEmpty()) {
                throw IllegalArgumentException("配置串内容为空")
            }
            decodeFlexibleBase64(payload)
        } else if (cleaned.startsWith("{")) {
            cleaned
        } else {
            throw IllegalArgumentException("无法识别的配置格式，请使用 SANGUO1: 开头的配置串或 JSON 对象")
        }

        val map = parseFlatJsonObject(jsonText)
        val rawUrl = firstNonBlank(map, listOf("apiUrl", "api_url", "ApiUrl", "baseUrl"))
            ?: throw IllegalArgumentException("配置中缺少有效的 apiUrl 字段")
        val url = validateHttpUrl(rawUrl)
        val rawModel = firstNonBlank(map, listOf("model", "Model"))
        val model = effectiveModel(url, rawModel)
        val rawKey = firstNonBlank(map, listOf("apiKey", "api_key", "ApiKey"))
        return ImportedConfig(
            apiUrl = url,
            model = model,
            apiKey = rawKey,
            hasApiKey = rawKey != null
        )
    }

    private fun unwrapInput(raw: String): String {
        var cur = raw.trim()
        if (cur.startsWith("```") && cur.endsWith("```") && cur.length >= 6) {
            val firstNewline = cur.indexOf('\n')
            val end = cur.length - 3
            cur = if (firstNewline in 0 until end) {
                cur.substring(firstNewline + 1, end).trim()
            } else {
                cur.substring(3, end).trim()
            }
        }
        if (cur.length >= 2) {
            val first = cur.first()
            val last = cur.last()
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                val inner = cur.substring(1, cur.length - 1).trim()
                if (inner.startsWith(PREFIX, ignoreCase = true) || inner.startsWith("{")) {
                    cur = inner
                }
            }
        }
        return cur
    }

    private fun decodeFlexibleBase64(input: String): String {
        val normalized = input
            .replace('-', '+')
            .replace('_', '/')
        val padLen = (4 - (normalized.length % 4)) % 4
        val padded = normalized + "=".repeat(padLen)
        val bytes = try {
            Base64.getDecoder().decode(padded)
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("配置串 Base64 解码失败，请确认是否完整复制")
        }
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun validateHttpUrl(raw: String): String {
        val trimmed = raw.trim()
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            throw IllegalArgumentException("API 接口地址格式不正确：$trimmed")
        }
        val scheme = uri.scheme?.lowercase().orEmpty()
        if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
            throw IllegalArgumentException("API 接口地址必须以 http:// 或 https:// 开头")
        }
        return trimmed
    }

    private fun firstNonBlank(map: Map<String, String>, keys: List<String>): String? {
        for (k in keys) {
            val v = map[k]?.trim()
            if (!v.isNullOrEmpty()) return v
        }
        return null
    }

    private fun appendJsonString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format("\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
    }

    private fun parseFlatJsonObject(json: String): Map<String, String> {
        val p = JsonParser(json)
        return p.parseObject()
    }

    private class JsonParser(private val src: String) {
        private var pos = 0

        fun parseObject(): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            skipWs()
            if (!consume('{')) {
                throw IllegalArgumentException("配置 JSON 格式不正确：缺少左花括号")
            }
            skipWs()
            if (peek() == '}') {
                pos++
                skipWs()
                ensureEnd()
                return result
            }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                if (!consume(':')) {
                    throw IllegalArgumentException("配置 JSON 格式不正确：缺少冒号")
                }
                skipWs()
                val ch = peek() ?: throw IllegalArgumentException("配置 JSON 格式不正确：值缺失")
                when (ch) {
                    '"' -> result[key] = parseString()
                    '{' -> skipBalanced('{', '}')
                    '[' -> skipBalanced('[', ']')
                    else -> skipPrimitive()
                }
                skipWs()
                val next = peek() ?: throw IllegalArgumentException("配置 JSON 格式不正确：缺少右花括号")
                if (next == '}') {
                    pos++
                    break
                } else if (next == ',') {
                    pos++
                } else {
                    throw IllegalArgumentException("配置 JSON 格式不正确：意外字符 '$next'")
                }
            }
            skipWs()
            ensureEnd()
            return result
        }

        private fun ensureEnd() {
            if (pos != src.length) {
                throw IllegalArgumentException("配置 JSON 格式不正确：末尾存在多余字符")
            }
        }

        private fun parseString(): String {
            if (!consume('"')) {
                throw IllegalArgumentException("配置 JSON 格式不正确：预期字符串")
            }
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) {
                            throw IllegalArgumentException("配置 JSON 格式不正确：转义不完整")
                        }
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) {
                                    throw IllegalArgumentException("配置 JSON 格式不正确：Unicode 转义不完整")
                                }
                                val hex = src.substring(pos, pos + 4)
                                pos += 4
                                val code = hex.toIntOrNull(16)
                                    ?: throw IllegalArgumentException("配置 JSON 格式不正确：非法 Unicode 转义")
                                sb.append(code.toChar())
                            }
                            else -> throw IllegalArgumentException("配置 JSON 格式不正确：不支持的转义 '\\$esc'")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("配置 JSON 格式不正确：字符串未闭合")
        }

        private fun skipBalanced(open: Char, close: Char) {
            if (!consume(open)) throw IllegalArgumentException("配置 JSON 格式不正确")
            var depth = 1
            while (pos < src.length && depth > 0) {
                val ch = src[pos]
                if (ch == '"') {
                    parseString()
                    continue
                }
                if (ch == open) depth++
                else if (ch == close) depth--
                pos++
            }
            if (depth != 0) throw IllegalArgumentException("配置 JSON 格式不正确：括号未闭合")
        }

        private fun skipPrimitive() {
            val start = pos
            while (pos < src.length) {
                val ch = src[pos]
                if (ch == ',' || ch == '}' || ch == ']' || ch.isWhitespace()) break
                pos++
            }
            if (pos == start) {
                throw IllegalArgumentException("配置 JSON 格式不正确：非法字段值")
            }
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun peek(): Char? = if (pos < src.length) src[pos] else null

        private fun consume(expected: Char): Boolean {
            if (pos < src.length && src[pos] == expected) {
                pos++
                return true
            }
            return false
        }
    }
}
