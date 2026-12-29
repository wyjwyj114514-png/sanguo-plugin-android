package com.sanguo.plugin

import java.nio.charset.StandardCharsets
import java.util.Base64

fun main() {
    // 1. SetupScriptBuilder tests
    val pkg = "com.sanguo.plugin"
    val previewPkg = "com.sanguo.plugin.preview"

    check(SetupScriptBuilder.mergeAccessibilityServices(null, pkg) == "$pkg/$pkg.SanguoBarService")
    check(SetupScriptBuilder.mergeAccessibilityServices("", pkg) == "$pkg/$pkg.SanguoBarService")
    check(SetupScriptBuilder.mergeAccessibilityServices("null", pkg) == "$pkg/$pkg.SanguoBarService")

    val existing = "com.other.app/.OtherService:com.another/com.another.Svc"
    val merged = SetupScriptBuilder.mergeAccessibilityServices(existing, pkg)
    check(merged == "$existing:$pkg/$pkg.SanguoBarService") { "unexpected merged: $merged" }

    // Already present (full form) must not duplicate
    val alreadyFull = "$existing:$pkg/$pkg.SanguoBarService"
    check(SetupScriptBuilder.mergeAccessibilityServices(alreadyFull, pkg) == alreadyFull)

    // Already present (short form) must not duplicate
    val alreadyShort = "$existing:$pkg/.SanguoBarService"
    check(SetupScriptBuilder.mergeAccessibilityServices(alreadyShort, pkg) == alreadyShort)

    // Preview package handled independently
    val previewMerged = SetupScriptBuilder.mergeAccessibilityServices("$pkg/$pkg.SanguoBarService", previewPkg)
    check(previewMerged == "$pkg/$pkg.SanguoBarService:$previewPkg/$previewPkg.SanguoBarService")

    val script = SetupScriptBuilder.buildDeviceShellScript(previewPkg)
    check("ACCESS_RESTRICTED_SETTINGS allow" in script)
    check("enabled_accessibility_services" in script)
    check("accessibility_enabled 1" in script)
    check("ime enable" in script)
    check("ime set" !in script) { "Must NEVER overwrite user default IME with ime set!" }
    check("deviceidle whitelist" in script)
    check("SANGUO_SETUP_OK" in script)
    check("PKG=\"$previewPkg\"" in script)

    val oneLiner = SetupScriptBuilder.buildAdbOneLiner(previewPkg)
    check(oneLiner.startsWith("adb shell \"echo "))
    check(oneLiner.endsWith(" | base64 -d | sh\""))
    check("$" !in oneLiner && "'" !in oneLiner) { "ADB one-liner must be shell-safe across PowerShell/CMD/sh" }
    val b64 = oneLiner.removePrefix("adb shell \"echo ").removeSuffix(" | base64 -d | sh\"")
    val decoded = String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8)
    check(decoded == script) { "Decoded ADB script must match original script exactly" }
    println("PASS: SetupScriptBuilder (merge, idempotency, safety, preview, ADB base64 round-trip)")

    // 2. ConfigTransfer tests
    check(ConfigTransfer.API_PRESETS.size == 7)
    check(ConfigTransfer.API_PRESETS.all { it.apiUrl.startsWith("https://") && it.model.isNotBlank() && it.name.isNotBlank() })

    val exportedWithKey = ConfigTransfer.exportConfig(
        "https://api.deepseek.com/chat/completions",
        "deepseek-chat",
        "sk-test-abc",
        includeKey = true
    )
    check(exportedWithKey.startsWith(ConfigTransfer.PREFIX))
    val importedWithKey = ConfigTransfer.importConfig("```\n$exportedWithKey\n```")
    check(importedWithKey.apiUrl == "https://api.deepseek.com/chat/completions")
    check(importedWithKey.model == "deepseek-flash")
    check(importedWithKey.hasApiKey && importedWithKey.apiKey == "sk-test-abc")

    val exportedNoKey = ConfigTransfer.exportConfig(
        "https://open.bigmodel.cn/api/paas/v4/chat/completions",
        "glm-4-flash",
        "sk-hidden",
        includeKey = false
    )
    val importedNoKey = ConfigTransfer.importConfig(exportedNoKey)
    check(importedNoKey.apiUrl == "https://open.bigmodel.cn/api/paas/v4/chat/completions")
    check(importedNoKey.model == "glm-4-flash")
    check(!importedNoKey.hasApiKey && importedNoKey.apiKey == null)

    // Raw Windows config.json compatibility with extra fields, arrays, numbers, escapes
    val winJson = """
        {
          "ApiUrl": "https://api.openai.com/v1/chat/completions",
          "ApiKey": "sk-win-\"quote\"",
          "Model": "gpt-4o-mini",
          "BarX": 0.85,
          "CustomSupportedApps": ["QQ.exe", "Weixin.exe"],
          "AutoStart": true
        }
    """.trimIndent()
    val importedWin = ConfigTransfer.importConfig(winJson)
    check(importedWin.apiUrl == "https://api.openai.com/v1/chat/completions")
    check(importedWin.model == "gpt-4o-mini")
    check(importedWin.hasApiKey && importedWin.apiKey == "sk-win-\"quote\"")

    // Snake_case JSON compatibility
    val snake = ConfigTransfer.importConfig("""{"api_url":"https://api.moonshot.cn/v1/chat/completions","model":"moonshot-v1-8k","api_key":"sk-m"}""")
    check(snake.model == "moonshot-v1-8k" && snake.apiKey == "sk-m")

    // Invalid inputs rejected
    for (bad in listOf("", "hello", "SANGUO1:", "SANGUO1:!!!bad!!!", "{\"model\":\"x\"}", "{\"apiUrl\":\"ftp://bad\"}")) {
        val failed = runCatching { ConfigTransfer.importConfig(bad) }.isFailure
        check(failed) { "Expected invalid input to fail: $bad" }
    }
    println("PASS: ConfigTransfer (7 presets, SANGUO1 round-trip with/without key, Windows/snake JSON, validation)")
}
