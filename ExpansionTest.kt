package com.sanguo.plugin

fun main() {
    val owner = "editor"
    fun step(text: String) = Expansion.prepare(owner, text) { system, prompt ->
        if (system == null) "足下何故未至？" else {
            check("初稿：你怎么还没来" in prompt)
            val part = prompt.substringAfterLast("本段：")
            part + "\n" + part
        }
    }
    var rev = step("你怎么还没来")
    check(rev.after.round == 1)
    Expansion.accept(rev)
    repeat(10) {
        val previous = rev.after
        rev = step(previous.text.replace("\n", "\r\n"))
        check(rev.after.round == it + 2 && rev.after.text.length >= previous.text.length * 1.8)
        check(rev.after.text.contains("\n"))
        Expansion.accept(rev)
    }
    println("round=${rev.after.round}, length=${rev.after.text.length}")
    check(rev.after.text.length > 4000)
    var calls = 0
    check(runCatching {
        Expansion.prepare(owner, rev.after.text) { _, prompt ->
            if (++calls == 2) error("interrupted")
            prompt.substringAfterLast("本段：").repeat(2)
        }
    }.isFailure && calls == 2)
    val undo = Expansion.prepare(owner, rev.after.text, true) { _, _ -> error("network") }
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
    println("PASS: expand, multiline, chunk failure, undo, reset, isolation, retry, cancellation")
}
