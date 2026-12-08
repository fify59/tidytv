package dev.tidytv.core.ops

import java.util.UUID

sealed interface PointerStartResult {
    data object Started : PointerStartResult
    data object Disconnected : PointerStartResult
    data class Unavailable(val reason: String) : PointerStartResult
}

enum class PointerHealth { ALIVE, STOPPED, DISCONNECTED }

/** Starts a short-lived TV-side UHID mouse and streams relative reports over its shell stdin. */
class RemotePointer(private val tv: TvShell, private val helperJar: ByteArray) {
    private var session: ShellSession? = null
    private var jarPath: String? = null
    private var statusPath: String? = null

    suspend fun start(): PointerStartResult {
        if (session != null) return PointerStartResult.Started
        if (helperJar.isEmpty()) return PointerStartResult.Unavailable("The pointer helper is missing from this build.")
        val suffix = UUID.randomUUID().toString().replace("-", "")
        val jar = "/data/local/tmp/tidytv-pointer-$suffix.jar"
        val status = "/data/local/tmp/tidytv-pointer-$suffix.status"
        jarPath = jar
        statusPath = status
        return try {
            tv.push(helperJar, jar)
            tv.run("rm -f '$status'")
            val shell = tv.openSession() ?: return fail("This TV doesn't support the streaming shell needed by Pointer mode.")
            session = shell
            shell.send("CLASSPATH='$jar' app_process /system/bin dev.tidytv.pointer.PointerMain '$status' '$jar'")
            val answer = tv.run(
                "i=0; while [ ! -s '$status' ] && [ \$i -lt 50 ]; do sleep 0.1; i=\$((i+1)); done; cat '$status' 2>/dev/null",
            ).trim()
            when {
                answer == "READY" -> PointerStartResult.Started
                answer.startsWith("ERROR ") -> fail(answer.removePrefix("ERROR ").take(160))
                else -> fail("The TV didn't start its virtual mouse. Pointer mode needs Android 10+ and /dev/uhid access.")
            }
        } catch (_: TvConnectionLost) {
            stopBestEffort()
            PointerStartResult.Disconnected
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) {
                stopBestEffort()
                throw e
            }
            fail(e.message ?: "The TV couldn't start Pointer mode.")
        }
    }

    suspend fun move(dx: Int, dy: Int) {
        val s = session ?: return
        val x = dx.coerceIn(-127, 127)
        val y = dy.coerceIn(-127, 127)
        if (x != 0 || y != 0) s.send(PointerProtocol.move(x, y))
    }

    suspend fun click() {
        session?.send(PointerProtocol.CLICK)
    }

    suspend fun scroll(ticks: Int) {
        if (ticks != 0) session?.send(PointerProtocol.scroll(ticks.coerceIn(-127, 127)))
    }

    /** The helper keeps its status file until it exits, so this detects a helper that died silently. */
    suspend fun healthCheck(): PointerHealth = try {
        val status = statusPath ?: return PointerHealth.STOPPED
        if (tv.run("cat '$status' 2>/dev/null").trim() == "READY") PointerHealth.ALIVE else PointerHealth.STOPPED
    } catch (_: TvConnectionLost) {
        PointerHealth.DISCONNECTED
    }

    suspend fun stop() {
        val s = session
        session = null
        if (s != null) {
            runCatching { s.send(PointerProtocol.STOP) }
            runCatching { s.close() }
        }
        cleanup()
    }

    /** Closes the shell transport synchronously; used when the ADB connection itself is being torn down. */
    fun closeTransport() {
        runCatching { session?.close() }
        session = null
        jarPath = null
        statusPath = null
    }

    private suspend fun fail(reason: String): PointerStartResult.Unavailable {
        stopBestEffort()
        return PointerStartResult.Unavailable(reason)
    }

    private suspend fun stopBestEffort() {
        runCatching { session?.send(PointerProtocol.STOP) }
        runCatching { session?.close() }
        session = null
        cleanup()
    }

    private suspend fun cleanup() {
        val jar = jarPath
        val status = statusPath
        jarPath = null
        statusPath = null
        if (jar != null || status != null) {
            val paths = listOfNotNull(jar, status).joinToString(" ") { "'$it'" }
            runCatching { tv.run("rm -f $paths") }
        }
    }
}

/** Text protocol consumed by the helper; only integer fields are ever sent. */
object PointerProtocol {
    const val CLICK = "C"
    const val STOP = "Q"
    fun move(dx: Int, dy: Int) = "M ${dx.coerceIn(-127, 127)} ${dy.coerceIn(-127, 127)} 0"
    fun scroll(ticks: Int) = "M 0 0 ${ticks.coerceIn(-127, 127)}"
}
