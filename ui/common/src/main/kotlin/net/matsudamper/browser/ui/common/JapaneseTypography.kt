package net.matsudamper.browser.ui.common

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.LocaleList

internal fun Typography.withJapaneseLocale(): Typography =
    copy(
        displayLarge = displayLarge.withJapaneseLocale(),
        displayMedium = displayMedium.withJapaneseLocale(),
        displaySmall = displaySmall.withJapaneseLocale(),
        headlineLarge = headlineLarge.withJapaneseLocale(),
        headlineMedium = headlineMedium.withJapaneseLocale(),
        headlineSmall = headlineSmall.withJapaneseLocale(),
        titleLarge = titleLarge.withJapaneseLocale(),
        titleMedium = titleMedium.withJapaneseLocale(),
        titleSmall = titleSmall.withJapaneseLocale(),
        bodyLarge = bodyLarge.withJapaneseLocale(),
        bodyMedium = bodyMedium.withJapaneseLocale(),
        bodySmall = bodySmall.withJapaneseLocale(),
        labelLarge = labelLarge.withJapaneseLocale(),
        labelMedium = labelMedium.withJapaneseLocale(),
        labelSmall = labelSmall.withJapaneseLocale(),
    )

private fun TextStyle.withJapaneseLocale(): TextStyle = copy(localeList = LocaleList("ja"))
