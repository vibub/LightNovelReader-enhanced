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
    fun legacyPotatoLibInstallsLoadsDisablesAndShowsSignature() {
        launchApp()
        installPotatoLib()
        openPluginManager()
        visibleText("PotatoLib")
        visibleTextContaining("1.0")

        tapText("PotatoLib")
        visibleText("Enable plugin")
        assertCheckable(checked = false)
        tapText("Enable plugin")
        assertCheckable(checked = true)
        tapScrolledText("Signature")
        visibleText("Signature details")
        visibleText("Contains 1 signature")
        tapText("OK")

        // 启用后重启，再检查旧二进制是否实际注册了数据源。
        restartApp()
        openDataSources()
        visibleText("PotatoLib")
        visibleText("Provider: library.nariko.org by NightFish")

        pressBack()
        tapScrolledText("Plugins")
        tapText("PotatoLib")
        visibleText("Enable plugin")
        assertCheckable(checked = true)
        tapText("Enable plugin")
        assertCheckable(checked = false)

        restartApp()
        openDataSources()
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

    @Test
    fun installedPluginDeletionSupportsBothDecisions() {
        launchApp()
        installPotatoLib()
        openPluginManager()

        longPressText("PotatoLib")
        visibleText("Signature details")
        tapMenuItemBelow("Signature details")
        visibleText("Delete PotatoLib")
        visibleTextContaining("cannot be undone")
        tapText("Cancel")
        visibleText("PotatoLib")

        longPressText("PotatoLib")
        tapMenuItemBelow("Signature details")
        tapText("Delete")
        visibleText("Deletion complete")
        tapText("OK")
        assertTextNotVisible("PotatoLib")
    }

    private fun installPotatoLib() {
        openPotatoLibInstaller()
        visibleText("io.nightfish.potatolib")
        tapText("Install plugin")
        visibleText("Plugin installed")
        tapText("OK")
    }

    private fun openPluginManager() {
        openRoot("Settings")
        tapScrolledText("Plugins")
    }

    private fun openDataSources() {
        openRoot("Settings")
        tapScrolledText("Data Source")
        visibleText("Wenku8")
    }

    private fun openPotatoLibInstaller() {
        PluginFixture.openInstaller()
        assertForegroundPackage(TARGET_PACKAGE)
    }
}
