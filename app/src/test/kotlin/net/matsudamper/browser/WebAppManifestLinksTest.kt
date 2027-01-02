package net.matsudamper.browser

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WebAppManifestLinksTest {
    @Test
    fun `相対URLはマニフェストの場所を基準に解決する`() {
        assertEquals(
            WebAppManifestLinks(startUrl = "https://example.com/app/?source=pwa", scope = "https://example.com/app/"),
            parse("""{"start_url":"./?source=pwa","scope":"/app/"}"""),
        )
    }

    @Test
    fun `範囲の指定が無ければ開始ページのディレクトリを範囲とする`() {
        assertEquals("https://example.com/app/", parse("""{"start_url":"/app/index.html"}""")?.scope)
    }

    @Test
    fun `開始ページを含まない範囲は無視する`() {
        assertEquals("https://example.com/app/", parse("""{"start_url":"/app/","scope":"/other/"}""")?.scope)
    }

    @Test
    fun `別オリジンの開始ページは使わない`() {
        assertNull(parse("""{"start_url":"https://other.example.org/"}"""))
    }

    @Test
    fun `既定のポートを省略しているかどうかは区別しない`() {
        assertEquals(
            "https://example.com:443/app/",
            parse("""{"start_url":"https://example.com:443/app/"}""")?.startUrl,
        )
    }

    @Test
    fun `アイコンの用途は文字列でも配列でも読める`() {
        assertEquals(listOf("any", "maskable"), parseManifestIconPurposes(JSONObject("""{"purpose":"any Maskable"}""")))
        assertEquals(listOf("maskable"), parseManifestIconPurposes(JSONObject("""{"purpose":["maskable"]}""")))
        assertNull(parseManifestIconPurposes(JSONObject("{}")))
    }

    @Test
    fun `開始ページの指定が無ければ使わない`() {
        assertNull(parse("""{"scope":"/"}"""))
    }

    @Test
    fun `マニフェストが無いページはサイト全体を範囲とする`() {
        assertEquals(
            WebAppManifestLinks(startUrl = "https://example.com/app/page?id=1", scope = "https://example.com/"),
            WebAppManifestLinks.ofPage("https://example.com/app/page?id=1"),
        )
    }

    @Test
    fun `URIとして解釈できないURLでも範囲を決められる`() {
        assertEquals("https://example.com/", WebAppManifestLinks.ofPage("https://example.com/page?q=a|b").scope)
    }

    @Test
    fun `末尾にスラッシュの無い範囲を広げない`() {
        val links = WebAppManifestLinks(startUrl = "https://example.com/app", scope = "https://example.com/app")

        assertEquals("https://example.com/app/new", links.resolveInScope("https://example.com/", "/app/new"))
        assertNull(links.resolveInScope("https://example.com/", "/other"))
    }

    @Test
    fun `クエリに関係なく範囲の内外を判定する`() {
        val links = WebAppManifestLinks(startUrl = "https://example.com/app/", scope = "https://example.com/app/")

        assertTrue(links.contains("https://example.com/app/page?q=a|b#c"))
        assertFalse(links.contains("https://example.com/login"))
        assertFalse(links.contains("https://example.com/app%2Fpage"))
        assertFalse(links.contains("https://other.example.org/app/"))
    }

    @Test
    fun `日本語の範囲は、エンコードの有無に関係なく判定する`() {
        val links = WebAppManifestLinks(startUrl = "https://example.com/日本/", scope = "https://example.com/日本/")

        assertTrue(links.contains("https://example.com/%E6%97%A5%E6%9C%AC/page"))
        assertTrue(links.contains("https://example.com/日本/page"))
    }

    private fun parse(json: String): WebAppManifestLinks? {
        return WebAppManifestLinks.parse(
            manifest = JSONObject(json),
            manifestUrl = "https://example.com/app/manifest.webmanifest",
            pageUrl = "https://example.com/app/page",
        )
    }
}
