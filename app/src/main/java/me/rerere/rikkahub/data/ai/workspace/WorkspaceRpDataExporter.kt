package me.rerere.rikkahub.data.ai.workspace

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.ai.tools.dialogueMessages
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.db.dao.MemoryConsolidationDAO
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.MemoryGraphRepository
import me.rerere.workspace.deleteRecursivelyNoFollow
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.WorkspaceDefaults
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.utils.JsonInstantPretty
import me.rerere.workspace.WorkspaceManager
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "WorkspaceRpExporter"

data class WorkspaceRpScope(
    val assistants: List<Assistant>,
    /** true = 仅聚焦显式绑定了此工作区的角色；false = 未绑定任何角色，默认开放全部角色（零强制绑定） */
    val isBoundSubset: Boolean,
)

data class RpSyncCharacterSummary(
    val assistantId: String,
    val memoryId: String,
    val name: String,
    val slug: String,
    val conversationCount: Int,
    val updatedConversations: Int,
    val memoryFileCount: Int,
    val graphNodeCount: Int,
    val graphEdgeCount: Int,
    val rootfsDir: String,
)

data class RpSyncSummary(
    val workspaceId: String,
    val syncedAt: Long,
    val isBoundSubset: Boolean,
    val rootfsBaseDir: String,
    val characters: List<RpSyncCharacterSummary>,
    val skippedReason: String? = null,
)

/**
 * 将工作区可访问的角色数据（档案、记忆 .md、时序图谱 graph.json、全量历史对话 .md/.jsonl 与做梦水位线）
 * 增量导出到工作区内的 `/workspace/.kairos/rp/` 只读镜像目录，
 * 让工作区里的 Python / ripgrep / jq 可以毫秒级自由检索分析几十万字历史并自造脚本轮子。
 */
