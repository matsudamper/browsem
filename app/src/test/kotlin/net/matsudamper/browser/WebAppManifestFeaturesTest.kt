package net.matsudamper.browser

import net.matsudamper.browser.feature.webapk.WebApkDisplay
import net.matsudamper.browser.feature.webapk.WebApkDisplayMode
import net.matsudamper.browser.feature.webapk.WebApkShareTarget
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun `GETの共有先を読み取る`() {
        assertEquals(
            WebApkShareTarget(action = "https://example.com/app/share", titleParam = "t", textParam = "body", urlParam = null),
            parseShareTarget("""{"action":"share","params":{"title":"t","text":"body"}}"""),
        )
    }

    @Test
    fun `POSTの共有先には対応しない`() {
        assertNull(parseShareTarget("""{"action":"share","method":"POST","params":{"text":"body"}}"""))
    }

    @Test
    fun `テキストもURLも受け取らない共有先は使わない`() {
        assertNull(parseShareTarget("""{"action":"share","params":{"title":"t"}}"""))
    }

    @Test
    fun `範囲の外の共有先は使わない`() {
        assertNull(parseShareTarget("""{"action":"/other","params":{"text":"body"}}"""))
    }

    @Test
    fun `表示方法と向きと背景色を読み取る`() {
        assertEquals(
            WebApkDisplay(mode = WebApkDisplayMode.STANDALONE, orientation = "portrait", backgroundColor = 0xFF112233.toInt()),
            parseManifestDisplay(JSONObject("""{"display":"standalone","orientation":"portrait","background_color":"#123"}"""), ManifestHexColorFormat.CSS),
        )
    }

    @Test
    fun `表示方法の指定が無ければアドレスバーを表示する`() {
        assertEquals(
            WebApkDisplay(mode = WebApkDisplayMode.BROWSER, orientation = null, backgroundColor = null),
            parseManifestDisplay(JSONObject("""{"background_color":"rgb(1 2 3)"}"""), ManifestHexColorFormat.CSS),
        )
    }

    @Test
    fun `不透明度の付いた背景色を、形式に合わせて読み取る`() {
        assertEquals(0xFF112233.toInt(), parseBackgroundColor("#ff112233", ManifestHexColorFormat.GECKO_VIEW))
        assertEquals(0xFF112233.toInt(), parseBackgroundColor("#112233ff", ManifestHexColorFormat.CSS))
        assertEquals(0xFF112233.toInt(), parseBackgroundColor("#123f", ManifestHexColorFormat.CSS))
    }

    private fun parseBackgroundColor(color: String, format: ManifestHexColorFormat): Int? {
        return parseManifestDisplay(JSONObject().put("background_color", color), format).backgroundColor
    }

    private fun parseShareTarget(json: String): WebApkShareTarget? {
        return parseManifestShareTarget(
            manifest = JSONObject("""{"share_target":$json}"""),
            manifestUrl = MANIFEST_URL,
            links = links,
        )
    }

    private companion object {
        private const val MANIFEST_URL = "https://example.com/app/manifest.webmanifest"
    }
}
