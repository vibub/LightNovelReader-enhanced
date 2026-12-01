package indi.dmzz_yyhyy.lightnovelreader.benchmark.plugin

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import indi.dmzz_yyhyy.lightnovelreader.benchmark.framework.BenchmarkTestCase
import indi.dmzz_yyhyy.lightnovelreader.benchmark.framework.PluginFixture
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class PluginScenarios : BenchmarkTestCase() {
    @Test
    fun legacyPotatoLibIsRejectedBeforeInstallation() {
        launchApp()
        openPotatoLibInstaller()
        visibleText("io.nightfish.potatolib")
        tapText("Install plugin")
        visibleTextContaining("This plugin is not compatible")
        tapText("OK")

        openRoot("Settings")
        tapText("Plugins")
        assertTextNotVisible("PotatoLib")
    }

    @Test
    fun potatoLibInspectionCanBeCancelled() {
        launchApp()
        openPotatoLibInstaller()
        visibleText("plugin")
        visibleText("io.nightfish.potatolib")
        visibleTextContaining("1.0")
        tapText("Abort")
        assertForegroundPackage(TARGET_PACKAGE)
    }

    private fun openPotatoLibInstaller() {
        PluginFixture.openInstaller()
        assertForegroundPackage(TARGET_PACKAGE)
    }
}
