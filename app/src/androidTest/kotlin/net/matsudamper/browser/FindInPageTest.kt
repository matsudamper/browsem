package net.matsudamper.browser

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import net.matsudamper.browser.ui.testtags.BrowserToolbarTestTags
import net.matsudamper.browser.ui.testtags.TabsScreenTestTags
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ページ内検索（FindInPage）機能の動作を確認するインストゥルメンテーションテスト。
 *
 * - 検索バーを開いたときに入力フィールドがフォーカスを取得すること
 * - 検索バーが表示されている状態でバックを押すと検索が閉じること（ページは戻らないこと）
 */
@RunWith(AndroidJUnit4::class)
class FindInPageTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private var localHttpServer: LocalHttpServer? = null

    @After
    fun tearDown() {
        localHttpServer?.close()
        localHttpServer = null
    }

    /**
     * メニューからページ内検索を開いたとき、検索入力フィールドがフォーカスを取得することを確認する。
     */
    @Test
    fun openingFindInPageFocusesSearchInput() {
        ensureBrowserScreen()

        openFindInPage()

        waitForFindInPageVisible()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            isSearchInputFocused()
        }
        assertTrue("検索入力フィールドがフォーカスを取得していない", isSearchInputFocused())
    }

    /**
     * ページ内検索が表示されている状態でバックを押したとき、
     * 検索バーが閉じてページナビゲーション（戻る）が発生しないことを確認する。
     */
    @Test
    fun backButtonClosesFindInPageWithoutNavigatingBack() {
        ensureBrowserScreen()

        val localPageUrl = startLocalPageServer()
        composeRule.openUrlFromUrlBar(localPageUrl)
        composeRule.waitForUrlBarContains(LOCAL_PAGE_FILE_NAME)
        composeRule.waitForUrlBarNotFocused()

        val maxAttempts = 3
        var urlRetained = false
        var lastDiagnostics = ""

        for (attempt in 1..maxAttempts) {
            // リトライ時はページが戻っている可能性があるため再遷移
            if (attempt > 1) {
                composeRule.openUrlFromUrlBar(localPageUrl)
                composeRule.waitForUrlBarContains(LOCAL_PAGE_FILE_NAME)
                composeRule.waitForUrlBarNotFocused()
            }

            openFindInPage()
            waitForFindInPageVisible()

            // BackHandler の SideEffect が OnBackPressedDispatcher に反映されるのを確実に待つ
            composeRule.waitForIdle()
            composeRule.waitForIdle()

            // 戻る操作前の URL を記録し、失敗時に「戻る操作でページが戻った」のか
            // 「戻る操作前から別の読み込み（復元タブのホームページ等）に上書きされていた」のかを
            // 切り分けられるようにする
            val urlBeforeBack = composeRule.currentPageUrlFromUi()
            urlRetained = runCatching {
                pressSystemBack()
                waitForFindInPageHidden()
                composeRule.waitForUrlBarContains(LOCAL_PAGE_FILE_NAME, timeoutMillis = 10_000)
                true
            }.getOrDefault(false)

            lastDiagnostics = "attempt=$attempt/$maxAttempts " +
                "urlBeforeBack=\"$urlBeforeBack\" " +
                "urlInput=\"${composeRule.currentUrlBarText()}\" " +
                "currentUrlText=\"${composeRule.currentUrlActionsText()}\" " +
                "focused=${composeRule.isUrlBarFocused()}"
            // 最終的に成功したリトライでも、潜在的な flaky の発生頻度を CI ログから追えるよう毎試行出力する
            println("find-in-page-back urlRetained=$urlRetained $lastDiagnostics")

            if (urlRetained) break
        }

        assertTrue(
            "検索を閉じた後にURLが変わった（ページが戻った）: $lastDiagnostics",
            urlRetained,
        )
        assertTrue(
            "アプリが終了している",
            !composeRule.activity.isFinishing,
        )
    }

    // ---- ヘルパー ----

    private fun startLocalPageServer(): String {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val targetContext = instrumentation.targetContext
        val destinationDir = File(targetContext.cacheDir, LOCAL_PAGE_DIR_NAME).apply { mkdirs() }
        val destination = File(destinationDir, LOCAL_PAGE_FILE_NAME)
        destination.writeText("<html><body><h1>Find In Page Test</h1></body></html>")
        val server = LocalHttpServer(destinationDir)
        localHttpServer = server
        return server.url(LOCAL_PAGE_FILE_NAME)
    }

    private fun ensureBrowserScreen() {
        val browserReady = runCatching {
            waitForToolbarReady()
            true
        }.getOrDefault(false)
        if (browserReady) return

        val tabsReady = runCatching {
            composeRule.waitForTabsScreenLoaded(timeoutMillis = 10_000)
            true
        }.getOrDefault(false)
        if (tabsReady) {
            composeRule.onNodeWithTag(TabsScreenTestTags.AddTabButton.testTag).performClick()
            composeRule.waitForIdle()
        }
        waitForToolbarReady()
    }

    private fun waitForToolbarReady() {
        composeRule.waitUntil(timeoutMillis = 20_000) {
            runCatching {
                composeRule.onNodeWithTag(BrowserToolbarTestTags.Toolbar.testTag).fetchSemanticsNode()
                true
            }.getOrDefault(false)
        }
    }

    private fun openFindInPage() {
        composeRule.onNodeWithTag(BrowserToolbarTestTags.MenuButton.testTag).performClick()
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag(BrowserToolbarMenuTestTags.FindInPageButton.testTag)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(BrowserToolbarMenuTestTags.FindInPageButton.testTag).performClick()
        composeRule.waitForIdle()
    }

    private fun waitForFindInPageVisible() {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag(FindInPageBarTestTags.SearchInput.testTag)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForFindInPageHidden() {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag(FindInPageBarTestTags.SearchInput.testTag)
                .fetchSemanticsNodes().isEmpty()
        }
    }

    private fun isSearchInputFocused(): Boolean {
        return runCatching {
            composeRule.onNodeWithTag(FindInPageBarTestTags.SearchInput.testTag)
                .fetchSemanticsNode()
                .config[SemanticsProperties.Focused]
        }.getOrDefault(false)
    }

    private fun pressSystemBack() {
        composeRule.runOnIdle {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
    }

    companion object {
        private const val LOCAL_PAGE_DIR_NAME = "find-in-page"
        private const val LOCAL_PAGE_FILE_NAME = "find_in_page_test.html"
    }
}
