package net.matsudamper.browser.download

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore

/**
 * ダウンロードしたファイルを MediaStore に保存する。
 * 同名のファイルがあるときは、`foo.apk.zst` のような二重拡張子を保ったまま `foo (1).apk.zst` として保存する。
 */
internal class DownloadMediaStoreFiles(
    private val contentResolver: ContentResolver,
) {
    fun createPending(fileName: String, mimeType: String): SavedFile? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        return SavedFile(uri = uri, fileName = keepCompoundExtension(uri, requestedName = fileName))
    }

    /**
     * @return 公開後のファイル名。保存中に同名のファイルが作られていると [fileName] から変わる
     */
    fun publish(uri: Uri, fileName: String): String {
        val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        contentResolver.update(uri, values, null, null)
        return keepCompoundExtension(uri, requestedName = fileName)
    }

    fun queryDisplayName(uri: Uri): String? {
        return contentResolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    private fun keepCompoundExtension(uri: Uri, requestedName: String): String {
        val savedName = queryDisplayName(uri) ?: return requestedName
        if (savedName == requestedName) return savedName
        val duplicatedName = DuplicatedCompoundName.parse(savedName) ?: return savedName

        for (number in 1..MAX_DUPLICATE_NUMBER) {
            val candidate = duplicatedName.withNumber(number)
            if (!rename(uri, candidate)) break
            if (queryDisplayName(uri) == candidate) return candidate
        }
        return queryDisplayName(uri) ?: savedName
    }

    /**
     * 名前を変えられなくてもファイルの保存自体は成立しているため、失敗してもダウンロードは失敗させない
     */
    private fun rename(uri: Uri, fileName: String): Boolean {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, fileName) }
        return try {
            contentResolver.update(uri, values, null, null) > 0
        } catch (_: Exception) {
            false
        }
    }

    data class SavedFile(
        val uri: Uri,
        val fileName: String,
    )

    private data class DuplicatedCompoundName(
        val baseName: String,
        val compoundExtension: String,
    ) {
        fun withNumber(number: Int): String = "$baseName ($number)$compoundExtension"

        companion object {
            private const val INNER_EXTENSION = """\.(?=\d*[a-z])[a-z0-9]+"""
            private const val COMPRESSION_EXTENSION = """\.(?:zst|zstd|xz|gz|bz2)"""
            private const val NUMBER = """ \(\d+\)"""

            /**
             * MediaProvider は最後の拡張子だけを見て連番を入れ、MIME が拡張子と対応しない端末では末尾に付ける
             */
            private val patterns = listOf(
                Regex("^(.+)($INNER_EXTENSION)$NUMBER($COMPRESSION_EXTENSION)$", RegexOption.IGNORE_CASE),
                Regex("^(.+)($INNER_EXTENSION)($COMPRESSION_EXTENSION)$NUMBER$", RegexOption.IGNORE_CASE),
            )

            fun parse(savedName: String): DuplicatedCompoundName? {
                val match = patterns.firstNotNullOfOrNull { it.find(savedName) } ?: return null
                val (baseName, innerExtension, compressionExtension) = match.destructured
                return DuplicatedCompoundName(
                    baseName = baseName,
                    compoundExtension = innerExtension + compressionExtension,
                )
            }
        }
    }

    companion object {
        private const val MAX_DUPLICATE_NUMBER = 99
    }
}
