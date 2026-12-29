package me.rerere.rikkahub.data.db.migrations

import android.util.Log
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

private const val TAG = "Migration_37_38"

/**
 * 为 workspaces 表增加云沙箱配置与实例 ID 列（sandbox_config, sandbox_id），
 * 对齐上游 RikkaHub 3.5.0（原 35 -> 36）Schema 变更，同时保留 Kairos v36/v37 结构。
 */
val Migration_37_38 = object : Migration(37, 38) {
    override fun migrate(db: SupportSQLiteDatabase) {
        Log.i(TAG, "migrate: start migrate from 37 to 38 (sandbox workspace columns)")
        DatabaseMigrationTracker.onMigrationStart(37, 38)
        db.beginTransaction()
        try {
            if (!hasTableColumn(db, "workspaces", "sandbox_config")) {
                db.execSQL("ALTER TABLE `workspaces` ADD COLUMN `sandbox_config` TEXT")
            }
            if (!hasTableColumn(db, "workspaces", "sandbox_id")) {
                db.execSQL("ALTER TABLE `workspaces` ADD COLUMN `sandbox_id` TEXT")
            }
            db.setTransactionSuccessful()
            Log.i(TAG, "migrate: migrate from 37 to 38 success")
        } finally {
            db.endTransaction()
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
