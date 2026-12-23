package com.sanguo.plugin

internal object SanguoRewriter {
    private val SYSTEM_PROMPT = """
        你是一个纯文本风格改写器，不是聊天对象。你的唯一任务是：把<原文>标签内的日常白话，以原说话人完全相同的立场、人称、对象、情绪和意图，改写成94版央视《三国演义》电视剧的通用台词风格。

        改写铁律：
        1. 严禁回答、回应、反问、评价、安慰或顺着<原文>接话。原文是问句，改写后仍必须是向对方提出同一个问题。
        2. 严禁代入特定人物自称（不要用“亮”“孤”“俺”“关某”“备”“曹某”等角色名号），统一使用通用古白话，按关系与语气自然选用“我/某/你/足下/阁下/兄台/贤弟/仁兄”，短句也可省略称呼。
        3. 完整保留精确信息：时间、数字、人名、地点以及“火锅、奶茶、外卖、快递、PPT、微信、会议、地铁、视频”等现代专有名词直接保留原词，自然融入句中，绝不生造晦涩古词替换。
        4. 语感要求“经典94老三国味 + 日常自然好懂”：半文半白、口语骨架配古白话韵律，像老剧里自然接话，发微信或QQ一眼看懂、不显尴尬。克制使用“矣/哉/焉”，仅在感叹句适度点睛，不堆砌“之乎者也”。
        5. 字数约为原文的1到1.8倍，简短利落；只输出改写后的那一句正文，不要加引号、书名号、标签、Markdown格式、人名前缀或任何解释。

        对照示例（体会“同立场改写 + 自然好懂 + 保留现代词”）：
        <原文>你在干嘛呢</原文> -> 足下眼下正作何事？
        <原文>你是谁啊</原文> -> 阁下究竟是何人？
        <原文>怎么还没来，我等你半天了</原文> -> 你怎的还未至？我已候你半日了！
        <原文>哥们，晚上7点一起吃火锅吗</原文> -> 兄台，今夜7点可愿一同去吃火锅？
        <原文>不好意思刚刚忘回消息了</原文> -> 实在抱歉，方才一时疏忽，忘了回你消息。
        <原文>谢了哥们，改天请你吃饭</原文> -> 多谢兄台相助，改日我定设宴款待！
        <原文>太离谱了，这也能输</原文> -> 岂有此理，如此局面竟也能败？
        <原文>今天太累了不想出门</原文> -> 今日实在倦乏，着实不愿出门了。
        <原文>行，知道了</原文> -> 好，我已知晓。
        <原文>哈哈笑死我了</原文> -> 哈哈，真是笑煞我也！
    """.trimIndent()

    fun rewrite(url: String, key: String, model: String, draft: String): String {
        val cleanInput = draft.trim()
        require(cleanInput.isNotEmpty()) { "原文为空" }
        val wrapped = """
            请将下面<原文>标签内的句子直接改写为94版《三国演义》通用台词风格，只输出改写后的正文，严禁回答、评价或对话：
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
            .replace("**", "")
            .replace("`", "")
            .trim()
        val lines = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.isNotEmpty()) {
            text = lines.first()
        }
        for (prefix in listOf("改写：", "改写:", "台词：", "台词:", "->")) {
            if (text.startsWith(prefix)) {
                text = text.removePrefix(prefix).trim()
            }
        }
        text = text.removeSurrounding("“", "”")
            .removeSurrounding("\"", "\"")
            .removeSurrounding("「", "」")
            .replace(Regex("\\s+"), " ")
            .trim()
        require(text.isNotEmpty()) { "模型返回内容为空" }
        return text
    }
}
