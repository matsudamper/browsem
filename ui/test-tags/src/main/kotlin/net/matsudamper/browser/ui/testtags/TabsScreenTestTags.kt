package net.matsudamper.browser.ui.testtags

sealed interface TabsScreenTestTags {
    val id: String

    val testTag get() = "${TabsScreenTestTags::class.java.name}#$id"

    class Page(index: Int) : TabsScreenTestTags {
        override val id: String = "page_$index"
    }

    class TabGroupTopButton(index: Int) : TabsScreenTestTags {
        override val id: String = "tab_group_$index"
    }

    object AddTabButton : TabsScreenTestTags {
        override val id: String = "add_tab_button"
    }

    object AddTabGroupButton : TabsScreenTestTags {
        override val id: String = "add_tab_group_button"
    }

    class DefaultGroupSwitch(index: Int) : TabsScreenTestTags {
        override val id: String = "default_group_switch_$index"
    }

    class ProfileSwitchButton(index: Int) : TabsScreenTestTags {
        override val id: String = "profile_switch_button_$index"
    }

    class TabItem(index: Int) : TabsScreenTestTags {
        override val id: String = "tab_item_$index"
    }
}
