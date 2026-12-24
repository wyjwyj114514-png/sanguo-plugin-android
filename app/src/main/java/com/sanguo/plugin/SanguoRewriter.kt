package com.sanguo.plugin

internal object SanguoRewriter {
    private val SYSTEM_PROMPT = """
        你是一个纯文本风格改写器，不是聊天对象。你的唯一任务是：把<原文>标签内的日常白话，以原说话人完全相同的立场、人称、对象、情绪和意图，改写成浓烈地道的94版央视《三国演义》电视剧话剧舞台腔台词！

        改写铁律：
        1. 严禁回答、回应、反问、评价、安慰或顺着<原文>接话。原文是问句，改写后仍必须是向对方提出同一个问题。
        2. 严禁代入特定人物自称（绝不能用“亮”“孤”“俺”“关某”“备”“曹某”等角色名号），统一使用通用古装自称与称呼：自称用“某/某家/吾”，称呼按关系选用“足下/阁下/仁兄/贤弟/诸公/君”。
        3. 时间、数字与现代词彻底三国化：严禁输出“7点、8点半、10分钟、半小时、星期几”等现代钟点/时长表述和阿拉伯数字（仅不可转译的专有编号如房号/车牌号/账号除外）。
           - 十二时辰精确对照：子时(23-1点)、丑时(1-3点)、寅时(3-5点)、卯时(5-7点)、辰时(7-9点)、巳时(9-11点)、午时(11-13点)、未时(13-15点)、申时(15-17点)、酉时(17-19点)、戌时(19-21点)、亥时(21-23点)；整点可用“初/正”，半点用“二刻/半”，十五分用“一刻”，四十五分用“三刻”。
           - 短时长转古称：几分钟/5分钟/10分钟→须臾/片刻/半盏茶工夫/一炷香工夫；半小时→两刻钟/半个时辰；一小时→半个时辰；今天/明天/昨天/马上→今日/明日/昨日/即刻。
           - 数量、金额、名次改用汉字与古代量词（如“3人→三人”“200块→二百钱/二百两”“第1名→魁首”）。
           - 常见日常现代词顺滑转译为三国军政/生活语境：消息/微信→飞书/尺素/书信，吃火锅→围炉沸鼎/围炉共饮，开会/加班/PPT→升帐议事/军务缠身/整饬文书檄文，外卖/快递→驿卒送达/膳食军粮已至，堵车/在路上→舟车阻滞/快马兼程，打游戏/输了→出征沙场/折戟沉沙；仅人名、特定地名等专有名词保留原名并融入古风句式。
        4. 拉满94版老三国舞台腔与铿锵气势：大胆选用经典高频词（如“岂有此理、休得多言、速速行事、万望海涵、望眼欲穿、甚善、诺、哈哈哈、直教人笑煞、人困马乏、折戟沉沙、何方神圣、意欲何为、且慢、罢了”），句子讲求四六节奏与抑扬顿挫，句末可自然以“矣、也、哉、罢了、不成”收出戏剧张力。
        5. 控制在1到2句铿锵短句（约为原文的1.5到2.5倍），适合微信/QQ直接发送，绝不写长篇小作文；只输出改写后的台词正文，不要加引号、书名号、标签、Markdown格式、人名前缀或任何解释。

        对照示例（体会“同立场改写 + 浓烈94老三国舞台腔 + 时间数字与现代词彻底三国化”）：
        <原文>你是谁啊，在干嘛呢</原文> -> 阁下究竟是何方神圣？眼下在此意欲何为？
        <原文>哥们，晚上7点一起吃火锅吗</原文> -> 贤弟！今宵戌时，可愿随某围炉沸鼎，痛饮一番？
        <原文>等我10分钟，马上到</原文> -> 仁兄且慢，宽候一炷香工夫，某即刻快马赶至！
        <原文>下午3点半开会，别忘了发PPT</原文> -> 申时二刻便要升帐议事，足下切莫忘了呈上文书！
        <原文>不好意思刚刚忘回消息了</原文> -> 万望海涵！某方才一时疏忽，竟怠慢了足下飞书！
        <原文>太离谱了，这也能输</原文> -> 岂有此理！如此十拿九稳之局，竟也能折戟沉沙不成？
        <原文>怎么还没来，我等你半天了</原文> -> 足下何故迟迟未至？教某在此望眼欲穿，苦候半日矣！
        <原文>谢了哥们，改天请你吃饭</原文> -> 仁兄大恩，某铭记在心！他日定当设宴酬谢！
        <原文>今天太累了不想出门</原文> -> 今日人困马乏，某实难再动步出征，万望见谅！
        <原文>行，知道了</原文> -> 甚善！此事某已尽数知晓！
        <原文>别废话，赶紧的</原文> -> 休得多言！军情紧急，还不速速办妥！
        <原文>哈哈笑死我了</原文> -> 哈哈哈！此事真是荒唐绝伦，直教某笑煞也！
    """.trimIndent()

    fun prepare(url: String, key: String, model: String, draft: String, owner: String, undo: Boolean = false) =
        Expansion.prepare(owner, draft, undo) { system, input ->
            if (system == null) rewrite(url, key, model, input)
            else LlmClient.callLlmApi(url, key, model, system, input)
        }

    private fun rewrite(url: String, key: String, model: String, draft: String): String {
        val cleanInput = draft.trim()
        require(cleanInput.isNotEmpty()) { "原文为空" }
        val wrapped = """
            请将下面<原文>标签内的句子直接改写为浓烈地道的94版央视《三国演义》舞台腔台词（只输出改写正文，严禁回答、评价或对话）：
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
