package net.matsudamper.browser.download

import android.app.Application
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 連番の位置は OS のバージョンごとの命名処理と MIME タイプ表で変わるため、
 * 各バージョンの OS 実装に名前を付けさせて最終的な保存名を検証する。
 */
@RunWith(RobolectricTestRunner::class)
@Config(minSdk = Build.VERSION_CODES.R, application = Application::class)
class DownloadMediaStoreFilesTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var provider: FakeMediaProvider
    private lateinit var files: DownloadMediaStoreFiles

    @Before
    fun setUp() {
        provider = Robolectric.buildContentProvider(FakeMediaProvider::class.java).create(MediaStore.AUTHORITY).get()
        provider.directory = temporaryFolder.root
        files = DownloadMediaStoreFiles(RuntimeEnvironment.getApplication().contentResolver)
    }

    @Test
    fun duplicatedCompoundExtensionIsKept() {
        listOf("apk.zst", "apk.xz", "tar.gz").forEach { extension ->
            assertEquals(
                listOf("app.$extension", "app (1).$extension", "app (2).$extension"),
                List(3) { download("app.$extension") },
            )
        }
    }

    @Test
    fun duplicatedCompoundExtensionIsKeptEvenIfMimeTypeDoesNotMatchExtension() {
        listOf("application/zstd", "application/octet-stream").forEachIndexed { index, mimeType ->
            assertEquals(
                listOf("app$index.apk.zst", "app$index (1).apk.zst", "app$index (2).apk.zst"),
                List(3) { download("app$index.apk.zst", mimeType) },
            )
        }
    }

    @Test
    fun duplicatedCompoundExtensionIsKeptWhenDownloadedAtTheSameTime() {
        val pendingFiles = List(3) { createPending("app.apk.zst") }

        assertEquals(
            listOf("app.apk.zst", "app (1).apk.zst", "app (2).apk.zst"),
            pendingFiles.map { files.publish(it.uri, it.fileName) },
        )
    }

    @Test
    fun pendingFileAlreadyHasFinalName() {
        download("app.apk.zst")

        assertEquals("app (1).apk.zst", createPending("app.apk.zst").fileName)
    }

    @Test
    fun nameGivenByOsIsKeptForSingleExtension() {
        assertEquals(listOf("app.apk", "app (1).apk"), List(2) { download("app.apk") })
        assertEquals(listOf("data-1.2.zip", "data-1.2 (1).zip"), List(2) { download("data-1.2.zip") })
    }

    @Test
    fun numberInOriginalNameIsKept() {
        assertEquals("app.apk (1).zst", download("app.apk (1).zst"))
    }

    @Test
    fun downloadSucceedsWithOsNameWhenRenameFails() {
        download("app.apk.zst")
        provider.rejectsRename = true

        val saved = createPending("app.apk.zst")

        assertEquals(files.queryDisplayName(saved.uri), saved.fileName)
        assertEquals(saved.fileName, files.publish(saved.uri, saved.fileName))
    }

    private fun download(fileName: String): String = download(fileName, savedMimeType(fileName))

    private fun download(fileName: String, mimeType: String): String {
        val saved = createPending(fileName, mimeType)
        return files.publish(saved.uri, saved.fileName)
    }

    private fun createPending(fileName: String): DownloadMediaStoreFiles.SavedFile = createPending(fileName, savedMimeType(fileName))

    private fun createPending(fileName: String, mimeType: String): DownloadMediaStoreFiles.SavedFile =
        requireNotNull(files.createPending(fileName, mimeType))

    private fun savedMimeType(fileName: String): String =
        DownloadMediaStoreMimeType.fromFileName(fileName, responseMimeType = "application/octet-stream")

    /**
     * Robolectric には MediaProvider が無いため、同じ命名処理を持つ OS の android.os.FileUtils で代用する
     */
    class FakeMediaProvider : ContentProvider() {
        lateinit var directory: File
        var rejectsRename = false

        private val rows = mutableListOf<Row>()

        override fun onCreate(): Boolean = true

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            val requested = requireNotNull(values)
            val mimeType = requested.getAsString(MediaStore.MediaColumns.MIME_TYPE)
            rows += Row(
                name = uniqueName(mimeType, requested.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)),
                mimeType = mimeType,
                isPending = true,
            )
            return ContentUris.withAppendedId(uri, rows.lastIndex.toLong())
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int {
            val requested = requireNotNull(values)
            val row = rowOf(uri)
            val newName = requested.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)
            check(newName == null || !rejectsRename)
            if (!row.isPending) {
                check(File(directory, row.name).delete())
            }
            row.name = uniqueName(row.mimeType, newName ?: row.name)
            requested.getAsInteger(MediaStore.MediaColumns.IS_PENDING)?.let { row.isPending = it == 1 }
            if (!row.isPending) {
                check(File(directory, row.name).createNewFile())
            }
            return 1
        }

        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?,
        ): Cursor = MatrixCursor(arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)).apply { addRow(arrayOf(rowOf(uri).name)) }

        override fun getType(uri: Uri): String = rowOf(uri).mimeType

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0

        private fun rowOf(uri: Uri): Row = rows[ContentUris.parseId(uri).toInt()]

        private fun uniqueName(mimeType: String, displayName: String): String {
            val file = Class.forName("android.os.FileUtils")
                .getMethod("buildUniqueFile", File::class.java, String::class.java, String::class.java)
                .invoke(null, directory, mimeType, displayName) as File
            return file.name
        }

        private class Row(
            var name: String,
            val mimeType: String,
            var isPending: Boolean,
        )
    }
}
