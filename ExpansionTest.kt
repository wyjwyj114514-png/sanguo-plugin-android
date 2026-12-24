package com.sanguo.plugin

fun main() {
    val owner = "editor"

    // Verify round-1 long input <= 1200 stays single rewrite.
    var longR1Calls = 0
    val longOrig = "文".repeat(260)
    val r1Long = Expansion.prepare(owner, longOrig) { system, _ ->
        longR1Calls++
        check(system == null) { "Round 1 <= 1200 chars must use rewrite prompt" }
        "此乃改写后的长句也。"
    }
    check(longR1Calls == 1 && r1Long.after.round == 1)

    // Verify CorpusBank exemplars and excerpts.
    for (q in listOf("你怎么还没来，我都等十分钟了", "电脑蓝屏了，全没了，服了", "别熬夜了，明天还有早八呢", "好，就这么办")) {
        val ex = CorpusBank.selectRewriteExemplars(q)
        check(ex.size in 6..8 && ex.all { it.isNotEmpty() })
    }
    check(CorpusBank.selectExpansionExemplar(2, "原意").isNotEmpty())
    check(CorpusBank.selectExpansionExemplar(3, "原意").isNotEmpty())
    check(CorpusBank.selectExpansionExemplar(4, "原意").isNotEmpty())

    // Verify CleanOutput parity.
    check(SanguoRewriter.cleanOutput("<94版原剧台词语感参考>此事我记下了。</94版原剧台词语感参考>") == "此事我记下了。")
    check(SanguoRewriter.cleanOutput("\"甲\"与\"乙\"各执一词") == "\"甲\"与\"乙\"各执一词")
    check(SanguoRewriter.cleanOutput("老兄，\n莫急！", false) == "老兄，莫急！")
    check(SanguoRewriter.cleanOutput("第一行\n第二行\n注：解释", true) == "第一行\n第二行")

    // Exercise the expansion gateway, not just the string cleaner.
    val seed = "此事当如何？"
    val good = "事已至此，岂能坐视？\n\n我且问你：“此事当如何处置？”"
    val first = Expansion.prepare(owner, "怎么办") { _, _ -> seed }
    Expansion.accept(first)
    for (tail in listOf("夤叀", "xYz。", "a9z1。", "##￥。", "？？？？？？？", "\uFFFD。", "\uD83D。", "\u200B", "兮兮兮兮兮。", "来也来也来也来也！",
        "<下文预告>邻段。</下文预告>", "</待扩写", "<|im_end|>", "\n末段：是。", "是。", "\n是。", "\r\n否。", "是。是。", "有劳了。是。")) {
        var tries = 0
        val fixed = Expansion.prepare(owner, seed) { _, _ -> if (++tries == 1) good + tail else good }
        check(tries == 2 && fixed.after.text == good) { "bad tail accepted: $tail" }
    }
    for (last in listOf(true, false)) {
        check("末段：" !in Expansion.buildChunkPrompt(3, last, seed, "", "", seed, 24, 50))
    }
    for (ending in listOf("所言甚是。", "正是。", "众人齐声应道：“是。”", "此事究竟可行与否？")) {
        val valid = "说来此事非同小可，尚须细细斟酌。" + ending
        var calls = 0
        val accepted = Expansion.prepare(owner, seed) { _, _ -> calls++; valid }
        check(calls == 1 && accepted.after.text == valid)
    }
    val longText = "甲".repeat(460) + "。\n\n" + "乙".repeat(520) + "。"
    Expansion.accept(Expansion.Change(first.after, Expansion.Draft(owner, seed, longText, 7)))
    var count = 0
    val failure = runCatching {
        Expansion.prepare(owner, longText) { _, _ -> "文".repeat(800) + "如此便好" + if (++count == 1) "。" else "。齉乂" }
    }
    check(failure.isFailure && count == 3)
    check(Expansion.prepare(owner, longText, true) { _, _ -> error("network") }.after == first.after)

    val pair = "\uD83D\uDE00"
    val left = "甲".repeat(139)
    val right = "乙".repeat(139)
    check(Expansion.extractLeadingContext(left + pair + right, 140) == left)
    check(Expansion.extractTrailingContext(left + pair + right, 140) == right)
    val root = "甲".repeat(299) + pair + "中" + pair + "乙".repeat(299)
    val question = "诸位，CAD可曾绘就？"
    Expansion.accept(Expansion.Change(first.after, Expansion.Draft(owner, root, question, 4)))
    val clean = "诸位，我且再问一句：你们手中那幅图，可是用CAD？" + pair
    check(Expansion.prepare(owner, question) { _, p ->
        check(Charsets.UTF_8.newEncoder().canEncode(p))
        clean
    }.after.text == clean)
    println("PASS: 19 corrupt tails, 4 legitimate endings, late chunk abort + undo, UTF-16, CAD and emoji")

    fun step(text: String) = Expansion.prepare(owner, text) { system, prompt ->
        if (system == null) "足下何故未至？" else {
            check("<初稿原意>\n你怎么还没来\n</初稿原意>" in prompt)
            check("<94版原剧长篇陈词参考>" in prompt)
            val marker = "<待扩写正文>\n"
            val part = prompt.substringAfterLast(marker).substringBefore("\n</待扩写正文>")
            part + "\n\n" + part
        }
    }
    var rev = step("你怎么还没来")
    check(rev.after.round == 1)
    Expansion.accept(rev)
    repeat(8) {
        val previous = rev.after
        rev = step(previous.text.replace("\n", "\r\n"))
        check(rev.after.round == it + 2 && rev.after.text.length >= previous.text.length * 1.5)
        check(rev.after.text.contains("\n"))
        Expansion.accept(rev)
    }
    println("round=${rev.after.round}, length=${rev.after.text.length}")
    check(rev.after.text.length > 1000)

    var calls = 0
    check(runCatching {
        Expansion.prepare(owner, rev.after.text.replace("\n\n", "\n")) { _, prompt ->
            if (++calls == 2) error("interrupted")
            val marker = "<待扩写正文>\n"
            prompt.substringAfterLast(marker).substringBefore("\n</待扩写正文>").repeat(2)
        }
    }.isFailure && calls == 2)

    val undo = Expansion.prepare(owner, rev.after.text.replace("\n\n", "\n"), true) { _, _ -> error("network") }
    check(undo.after == rev.before)
    Expansion.accept(undo)
    check(step(undo.after.text).after.round == rev.after.round)
    check(step("换一句").after.round == 1)
    check(runCatching { Expansion.prepare("other", undo.after.text, true) { _, _ -> "" } }.isFailure)

    calls = 0
    check(runCatching { Expansion.prepare(owner, undo.after.text) { _, _ -> calls++; "短" } }.isFailure && calls == 2)
    Thread.currentThread().interrupt()
    check(runCatching { step(undo.after.text) }.isFailure)
    Thread.interrupted()
    println("PASS: CorpusBank, cleanOutput, round-1 long, expand, multiline, chunk failure, undo, reset, isolation, retry, cancellation")
}
