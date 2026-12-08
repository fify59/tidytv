package dev.tidytv.core.ops

import java.io.InputStream
import java.util.UUID

/** One APK in a package, either the base APK or one of its split APKs. */
data class ApkPart(val name: String, val size: Long, val open: () -> InputStream)

/** Result of installing one APK or a base-plus-splits set selected by the owner. */
sealed interface ApkInstallResult {
    data object Installed : ApkInstallResult
    data class Failed(val detail: String) : ApkInstallResult
    data object Disconnected : ApkInstallResult
    data object NotAnApk : ApkInstallResult
}

/** Installs a phone-selected APK without storing it in shared TV storage. */
class ApkInstaller(private val tv: TvShell) {
    suspend fun install(name: String, size: Long, open: () -> InputStream): ApkInstallResult =
        install(listOf(ApkPart(name, size, open)))

    /** Installs a selected base APK and optional split APKs as one atomic package-manager session. */
    suspend fun install(parts: List<ApkPart>): ApkInstallResult {
        if (parts.isEmpty() || parts.any { !it.name.endsWith(".apk", ignoreCase = true) || it.size <= 0L }) {
            return ApkInstallResult.NotAnApk
        }
        // Generated locally; picked filenames never enter a shell command.
        val remotePaths = parts.indices.map { "/data/local/tmp/tidytv-${UUID.randomUUID()}-$it.apk" }
        return try {
            parts.forEachIndexed { index, part ->
                part.open().use { tv.pushStream(it, part.size, remotePaths[index]) }
            }
            val command = if (remotePaths.size == 1) "pm install -r" else "pm install-multiple -r"
            val result = tv.run("$command ${remotePaths.joinToString(" ") { "'$it'" }}")
            if (result.lineSequence().any { it.trim() == "Success" }) ApkInstallResult.Installed
            else ApkInstallResult.Failed(result.trim().take(240).ifEmpty { "The TV did not report whether installation succeeded." })
        } catch (_: TvConnectionLost) {
            ApkInstallResult.Disconnected
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            ApkInstallResult.Failed(e.message ?: "The APK could not be read.")
        } finally {
            // Best-effort cleanup; paths contain only a fixed prefix, UUIDs and integers.
            runCatching { tv.run("rm -f ${remotePaths.joinToString(" ") { "'$it'" }}") }
        }
    }
}
