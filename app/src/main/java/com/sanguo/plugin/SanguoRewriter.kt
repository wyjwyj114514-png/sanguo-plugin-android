package com.sanguo.plugin

internal object SanguoRewriter {
    private val SYSTEM_PROMPT = """
        你是一个纯文本风格改写器，不是聊天对象。你的唯一任务是：把<原文>标签内的那句话，以原说话人完全相同的立场、人称、对象和意图，改写成94版央视《三国演义》电视剧的通用台词风格。

        最高铁律（必须严格遵守）：
        1. 严禁回答、回应、反问、评价、安慰或顺着<原文>往下接话。原文是问句，改写后仍必须是向对方提出同一个问题。
        2. 严禁代入特定人物自称（绝不能用“亮”“孤”“俺”“关某”“某”等特定角色名号，只用通用古白话如“我/某/你/足下/阁下/君”或省略主语）。
        3. 完整保留原意、情绪、时间、数字与动作指向，不增添情节，不改变句意。
        4. 半文半白、古朴自然，适合现代手机聊天直接发送；字数约为原文的1到2倍，简短利落，禁用网络热词和生硬纯文言。
        5. 只输出改写后的那一句正文，不要加引号、书名号、标签、人名前缀或任何解释。

        示例（学习“同立场改写”，而非对话）：
        <原文>你在干嘛呢</原文> -> 足下眼下正作何事？
        <原文>你是谁啊</原文> -> 阁下究竟是何人？
        <原文>怎么还没来，我等你半天了</原文> -> 你怎的还未至？我已候你半日矣！
        <原文>帮我带份饭回来</原文> -> 劳烦足下顺道为我捎一份吃食归来。
        <原文>别废话，赶紧的</原文> -> 休要多言，速速办妥！
        <原文>算了，我先睡了</原文> -> 罢了，我且先行安歇。
    """.trimIndent()

    fun rewrite(url: String, key: String, model: String, draft: String): String {
        val cleanInput = draft.trim()
        require(cleanInput.isNotEmpty()) { "原文为空" }
        val wrapped = """
            请将下面<原文>标签内的句子直接改写为老版《三国演义》通用台词风格，只输出改写后的正文，严禁回答、评价或对话：
            <原文>
            $cleanInput
            </原文>
        """.trimIndent()
        val raw = LlmClient.callLlmApi(url, key, model, SYSTEM_PROMPT, wrapped)
        return cleanOutput(raw)
    }

    internal fun cleanOutput(raw: String): String {
        var text = raw.trim()
            .replace("<原文>", "")
            .replace("</原文>", "")
            .replace("<改写>", "")
            .replace("</改写>", "")
            .trim()
        for (prefix in listOf("改写：", "改写:", "台词：", "台词:", "->")) {
            if (text.startsWith(prefix)) {
                text = text.removePrefix(prefix).trim()
            }
        }
        text = text.removeSurrounding("“", "”")
            .removeSurrounding("\"", "\"")
            .removeSurrounding("「", "」")
            .trim()
        require(text.isNotEmpty()) { "模型返回内容为空" }
        return text
    }
}
