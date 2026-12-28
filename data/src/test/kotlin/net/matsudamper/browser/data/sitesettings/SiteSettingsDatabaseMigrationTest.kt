package net.matsudamper.browser.data.sitesettings

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * SiteSettingsDatabase のマイグレーションテスト。
 *
 * Room 公式手順に従い、エクスポート済みスキーマ JSON と [MigrationTestHelper] を使って
 * マイグレーション後のスキーマ検証とデータ保持を確認する。
 */
@RunWith(RobolectricTestRunner::class)
class SiteSettingsDatabaseMigrationTest {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        SiteSettingsDatabase::class.java,
    )

    /** v1→v2: カメラ権限の追加。既存サイトの設定が保持され、カメラは未設定になる */
    @Test
    fun migrate1To2() {
        helper.createDatabase(TEST_DB, 1).apply {
            execSQL(
                "INSERT INTO site_settings " +
                    "(host, microphone, microphoneRequested, geolocation, geolocationRequested, " +
                    "autoplay, autoplayRequested) " +
                    "VALUES ('www.example.com', 1, 1, 2, 1, 2, 1)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 2, true, *SiteSettingsDatabase.ALL_MIGRATIONS)

        db.query(
            "SELECT microphone, geolocation, autoplay, camera, cameraRequested " +
                "FROM site_settings WHERE host = 'www.example.com'",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
            assertEquals(2, cursor.getInt(1))
            assertEquals(2, cursor.getInt(2))
            assertEquals(0, cursor.getInt(3))
            assertEquals(0, cursor.getInt(4))
        }
    }

    companion object {
        private const val TEST_DB = "migration-test-site-settings"
    }
}
