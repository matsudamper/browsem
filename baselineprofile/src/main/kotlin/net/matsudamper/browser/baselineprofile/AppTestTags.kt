package net.matsudamper.browser.baselineprofile

/**
 * アプリとは別プロセスで動作し、アプリのクラスを実行時に参照できないため、アプリ側の TestTag と同じ値を定義する。
 */
internal enum class AppTestTags(val testTag: String) {
    OpenTabsButton("net.matsudamper.browser.BrowserToolbarTestTags#open_tabs_button"),
    AddTabButton("net.matsudamper.browser.ui.tabs.TabsScreenTestTags#add_tab_button"),
}
