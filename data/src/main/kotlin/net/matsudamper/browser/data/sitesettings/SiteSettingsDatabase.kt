package net.matsudamper.browser.data.sitesettings

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SiteSettingsEntity::class,
        SiteSettingsMigrationEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
internal abstract class SiteSettingsDatabase : RoomDatabase() {
    abstract fun siteSettingsDao(): SiteSettingsDao

    companion object {
        @Volatile
        private var instance: SiteSettingsDatabase? = null

        /** v1→v2: カメラ権限の列を追加。既存サイトは未設定（要求時に確認）になる */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE site_settings ADD COLUMN camera INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE site_settings ADD COLUMN cameraRequested INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v2→v3: 使用するカメラの列を追加。既存サイトは未選択（自動）になる */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE site_settings ADD COLUMN cameraId TEXT")
            }
        }

        /** 全マイグレーション。getInstance とマイグレーションテストで共用する */
        internal val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

        fun getInstance(context: Context): SiteSettingsDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SiteSettingsDatabase::class.java,
                    "site_settings.db",
                ).addMigrations(*ALL_MIGRATIONS).build().also { instance = it }
            }
        }
    }
}
