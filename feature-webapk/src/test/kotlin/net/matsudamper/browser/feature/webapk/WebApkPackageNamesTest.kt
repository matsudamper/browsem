package net.matsudamper.browser.feature.webapk

import net.matsudamper.browser.data.WebAppId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebApkPackageNamesTest {
    private val packageNames = WebApkPackageNames("com.example.host")

    @Test
    fun ウェブアプリIDとパッケージ名を相互に変換できる() {
        val webAppId = WebAppId("01234567-89ab-cdef-0123-456789abcdef")

        val packageName = packageNames.fromWebAppId(webAppId)

        assertEquals("com.example.host.webapk.w0123456789abcdef0123456789abcdef", packageName)
        assertEquals(webAppId, packageNames.toWebAppId(packageName.orEmpty()))
    }

    @Test
    fun UUIDでないIDはパッケージ名にしない() {
        assertNull(packageNames.fromWebAppId(WebAppId("../invalid")))
    }

    @Test
    fun 関係のないパッケージ名はIDにしない() {
        assertNull(packageNames.toWebAppId("com.example.other"))
        assertNull(packageNames.toWebAppId("com.example.host.webapk.template"))
    }
}
