package com.sanguo.plugin

import java.nio.charset.StandardCharsets
import java.util.Base64

internal object SetupScriptBuilder {

    fun accessibilityComponent(packageName: String): String =
        "$packageName/$packageName.SanguoBarService"

    fun imeComponent(packageName: String): String =
        "$packageName/$packageName.SanguoImeService"

    fun mergeAccessibilityServices(existing: String?, packageName: String): String {
        val full = accessibilityComponent(packageName)
        val shortForm = "$packageName/.SanguoBarService"
        val items = ArrayList<String>()
        var found = false
        val raw = existing.orEmpty().trim()
        if (raw.isNotEmpty() && !raw.equals("null", ignoreCase = true)) {
            for (part in raw.split(':')) {
                val entry = part.trim()
                if (entry.isEmpty() || entry.equals("null", ignoreCase = true)) continue
                if (entry == full || entry == shortForm) {
                    found = true
                }
                if (entry !in items) {
                    items.add(entry)
                }
            }
        }
        if (!found) {
            items.add(full)
        }
        return items.joinToString(":")
    }

    fun buildDeviceShellScript(packageName: String): String {
        val pkg = packageName.trim()
        val fullAcc = accessibilityComponent(pkg)
        val shortAcc = "$pkg/.SanguoBarService"
        val ime = imeComponent(pkg)
        return """
            PKG="$pkg"
            ACC="$fullAcc"
            ACC_SHORT="$shortAcc"
            IME="$ime"
            appops set "${'$'}PKG" ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null || true
            CUR=${'$'}(settings get secure enabled_accessibility_services 2>/dev/null || true)
            case ":${'$'}CUR:" in
              *:"${'$'}ACC":*|*:"${'$'}ACC_SHORT":*)
                NEW="${'$'}CUR"
                ;;
              *)
                if [ -z "${'$'}CUR" ] || [ "${'$'}CUR" = "null" ]; then
                  NEW="${'$'}ACC"
                else
                  NEW="${'$'}CUR:${'$'}ACC"
                fi
                ;;
            esac
            settings put secure enabled_accessibility_services "${'$'}NEW"
            settings put secure accessibility_enabled 1
            ime enable "${'$'}IME"
            dumpsys deviceidle whitelist +"${'$'}PKG" 2>/dev/null || true
            appops set "${'$'}PKG" RUN_IN_BACKGROUND allow 2>/dev/null || true
            appops set "${'$'}PKG" RUN_ANY_IN_BACKGROUND allow 2>/dev/null || true
            echo SANGUO_SETUP_OK
        """.trimIndent() + "\n"
    }

    fun buildAdbOneLiner(packageName: String): String {
        val script = buildDeviceShellScript(packageName)
        val b64 = Base64.getEncoder().encodeToString(script.toByteArray(StandardCharsets.UTF_8))
        return "adb shell \"echo $b64 | base64 -d | sh\""
    }
}
