package com.sanguo.plugin

fun main() {
    val owner = "editor"

    val marked = "# 委婉些 #快#十字以内#来"
    val mixed = Expansion.prepare(owner, marked) { system, prompt ->
        check(system != null && "94版" in system && system.endsWith(SanguoRewriter.DIRECTIVE_RULE))
        check(prompt.startsWith("<本次要求>\n委婉些\n十字以内\n</本次要求>") && prompt.endsWith("<原文>\n快来\n</原文>"))
        "<本次要求>委婉些</本次要求>\n望君速来！#十字以内#"
    }
    check(mixed.after.text == "望君速来！" && mixed.after.root == "快来")
    Expansion.accept(mixed)
    check(Expansion.prepare(owner, mixed.after.text, true) { _, _ -> error("network") }.after.text == marked)
    Expansion.prepare(owner, mixed.after.text) { system, prompt ->
        check(system != null && "委婉些" in prompt && "十字以内" !in prompt && "<初稿原意>\n快来\n" in prompt)
        "事已至此，实乃刻不容缓，望君速来相助，莫误大事！"
    }
    val composed = Expansion.prepare(owner, "#鼓舞队友##简短#") { system, prompt ->
        check(system == SanguoRewriter.COMPOSE_PROMPT + "\n" + SanguoRewriter.DIRECTIVE_RULE)
        check(prompt.startsWith("<本次要求>\n鼓舞队友\n简短\n</本次要求>") && "<原文>" !in prompt && "<94版原剧台词语感参考>" in prompt)
        "诸位齐心！\n此战必胜！"
    }
    check(composed.after.root == "诸位齐心！\n此战必胜！")
    Expansion.accept(composed)
    Expansion.prepare(owner, composed.after.text) { _, prompt ->
        check("鼓舞队友" in prompt && composed.after.text in prompt)
        "诸位同心协力，并肩而战，纵有千难万险，又何足惧哉！此战必胜！"
    }
    val gear = "#同学说“做了一个直观显示齿轮的软件，有需要的同学可自取（顺便排排错，本人的机设实在学的一塌糊涂）”并且发出来了；委婉地捧杀他，五十字以内#"
    val firstReply = Expansion.prepare(owner, gear) { system, prompt ->
        check(system != null && "引语" in system && "捧杀" in system && "五十字以内" in prompt)
        "足下把可为人师，误写成了一塌糊涂。"
    }
    Expansion.accept(firstReply)
    val edit = Expansion.prepare(owner, firstReply.after.text + "#更含蓄，30字以内#") { system, prompt ->
        check(system != null && "定向修改" in system && "齿轮" in prompt && "五十字" !in prompt)
        check("更含蓄，30字以内" in prompt && firstReply.after.text in prompt && "<待扩写正文>" !in prompt)
        "<写作意图>不应回显</写作意图>才读自谦之语，便知错在何处。"
    }
    check(edit.before == firstReply.after && edit.after.round == 2 && "回显" !in edit.after.text)
    check(edit.matchesInput(firstReply.after.text + "#更含蓄，30字以内#"))
    check(!edit.matchesInput(firstReply.after.text) && !edit.matchesInput(edit.source + "改动"))
    println("PASS: IME marked source accepted, stale write blocked, undo target independent")
    Expansion.accept(edit)
    Expansion.prepare(owner, edit.after.text) { _, prompt ->
        check("齿轮" in prompt && "捧杀" in prompt && "更含蓄" in prompt && "30字" !in prompt && "五十字" !in prompt)
        "软件尚未打开，在下已寻得一错：足下将可为人师，误写作一塌糊涂。"
    }
    Expansion.prepare("other", edit.after.text + "#写成信#") { _, prompt ->
        check("<写作意图>" !in prompt)
        "见字如晤。"
    }
    val reverted = Expansion.prepare(owner, edit.after.text, true) { _, _ -> error("network") }
    check(reverted.after == firstReply.after && "更含蓄" !in reverted.after.intent)
    Expansion.accept(reverted)
    val essay = Expansion.prepare(owner, "#写一篇八百字的檄文，声讨拖延#") { system, prompt ->
        check(system != null && "文体" in system && "完整成篇" in system && "八百字" in prompt)
        "诸君听之。\n\n今日事，今日毕！"
    }
    check("\n\n" in essay.after.text && "八百字" !in essay.after.intent && "檄文" in essay.after.intent)
    println("PASS: gear reply, targeted edit, retained intent, size expiry, isolation, undo, article")
    var markedChunks = 0
    Expansion.prepare(owner, "甲".repeat(899) + "#悲壮#" + "乙".repeat(302)) { _, prompt ->
        markedChunks++
        check(if (markedChunks == 1) "<下文预告>" in prompt else "<前文衔接>" in prompt)
        check(prompt.startsWith("<本次要求>\n悲壮\n</本次要求>") && "#悲壮#" !in prompt)
        "壮哉！"
    }
    check(markedChunks == 2)
    for (input in listOf("C#", "##", "甲#  #乙", "【不要改】[普通]", "#甲\n乙#")) {
        Expansion.prepare(owner, input) { system, prompt ->
            check(system == null && prompt == input)
            "善！"
        }
    }
    println("PASS: mixed, pure composition, 94 style, echo, expiry, undo, long chunks, literal markers")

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

    // Multi-step undo and redo ("回退 + 反悔") with branch discard and owner isolation
    val hOwner = "hist-editor"
    val h1 = Expansion.prepare(hOwner, "原句") { _, _ -> "第一版。" }
    Expansion.accept(h1)
    val h2 = Expansion.prepare(hOwner, "第一版。") { _, _ -> "第一版，再添半句以增其势也。" }
    Expansion.accept(h2)
    val h3 = Expansion.prepare(hOwner, "第一版，再添半句以增其势也。") { _, _ -> "第一版，再添半句以增其势也。复补数语，首尾呼应，气势益壮！" }
    Expansion.accept(h3)
    check(Expansion.canUndo(hOwner) && !Expansion.canRedo(hOwner))
    check(!Expansion.canUndo("other-owner") && !Expansion.canRedo("other-owner"))

    val u1 = Expansion.prepare(hOwner, h3.after.text, undo = true) { _, _ -> error("net") }
    check(u1.undo && !u1.redo && u1.after == h2.after)
    Expansion.accept(u1)
    check(Expansion.canUndo(hOwner) && Expansion.canRedo(hOwner))

    val u2 = Expansion.prepare(hOwner, h2.after.text, undo = true) { _, _ -> error("net") }
    check(u2.after == h1.after)
    Expansion.accept(u2)

    val u3 = Expansion.prepare(hOwner, h1.after.text, undo = true) { _, _ -> error("net") }
    check(u3.after.text == "原句" && u3.after.round == 0)
    Expansion.accept(u3)
    check(!Expansion.canUndo(hOwner) && Expansion.canRedo(hOwner))
    val overUndo = runCatching { Expansion.prepare(hOwner, "原句", undo = true) { _, _ -> error("net") } }
    check(overUndo.isFailure && "没有可回退的上一版" in overUndo.exceptionOrNull()?.message.orEmpty())

    // Redo forward step by step
    val r1 = Expansion.prepare(hOwner, "原句", redo = true) { _, _ -> error("net") }
    check(r1.redo && !r1.undo && r1.after == h1.after)
    Expansion.accept(r1)
    val r2 = Expansion.prepare(hOwner, h1.after.text, redo = true) { _, _ -> error("net") }
    check(r2.after == h2.after)
    Expansion.accept(r2)
    val r3 = Expansion.prepare(hOwner, h2.after.text, redo = true) { _, _ -> error("net") }
    check(r3.after == h3.after)
    Expansion.accept(r3)
    check(Expansion.canUndo(hOwner) && !Expansion.canRedo(hOwner))
    val overRedo = runCatching { Expansion.prepare(hOwner, h3.after.text, redo = true) { _, _ -> error("net") } }
    check(overRedo.isFailure && "没有可反悔的版本" in overRedo.exceptionOrNull()?.message.orEmpty())

    // Undo once then make a new edit -> redo tail discarded
    val uBack = Expansion.prepare(hOwner, h3.after.text, undo = true) { _, _ -> error("net") }
    Expansion.accept(uBack)
    check(Expansion.canRedo(hOwner))
    val branch = Expansion.prepare(hOwner, h2.after.text) { _, _ -> "第一版，另辟新径，辞意迥然不同，颇具金殿论辩之风！" }
    Expansion.accept(branch)
    check(Expansion.canUndo(hOwner) && !Expansion.canRedo(hOwner))
    println("PASS: multi-step undo/redo (回退/反悔), boundary errors, branch discard, owner isolation")
}
