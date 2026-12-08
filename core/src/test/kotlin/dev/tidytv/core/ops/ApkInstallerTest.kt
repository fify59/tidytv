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
