package net.matsudamper.browser

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    private fun parse(json: String): WebAppManifestLinks? {
        return WebAppManifestLinks.parse(
            manifest = JSONObject(json),
            manifestUrl = "https://example.com/app/manifest.webmanifest",
            pageUrl = "https://example.com/app/page",
        )
    }
}
