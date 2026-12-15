package me.rerere.rikkahub.data.db.migrations

import android.util.Log
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

private const val TAG = "Migration_36_37"

/**
 * 为 ConversationEntity 增加 workspace_id 列，用于隔离工作区/项目专属 Agent 对话。
 */
val Migration_36_37 = object : Migration(36, 37) {
    override fun migrate(db: SupportSQLiteDatabase) {
        Log.i(TAG, "migrate: start migrate from 36 to 37 (workspace conversations)")
        DatabaseMigrationTracker.onMigrationStart(36, 37)
        db.beginTransaction()
        try {
            if (!hasTableColumn(db, "ConversationEntity", "workspace_id")) {
                db.execSQL("ALTER TABLE `ConversationEntity` ADD COLUMN `workspace_id` TEXT NOT NULL DEFAULT ''")
            }
            // ConversationEntity 未声明额外索引，确保表结构与 Room 预期 Schema 严格一致
            db.execSQL("DROP INDEX IF EXISTS `index_ConversationEntity_workspace_id`")
            db.setTransactionSuccessful()
            Log.i(TAG, "migrate: migrate from 36 to 37 success")
        } finally {
            db.endTransaction()
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
