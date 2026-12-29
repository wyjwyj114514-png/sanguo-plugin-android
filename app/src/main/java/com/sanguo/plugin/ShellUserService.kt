package com.sanguo.plugin

import android.content.Context
import androidx.annotation.Keep
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

@Keep
class ShellUserService() : IShellService.Stub() {

    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : this()

    override fun destroy() {
        exitProcess(0)
    }

    override fun runScript(script: String): String {
        val process = try {
            ProcessBuilder("sh", "-c", script)
                .redirectErrorStream(true)
                .start()
        } catch (t: Throwable) {
            return "EXIT=-1\n${t.message ?: t.javaClass.simpleName}"
        }

        val buffer = ByteArrayOutputStream()
        val readerThread = Thread {
            try {
                process.inputStream.use { input ->
                    val chunk = ByteArray(1024)
                    while (buffer.size() < MAX_OUTPUT_BYTES) {
                        val n = input.read(chunk)
                        if (n <= 0) break
                        val keep = minOf(n, MAX_OUTPUT_BYTES - buffer.size())
                        buffer.write(chunk, 0, keep)
                    }
                }
            } catch (_: Throwable) {
            }
        }
        readerThread.isDaemon = true
        readerThread.start()

        val finished = try {
            process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!finished) {
            process.destroyForcibly()
            readerThread.join(500)
            val partial = buffer.toString(StandardCharsets.UTF_8.name())
            return "EXIT=-2\n执行超时（>${TIMEOUT_SECONDS}秒）\n$partial"
        }
        readerThread.join(1000)
        val output = buffer.toString(StandardCharsets.UTF_8.name())
        return "EXIT=${process.exitValue()}\n$output"
    }

    companion object {
        private const val MAX_OUTPUT_BYTES = 16 * 1024
        private const val TIMEOUT_SECONDS = 15L
    }
}
