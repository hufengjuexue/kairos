package me.rerere.rikkahub.data.ai.workspace

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.GraphNodeType
import me.rerere.rikkahub.data.model.Lorebook
import me.rerere.rikkahub.data.model.MemoryGraphEdge
import me.rerere.rikkahub.data.model.MemoryGraphNode
import me.rerere.rikkahub.data.model.MemoryGraphSnapshot
import me.rerere.rikkahub.data.model.Persona
import me.rerere.rikkahub.data.repository.MemoryGraphRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.utils.JsonInstant
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.uuid.Uuid

private const val TAG = "RpSnapshotManager"
private const val SNAPSHOTS_FOLDER = "rp_snapshots"
private const val MAX_SNAPSHOTS_PER_CHARACTER = 20

@Serializable
data class RpSnapshotSummary(
    val id: String,
    val assistantId: String,
    val assistantName: String,
    val reason: String,
    val createdAt: Long,
    val memoryFileCount: Int,
    val graphNodeCount: Int,
    val graphEdgeCount: Int,
    val lorebookCount: Int,
)

@Serializable
private data class RpSnapshotMemoryFile(
    val path: String,
    val content: String,
    val updatedAt: Long = 0L,
)

@Serializable
private data class RpSnapshotGraphNode(
    val id: String,
    val assistantId: String,
    val type: GraphNodeType,
    val name: String,
    val nameNormalized: String,
    val aliases: List<String> = emptyList(),
    val summary: String = "",
    val summaryLocked: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
private data class RpSnapshotGraphEdge(
    val id: String,
    val assistantId: String,
    val fromId: String,
    val toId: String,
    val relation: String,
    val excerpt: String = "",
    val validFrom: Long = 0L,
    val validTo: Long? = null,
    val isCurrent: Boolean = true,
    val sourceConversationId: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
private data class RpSnapshotPayload(
    val summary: RpSnapshotSummary,
    val assistant: Assistant,
    val memoryFiles: List<RpSnapshotMemoryFile> = emptyList(),
    val graphNodes: List<RpSnapshotGraphNode> = emptyList(),
    val graphEdges: List<RpSnapshotGraphEdge> = emptyList(),
    val lorebooks: List<Lorebook> = emptyList(),
    val personas: List<Persona> = emptyList(),
    val activePersonaId: Uuid? = null,
)

/**
 * 轻量级纯文本单角色回滚快照管理器。
 *
 * 在工坊 Agent 执行改角色卡、删记忆、删/合并图谱节点、删世界书等高风险修改前自动落盘，
 * 按角色自动滚动保留最近 [MAX_SNAPSHOTS_PER_CHARACTER] 份，支持一键原子恢复。
 */
class RpSnapshotManager(
    private val context: Context,
    private val settingsStore: SettingsStore,
    private val memoryRepository: MemoryRepository,
    private val memoryGraphRepository: MemoryGraphRepository,
) {
    private val ioLock = Mutex()
    private val snapshotsDir: File
        get() = File(context.filesDir, SNAPSHOTS_FOLDER)

    suspend fun createSnapshot(assistantId: Uuid, reason: String): RpSnapshotSummary = ioLock.withLock {
        withContext(Dispatchers.IO) {
            val settings = settingsStore.awaitLoaded()
            val assistant = settings.assistants.firstOrNull { it.id == assistantId }
                ?: error("Assistant $assistantId not found")
            val memoryId = assistant.memoryId
            val memoryFiles = memoryRepository.getFiles(memoryId)
            val graph = memoryGraphRepository.getSnapshot(memoryId)
            val lorebooks = settings.lorebooks.filter { it.id in assistant.lorebookIds }
            val createdAt = System.currentTimeMillis()
            val snapshotId = "${createdAt}_${Uuid.random().toString().take(8)}"

            val summary = RpSnapshotSummary(
                id = snapshotId,
                assistantId = assistant.id.toString(),
                assistantName = assistant.name.ifBlank { "Unnamed" },
                reason = reason.trim().ifBlank { "manual" },
                createdAt = createdAt,
                memoryFileCount = memoryFiles.size,
                graphNodeCount = graph.nodes.size,
                graphEdgeCount = graph.edges.size,
                lorebookCount = lorebooks.size,
            )

            val payload = RpSnapshotPayload(
                summary = summary,
                assistant = assistant,
                memoryFiles = memoryFiles.map { file ->
                    RpSnapshotMemoryFile(
                        path = file.path,
                        content = file.content,
                        updatedAt = file.updatedAt,
                    )
                },
                graphNodes = graph.nodes.map { it.toDto() },
                graphEdges = graph.edges.map { it.toDto() },
                lorebooks = lorebooks,
                personas = settings.personas,
                activePersonaId = settings.activePersonaId,
            )

            val dir = snapshotsDir.apply { mkdirs() }
            val target = File(dir, "$snapshotId.json")
            writeTextAtomic(target, JsonInstant.encodeToString(payload))
            pruneOldSnapshots(dir, assistant.id.toString())
            summary
        }
    }

    suspend fun listSnapshots(assistantId: Uuid? = null): List<RpSnapshotSummary> = ioLock.withLock {
        withContext(Dispatchers.IO) {
            val filterId = assistantId?.toString()
            val dir = snapshotsDir
            if (!dir.isDirectory) return@withContext emptyList()
            dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
                .orEmpty()
                .mapNotNull { file ->
                    readPayloadOrNull(file)?.summary
                }
                .filter { filterId == null || it.assistantId == filterId }
                .sortedByDescending { it.createdAt }
        }
    }

    suspend fun restoreSnapshot(snapshotId: String): RpSnapshotSummary = ioLock.withLock {
        withContext(Dispatchers.IO) {
            val cleanId = sanitizeSnapshotId(snapshotId)
            val file = File(snapshotsDir, "$cleanId.json")
            require(file.isFile) { "Snapshot '$cleanId' not found" }
            val payload = readPayloadOrNull(file)
                ?: error("Snapshot '$cleanId' is corrupted or unreadable")

            val targetAssistant = payload.assistant
            val memoryId = targetAssistant.memoryId

            // 1. 恢复全量记忆文件：先清掉快照之外多出的文件，再写回原内容
            val existingFiles = memoryRepository.getFiles(memoryId)
            val keepPaths = payload.memoryFiles.mapTo(HashSet()) { it.path }
            for (existing in existingFiles) {
                if (existing.path !in keepPaths) {
                    memoryRepository.deleteFile(memoryId, existing.path, ifVersion = null)
                }
            }
            for (saved in payload.memoryFiles) {
                memoryRepository.writeFile(memoryId, saved.path, saved.content, ifVersion = null)
            }

            // 2. 原子恢复时序关系图谱
            val graphSnapshot = MemoryGraphSnapshot(
                nodes = payload.graphNodes.map { it.toDomain() },
                edges = payload.graphEdges.map { it.toDomain() },
            )
            memoryGraphRepository.restoreSnapshot(memoryId, graphSnapshot)

            // 3. 原子恢复角色设定、对应世界书与玩家人设
            settingsStore.update { latest ->
                val nextAssistants = if (latest.assistants.any { it.id == targetAssistant.id }) {
                    latest.assistants.map { if (it.id == targetAssistant.id) targetAssistant else it }
                } else {
                    latest.assistants + targetAssistant
                }
                val savedBookMap = payload.lorebooks.associateBy { it.id }
                val existingBookIds = latest.lorebooks.mapTo(HashSet()) { it.id }
                val updatedBooks = latest.lorebooks.map { existing ->
                    savedBookMap[existing.id] ?: existing
                }
                val missingBooks = payload.lorebooks.filter { it.id !in existingBookIds }
                latest.copy(
                    assistants = nextAssistants,
                    lorebooks = updatedBooks + missingBooks,
                    personas = payload.personas,
                    activePersonaId = payload.activePersonaId,
                )
            }

            payload.summary
        }
    }

    private fun pruneOldSnapshots(dir: File, assistantId: String) {
        val matching = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            .orEmpty()
            .mapNotNull { file ->
                readPayloadOrNull(file)?.summary?.let { file to it }
            }
            .filter { (_, summary) -> summary.assistantId == assistantId }
            .sortedByDescending { (_, summary) -> summary.createdAt }

        matching.drop(MAX_SNAPSHOTS_PER_CHARACTER).forEach { (file, _) ->
            runCatching { file.delete() }
        }
    }

    private fun readPayloadOrNull(file: File): RpSnapshotPayload? = runCatching {
        JsonInstant.decodeFromString<RpSnapshotPayload>(file.readText())
    }.onFailure { e ->
        Log.w(TAG, "Failed to read snapshot ${file.name}", e)
    }.getOrNull()

    private fun sanitizeSnapshotId(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "snapshot_id is required" }
        require(trimmed.all { it.isLetterOrDigit() || it == '_' || it == '-' }) {
            "Invalid snapshot_id: $trimmed"
        }
        return trimmed
    }

    private fun writeTextAtomic(file: File, text: String) {
        val parent = file.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tmp = File(parent, ".${file.name}.${System.nanoTime()}.tmp")
        try {
            tmp.writeText(text)
            try {
                Files.move(
                    tmp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (_: UnsupportedOperationException) {
                if (!tmp.renameTo(file)) {
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
    }
}

private fun MemoryGraphNode.toDto() = RpSnapshotGraphNode(
    id = id,
    assistantId = assistantId,
    type = type,
    name = name,
    nameNormalized = nameNormalized,
    aliases = aliases,
    summary = summary,
    summaryLocked = summaryLocked,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun RpSnapshotGraphNode.toDomain() = MemoryGraphNode(
    id = id,
    assistantId = assistantId,
    type = type,
    name = name,
    nameNormalized = nameNormalized,
    aliases = aliases,
    summary = summary,
    summaryLocked = summaryLocked,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun MemoryGraphEdge.toDto() = RpSnapshotGraphEdge(
    id = id,
    assistantId = assistantId,
    fromId = fromId,
    toId = toId,
    relation = relation,
    excerpt = excerpt,
    validFrom = validFrom,
    validTo = validTo,
    isCurrent = isCurrent,
    sourceConversationId = sourceConversationId,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun RpSnapshotGraphEdge.toDomain() = MemoryGraphEdge(
    id = id,
    assistantId = assistantId,
    fromId = fromId,
    toId = toId,
    relation = relation,
    excerpt = excerpt,
    validFrom = validFrom,
    validTo = validTo,
    isCurrent = isCurrent,
    sourceConversationId = sourceConversationId,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
