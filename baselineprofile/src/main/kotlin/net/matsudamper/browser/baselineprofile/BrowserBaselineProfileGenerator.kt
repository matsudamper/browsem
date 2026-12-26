package net.matsudamper.browser.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrowserBaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generate() {
        val targetPackageName = requireNotNull(
            InstrumentationRegistry.getArguments().getString("targetAppId"),
        ) { "targetAppId が instrumentation の引数に渡されていない" }

        baselineProfileRule.collect(packageName = targetPackageName) {
            pressHome()
            startActivityAndWait()
            openTabsScreenAndReturn()
        }
    }

    private fun MacrobenchmarkScope.openTabsScreenAndReturn() {
        waitForTestTag(AppTestTags.OpenTabsButton).click()
        waitForTestTag(AppTestTags.AddTabButton)
        device.pressBack()
        waitForTestTag(AppTestTags.OpenTabsButton)
    }

    private fun MacrobenchmarkScope.waitForTestTag(tag: AppTestTags): UiObject2 {
        return checkNotNull(
            device.wait(Until.findObject(By.res(tag.testTag)), UI_TIMEOUT_MILLIS),
        ) { "UI が表示されない: ${tag.testTag}" }
    }

    private companion object {
        const val UI_TIMEOUT_MILLIS = 60_000L
    }
}
