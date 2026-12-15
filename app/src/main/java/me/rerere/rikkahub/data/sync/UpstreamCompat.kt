package me.rerere.rikkahub.data.sync

import android.content.Context
import io.requery.android.database.sqlite.SQLiteDatabase
import io.requery.android.database.sqlite.SQLiteDatabaseConfiguration
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.data.db.SQLiteConfiguration
import java.io.File

/**
 * 导出给官方上游 RikkaHub（3.4.0+ / Room v35）直接导入的兼容备份：
 * - 数据库降级至 v35，移除 Kairos 独有的时序记忆图谱表并写入上游 identityHash
 * - settings.json 过滤上游不存在的 ModelType.DECISION 模型条目，避免反序列化枚举报错
 */
internal object UpstreamCompat {
    private const val UPSTREAM_DATABASE_VERSION = 35
    private const val UPSTREAM_IDENTITY_HASH = "37b2c7f9be2f1c2ee4bb9841212d328e"

    private val KAIROS_ONLY_TABLES = listOf(
        "memory_graph_edge",
        "memory_graph_node",
        "memory_graph_edges",
        "memory_graph_nodes",
    )

    fun sanitizeSettingsJson(encoded: String, json: Json): String {
        val root = json.parseToJsonElement(encoded).jsonObject
        val updated = root.toMutableMap()

        val providers = root["providers"] as? JsonArray
        if (providers != null) {
            updated["providers"] = JsonArray(
                providers.map { providerEl ->
                    val providerObj = providerEl as? JsonObject ?: return@map providerEl
                    val models = providerObj["models"] as? JsonArray ?: return@map providerEl
                    val filteredModels = models.filterNot { modelEl ->
                        val type = (modelEl as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull
                        type.equals("DECISION", ignoreCase = true)
                    }
                    if (filteredModels.size == models.size) {
                        providerEl
                    } else {
                        JsonObject(providerObj + ("models" to JsonArray(filteredModels)))
                    }
                }
            )
        }

        // 移除 Kairos 独有顶层字段（上游 ignoreUnknownKeys=true，主动清理更干净）
        listOf(
            "vectorStorageEnabled",
            "vectorStorageModelId",
            "vectorDecisionModelId",
            "vectorStorageThreshold",
            "vectorStorageScanDepth",
            "personas",
            "activePersonaId",
            "proactiveMessageSetting",
        ).forEach { updated.remove(it) }

        return json.encodeToString(JsonElement.serializer(), JsonObject(updated))
    }

    fun downgradeDatabase(context: Context, databaseFile: File) {
        val configuration = SQLiteConfiguration.configure(
            context,
            SQLiteDatabaseConfiguration(databaseFile.absolutePath, SQLiteDatabase.OPEN_READWRITE),
        )
        SQLiteDatabase.openDatabase(configuration, null) { error("Upstream backup database is corrupt") }
            .use { database ->
                KAIROS_ONLY_TABLES.forEach { table ->
                    database.execSQL("DROP TABLE IF EXISTS `$table`")
                }
                // 清理仅属于工作区后台工坊的对话，避免导入上游后混入普通助手列表
                runCatching {
                    database.execSQL("DELETE FROM `ConversationEntity` WHERE `workspace_id` != ''")
                }
                database.version = UPSTREAM_DATABASE_VERSION
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
                )
                database.execSQL(
                    "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, ?)",
                    arrayOf(UPSTREAM_IDENTITY_HASH),
                )
            }
    }
}
