package com.sanguo.plugin

internal const val DEFAULT_API_URL = "https://api.deepseek.com/chat/completions"
internal const val DEFAULT_MODEL = "deepseek-flash"

// Only migrate the old official defaults. Other providers may still use this model name.
internal fun effectiveModel(url: String, model: String?): String {
    val name = model.orEmpty().trim()
    val official = url.trim().trimEnd('/') in listOf(
        DEFAULT_API_URL, "https://api.deepseek.com/v1/chat/completions"
    )
    return when {
        official && (name.isEmpty() || name == "deepseek-chat") -> DEFAULT_MODEL
        name.isEmpty() -> "deepseek-chat"
        else -> name
    }
}
