package me.rerere.rikkahub.data.db.migrations

import android.util.Log
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

private const val TAG = "Migration_34_35"

/**
 * 为 workspaces 表补齐 RikkaHub 3.3.0+ 新增的 storage_mounts 列（幂等检查，
 * 同时兼容 Kairos v1.4.2 原地升级与导入原版 RikkaHub v34 备份）。
 */
val Migration_34_35 = object : Migration(34, 35) {
    override fun migrate(db: SupportSQLiteDatabase) {
        Log.i(TAG, "migrate: start migrate from 34 to 35 (workspaces.storage_mounts)")
        DatabaseMigrationTracker.onMigrationStart(34, 35)
        db.beginTransaction()
        try {
            val hasStorageMounts = db.query("PRAGMA table_info(`workspaces`)").use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                var found = false
                while (cursor.moveToNext()) {
                    if (nameIndex >= 0 && cursor.getString(nameIndex) == "storage_mounts") {
                        found = true
                        break
                    }
                }
                found
            }
            if (!hasStorageMounts) {
                db.execSQL(
                    "ALTER TABLE `workspaces` ADD COLUMN `storage_mounts` TEXT NOT NULL DEFAULT '[]'"
                )
            }
            db.setTransactionSuccessful()
            Log.i(TAG, "migrate: migrate from 34 to 35 success")
        } finally {
            db.endTransaction()
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
