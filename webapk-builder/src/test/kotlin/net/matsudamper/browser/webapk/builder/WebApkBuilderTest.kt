package net.matsudamper.browser.webapk.builder

import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.ZipFile
import com.android.apksig.ApkVerifier
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WebApkBuilderTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val templateFile = File(System.getProperty("webApkTemplateDir"))
        .listFiles()
        .orEmpty()
        .single { it.extension == "apk" }

    @Test
    fun 雛形の値がウェブアプリの値に置き換わる() {
        val apk = buildApk(label = "日本語のアプリ 🎉")

        val strings = BinaryXmlStrings.read(readEntry(apk, "AndroidManifest.xml"))
        assertTrue(
            strings.containsAll(
                listOf(
                    "com.example.webapk",
                    "日本語のアプリ 🎉",
                    "com.example.host",
                    "com.example.host.HostActivity",
                    LAUNCH_URI,
                    "https",
                    "example.com",
                    "/アプリ/",
                ),
            ),
        )
        assertFalse(strings.any { "WEBAPK_" in it || it.endsWith(".template") })
    }

    @Test
    fun アイコンが差し替わる() {
        val apk = buildApk(label = "app")

        val pngName = ZipFile(apk).use { zip -> zip.entries().asSequence().single { it.name.startsWith("res/") && it.name.endsWith(".png") }.name }
        assertArrayEquals(ICON, readEntry(apk, pngName))
    }

    @Test
    fun 署名を検証できる() {
        val apk = buildApk(label = "app")

        val result = ApkVerifier.Builder(apk).build().verify()
        assertTrue(result.allErrors.toString(), result.isVerified)
        assertTrue(result.isVerifiedUsingV3Scheme)
    }

    @Test
    fun 長い文字列も読み戻せる() {
        val label = "あ".repeat(0x8001)

        val strings = BinaryXmlStrings.read(readEntry(buildApk(label = label), "AndroidManifest.xml"))

        assertEquals(1, strings.count { it == label })
    }

    @Test
    fun 置き換え対象が無ければ失敗する() {
        val manifest = readEntry(templateFile, "AndroidManifest.xml")

        assertThrows(IllegalArgumentException::class.java) {
            BinaryXmlStrings.replace(manifest, mapOf("NOT_FOUND" to "value"))
        }
    }

    @Test
    fun 共有を受け取るアプリだけが共有のIntentに応答する() {
        val supported = BinaryXmlStrings.read(readEntry(buildApk(label = "app", shareTargetJson = "{}"), "AndroidManifest.xml"))
        val notSupported = BinaryXmlStrings.read(readEntry(buildApk(label = "app"), "AndroidManifest.xml"))

        assertTrue("android.intent.action.SEND" in supported)
        assertFalse("android.intent.action.SEND" in notSupported)
    }

    @Test
    fun アイコンとは別のファイルを追加できる() {
        assertArrayEquals(SHORTCUT_ICON, readEntry(buildApk(label = "app"), "assets/shortcut_icon_0.png"))
    }

    @Test
    fun 起動画面の背景色が差し替わる() {
        val original = readEntry(templateFile, "resources.arsc")
        val replaced = readEntry(buildApk(label = "app"), "resources.arsc")

        assertEquals(0, countColor(original, BACKGROUND_COLOR))
        assertEquals(2, countColor(replaced, BACKGROUND_COLOR))
    }

    private fun countColor(table: ByteArray, color: Int): Int {
        val buffer = ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN)
        return (0..table.size - 4 step 4).count { buffer.getInt(it) == color }
    }

    private fun buildApk(label: String, shareTargetJson: String = ""): File {
        val outputFile = temporaryFolder.newFile()
        WebApkBuilder(createSigningIdentity()).build(
            template = templateFile.inputStream(),
            spec = WebApkSpec(
                packageName = "com.example.webapk",
                label = label,
                hostPackageName = "com.example.host",
                hostActivityName = "com.example.host.HostActivity",
                launchUri = LAUNCH_URI,
                scope = URI("https://Example.com/%E3%82%A2%E3%83%97%E3%83%AA/"),
                iconForegroundPng = ICON,
                shortcutsJson = "[]",
                shareTargetJson = shareTargetJson,
                displayJson = "{}",
                backgroundColor = BACKGROUND_COLOR,
                assets = mapOf("shortcut_icon_0.png" to SHORTCUT_ICON),
                contentHash = "hash",
            ),
            outputFile = outputFile,
        )
        return outputFile
    }

    private fun readEntry(apk: File, name: String): ByteArray {
        return ZipFile(apk).use { zip -> zip.getInputStream(zip.getEntry(name)).readBytes() }
    }

    private fun createSigningIdentity(): WebApkSigningIdentity {
        val keyStoreFile = File(temporaryFolder.newFolder(), "test.p12")
        val exitCode = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/keytool").path,
            "-genkeypair", "-alias", "test", "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=test",
            "-storetype", "PKCS12", "-storepass", PASSWORD, "-keystore", keyStoreFile.path,
        ).inheritIO().start().waitFor()
        assertEquals(0, exitCode)
        val keyStore = KeyStore.getInstance(keyStoreFile, PASSWORD.toCharArray())
        return WebApkSigningIdentity(
            privateKey = keyStore.getKey("test", PASSWORD.toCharArray()) as PrivateKey,
            certificate = keyStore.getCertificate("test") as X509Certificate,
        )
    }

    private companion object {
        private const val LAUNCH_URI = "browsem-webapp://app?id=1&url=https%3A%2F%2Fexample.com"
        private const val PASSWORD = "password"
        private const val BACKGROUND_COLOR = 0xFF345678.toInt()
        private val ICON = byteArrayOf(1, 2, 3)
        private val SHORTCUT_ICON = byteArrayOf(4, 5, 6)
    }
}
