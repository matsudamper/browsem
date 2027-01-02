package net.matsudamper.browser

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WebAppManifestFeaturesTest {
    private val links = WebAppManifestLinks(startUrl = "https://example.com/app/", scope = "https://example.com/app/")

    @Test
    fun `ショートカットは短い名前を優先し、範囲の外や名前の無いものを除く`() {
        val shortcuts = parseManifestShortcuts(
            manifest = JSONObject(
                """{"shortcuts":[
                    {"name":"新しいメモを作る","short_name":"新規","url":"new"},
                    {"name":"一覧","url":"/app/list?sort=date"},
                    {"name":"範囲の外","url":"/other"},
                    {"name":"別サイト","url":"https://other.example.org/app/"},
                    {"url":"/app/noname"}
                ]}""",
            ),
            manifestUrl = MANIFEST_URL,
            links = links,
        )

        assertEquals(
            listOf("新規" to "https://example.com/app/new", "一覧" to "https://example.com/app/list?sort=date"),
            shortcuts.map { it.name to it.url },
        )
    }

    @Test
    fun `ショートカットは4つまで使う`() {
        val items = (1..6).joinToString { """{"name":"$it","url":"/app/$it"}""" }

        val shortcuts = parseManifestShortcuts(JSONObject("""{"shortcuts":[$items]}"""), MANIFEST_URL, links)

        assertEquals(listOf("1", "2", "3", "4"), shortcuts.map { it.name })
    }

    private companion object {
        private const val MANIFEST_URL = "https://example.com/app/manifest.webmanifest"
    }
}
