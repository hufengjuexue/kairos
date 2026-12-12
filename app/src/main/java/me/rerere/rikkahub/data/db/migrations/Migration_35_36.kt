package me.rerere.rikkahub.data.db.migrations

import android.util.Log
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker
import me.rerere.rikkahub.data.model.conversationPreview
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.replaceLoneSurrogates
import me.rerere.rikkahub.utils.splitSqliteMergedSurrogates

private const val TAG = "Migration_35_36"

// 往前最多看几个节点找有文字的消息；再往前还找不到就留空，下次保存会话时会重新计算
private const val LOOKBACK_NODES = 8

/**
 * 合并 RikkaHub 3.4.0：为 ConversationEntity 补齐 preview 列并回填摘要，
 * 同时幂等确保 Kairos 独有的时序记忆图谱表与工作区 storage_mounts 列存在，
 * 兼顾 Kairos v1.5.6（v35）原地升级与导入官方 RikkaHub 3.4.0（v35）备份。
 */
val Migration_35_36 = object : Migration(35, 36) {
    override fun migrate(db: SupportSQLiteDatabase) {
        Log.i(TAG, "migrate: start migrate from 35 to 36 (conversation preview + compat)")
        DatabaseMigrationTracker.onMigrationStart(35, 36)
        db.beginTransaction()
        try {
            ensureMemoryGraphTables(db)
            ensureWorkspacesStorageMounts(db)
            val addedPreview = !hasTableColumn(db, "ConversationEntity", "preview")
            if (addedPreview) {
                db.execSQL("ALTER TABLE `ConversationEntity` ADD COLUMN `preview` TEXT NOT NULL DEFAULT ''")
            }

            if (addedPreview) {
                val ids = db.query("SELECT id FROM ConversationEntity WHERE preview = ''").use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
                }
                var filled = 0
                ids.forEach { id ->
                    val preview = runCatching { previewOf(db, id) }
                        .onFailure { Log.w(TAG, "migrate: skip conversation $id", it) }
                        .getOrNull()
                        .orEmpty()
                    if (preview.isNotEmpty()) {
                        db.execSQL("UPDATE ConversationEntity SET preview = ? WHERE id = ?", arrayOf(preview, id))
                        filled++
                    }
                }
                Log.i(TAG, "migrate: migrate from 35 to 36 success ($filled/${ids.size} previews)")
            } else {
                Log.i(TAG, "migrate: migrate from 35 to 36 success (preview column already present)")
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }

    private fun previewOf(db: SupportSQLiteDatabase, conversationId: String): String {
        val messages = db.query(
            "SELECT messages, select_index FROM message_node WHERE conversation_id = ? " +
                "ORDER BY node_index DESC LIMIT $LOOKBACK_NODES",
            arrayOf(conversationId),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    decodeMessages(cursor.getString(0))?.getOrNull(cursor.getInt(1))?.let(::add)
                }
            }
        }
        return conversationPreview(messages.asSequence()).replaceLoneSurrogates()
    }

    private fun decodeMessages(json: String): List<UIMessage>? =
        runCatching { JsonInstant.decodeFromString<List<UIMessage>>(json) }.getOrNull()
            ?: runCatching { JsonInstant.decodeFromString<List<UIMessage>>(json.splitSqliteMergedSurrogates()) }
                .getOrNull()
}
