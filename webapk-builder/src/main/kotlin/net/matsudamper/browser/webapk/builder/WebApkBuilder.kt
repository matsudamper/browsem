package net.matsudamper.browser.webapk.builder

import java.io.File
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import com.android.apksig.ApkSigner
import com.android.apksig.KeyConfig

/** :webapk-shell の APK を雛形に、ウェブアプリごとの署名済み APK を作る */
class WebApkBuilder(
    private val signingIdentity: WebApkSigningIdentity,
) {
    fun build(template: InputStream, spec: WebApkSpec, outputFile: File) {
        template.use {
            val unsignedFile = File.createTempFile("webapk", ".unsigned.apk", outputFile.absoluteFile.parentFile)
            try {
                writeUnsignedApk(template = it, spec = spec, outputFile = unsignedFile)
                sign(inputFile = unsignedFile, outputFile = outputFile)
            } finally {
                unsignedFile.delete()
            }
        }
    }

    private fun writeUnsignedApk(template: InputStream, spec: WebApkSpec, outputFile: File) {
        ZipInputStream(template).use { input ->
            ZipOutputStream(outputFile.outputStream().buffered()).use { output ->
                generateSequence { input.nextEntry }
                    .filterNot { it.isDirectory || it.name.startsWith("META-INF/") }
                    .forEach { entry ->
                        val content = input.readBytes()
                        output.writeEntry(
                            name = entry.name,
                            method = entry.method,
                            content = when {
                                entry.name == MANIFEST_ENTRY_NAME -> {
                                    BinaryXmlStrings.replace(content, WebApkTemplate.manifestReplacements(spec))
                                }

                                entry.name == RESOURCE_TABLE_ENTRY_NAME -> {
                                    ResourceTableColors.replace(content, WebApkTemplate.colorReplacements(spec))
                                }

                                // リソース名はビルド時に短縮されるため、雛形に 1 つしかない PNG をアイコンとして扱う
                                entry.name.endsWith(".png") -> spec.iconForegroundPng

                                else -> content
                            },
                        )
                    }
                spec.assets.forEach { (name, content) ->
                    output.writeEntry(name = "assets/$name", method = ZipEntry.STORED, content = content)
                }
            }
        }
    }

    private fun ZipOutputStream.writeEntry(name: String, method: Int, content: ByteArray) {
        val entry = ZipEntry(name)
        entry.method = method
        if (method == ZipEntry.STORED) {
            entry.size = content.size.toLong()
            entry.crc = CRC32().apply { update(content) }.value
        }
        putNextEntry(entry)
        write(content)
        closeEntry()
    }

    private fun sign(inputFile: File, outputFile: File) {
        val signerConfig = ApkSigner.SignerConfig.Builder(
            SIGNER_NAME,
            KeyConfig.Jca(signingIdentity.privateKey),
            listOf(signingIdentity.certificate),
        ).build()
        ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(inputFile)
            .setOutputApk(outputFile)
            .setMinSdkVersion(MIN_SDK_VERSION)
            .setV1SigningEnabled(false)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setV4SigningEnabled(false)
            .build()
            .sign()
    }

    private companion object {
        private const val MANIFEST_ENTRY_NAME = "AndroidManifest.xml"
        private const val RESOURCE_TABLE_ENTRY_NAME = "resources.arsc"
        private const val SIGNER_NAME = "webapk"

        // v1 署名が不要になる Android 7.0。雛形の minSdk はこれより高い
        private const val MIN_SDK_VERSION = 24
    }
}
