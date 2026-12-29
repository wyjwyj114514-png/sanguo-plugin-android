package com.sanguo.plugin

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal object PrivilegedSetupRunner {

    enum class Mode(val badge: String) {
        SHIZUKU_READY("Shizuku 已就绪（真·一键）"),
        SHIZUKU_NEED_PERMISSION("Shizuku 已运行（待授权）"),
        ROOT_READY("Root 已就绪（真·一键）"),
        GUIDED_ONLY("免工具分步向导 / 可复制 ADB 脚本")
    }

    data class RunResult(
        val success: Boolean,
        val modeLabel: String,
        val summary: String,
        val log: String
    )

    fun isShizukuAvailable(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
    }

    fun hasShizukuPermission(): Boolean {
        return try {
            Shizuku.pingBinder() &&
                !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    fun requestShizukuPermission(requestCode: Int): Boolean {
        return try {
            if (!Shizuku.pingBinder() || Shizuku.isPreV11()) return false
            if (Shizuku.shouldShowRequestPermissionRationale()) return false
            Shizuku.requestPermission(requestCode)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun isRootAvailable(): Boolean {
        val process = try {
            ProcessBuilder("su", "-c", "id")
                .redirectErrorStream(true)
                .start()
        } catch (_: Throwable) {
            return false
        }
        return try {
            val out = ByteArrayOutputStream()
            val t = Thread {
                try {
                    process.inputStream.use { input ->
                        val buf = ByteArray(256)
                        while (out.size() < 2048) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                } catch (_: Throwable) {
                }
            }
            t.isDaemon = true
            t.start()
            val done = process.waitFor(3, TimeUnit.SECONDS)
            if (!done) {
                process.destroyForcibly()
                false
            } else {
                t.join(500)
                val text = out.toString(StandardCharsets.UTF_8.name())
                process.exitValue() == 0 && text.contains("uid=0")
            }
        } catch (_: Throwable) {
            false
        } finally {
            try {
                process.destroy()
            } catch (_: Throwable) {
            }
        }
    }

    fun detectMode(includeRootCheck: Boolean = true): Mode {
        if (isShizukuAvailable()) {
            return if (hasShizukuPermission()) {
                Mode.SHIZUKU_READY
            } else {
                Mode.SHIZUKU_NEED_PERMISSION
            }
        }
        if (includeRootCheck && isRootAvailable()) {
            return Mode.ROOT_READY
        }
        return Mode.GUIDED_ONLY
    }

    fun executeViaShizuku(context: Context, packageName: String): RunResult {
        val modeLabel = "Shizuku"
        if (!hasShizukuPermission()) {
            return RunResult(false, modeLabel, "Shizuku 尚未授权或未运行", "")
        }

        val script = SetupScriptBuilder.buildDeviceShellScript(packageName)
        val serviceArgs = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ShellUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("setup")
            .debuggable(false)
            .version(20)

        val latch = CountDownLatch(1)
        val binderRef = AtomicReference<IBinder?>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                binderRef.set(service)
                latch.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                binderRef.set(null)
            }
        }

        return try {
            Shizuku.bindUserService(serviceArgs, conn)
            val connected = latch.await(10, TimeUnit.SECONDS)
            val binder = binderRef.get()
            if (!connected || binder == null || !binder.isBinderAlive) {
                return RunResult(
                    false,
                    modeLabel,
                    "连接 Shizuku 授权服务超时，请确认 Shizuku 正在运行后重试",
                    ""
                )
            }
            val service = IShellService.Stub.asInterface(binder)
            val raw = service.runScript(script).orEmpty()
            parseScriptResult(modeLabel, raw)
        } catch (t: Throwable) {
            RunResult(
                false,
                modeLabel,
                "Shizuku 执行失败：${t.message ?: t.javaClass.simpleName}",
                ""
            )
        } finally {
            try {
                Shizuku.unbindUserService(serviceArgs, conn, true)
            } catch (_: Throwable) {
            }
        }
    }

    fun executeViaRoot(packageName: String): RunResult {
        val modeLabel = "Root"
        val script = SetupScriptBuilder.buildDeviceShellScript(packageName)
        val process = try {
            ProcessBuilder("su", "-c", script)
                .redirectErrorStream(true)
                .start()
        } catch (t: Throwable) {
            return RunResult(false, modeLabel, "无法启动 su：${t.message ?: t.javaClass.simpleName}", "")
        }

        return try {
            val out = ByteArrayOutputStream()
            val t = Thread {
                try {
                    process.inputStream.use { input ->
                        val chunk = ByteArray(1024)
                        while (out.size() < 16 * 1024) {
                            val n = input.read(chunk)
                            if (n <= 0) break
                            val keep = minOf(n, 16 * 1024 - out.size())
                            out.write(chunk, 0, keep)
                        }
                    }
                } catch (_: Throwable) {
                }
            }
            t.isDaemon = true
            t.start()
            val done = process.waitFor(15, TimeUnit.SECONDS)
            if (!done) {
                process.destroyForcibly()
                t.join(500)
                return RunResult(false, modeLabel, "Root 脚本执行超时（>15秒）", out.toString(StandardCharsets.UTF_8.name()))
            }
            t.join(1000)
            val raw = "EXIT=${process.exitValue()}\n${out.toString(StandardCharsets.UTF_8.name())}"
            parseScriptResult(modeLabel, raw)
        } catch (t: Throwable) {
            RunResult(false, modeLabel, "Root 执行失败：${t.message ?: t.javaClass.simpleName}", "")
        } finally {
            try {
                process.destroy()
            } catch (_: Throwable) {
            }
        }
    }

    private fun parseScriptResult(modeLabel: String, raw: String): RunResult {
        val firstLineEnd = raw.indexOf('\n')
        val exitLine = if (firstLineEnd >= 0) raw.substring(0, firstLineEnd).trim() else raw.trim()
        val body = if (firstLineEnd >= 0) raw.substring(firstLineEnd + 1).trim() else ""
        val ok = exitLine == "EXIT=0" && body.contains("SANGUO_SETUP_OK")
        val summary = if (ok) {
            "已通过 $modeLabel 一键开启无障碍按钮、换词键盘（保留原默认输入法）与省电白名单"
        } else {
            "通过 $modeLabel 执行未完全成功（$exitLine），请查看日志或使用分步向导"
        }
        return RunResult(ok, modeLabel, summary, body)
    }
}