class WorkspaceRpDataExporter(
    private val workspaceRepository: WorkspaceRepository,
    private val workspaceManager: WorkspaceManager,
    private val conversationRepository: ConversationRepository,
    private val memoryRepository: MemoryRepository,
    private val memoryGraphRepository: MemoryGraphRepository,
    private val consolidationDAO: MemoryConsolidationDAO,
) {
    private val workspaceLocks = ConcurrentHashMap<String, Mutex>()

    fun resolveScope(settings: Settings, workspaceId: String): WorkspaceRpScope {
        val bound = settings.assistants.filter { it.workspaceId?.toString() == workspaceId }
        return if (bound.isNotEmpty()) {
            WorkspaceRpScope(assistants = bound, isBoundSubset = true)
        } else {
            WorkspaceRpScope(assistants = settings.assistants, isBoundSubset = false)
        }
    }

    suspend fun sync(workspaceId: String, settings: Settings): RpSyncSummary {
        val lock = workspaceLocks.computeIfAbsent(workspaceId) { Mutex() }
        return lock.withLock {
            withContext(Dispatchers.IO) {
                syncLocked(workspaceId, settings)
            }
        }
    }

    private suspend fun syncLocked(workspaceId: String, settings: Settings): RpSyncSummary {
        val now = System.currentTimeMillis()
        val rootfsBaseDir = "${WorkspaceManager.ROOTFS_WORKSPACE_DIR}/${WorkspaceDefaults.RP_DATA_RELATIVE_DIR}"
        val scope = resolveScope(settings, workspaceId)
        val workspace = workspaceRepository.getById(workspaceId)
            ?: return RpSyncSummary(
                workspaceId = workspaceId,
                syncedAt = now,
                isBoundSubset = scope.isBoundSubset,
                rootfsBaseDir = rootfsBaseDir,
                characters = emptyList(),
                skippedReason = "Workspace not found",
            )
        if (!workspace.capabilities().localFiles) {
            return RpSyncSummary(
                workspaceId = workspaceId,
                syncedAt = now,
                isBoundSubset = scope.isBoundSubset,
                rootfsBaseDir = rootfsBaseDir,
                characters = emptyList(),
                skippedReason = "Remote workspace does not mount local RP mirror; use rp_* tools directly",
            )
        }

        val wsDir = workspaceManager.workspaceDir(workspace.root)
        // 先确认工作区目录在磁盘上真实存在，避免与删除并发重新建出孤儿目录
        if (!wsDir.isDirectory) {
            return RpSyncSummary(
                workspaceId = workspaceId,
                syncedAt = now,
                isBoundSubset = scope.isBoundSubset,
                rootfsBaseDir = rootfsBaseDir,
                characters = emptyList(),
                skippedReason = "Workspace directory does not exist",
            )
        }
        val filesDir = workspaceManager.filesDir(workspace.root).apply { mkdirs() }
        // 老工作区首次同步时顺手补齐白盒微底座 kairos_rp.py，绝不覆盖用户已有修改
        val scriptsDir = File(filesDir, "scripts").apply { mkdirs() }
        val sdkFile = File(scriptsDir, "kairos_rp.py")
        if (!sdkFile.exists()) {
            writeTextAtomic(sdkFile, WorkspaceDefaults.DEFAULT_KAIROS_RP_PY)
        }
        val rpDir = File(filesDir, WorkspaceDefaults.RP_DATA_RELATIVE_DIR).apply {
            mkdirs()
        }
        val charsRootDir = File(rpDir, "characters").apply { mkdirs() }

        val usedSlugs = HashSet<String>()
        val summaries = mutableListOf<RpSyncCharacterSummary>()
        val activeSlugSet = HashSet<String>()
        val skippedCharacters = mutableListOf<String>()

        for (assistant in scope.assistants) {
            if (workspaceRepository.getById(workspaceId) == null || !wsDir.isDirectory) {
                return RpSyncSummary(
                    workspaceId = workspaceId,
                    syncedAt = now,
                    isBoundSubset = scope.isBoundSubset,
                    rootfsBaseDir = rootfsBaseDir,
                    characters = summaries,
                    skippedReason = "Workspace deleted during sync",
                )
            }
            val slug = uniqueSlug(assistant, usedSlugs)
            val charDir = File(charsRootDir, slug)
            try {
                charDir.mkdirs()
                val summary = syncCharacter(assistant, slug, charDir, "$rootfsBaseDir/characters/$slug")
                activeSlugSet += slug
                summaries += summary
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 单角色异常不影响其他角色与 manifest.json，且保留其既有镜像目录避免误删
                activeSlugSet += slug
                val label = assistant.name.ifBlank { assistant.id.toString() }
                skippedCharacters += label
                Log.w(TAG, "Failed to sync RP data for character '$label' (${assistant.id})", e)
            }
        }

        if (workspaceRepository.getById(workspaceId) == null || !wsDir.isDirectory) {
            return RpSyncSummary(
                workspaceId = workspaceId,
                syncedAt = now,
                isBoundSubset = scope.isBoundSubset,
                rootfsBaseDir = rootfsBaseDir,
                characters = summaries,
                skippedReason = "Workspace deleted during sync",
            )
        }

        // 清理已移出当前范围的旧角色镜像目录
        charsRootDir.listFiles()?.forEach { child ->
            if (child.isDirectory && child.name !in activeSlugSet) {
                child.deleteRecursivelyNoFollow()
            }
        }

        // 同步全部世界书 (Lorebooks) 与玩家人设 (Personas)，确保工坊掌握 100% 完整 RP 数据
        val lorebooksJson = buildJsonObject {
            put("count", settings.lorebooks.size)
            put("lorebooks", buildJsonArray {
                settings.lorebooks.forEach { lb ->
                    val boundChars = scope.assistants
                        .filter { lb.id in it.lorebookIds }
                        .map { it.name.ifBlank { "Unnamed" } }
                    add(buildJsonObject {
                        put("id", lb.id.toString())
                        put("name", lb.name)
                        put("description", lb.description)
                        put("enabled", lb.enabled)
                        put("bound_characters", buildJsonArray { boundChars.forEach { add(it) } })
                        put("entry_count", lb.entries.size)
                        put("entries", buildJsonArray {
                            lb.entries.forEach { entry ->
                                add(buildJsonObject {
                                    put("id", entry.id.toString())
                                    put("name", entry.name)
                                    put("enabled", entry.enabled)
                                    put("priority", entry.priority)
                                    put("constant_active", entry.constantActive)
                                    put("keywords", buildJsonArray { entry.keywords.forEach { add(it) } })
                                    put("secondary_keys", buildJsonArray { entry.secondaryKeys.forEach { add(it) } })
                                    put("content", entry.content)
                                })
                            }
                        })
                    })
                }
            })
        }
        writeTextIfChanged(File(rpDir, "lorebooks.json"), JsonInstantPretty.encodeToString(lorebooksJson))

        val personasJson = buildJsonObject {
            put("active_persona_id", settings.activePersonaId?.toString() ?: "")
            put("personas", buildJsonArray {
                settings.personas.forEach { p ->
                    add(buildJsonObject {
                        put("id", p.id.toString())
                        put("name", p.name)
                        put("title", p.title)
                        put("description", p.description)
                        put("enabled", p.enabled)
                        put("position", p.position.name)
                        put("locked_character_ids", buildJsonArray { p.lockedCharacterIds.forEach { add(it.toString()) } })
                    })
                }
            })
        }
        writeTextIfChanged(File(rpDir, "personas.json"), JsonInstantPretty.encodeToString(personasJson))

        val manifestJson = buildJsonObject {
            put("workspace_id", workspaceId)
            put("workspace_name", workspace.name)
            put("synced_at", now)
            put("synced_at_iso", formatIso(now))
            put("scope_mode", if (scope.isBoundSubset) "bound_characters" else "all_characters")
            put("lorebooks_file", "$rootfsBaseDir/lorebooks.json")
            put("lorebook_count", settings.lorebooks.size)
            put("personas_file", "$rootfsBaseDir/personas.json")
            put("persona_count", settings.personas.size)
            put("note", "READ-ONLY MIRROR generated by Kairos. Inspect freely with python3/rg/jq. To save changes back to Kairos DB, use rp_memory_*, rp_graph_*, and rp_lorebook_* tools.")
            put("characters", buildJsonArray {
                summaries.forEach { item ->
                    add(buildJsonObject {
                        put("assistant_id", item.assistantId)
                        put("memory_id", item.memoryId)
                        put("name", item.name)
                        put("slug", item.slug)
                        put("dir", item.rootfsDir)
                        put("conversation_count", item.conversationCount)
                        put("memory_file_count", item.memoryFileCount)
                        put("graph_node_count", item.graphNodeCount)
                        put("graph_edge_count", item.graphEdgeCount)
                    })
                }
            })
        }
        val manifestFile = File(rpDir, "manifest.json")
        val manifestChanged = !manifestFile.isFile || runCatching {
            val existing = Json.parseToJsonElement(manifestFile.readText()).jsonObject
            val withoutTimestamps = { obj: JsonObject ->
                JsonObject(obj.filterKeys { it != "synced_at" && it != "synced_at_iso" })
            }
            withoutTimestamps(existing) != withoutTimestamps(manifestJson)
        }.getOrDefault(true)
        if (manifestChanged) {
            writeTextAtomic(manifestFile, JsonInstantPretty.encodeToString(manifestJson))
        }

        return RpSyncSummary(
            workspaceId = workspaceId,
            syncedAt = now,
            isBoundSubset = scope.isBoundSubset,
            rootfsBaseDir = rootfsBaseDir,
            characters = summaries,
            skippedReason = skippedCharacters.takeIf { it.isNotEmpty() }
                ?.let { "Skipped failed characters: ${it.joinToString(", ")}" },
        )
    }

    private suspend fun syncCharacter(
        assistant: Assistant,
        slug: String,
        charDir: File,
        rootfsCharDir: String,
    ): RpSyncCharacterSummary {
        // 1. 角色基础档案
        val profileJson = buildJsonObject {
            put("assistant_id", assistant.id.toString())
            put("memory_id", assistant.memoryId)
            put("name", assistant.name.ifBlank { "Unnamed" })
            put("enable_memory", assistant.enableMemory)
            put("lorebook_ids", buildJsonArray { assistant.lorebookIds.forEach { add(it.toString()) } })
            put("card_description", assistant.cardDescription)
            put("card_personality", assistant.cardPersonality)
            put("card_scenario", assistant.cardScenario)
            put("card_creator_notes", assistant.cardCreatorNotes)
            put("system_prompt", assistant.systemPrompt)
        }
        writeTextIfChanged(File(charDir, "profile.json"), JsonInstantPretty.encodeToString(profileJson))

        // 2. 记忆文件镜像
        val memoriesDir = File(charDir, "memories").apply { mkdirs() }
        val memoryFiles = memoryRepository.getFiles(assistant.memoryId)
        val expectedMemoryPaths = HashSet<String>()
        for (mem in memoryFiles) {
            val rel = mem.path.trimStart('/').ifBlank { continue }
            val target = safeChildFile(memoriesDir, rel) ?: continue
            expectedMemoryPaths += target.canonicalPath
            target.parentFile?.mkdirs()
            writeTextIfChanged(target, mem.content)
        }
        pruneStaleFiles(memoriesDir, expectedMemoryPaths)

        // 3. 时序关系图谱镜像
        val snapshot = memoryGraphRepository.getSnapshot(assistant.memoryId)
        val nodeById = snapshot.nodes.associateBy { it.id }
        val graphJson = buildJsonObject {
            put("memory_id", assistant.memoryId)
            put("node_count", snapshot.nodes.size)
            put("edge_count", snapshot.edges.size)
            put("nodes", buildJsonArray {
                snapshot.nodes.forEach { n ->
                    add(buildJsonObject {
                        put("id", n.id)
                        put("name", n.name)
                        put("type", n.type.wireName)
                        put("aliases", buildJsonArray { n.aliases.forEach { add(it) } })
                        put("summary", n.summary)
                        put("summary_locked", n.summaryLocked)
                        put("created_at", n.createdAt)
                        put("updated_at", n.updatedAt)
                    })
                }
            })
            put("edges", buildJsonArray {
                snapshot.edges.forEach { e ->
                    add(buildJsonObject {
                        put("id", e.id)
                        put("from_id", e.fromId)
                        put("from", nodeById[e.fromId]?.name ?: e.fromId)
                        put("to_id", e.toId)
                        put("to", nodeById[e.toId]?.name ?: e.toId)
                        put("relation", e.relation)
                        put("excerpt", e.excerpt)
                        put("is_current", e.isCurrent)
                        put("valid_from", e.validFrom)
                        e.validTo?.let { put("valid_to", it) }
                        e.sourceConversationId?.let { put("source_conversation_id", it) }
                        put("created_at", e.createdAt)
                        put("updated_at", e.updatedAt)
                    })
                }
            })
        }
        writeTextIfChanged(File(charDir, "graph.json"), JsonInstantPretty.encodeToString(graphJson))

        // 4. 对话原文增量镜像 (.md + .jsonl) 与做梦水位线
        val convsDir = File(charDir, "conversations").apply { mkdirs() }
        val syncMetaFile = File(convsDir, ".sync_meta.json")
        val previousStamps = readSyncMeta(syncMetaFile)
        val nextStamps = LinkedHashMap<String, String>()
        val conversations = conversationRepository.getAllConversationsOfAssistantFull(assistant.id)
        val expectedConvFiles = HashSet<String>()
        var updatedCount = 0

        val indexArray = buildJsonArray {
            for (conv in conversations) {
                val convId = conv.id.toString()
                val updatedAt = conv.updateAt.toEpochMilli()
                val consolidatedAt = consolidationDAO.getConsolidatedAt(convId) ?: 0L
                val dialogue = conv.dialogueMessages()
                val texts = dialogue.map { it.toText() }
                val totalChars = texts.sumOf { it.length }
                val mdFile = File(convsDir, "$convId.md")
                val jsonlFile = File(convsDir, "$convId.jsonl")

                expectedConvFiles += mdFile.canonicalPath
                expectedConvFiles += jsonlFile.canonicalPath
                val stamp = conversationStamp(updatedAt, conv.title)
                nextStamps[convId] = stamp

                val needsWrite = previousStamps[convId] != stamp || !mdFile.exists() || !jsonlFile.exists()
                if (needsWrite) {
                    writeConversationMirror(conv, dialogue, texts, mdFile, jsonlFile)
                    updatedCount++
                }

                add(buildJsonObject {
                    put("id", convId)
                    put("title", conv.title.ifBlank { "Untitled" })
                    put("is_pinned", conv.isPinned)
                    put("message_count", dialogue.size)
                    put("total_chars", totalChars)
                    put("created_at", conv.createAt.toEpochMilli())
                    put("updated_at", updatedAt)
                    put("updated_at_iso", formatIso(updatedAt))
                    put("consolidated_at", consolidatedAt)
                    put("has_unconsolidated_updates", updatedAt > consolidatedAt)
                    put("md_file", "$rootfsCharDir/conversations/$convId.md")
                    put("jsonl_file", "$rootfsCharDir/conversations/$convId.jsonl")
                })
            }
        }

        val indexFile = File(convsDir, "index.json")
        expectedConvFiles += indexFile.canonicalPath
        expectedConvFiles += syncMetaFile.canonicalPath
        writeTextIfChanged(
            indexFile,
            JsonInstantPretty.encodeToString(
                buildJsonObject {
                    put("assistant_id", assistant.id.toString())
                    put("assistant_name", assistant.name.ifBlank { "Unnamed" })
                    put("conversation_count", conversations.size)
                    put("conversations", indexArray)
                }
            )
        )
        writeSyncMeta(syncMetaFile, nextStamps)
        pruneStaleFiles(convsDir, expectedConvFiles)

        return RpSyncCharacterSummary(
            assistantId = assistant.id.toString(),
            memoryId = assistant.memoryId,
            name = assistant.name.ifBlank { "Unnamed" },
            slug = slug,
            conversationCount = conversations.size,
            updatedConversations = updatedCount,
            memoryFileCount = memoryFiles.size,
            graphNodeCount = snapshot.nodes.size,
            graphEdgeCount = snapshot.edges.size,
            rootfsDir = rootfsCharDir,
        )
    }

    private fun writeConversationMirror(
        conv: Conversation,
        dialogue: List<UIMessage>,
        texts: List<String>,
        mdFile: File,
        jsonlFile: File,
    ) {
        val md = buildString {
            appendLine("# ${conv.title.ifBlank { "Untitled" }}")
            appendLine()
            appendLine("- conversation_id: `${conv.id}`")
            appendLine("- updated_at: `${formatIso(conv.updateAt.toEpochMilli())}`")
            appendLine("- messages: `${dialogue.size}`")
            appendLine()
            dialogue.forEachIndexed { idx, msg ->
                appendLine("## #$idx [${msg.role.name}] ${msg.createdAt}")
                appendLine(texts[idx])
                appendLine()
            }
        }
        writeTextAtomic(mdFile, md)

        val jsonl = buildString {
            dialogue.forEachIndexed { idx, msg ->
                val lineObj = buildJsonObject {
                    put("position", idx)
                    put("role", msg.role.name)
                    put("created_at", msg.createdAt.toString())
                    put("text", texts[idx])
                }
                appendLine(lineObj.toString())
            }
        }
        writeTextAtomic(jsonlFile, jsonl)
    }

    private fun conversationStamp(updatedAt: Long, title: String): String =
        "$updatedAt:${title.ifBlank { "Untitled" }}"

    private fun readSyncMeta(file: File): Map<String, String> {
        if (!file.isFile) return emptyMap()
        return runCatching {
            val obj = Json.parseToJsonElement(file.readText()).jsonObject
            obj.mapValues { (_, v) -> v.jsonPrimitive.contentOrNull.orEmpty() }
        }.getOrElse {
            Log.w(TAG, "readSyncMeta failed, will rewrite mirrors", it)
            emptyMap()
        }
    }

    private fun writeSyncMeta(file: File, map: Map<String, String>) {
        val obj: JsonObject = buildJsonObject {
            map.forEach { (k, v) -> put(k, v) }
        }
        writeTextIfChanged(file, obj.toString())
    }

    /** 仅在目标文件不存在、读取异常或内容确有变化时才执行原子重写，减少无谓闪存写入。 */
    private fun writeTextIfChanged(file: File, text: String) {
        if (file.isFile && runCatching { file.readText() == text }.getOrDefault(false)) {
            return
        }
        writeTextAtomic(file, text)
    }

    /** 原子写盘：先落同目录临时 `.tmp`，再原子替换目标文件，防止并发读到半截 JSON/MD。 */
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

    private fun pruneStaleFiles(rootDir: File, keepCanonicalPaths: Set<String>) {
        rootDir.walkBottomUp().forEach { f ->
            if (f == rootDir) return@forEach
            if (f.isFile && f.canonicalPath !in keepCanonicalPaths) {
                f.delete()
            } else if (f.isDirectory && f.listFiles().isNullOrEmpty()) {
                f.delete()
            }
        }
    }

    private fun safeChildFile(base: File, relative: String): File? {
        val canonicalBase = base.canonicalFile
        val candidate = File(canonicalBase, relative).canonicalFile
        return if (candidate.path.startsWith(canonicalBase.path + File.separator)) candidate else null
    }

    private fun uniqueSlug(assistant: Assistant, used: MutableSet<String>): String {
        val rawName = assistant.name.trim().ifBlank { "character" }
        val cleaned = buildString {
            for (ch in rawName) {
                when {
                    ch.isLetterOrDigit() || ch == '_' || ch == '-' -> append(ch)
                    ch.isWhitespace() -> append('_')
                }
            }
        }.trim('_', '-').take(40).ifBlank { "character" }

        val shortId = assistant.id.toString().take(8)
        var candidate = cleaned
        if (!used.add(candidate.lowercase())) {
            candidate = "${cleaned}_$shortId"
            used.add(candidate.lowercase())
        }
        return candidate
    }

    private fun formatIso(epochMillis: Long): String =
        ISO_FORMATTER.format(Instant.ofEpochMilli(epochMillis))

    companion object {
        private val ISO_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
    }
}
