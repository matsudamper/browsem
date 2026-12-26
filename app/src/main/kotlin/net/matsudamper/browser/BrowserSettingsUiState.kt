package net.matsudamper.browser

import net.matsudamper.browser.data.ResolvedBrowserSettings
import net.matsudamper.browser.data.SemanticSearchProvider
import net.matsudamper.browser.data.ThemeMode
import net.matsudamper.browser.data.TranslationProvider

internal data class BrowserSettingsUiState(
    val themeMode: ThemeMode,
    val homepageUrl: String,
    val searchTemplate: String,
    val translationProvider: TranslationProvider,
    val geminiNanoModelKey: String,
    val geminiNanoSemanticSearchModelKey: String,
    val semanticSearchProvider: SemanticSearchProvider,
    val googleAiStudioApiKey: String,
)

internal fun ResolvedBrowserSettings.toBrowserSettingsUiState(): BrowserSettingsUiState {
    return BrowserSettingsUiState(
        themeMode = themeMode,
        homepageUrl = homepageUrl,
        searchTemplate = searchTemplate,
        translationProvider = translationProvider,
        geminiNanoModelKey = geminiNanoModelKey,
        geminiNanoSemanticSearchModelKey = geminiNanoSemanticSearchModelKey,
        semanticSearchProvider = semanticSearchProvider,
        googleAiStudioApiKey = googleAiStudioApiKey,
    )
}
