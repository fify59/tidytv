package dev.tidytv.core.ops

import java.io.InputStream
import java.util.UUID

/** Result of installing one APK selected by the owner. */
sealed interface ApkInstallResult {
    data object Installed : ApkInstallResult
    data class Failed(val detail: String) : ApkInstallResult
    data object Disconnected : ApkInstallResult
    data object NotAnApk : ApkInstallResult
}

/** Installs a phone-selected APK without storing it in shared TV storage. */
class ApkInstaller(private val tv: TvShell) {
    suspend fun install(name: String, size: Long, open: () -> InputStream): ApkInstallResult {
        if (!name.endsWith(".apk", ignoreCase = true) || size <= 0L) return ApkInstallResult.NotAnApk
        // Generated locally; never interpolate the picked filename into a shell command.
        val remote = "/data/local/tmp/tidytv-${UUID.randomUUID()}.apk"
        return try {
            open().use { tv.pushStream(it, size, remote) }
            val result = tv.run("pm install -r '$remote'")
            if (result.lineSequence().any { it.trim() == "Success" }) ApkInstallResult.Installed
            else ApkInstallResult.Failed(result.trim().take(240).ifEmpty { "The TV did not report whether installation succeeded." })
        } catch (_: TvConnectionLost) {
            ApkInstallResult.Disconnected
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            ApkInstallResult.Failed(e.message ?: "The APK could not be read.")
        } finally {
            // Best-effort cleanup; the path is generated from a UUID and fixed characters.
            runCatching { tv.run("rm -f '$remote'") }
        }
    }
}
