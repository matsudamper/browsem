package net.matsudamper.browser.feature.bitwardenrequest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CredentialSiteOriginTest {
    @Test
    fun `パスとクエリを落とす`() {
        assertEquals(
            "https://account.example.com",
            "https://account.example.com/login?next=https://evil.example/#a".toCredentialSiteOrigin(),
        )
    }

    @Test
    fun `ポート番号を落とす`() {
        assertEquals("http://192.168.0.2", "http://192.168.0.2:8080/".toCredentialSiteOrigin())
    }

    @Test
    fun `ユーザー情報をホスト名と取り違えない`() {
        assertEquals("https://evil.example", "https://example.com:pass@evil.example/".toCredentialSiteOrigin())
    }

    @Test
    fun `IPv6 のホストを扱う`() {
        assertEquals("http://[::1]", "http://[::1]:3000/".toCredentialSiteOrigin())
    }

    @Test
    fun `http と https 以外は対象にしない`() {
        assertNull("about:blank".toCredentialSiteOrigin())
        assertNull("moz-extension://abc/index.html".toCredentialSiteOrigin())
        assertNull("file:///sdcard/a.html".toCredentialSiteOrigin())
    }
}
