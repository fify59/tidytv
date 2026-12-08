package dev.tidytv.core.ops

import dev.tidytv.core.testing.FakeTv
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkInstallerTest {
    @Test fun uploadsToPrivateTemporaryPathThenAsksPackageManagerToInstallAndCleansUp() = runTest {
        val tv = FakeTv.googleTv()
        val apk = byteArrayOf(1, 2, 3, 4)
        assertEquals(ApkInstallResult.Installed, ApkInstaller(tv).install("Player.apk", apk.size.toLong(), { apk.inputStream() }))
        val installCommand = tv.commands.single { it.startsWith("pm install -r '") }
        val path = installCommand.substringAfter("pm install -r '").substringBeforeLast("'")
        assertTrue(path.startsWith("/data/local/tmp/tidytv-") && path.endsWith(".apk"))
        assertTrue(apk.contentEquals(tv.pushHistory[path]))
        assertTrue(tv.commands.any { it == "pm install -r '$path'" })
        assertTrue(tv.commands.any { it == "rm -f '$path'" })
    }

    @Test fun installsBaseAndSplitsTogether() = runTest {
        val tv = FakeTv.googleTv()
        val base = byteArrayOf(1, 2, 3)
        val split = byteArrayOf(4, 5)
        assertEquals(ApkInstallResult.Installed, ApkInstaller(tv).install(listOf(
            ApkPart("base.apk", base.size.toLong()) { base.inputStream() },
            ApkPart("split_config.arm64_v8a.apk", split.size.toLong()) { split.inputStream() },
        )))
        val cmd = tv.commands.single { it.startsWith("pm install-multiple -r ") }
        val paths = Regex("'/data/local/tmp/tidytv-[^']+\\.apk'").findAll(cmd).map { it.value.trim('\'') }.toList()
        assertEquals(2, paths.size)
        assertTrue(base.contentEquals(tv.pushHistory[paths[0]]))
        assertTrue(split.contentEquals(tv.pushHistory[paths[1]]))
        assertTrue(tv.commands.any { it == "rm -f '${paths[0]}' '${paths[1]}'" })
    }

    @Test fun refusesNonApksWithoutOpeningTheFile() = runTest {
        val tv = FakeTv.googleTv()
        val result = ApkInstaller(tv).install("movie.mp4", 12, { error("must not open") })
        assertEquals(ApkInstallResult.NotAnApk, result)
        assertTrue(tv.pushed.isEmpty())
    }

    @Test fun reportsPackageManagerFailureAndStillCleansUp() = runTest {
        val tv = FakeTv.googleTv().apply { installAnswer = "Failure [INSTALL_FAILED_VERSION_DOWNGRADE]" }
        val result = ApkInstaller(tv).install("app.apk", 3, { byteArrayOf(1, 2, 3).inputStream() })
        assertTrue(result is ApkInstallResult.Failed)
        assertTrue(tv.commands.any { it.startsWith("rm -f '/data/local/tmp/tidytv-") })
    }
}
