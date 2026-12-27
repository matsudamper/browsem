package net.matsudamper.browser.ui.testtags

sealed class BrowserToolbarTestTags(val id: String) {
    val testTag: String = "${BrowserToolbarTestTags::class.java.name}#$id"

    class Url(value: String) : BrowserToolbarTestTags(
        id = "url#$value",
    )

    object Toolbar : BrowserToolbarTestTags(
        id = "toolbar",
    )

    object OpenTabsButton : BrowserToolbarTestTags(
        id = "open_tabs_button",
    )

    object MenuButton : BrowserToolbarTestTags(
        id = "MenuButton",
    )

    object TranslateButton : BrowserToolbarTestTags(
        id = "translate_button",
    )

    object RefreshButton : BrowserToolbarTestTags(
        id = "refresh_button",
    )
}
