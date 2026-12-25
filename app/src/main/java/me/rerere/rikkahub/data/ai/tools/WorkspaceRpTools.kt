package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.DreamCutoffRegistry
import me.rerere.rikkahub.data.ai.pendingMemoryTurns
import me.rerere.rikkahub.data.ai.workspace.RpSnapshotManager
import me.rerere.rikkahub.data.ai.workspace.RpSnapshotSummary
import me.rerere.rikkahub.data.ai.workspace.WorkspaceRpDataExporter
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.dao.MemoryConsolidationDAO
import me.rerere.rikkahub.data.db.entity.MemoryConsolidationEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.GraphNodeType
import me.rerere.rikkahub.data.model.Lorebook
import me.rerere.rikkahub.data.model.Persona
import me.rerere.rikkahub.data.model.PersonaInjectionPosition
import me.rerere.rikkahub.data.model.PromptInjection
import me.rerere.rikkahub.data.model.toMessageNode
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.GraphEdgeInput
import me.rerere.rikkahub.data.repository.GraphEntityInput
import me.rerere.rikkahub.data.repository.GraphRecallMode
import me.rerere.rikkahub.data.repository.MemoryGraphRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.MemoryWriteResult
import me.rerere.rikkahub.data.repository.memoryId
import java.time.Instant
import kotlin.uuid.Uuid

private const val MAX_RP_READ_PATHS = 20
private const val DEFAULT_CONV_READ_LIMIT = 30
private const val MAX_CONV_READ_LIMIT = 120
private const val MAX_CONV_SEARCH_HITS = 100
private const val DEFAULT_CONV_SEARCH_HITS = 25

/**
 * 工作区/项目后台对话专属的精简 7 大全权直连 RP 工具集：
 * - 所有读写均实时直连 Room 数据库与 SettingsStore，零镜像依赖、零同步延迟；
 * - 改角色卡、删/改名记忆、删/合并图谱节点、删世界书/条目等高风险操作前自动生成轻量回滚快照并返回 snapshot_id；
 * - 复杂批处理/统计脚本可直接在 workspace_shell 中使用自动注入的 KAIROS_RP_API 与 KAIROS_RP_TOKEN 直连本机桥。
 */
fun createWorkspaceRpTools(
    workspaceId: String,
    settings: Settings,
    settingsStore: SettingsStore,
    exporter: WorkspaceRpDataExporter,
    memoryRepository: MemoryRepository,
    memoryGraphRepository: MemoryGraphRepository,
    conversationRepository: ConversationRepository,
    consolidationDAO: MemoryConsolidationDAO,
    snapshotManager: RpSnapshotManager,
    sourceConversationId: String,
    onDreamMarkedDone: (memoryId: String, conversationIds: Set<Uuid>) -> Unit = { _, _ -> },
): List<Tool> {

    suspend fun liveScope(): Pair<Settings, List<Assistant>> {
        val latest = settingsStore.awaitLoaded()
        val resolved = exporter.resolveScope(latest, workspaceId)
        return latest to resolved.assistants
    }

    suspend fun resolveCharacter(identifier: String?): Assistant {
        val (_, available) = liveScope()
        if (available.isEmpty()) error("No RP characters available in this workspace")
        val raw = identifier?.trim().orEmpty()
        if (raw.isEmpty()) {
            if (available.size == 1) return available.first()
            error(
                "Multiple characters available; specify `character` (name or assistant_id): " +
                    available.joinToString { "${it.name} (${it.id})" }
            )
        }
        return available.firstOrNull { it.id.toString().equals(raw, ignoreCase = true) }
            ?: available.firstOrNull { it.memoryId.equals(raw, ignoreCase = true) }
            ?: available.firstOrNull { it.name.trim().equals(raw, ignoreCase = true) }
            ?: available.firstOrNull { it.name.contains(raw, ignoreCase = true) }
            ?: error(
                "Character '$raw' not found in this workspace. Available: " +
                    available.joinToString { "${it.name} (${it.id})" }
            )
    }

    suspend fun resolveScopedConversation(rawConvId: String): Pair<Assistant, Conversation> {
        val uuid = runCatching { Uuid.parse(rawConvId.trim()) }.getOrNull()
            ?: error("Invalid conversation_id: '$rawConvId'")
        val conv = conversationRepository.getConversationById(uuid)
            ?: error("Conversation '$rawConvId' not found")
        if (conv.isWorkspaceChat) error("Conversation '$rawConvId' is a workspace chat, not an RP conversation")
        val (_, available) = liveScope()
        val owner = available.firstOrNull { it.id == conv.assistantId }
            ?: error("Conversation '$rawConvId' does not belong to any character accessible in this workspace")
        return owner to conv
    }

    suspend fun autoSnapshot(target: Assistant, reason: String): String =
        snapshotManager.createSnapshot(target.id, reason).id

    suspend fun autoSnapshotForLorebook(bookId: Uuid, reason: String): String? {
        val (_, available) = liveScope()
        val owner = available.firstOrNull { bookId in it.lorebookIds } ?: return null
        return snapshotManager.createSnapshot(owner.id, reason).id
    }

    return listOf(
        // ==================== 1. 角色卡总控 ====================
        Tool(
            name = "rp_character",
            description = "Manage RP characters in scope. Actions: list | read | update (auto-snapshots before update).",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putActionEnum("list", "read", "update")
                        putCharacterParam()
                        put("name", rpStringSchema("update: display name"))
                        put("system_prompt", rpStringSchema("update: full system prompt"))
                        put("card_description", rpStringSchema("update: card description"))
                        put("card_personality", rpStringSchema("update: card personality"))
                        put("card_scenario", rpStringSchema("update: card scenario"))
                        put("card_creator_notes", rpStringSchema("update: creator notes"))
                        putStringArray("alternate_greetings", "update: replace opening greetings")
                        put("enable_memory", rpBoolSchema("update: long-term memory"))
                        put("auto_consolidate_memory", rpBoolSchema("update: background auto-dream"))
                        put("auto_consolidate_turn_threshold", rpIntSchema("update: auto-dream turns (0 disables)"))
                        put("auto_consolidate_char_threshold", rpIntSchema("update: auto-dream chars (0 disables)"))
                        put("temperature", rpNumberSchema("update: sampling temperature"))
                        put("top_p", rpNumberSchema("update: sampling top_p"))
                        put("top_k", rpIntSchema("update: sampling top_k"))
                        put("max_tokens", rpIntSchema("update: max output tokens"))
                        put("context_message_limit", rpIntSchema("update: context message limit (0 unlimited)"))
                        put("disable_reasoning", rpBoolSchema("update: disable reasoning"))
                        put("enable_web_search", rpBoolSchema("update: web search"))
                        put("enable_recent_chats_reference", rpBoolSchema("update: recent chats reference"))
                    },
                    required = listOf("action"),
                )
            },
            execute = { args ->
                when (val action = args.reqAction()) {
                    "list" -> {
                        val (latest, available) = liveScope()
                        val isBoundSubset = exporter.resolveScope(latest, workspaceId).isBoundSubset
                        buildJsonObject {
                            put("scope_mode", if (isBoundSubset) "bound_characters" else "all_characters")
                            put("characters", buildJsonArray {
                                available.forEach { assistant ->
                                    val memories = memoryRepository.getFiles(assistant.memoryId)
                                    val graph = memoryGraphRepository.getSnapshot(assistant.memoryId)
                                    add(buildJsonObject {
                                        put("assistant_id", assistant.id.toString())
                                        put("memory_id", assistant.memoryId)
                                        put("name", assistant.name.ifBlank { "Unnamed" })
                                        put("enable_memory", assistant.enableMemory)
                                        put("memory_file_count", memories.size)
                                        put("graph_node_count", graph.nodes.size)
                                        put("graph_edge_count", graph.edges.size)
                                        put("lorebook_count", assistant.lorebookIds.size)
                                    })
                                }
                            })
                        }.asTextPart()
                    }

                    "read" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        buildJsonObject {
                            put("assistant_id", target.id.toString())
                            put("memory_id", target.memoryId)
                            put("name", target.name)
                            put("system_prompt", target.systemPrompt)
                            put("card_description", target.cardDescription)
                            put("card_personality", target.cardPersonality)
                            put("card_scenario", target.cardScenario)
                            put("card_creator_notes", target.cardCreatorNotes)
                            put("alternate_greetings", buildJsonArray { target.alternateGreetings.forEach { add(it) } })
                            put("enable_memory", target.enableMemory)
                            put("auto_consolidate_memory", target.autoConsolidateMemory)
                            put("auto_consolidate_turn_threshold", target.autoConsolidateTurnThreshold)
                            put("auto_consolidate_char_threshold", target.autoConsolidateCharThreshold)
                            put("lorebook_ids", buildJsonArray { target.lorebookIds.forEach { add(it.toString()) } })
                            put("mode_injection_ids", buildJsonArray { target.modeInjectionIds.forEach { add(it.toString()) } })
                            target.chatModelId?.let { put("chat_model_id", it.toString()) }
                            target.temperature?.let { put("temperature", it) }
                            target.topP?.let { put("top_p", it) }
                            target.topK?.let { put("top_k", it) }
                            target.maxTokens?.let { put("max_tokens", it) }
                            put("context_message_limit", target.contextMessageLimit)
                            put("reasoning_level", target.reasoningLevel.name)
                            put("disable_reasoning", target.disableReasoning)
                            put("enable_web_search", target.enableWebSearch)
                            put("enable_recent_chats_reference", target.enableRecentChatsReference)
                            put("enabled_skills", buildJsonArray { target.enabledSkills.forEach { add(it) } })
                        }.asTextPart()
                    }

                    "update" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val obj = args.jsonObject
                        val updatedFields = mutableListOf<String>()
                        val newName = obj.optStr("name")?.also { updatedFields += "name" }
                        val newSys = obj.optStr("system_prompt")?.also { updatedFields += "system_prompt" }
                        val newDesc = obj.optStr("card_description")?.also { updatedFields += "card_description" }
                        val newPers = obj.optStr("card_personality")?.also { updatedFields += "card_personality" }
                        val newScen = obj.optStr("card_scenario")?.also { updatedFields += "card_scenario" }
                        val newNotes = obj.optStr("card_creator_notes")?.also { updatedFields += "card_creator_notes" }
                        val hasAltGreetings = obj["alternate_greetings"] is JsonArray
                        val newAltGreetings = if (hasAltGreetings) {
                            updatedFields += "alternate_greetings"
                            obj.strList("alternate_greetings")
                        } else null
                        val newEnableMem = obj.optBool("enable_memory")?.also { updatedFields += "enable_memory" }
                        val newAutoDream = obj.optBool("auto_consolidate_memory")?.also { updatedFields += "auto_consolidate_memory" }
                        val newTurnThr = obj.optInt("auto_consolidate_turn_threshold")?.also { updatedFields += "auto_consolidate_turn_threshold" }
                        val newCharThr = obj.optInt("auto_consolidate_char_threshold")?.also { updatedFields += "auto_consolidate_char_threshold" }
                        val newTemp = obj.optFloat("temperature")?.also { updatedFields += "temperature" }
                        val newTopP = obj.optFloat("top_p")?.also { updatedFields += "top_p" }
                        val newTopK = obj.optInt("top_k")?.also { updatedFields += "top_k" }
                        val newMaxTokens = obj.optInt("max_tokens")?.also { updatedFields += "max_tokens" }
                        val newCtxLimit = obj.optInt("context_message_limit")?.also { updatedFields += "context_message_limit" }
                        val newDisableReason = obj.optBool("disable_reasoning")?.also { updatedFields += "disable_reasoning" }
                        val newWebSearch = obj.optBool("enable_web_search")?.also { updatedFields += "enable_web_search" }
                        val newRecentRef = obj.optBool("enable_recent_chats_reference")?.also { updatedFields += "enable_recent_chats_reference" }

                        if (updatedFields.isEmpty()) error("No fields provided to update")
                        val snapshotId = autoSnapshot(target, "rp_character.update: ${updatedFields.joinToString(",")}")

                        var savedName = target.name
                        settingsStore.update { latest ->
                            latest.copy(
                                assistants = latest.assistants.map { a ->
                                    if (a.id != target.id) {
                                        a
                                    } else {
                                        a.copy(
                                            name = newName ?: a.name,
                                            systemPrompt = newSys ?: a.systemPrompt,
                                            cardDescription = newDesc ?: a.cardDescription,
                                            cardPersonality = newPers ?: a.cardPersonality,
                                            cardScenario = newScen ?: a.cardScenario,
                                            cardCreatorNotes = newNotes ?: a.cardCreatorNotes,
                                            alternateGreetings = newAltGreetings ?: a.alternateGreetings,
                                            enableMemory = newEnableMem ?: a.enableMemory,
                                            autoConsolidateMemory = newAutoDream ?: a.autoConsolidateMemory,
                                            autoConsolidateTurnThreshold = newTurnThr?.coerceAtLeast(0) ?: a.autoConsolidateTurnThreshold,
                                            autoConsolidateCharThreshold = newCharThr?.coerceAtLeast(0) ?: a.autoConsolidateCharThreshold,
                                            temperature = newTemp ?: a.temperature,
                                            topP = newTopP ?: a.topP,
                                            topK = newTopK ?: a.topK,
                                            maxTokens = newMaxTokens ?: a.maxTokens,
                                            contextMessageLimit = newCtxLimit?.coerceAtLeast(0) ?: a.contextMessageLimit,
                                            disableReasoning = newDisableReason ?: a.disableReasoning,
                                            enableWebSearch = newWebSearch ?: a.enableWebSearch,
                                            enableRecentChatsReference = newRecentRef ?: a.enableRecentChatsReference,
                                        ).also { savedName = it.name }
                                    }
                                }
                            )
                        }

                        buildJsonObject {
                            put("ok", true)
                            put("assistant_id", target.id.toString())
                            put("name", savedName)
                            put("snapshot_id", snapshotId)
                            put("updated_fields", buildJsonArray { updatedFields.forEach { add(it) } })
                        }.asTextPart()
                    }

                    else -> error("Unknown action '$action' for rp_character. Valid: list, read, update")
                }
            },
        ),

        // ==================== 2. 对话总控 ====================
        Tool(
            name = "rp_conversation",
            description = "Inspect and manage RP conversations in Room. Actions: list | search | read | edit_message | delete_message | create_continuation | mark_dream_done.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putActionEnum(
                            "list",
                            "search",
                            "read",
                            "edit_message",
                            "delete_message",
                            "create_continuation",
                            "mark_dream_done",
                        )
                        putCharacterParam()
                        put("pending_only", rpBoolSchema("list: only unconsolidated conversations"))
                        put("query", rpStringSchema("search: keyword or regex"))
                        put("is_regex", rpBoolSchema("search: treat query as regex"))
                        put("case_sensitive", rpBoolSchema("search: case-sensitive match"))
                        put("context_chars", rpIntSchema("search: snippet radius (default 100, 20-400)"))
                        put("conversation_id", rpStringSchema("read/edit_message/delete_message: conversation UUID"))
                        put("offset", rpIntSchema("read: start #position (default 0)"))
                        put("limit", rpIntSchema("read: max msgs (default $DEFAULT_CONV_READ_LIMIT, max $MAX_CONV_READ_LIMIT); search: max hits (default $DEFAULT_CONV_SEARCH_HITS, max $MAX_CONV_SEARCH_HITS)"))
                        put("tail", rpIntSchema("read: last N messages"))
                        put("max_chars_per_message", rpIntSchema("read: truncate limit per msg (default 8000, max 30000)"))
                        put("message_id", rpStringSchema("edit_message/delete_message: message UUID"))
                        put("new_text", rpStringSchema("edit_message: replacement text"))
                        put("title", rpStringSchema("create_continuation: new conversation title"))
                        put("recap_user_note", rpStringSchema("create_continuation: opening user recap"))
                        put("opening_scene", rpStringSchema("create_continuation: first assistant scene"))
                        putStringArray("conversation_ids", "mark_dream_done: optional IDs (omit for all)")
                    },
                    required = listOf("action"),
                )
            },
            execute = { args ->
                when (val action = args.reqAction()) {
                    "list" -> {
                        val charFilter = args.optStr("character")?.takeIf { it.isNotBlank() }?.let { resolveCharacter(it) }
                        val pendingOnly = args.optBool("pending_only") ?: false
                        val (_, available) = liveScope()
                        val targets = if (charFilter != null) listOf(charFilter) else available

                        val items = buildJsonArray {
                            for (assistant in targets) {
                                val convs = conversationRepository.getAllConversationsOfAssistantFull(assistant.id)
                                    .sortedByDescending { it.updateAt }
                                for (conv in convs) {
                                    val updatedAt = conv.updateAt.toEpochMilli()
                                    val consolidatedAt = runCatching {
                                        consolidationDAO.getConsolidatedAt(conv.id.toString())
                                    }.getOrNull() ?: 0L
                                    val hasPending = updatedAt > consolidatedAt
                                    if (pendingOnly && !hasPending) continue
                                    val dialogue = conv.dialogueMessages()
                                    add(buildJsonObject {
                                        put("conversation_id", conv.id.toString())
                                        put("assistant_id", assistant.id.toString())
                                        put("character", assistant.name.ifBlank { "Unnamed" })
                                        put("title", conv.title.ifBlank { "Untitled" })
                                        put("is_pinned", conv.isPinned)
                                        put("message_count", dialogue.size)
                                        put("total_chars", dialogue.sumOf { it.toText().length })
                                        put("updated_at", updatedAt)
                                        put("consolidated_at", consolidatedAt)
                                        put("has_unconsolidated_updates", hasPending)
                                    })
                                }
                            }
                        }
                        buildJsonObject {
                            put("count", items.size)
                            put("conversations", items)
                        }.asTextPart()
                    }

                    "search" -> {
                        val query = args.reqStr("query")
                        if (query.isEmpty()) error("query is required")
                        val isRegex = args.optBool("is_regex") ?: false
                        val caseSensitive = args.optBool("case_sensitive") ?: false
                        val contextChars = (args.optInt("context_chars") ?: 100).coerceIn(20, 400)
                        val limit = (args.optInt("limit") ?: DEFAULT_CONV_SEARCH_HITS).coerceIn(1, MAX_CONV_SEARCH_HITS)

                        val regex = if (isRegex) {
                            val opts = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                            runCatching { Regex(query, opts) }.getOrElse { error("Invalid regex '$query': ${it.message}") }
                        } else null

                        val charFilter = args.optStr("character")?.takeIf { it.isNotBlank() }?.let { resolveCharacter(it) }
                        val (_, available) = liveScope()
                        val targets = if (charFilter != null) listOf(charFilter) else available

                        val hits = mutableListOf<JsonObject>()
                        outer@ for (assistant in targets) {
                            val convs = conversationRepository.getAllConversationsOfAssistantFull(assistant.id)
                                .sortedByDescending { it.updateAt }
                            for (conv in convs) {
                                val dialogue = conv.dialogueMessages()
                                for ((pos, msg) in dialogue.withIndex()) {
                                    val text = msg.toText()
                                    val matchRange: IntRange? = if (regex != null) {
                                        regex.find(text)?.range
                                    } else {
                                        val idx = text.indexOf(query, ignoreCase = !caseSensitive)
                                        if (idx >= 0) idx until (idx + query.length) else null
                                    }
                                    if (matchRange != null) {
                                        val left = (matchRange.first - contextChars).coerceAtLeast(0)
                                        val right = (matchRange.last + 1 + contextChars).coerceAtMost(text.length)
                                        val snippet = text.substring(left, right).replace("\n", " ")
                                        hits += buildJsonObject {
                                            put("character", assistant.name.ifBlank { "Unnamed" })
                                            put("conversation_id", conv.id.toString())
                                            put("title", conv.title.ifBlank { "Untitled" })
                                            put("position", pos)
                                            put("message_id", msg.id.toString())
                                            put("role", msg.role.name)
                                            put("created_at", msg.createdAt.toString())
                                            put("snippet", snippet)
                                        }
                                        if (hits.size >= limit) break@outer
                                    }
                                }
                            }
                        }

                        buildJsonObject {
                            put("query", query)
                            put("is_regex", isRegex)
                            put("count", hits.size)
                            put("truncated", hits.size >= limit)
                            put("hits", buildJsonArray { hits.forEach { add(it) } })
                        }.asTextPart()
                    }

                    "read" -> {
                        val (owner, conv) = resolveScopedConversation(args.reqStr("conversation_id"))
                        val dialogue = conv.dialogueMessages()
                        val tail = args.optInt("tail")?.takeIf { it > 0 }?.coerceAtMost(MAX_CONV_READ_LIMIT)
                        val limit = (args.optInt("limit") ?: DEFAULT_CONV_READ_LIMIT).coerceIn(1, MAX_CONV_READ_LIMIT)
                        val maxChars = (args.optInt("max_chars_per_message") ?: 8_000).coerceIn(200, 30_000)

                        val startOffset = if (tail != null) {
                            (dialogue.size - tail).coerceAtLeast(0)
                        } else {
                            (args.optInt("offset") ?: 0).coerceAtLeast(0)
                        }
                        val count = tail ?: limit
                        val slice = dialogue.drop(startOffset).take(count)

                        buildJsonObject {
                            put("character", owner.name.ifBlank { "Unnamed" })
                            put("conversation_id", conv.id.toString())
                            put("title", conv.title.ifBlank { "Untitled" })
                            put("total_messages", dialogue.size)
                            put("offset", startOffset)
                            put("returned", slice.size)
                            put("messages", buildJsonArray {
                                slice.forEachIndexed { idx, msg ->
                                    val rawText = msg.toText()
                                    add(buildJsonObject {
                                        put("position", startOffset + idx)
                                        put("message_id", msg.id.toString())
                                        put("role", msg.role.name)
                                        put("created_at", msg.createdAt.toString())
                                        put("text", if (rawText.length > maxChars) rawText.take(maxChars) + "\n...[truncated]" else rawText)
                                        if (rawText.length > maxChars) put("full_length", rawText.length)
                                    })
                                }
                            })
                        }.asTextPart()
                    }

                    "edit_message" -> {
                        val (owner, conv) = resolveScopedConversation(args.reqStr("conversation_id"))
                        val targetMsgId = runCatching { Uuid.parse(args.reqStr("message_id").trim()) }.getOrNull()
                            ?: error("Invalid message_id")
                        val newText = args.reqStr("new_text")

                        var found = false
                        val updatedNodes = conv.messageNodes.map { node ->
                            val idx = node.messages.indexOfFirst { it.id == targetMsgId }
                            if (idx < 0) {
                                node
                            } else {
                                found = true
                                val nextMsgs = node.messages.toMutableList()
                                nextMsgs[idx] = nextMsgs[idx].withReplacedText(newText)
                                node.copy(messages = nextMsgs)
                            }
                        }
                        if (!found) error("Message '$targetMsgId' not found in conversation '${conv.id}'")
                        conversationRepository.updateConversation(
                            conv.copy(messageNodes = updatedNodes, updateAt = Instant.now())
                        )

                        buildJsonObject {
                            put("ok", true)
                            put("character", owner.name)
                            put("conversation_id", conv.id.toString())
                            put("message_id", targetMsgId.toString())
                            put("new_chars", newText.length)
                        }.asTextPart()
                    }

                    "delete_message" -> {
                        val (owner, conv) = resolveScopedConversation(args.reqStr("conversation_id"))
                        val targetMsgId = runCatching { Uuid.parse(args.reqStr("message_id").trim()) }.getOrNull()
                            ?: error("Invalid message_id")

                        var removedNodeId: Uuid? = null
                        var found = false
                        val updatedNodes = conv.messageNodes.mapNotNull { node ->
                            val idx = node.messages.indexOfFirst { it.id == targetMsgId }
                            if (idx < 0) {
                                node
                            } else {
                                found = true
                                val remaining = node.messages.filter { it.id != targetMsgId }
                                if (remaining.isEmpty()) {
                                    removedNodeId = node.id
                                    null
                                } else {
                                    val nextIndex = if (idx < node.selectIndex) node.selectIndex - 1 else node.selectIndex
                                    node.copy(
                                        messages = remaining,
                                        selectIndex = nextIndex.coerceIn(remaining.indices),
                                    )
                                }
                            }
                        }
                        if (!found) error("Message '$targetMsgId' not found in conversation '${conv.id}'")
                        conversationRepository.updateConversation(
                            conv.copy(messageNodes = updatedNodes, updateAt = Instant.now())
                        )
                        removedNodeId?.let { nodeId ->
                            runCatching { conversationRepository.deleteNodeFavorites(conv.id, listOf(nodeId)) }
                        }

                        buildJsonObject {
                            put("ok", true)
                            put("character", owner.name)
                            put("conversation_id", conv.id.toString())
                            put("deleted_message_id", targetMsgId.toString())
                            put("removed_node", removedNodeId != null)
                        }.asTextPart()
                    }

                    "create_continuation" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val title = args.reqStr("title").trim().ifBlank { "新章节" }
                        val recap = args.optStr("recap_user_note")?.trim().orEmpty()
                        val opening = args.optStr("opening_scene")?.trim().orEmpty()
                        if (recap.isEmpty() && opening.isEmpty()) {
                            error("Provide at least one of recap_user_note or opening_scene")
                        }
                        val nodes = buildList {
                            if (recap.isNotEmpty()) add(UIMessage.user(recap).toMessageNode())
                            if (opening.isNotEmpty()) add(UIMessage.assistant(opening).toMessageNode())
                        }
                        val newConv = Conversation(
                            id = Uuid.random(),
                            assistantId = target.id,
                            title = title,
                            messageNodes = nodes,
                            workspaceId = null,
                        )
                        conversationRepository.insertConversation(newConv)
                        buildJsonObject {
                            put("ok", true)
                            put("character", target.name)
                            put("conversation_id", newConv.id.toString())
                            put("title", title)
                            put("message_nodes", nodes.size)
                        }.asTextPart()
                    }

                    "mark_dream_done" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val explicitIds = args.jsonObject.strList("conversation_ids")
                        val targets = if (explicitIds.isNotEmpty()) {
                            explicitIds.mapNotNull { raw ->
                                runCatching { Uuid.parse(raw) }.getOrNull()?.let { conversationRepository.getConversationById(it) }
                            }.filter { it.assistantId == target.id && !it.isWorkspaceChat }
                        } else {
                            conversationRepository.getAllConversationsOfAssistantFull(target.id)
                        }
                        val frozenCutoffs = DreamCutoffRegistry.get(target.memoryId)
                        var markedCount = 0
                        var skippedUnfinishedCount = 0
                        val markedIds = HashSet<Uuid>()
                        targets.forEach { conv ->
                            val frozenCap = frozenCutoffs?.get(conv.id)
                            // 若当前处于冻结水位线的活跃做梦中，且该对话是在做梦开始后才新建的，跳过不误吞
                            if (frozenCutoffs != null && frozenCap == null) {
                                skippedUnfinishedCount++
                                return@forEach
                            }
                            val existingAt = runCatching { consolidationDAO.getConsolidatedAt(conv.id.toString()) }.getOrNull() ?: 0L
                            val pending = pendingMemoryTurns(
                                messages = conv.dialogueMessages(),
                                updatedAt = conv.updateAt.toEpochMilli(),
                                consolidatedAt = existingAt,
                                maxTurns = Int.MAX_VALUE,
                            )
                            val rawCutoff = pending.consolidatedThrough
                            val cutoff = when {
                                rawCutoff != null && frozenCap != null -> minOf(rawCutoff, frozenCap)
                                else -> rawCutoff
                            }
                            if (cutoff != null && cutoff > existingAt) {
                                val ok = runCatching {
                                    consolidationDAO.upsert(MemoryConsolidationEntity(conv.id.toString(), cutoff))
                                }.isSuccess
                                if (ok) {
                                    markedCount++
                                    // 只有真实推进到当下全部完成轮次（没有截留做梦期间新聊内容）时，才清空内存待整理计数
                                    if (frozenCap == null || rawCutoff == null || rawCutoff <= frozenCap) {
                                        markedIds += conv.id
                                    }
                                }
                            } else if (cutoff == null) {
                                val hasUnfinishedTail = conv.updateAt.toEpochMilli() > existingAt && pending.turns.isEmpty()
                                if (hasUnfinishedTail) {
                                    skippedUnfinishedCount++
                                } else {
                                    markedCount++
                                    markedIds += conv.id
                                }
                            } else {
                                markedCount++
                                if (frozenCap == null || rawCutoff == null || rawCutoff <= frozenCap) {
                                    markedIds += conv.id
                                }
                            }
                        }
                        if (markedIds.isNotEmpty()) {
                            onDreamMarkedDone(target.memoryId, markedIds)
                        }
                        buildJsonObject {
                            put("ok", true)
                            put("character", target.name)
                            put("marked_conversations", markedCount)
                            if (skippedUnfinishedCount > 0) {
                                put("skipped_unfinished", skippedUnfinishedCount)
                            }
                        }.asTextPart()
                    }

                    else -> error(
                        "Unknown action '$action' for rp_conversation. Valid: " +
                            "list, search, read, edit_message, delete_message, create_continuation, mark_dream_done"
                    )
                }
            },
        ),

        // ==================== 3. 记忆库总控 ====================
        Tool(
            name = "rp_memory",
            description = "Manage character markdown memory files. Actions: list | read | read_all | write | str_replace | append | rename | delete (rename/delete auto-snapshot).",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putActionEnum("list", "read", "read_all", "write", "str_replace", "append", "rename", "delete")
                        putCharacterParam()
                        put("path", rpStringSchema("read/write/str_replace/append/delete: file path, e.g. /core.md"))
                        putStringArray("paths", "read: batch file paths (max $MAX_RP_READ_PATHS)")
                        put("include_content", rpBoolSchema("read_all: full content (default true) or 200-char preview"))
                        put("content", rpStringSchema("write/append: markdown content or line to append"))
                        put("old_str", rpStringSchema("str_replace: exact text (must occur once)"))
                        put("new_str", rpStringSchema("str_replace: replacement (empty deletes)"))
                        put("if_version", rpStringSchema("write/str_replace/append/delete: \"new\" or current version from read"))
                        put("old_path", rpStringSchema("rename: source path"))
                        put("new_path", rpStringSchema("rename: destination path"))
                        put("overwrite", rpBoolSchema("rename: overwrite existing destination (default false)"))
                    },
                    required = listOf("action"),
                )
            },
            execute = { args ->
                when (val action = args.reqAction()) {
                    "list" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val files = memoryRepository.getFiles(target.memoryId)
                        buildJsonObject {
                            put("character", target.name)
                            put("memory_id", target.memoryId)
                            put("files", buildJsonArray {
                                files.forEach { file ->
                                    add(buildJsonObject {
                                        put("path", file.path)
                                        put("version", file.version)
                                        put("chars", file.content.length)
                                    })
                                }
                            })
                        }.asTextPart()
                    }

                    "read" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val fromPaths = args.jsonObject.strList("paths")
                        val fromPath = when (val p = args.jsonObject["path"]) {
                            is JsonArray -> p.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
                            is JsonPrimitive -> listOfNotNull(p.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() })
                            else -> emptyList()
                        }
                        val paths = (fromPaths + fromPath).distinct().take(MAX_RP_READ_PATHS)
                        if (paths.isEmpty()) error("path or paths is required")

                        val found = paths.associateWith { memoryRepository.getFile(target.memoryId, it) }
                        buildJsonObject {
                            put("character", target.name)
                            put("files", buildJsonArray {
                                found.values.filterNotNull().forEach { f ->
                                    add(buildJsonObject {
                                        put("path", f.path)
                                        put("version", f.version)
                                        put("content", f.content)
                                    })
                                }
                            })
                            val missing = found.filterValues { it == null }.keys
                            if (missing.isNotEmpty()) {
                                put("not_found", buildJsonArray { missing.forEach { add(it) } })
                            }
                        }.asTextPart()
                    }

                    "read_all" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val includeContent = args.optBool("include_content") ?: true
                        val files = memoryRepository.getFiles(target.memoryId)
                        buildJsonObject {
                            put("character", target.name)
                            put("memory_id", target.memoryId)
                            put("file_count", files.size)
                            put("total_chars", files.sumOf { it.content.length })
                            put("files", buildJsonArray {
                                files.forEach { f ->
                                    add(buildJsonObject {
                                        put("path", f.path)
                                        put("version", f.version)
                                        put("chars", f.content.length)
                                        if (includeContent) {
                                            put("content", f.content)
                                        } else {
                                            put("preview", f.content.take(200).replace("\n", " "))
                                        }
                                    })
                                }
                            })
                        }.asTextPart()
                    }

                    "write" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val path = args.reqStr("path")
                        val content = args.reqStr("content")
                        val ifVersion = args.reqStr("if_version")
                        val result = memoryRepository.writeFile(target.memoryId, path, content, ifVersion)
                        formatRpMemoryWriteResult(target.name, path, result)
                    }

                    "str_replace" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val path = args.reqStr("path")
                        val result = memoryRepository.replaceInFile(
                            assistantId = target.memoryId,
                            path = path,
                            oldStr = args.reqStr("old_str"),
                            newStr = args.reqStr("new_str"),
                            ifVersion = args.reqStr("if_version"),
                        )
                        formatRpMemoryWriteResult(target.name, path, result)
                    }

                    "append" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val path = args.reqStr("path")
                        val content = args.reqStr("content")
                        if (content.isBlank()) error("content must not be blank")
                        val result = memoryRepository.appendToFile(target.memoryId, path, content, args.reqStr("if_version"))
                        formatRpMemoryWriteResult(target.name, path, result)
                    }

                    "rename" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val oldPath = args.reqStr("old_path")
                        val newPath = args.reqStr("new_path")
                        val overwrite = args.optBool("overwrite") ?: false
                        val src = memoryRepository.getFile(target.memoryId, oldPath)
                            ?: error("Source memory file '$oldPath' not found")
                        val dstExisting = memoryRepository.getFile(target.memoryId, newPath)
                        if (dstExisting != null && !overwrite && dstExisting.path != src.path) {
                            error("Destination '$newPath' already exists (pass overwrite=true to replace)")
                        }
                        val snapshotId = autoSnapshot(target, "rp_memory.rename: ${src.path} -> $newPath")
                        val writeRes = memoryRepository.writeFile(
                            assistantId = target.memoryId,
                            path = newPath,
                            content = src.content,
                            ifVersion = if (dstExisting != null || overwrite) null else MemoryRepository.NEW_FILE_VERSION,
                        )
                        if (writeRes !is MemoryWriteResult.Success) {
                            formatRpMemoryWriteResult(target.name, newPath, writeRes)
                        } else {
                            val finalPath = writeRes.file?.path ?: newPath
                            if (src.path != finalPath) {
                                memoryRepository.deleteFile(target.memoryId, src.path, ifVersion = null)
                            }
                            buildJsonObject {
                                put("ok", true)
                                put("character", target.name)
                                put("old_path", src.path)
                                put("new_path", finalPath)
                                writeRes.file?.version?.let { put("version", it) }
                                put("snapshot_id", snapshotId)
                            }.asTextPart()
                        }
                    }

                    "delete" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val path = args.reqStr("path")
                        val ifVersion = args.reqStr("if_version")
                        val snapshotId = autoSnapshot(target, "rp_memory.delete: $path")
                        val result = memoryRepository.deleteFile(target.memoryId, path, ifVersion)
                        formatRpMemoryWriteResult(target.name, path, result, snapshotId = snapshotId)
                    }

                    else -> error(
                        "Unknown action '$action' for rp_memory. Valid: " +
                            "list, read, read_all, write, str_replace, append, rename, delete"
                    )
                }
            },
        ),

        // ==================== 4. 时序关系图谱总控 ====================
        Tool(
            name = "rp_graph",
            description = "Manage character temporal relationship graph. Actions: recall | dump | upsert | delete_node | delete_edge | merge_nodes (deletes/merge auto-snapshot).",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putActionEnum("recall", "dump", "upsert", "delete_node", "delete_edge", "merge_nodes")
                        putCharacterParam()
                        put("entity", rpStringSchema("recall: entity name, alias, or keyword"))
                        put("mode", buildJsonObject {
                            put("type", "string")
                            put("enum", buildJsonArray {
                                add("network")
                                add("timeline")
                                add("neighbors")
                                add("search")
                            })
                            put("description", "recall: query mode (default network)")
                        })
                        put("depth", rpIntSchema("recall: traversal depth 1-3 (default 3)"))
                        put("limit", rpIntSchema("recall: max results 1-30 (default 12)"))
                        put("include_historical", rpBoolSchema("dump: include superseded edges (default true)"))
                        put("entities", buildJsonObject {
                            put("type", "array")
                            put("description", "upsert: nodes [{name, type?, aliases?, summary?}]")
                            put("items", buildJsonObject {
                                put("type", "object")
                                put("properties", buildJsonObject {
                                    put("name", rpStringSchema("Canonical name"))
                                    put("type", rpStringSchema("character|location|faction|item|vow|event|concept"))
                                    putStringArray("aliases", "Aliases")
                                    put("summary", rpStringSchema("Brief note"))
                                })
                                put("required", buildJsonArray { add("name") })
                            })
                        })
                        put("edges", buildJsonObject {
                            put("type", "array")
                            put("description", "upsert: edges [{from, to, relation, from_type?, to_type?, excerpt?, supersede_edge_ids?, replace_relation_types?}]")
                            put("items", buildJsonObject {
                                put("type", "object")
                                put("properties", buildJsonObject {
                                    put("from", rpStringSchema("Source entity"))
                                    put("to", rpStringSchema("Target entity"))
                                    put("relation", rpStringSchema("Relation label"))
                                    put("from_type", rpStringSchema("Optional source type"))
                                    put("to_type", rpStringSchema("Optional target type"))
                                    put("excerpt", rpStringSchema("Evidence snippet"))
                                    putStringArray("supersede_edge_ids", "Edge IDs to supersede")
                                    putStringArray("replace_relation_types", "Relation types to replace")
                                })
                                put("required", buildJsonArray {
                                    add("from")
                                    add("to")
                                    add("relation")
                                })
                            })
                        })
                        putStringArray("supersede_edge_ids", "upsert: top-level edge IDs to supersede")
                        put("node", rpStringSchema("delete_node: node ID, name, or alias"))
                        put("edge_id", rpStringSchema("delete_edge: edge UUID"))
                        put("source", rpStringSchema("merge_nodes: duplicate node (removed)"))
                        put("target", rpStringSchema("merge_nodes: canonical node (kept)"))
                    },
                    required = listOf("action"),
                )
            },
            execute = { args ->
                when (val action = args.reqAction()) {
                    "recall" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val entityQuery = args.reqStr("entity").trim()
                        if (entityQuery.isEmpty()) error("entity is required")
                        val mode = GraphRecallMode.fromWire(args.optStr("mode"))
                        val depth = (args.optInt("depth") ?: 3).coerceIn(1, 3)
                        val limit = (args.optInt("limit") ?: 12).coerceIn(1, 30)
                        val result = memoryGraphRepository.recallRelations(
                            assistantId = target.memoryId,
                            entityQuery = entityQuery,
                            mode = mode,
                            typeFilter = null,
                            depth = depth,
                            limit = limit,
                        )
                        buildJsonObject {
                            put("character", target.name)
                            put("query", entityQuery)
                            put("mode", mode.name.lowercase())
                            put("matched_nodes", buildJsonArray {
                                result.matchedNodes.forEach { n ->
                                    add(buildJsonObject {
                                        put("id", n.id)
                                        put("name", n.name)
                                        put("type", n.type.wireName)
                                        put("aliases", buildJsonArray { n.aliases.forEach { add(it) } })
                                        put("summary", n.summary)
                                    })
                                }
                            })
                            put("edges", buildJsonArray {
                                result.edges.forEach { e ->
                                    add(buildJsonObject {
                                        put("id", e.id)
                                        put("from", result.snapshot.nodeMap[e.fromId]?.name ?: e.fromId)
                                        put("to", result.snapshot.nodeMap[e.toId]?.name ?: e.toId)
                                        put("relation", e.relation)
                                        put("is_current", e.isCurrent)
                                        put("excerpt", e.excerpt)
                                    })
                                }
                            })
                        }.asTextPart()
                    }

                    "dump" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val includeHistorical = args.optBool("include_historical") ?: true
                        val snapshot = memoryGraphRepository.getSnapshot(target.memoryId)
                        val nodeById = snapshot.nodeMap
                        val edges = if (includeHistorical) snapshot.edges else snapshot.currentEdges()
                        buildJsonObject {
                            put("character", target.name)
                            put("memory_id", target.memoryId)
                            put("node_count", snapshot.nodes.size)
                            put("edge_count", edges.size)
                            put("nodes", buildJsonArray {
                                snapshot.nodes.forEach { n ->
                                    add(buildJsonObject {
                                        put("id", n.id)
                                        put("name", n.name)
                                        put("type", n.type.wireName)
                                        put("aliases", buildJsonArray { n.aliases.forEach { add(it) } })
                                        put("summary", n.summary)
                                        put("summary_locked", n.summaryLocked)
                                    })
                                }
                            })
                            put("edges", buildJsonArray {
                                edges.forEach { e ->
                                    add(buildJsonObject {
                                        put("id", e.id)
                                        put("from_id", e.fromId)
                                        put("from", nodeById[e.fromId]?.name ?: e.fromId)
                                        put("to_id", e.toId)
                                        put("to", nodeById[e.toId]?.name ?: e.toId)
                                        put("relation", e.relation)
                                        put("is_current", e.isCurrent)
                                        put("excerpt", e.excerpt)
                                        put("valid_from", e.validFrom)
                                        e.validTo?.let { put("valid_to", it) }
                                    })
                                }
                            })
                        }.asTextPart()
                    }

                    "upsert" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val rawEntities = (args.jsonObject["entities"] as? JsonArray).orEmpty()
                        val rawEdges = (args.jsonObject["edges"] as? JsonArray).orEmpty()
                        val topSupersede = args.jsonObject.strList("supersede_edge_ids")

                        val entities = rawEntities.mapNotNull { el ->
                            val obj = el as? JsonObject ?: return@mapNotNull null
                            val name = obj.optStr("name")?.trim().orEmpty()
                            if (name.isEmpty()) return@mapNotNull null
                            GraphEntityInput(
                                name = name,
                                type = obj.optStr("type")?.let { GraphNodeType.fromWire(it) } ?: GraphNodeType.CHARACTER,
                                aliases = obj.strList("aliases"),
                                summary = obj.optStr("summary").orEmpty(),
                            )
                        }
                        val edges = rawEdges.mapNotNull { el ->
                            val obj = el as? JsonObject ?: return@mapNotNull null
                            val from = obj.optStr("from")?.trim().orEmpty()
                            val to = obj.optStr("to")?.trim().orEmpty()
                            val relation = obj.optStr("relation")?.trim().orEmpty()
                            if (from.isEmpty() || to.isEmpty() || relation.isEmpty()) return@mapNotNull null
                            GraphEdgeInput(
                                fromName = from,
                                toName = to,
                                relation = relation,
                                fromType = obj.optStr("from_type")?.let { GraphNodeType.fromWire(it) },
                                toType = obj.optStr("to_type")?.let { GraphNodeType.fromWire(it) },
                                excerpt = obj.optStr("excerpt").orEmpty(),
                                supersedeEdgeIds = obj.strList("supersede_edge_ids"),
                                replaceRelationTypes = obj.strList("replace_relation_types"),
                            )
                        }

                        val result = memoryGraphRepository.upsertGraph(
                            assistantId = target.memoryId,
                            entities = entities,
                            edges = edges,
                            sourceConversationId = sourceConversationId,
                            supersedeEdgeIds = topSupersede,
                        )
                        buildJsonObject {
                            put("character", target.name)
                            put("ok", true)
                            put("created_nodes", result.nodesCreated)
                            put("updated_nodes", result.nodesUpdated)
                            put("created_edges", result.edgesCreated)
                            put("updated_edges", result.edgesUpdated)
                            put("superseded_edges", result.edgesSuperseded)
                        }.asTextPart()
                    }

                    "delete_node" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val nodeQuery = args.reqStr("node")
                        val snapshotId = autoSnapshot(target, "rp_graph.delete_node: $nodeQuery")
                        val deleted = memoryGraphRepository.deleteNode(target.memoryId, nodeQuery)
                        buildJsonObject {
                            put("ok", deleted)
                            put("character", target.name)
                            put("node", nodeQuery)
                            put("snapshot_id", snapshotId)
                            if (!deleted) put("error", "Node not found")
                        }.asTextPart()
                    }

                    "delete_edge" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val edgeId = args.reqStr("edge_id")
                        val snapshotId = autoSnapshot(target, "rp_graph.delete_edge: $edgeId")
                        val deleted = memoryGraphRepository.deleteEdge(target.memoryId, edgeId)
                        buildJsonObject {
                            put("ok", deleted)
                            put("character", target.name)
                            put("edge_id", edgeId)
                            put("snapshot_id", snapshotId)
                            if (!deleted) put("error", "Edge not found")
                        }.asTextPart()
                    }

                    "merge_nodes" -> {
                        val targetChar = resolveCharacter(args.optStr("character"))
                        val source = args.reqStr("source")
                        val targetNode = args.reqStr("target")
                        val snapshotId = autoSnapshot(targetChar, "rp_graph.merge_nodes: $source -> $targetNode")
                        val merged = memoryGraphRepository.mergeNodes(targetChar.memoryId, source, targetNode)
                        buildJsonObject {
                            put("ok", merged)
                            put("character", targetChar.name)
                            put("source", source)
                            put("target", targetNode)
                            put("snapshot_id", snapshotId)
                            if (!merged) put("error", "Merge failed: source or target not found, or both refer to the same node")
                        }.asTextPart()
                    }

                    else -> error(
                        "Unknown action '$action' for rp_graph. Valid: " +
                            "recall, dump, upsert, delete_node, delete_edge, merge_nodes"
                    )
                }
            },
        ),

        // ==================== 5. 世界书总控 ====================
        Tool(
            name = "rp_lorebook",
            description = "Manage lorebooks and entries in SettingsStore. Actions: list | upsert_entry | delete_entry | delete | bind (deletes auto-snapshot).",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putActionEnum("list", "upsert_entry", "delete_entry", "delete", "bind")
                        putCharacterParam()
                        put("include_content", rpBoolSchema("list: include full entry text (default false)"))
                        put("lorebook", rpStringSchema("upsert_entry/delete_entry/delete/bind: name or UUID (auto-created on upsert_entry)"))
                        put("entry_name", rpStringSchema("upsert_entry: entry title (matched by name)"))
                        put("entry", rpStringSchema("delete_entry: entry UUID or exact name"))
                        put("content", rpStringSchema("upsert_entry: lore content"))
                        putStringArray("keywords", "upsert_entry: primary trigger keywords")
                        putStringArray("secondary_keys", "upsert_entry: secondary keys ([] clears, omit keeps)")
                        put("selective", rpBoolSchema("upsert_entry: enable secondary key filtering"))
                        put("constant_active", rpBoolSchema("upsert_entry: always active"))
                        put("priority", rpIntSchema("upsert_entry: priority (default 10)"))
                        put("enabled", rpBoolSchema("upsert_entry/bind: enabled flag"))
                        putStringArray("bind_characters", "upsert_entry: characters to bind")
                        putStringArray("characters", "bind: character names or assistant_ids")
                        put("mode", buildJsonObject {
                            put("type", "string")
                            put("enum", buildJsonArray {
                                add("replace")
                                add("add")
                                add("remove")
                            })
                            put("description", "bind: mode (default replace)")
                        })
                    },
                    required = listOf("action"),
                )
            },
            execute = { args ->
                when (val action = args.reqAction()) {
                    "list" -> {
                        val latest = settingsStore.awaitLoaded()
                        val includeContent = args.optBool("include_content") ?: false
                        val filterChar = args.optStr("character")?.takeIf { it.isNotBlank() }?.let { resolveCharacter(it) }
                        val books = if (filterChar != null) {
                            val liveChar = latest.assistants.firstOrNull { it.id == filterChar.id } ?: filterChar
                            latest.lorebooks.filter { it.id in liveChar.lorebookIds }
                        } else {
                            latest.lorebooks
                        }
                        buildJsonObject {
                            filterChar?.let { put("character", it.name) }
                            put("lorebooks", buildJsonArray {
                                books.forEach { lb ->
                                    val boundChars = latest.assistants
                                        .filter { lb.id in it.lorebookIds }
                                        .map { it.name.ifBlank { it.id.toString() } }
                                    add(buildJsonObject {
                                        put("id", lb.id.toString())
                                        put("name", lb.name)
                                        put("description", lb.description)
                                        put("enabled", lb.enabled)
                                        put("bound_characters", buildJsonArray { boundChars.forEach { add(it) } })
                                        put("entries", buildJsonArray {
                                            lb.entries.forEach { e ->
                                                add(buildJsonObject {
                                                    put("id", e.id.toString())
                                                    put("name", e.name)
                                                    put("enabled", e.enabled)
                                                    put("priority", e.priority)
                                                    put("constant_active", e.constantActive)
                                                    put("selective", e.selective)
                                                    put("keywords", buildJsonArray { e.keywords.forEach { add(it) } })
                                                    put("secondary_keys", buildJsonArray { e.secondaryKeys.forEach { add(it) } })
                                                    if (includeContent) put("content", e.content)
                                                })
                                            }
                                        })
                                    })
                                }
                            })
                        }.asTextPart()
                    }

                    "upsert_entry" -> {
                        val lbQuery = args.reqStr("lorebook").trim()
                        val entryName = args.reqStr("entry_name").trim()
                        val content = args.reqStr("content")
                        val hasKeywords = args.jsonObject["keywords"] is JsonArray
                        val keywords = args.jsonObject.strList("keywords")
                        val hasSecondaryKeys = args.jsonObject["secondary_keys"] is JsonArray
                        val secondaryKeys = args.jsonObject.strList("secondary_keys")
                        val selectiveArg = args.optBool("selective")
                        val constantActiveArg = args.optBool("constant_active")
                        val priorityArg = args.optInt("priority")
                        val enabledArg = args.optBool("enabled")
                        val bindCharIds = args.jsonObject.strList("bind_characters").map { resolveCharacter(it).id }.toSet()

                        var targetBookId: Uuid? = null
                        var createdBook = false
                        var createdEntry = false
                        settingsStore.update { latest ->
                            val existingBook = latest.lorebooks.firstOrNull {
                                it.id.toString().equals(lbQuery, ignoreCase = true) ||
                                    it.name.trim().equals(lbQuery, ignoreCase = true)
                            }
                            val updatedBook = if (existingBook == null) {
                                createdBook = true
                                createdEntry = true
                                val newEntry = PromptInjection.RegexInjection(
                                    name = entryName,
                                    enabled = enabledArg ?: true,
                                    priority = priorityArg ?: 10,
                                    content = content,
                                    keywords = keywords,
                                    secondaryKeys = secondaryKeys,
                                    selective = selectiveArg ?: secondaryKeys.isNotEmpty(),
                                    constantActive = constantActiveArg ?: false,
                                )
                                Lorebook(
                                    name = lbQuery,
                                    enabled = true,
                                    entries = listOf(newEntry),
                                )
                            } else {
                                val idx = existingBook.entries.indexOfFirst {
                                    it.name.trim().equals(entryName, ignoreCase = true)
                                }
                                val nextEntries = if (idx >= 0) {
                                    existingBook.entries.toMutableList().also { list ->
                                        val prev = list[idx]
                                        val nextSecondaryKeys = if (hasSecondaryKeys) secondaryKeys else prev.secondaryKeys
                                        val nextSelective = when {
                                            selectiveArg != null -> selectiveArg
                                            hasSecondaryKeys -> secondaryKeys.isNotEmpty()
                                            else -> prev.selective
                                        }
                                        list[idx] = prev.copy(
                                            name = entryName,
                                            enabled = enabledArg ?: prev.enabled,
                                            priority = priorityArg ?: prev.priority,
                                            content = content,
                                            keywords = if (hasKeywords) keywords else prev.keywords,
                                            secondaryKeys = nextSecondaryKeys,
                                            selective = nextSelective,
                                            constantActive = constantActiveArg ?: prev.constantActive,
                                        )
                                    }
                                } else {
                                    createdEntry = true
                                    existingBook.entries + PromptInjection.RegexInjection(
                                        name = entryName,
                                        enabled = enabledArg ?: true,
                                        priority = priorityArg ?: 10,
                                        content = content,
                                        keywords = keywords,
                                        secondaryKeys = secondaryKeys,
                                        selective = selectiveArg ?: secondaryKeys.isNotEmpty(),
                                        constantActive = constantActiveArg ?: false,
                                    )
                                }
                                existingBook.copy(entries = nextEntries)
                            }
                            targetBookId = updatedBook.id
                            val nextBooks = if (existingBook == null) {
                                latest.lorebooks + updatedBook
                            } else {
                                latest.lorebooks.map { if (it.id == updatedBook.id) updatedBook else it }
                            }
                            val nextAssistants = if (bindCharIds.isEmpty()) {
                                latest.assistants
                            } else {
                                latest.assistants.map { a ->
                                    if (a.id in bindCharIds) a.copy(lorebookIds = a.lorebookIds + updatedBook.id) else a
                                }
                            }
                            latest.copy(lorebooks = nextBooks, assistants = nextAssistants)
                        }

                        buildJsonObject {
                            put("ok", true)
                            put("lorebook_id", targetBookId.toString())
                            put("lorebook_name", lbQuery)
                            put("entry_name", entryName)
                            put("created_lorebook", createdBook)
                            put("created_entry", createdEntry)
                            put("bound_characters", bindCharIds.size)
                        }.asTextPart()
                    }

                    "delete_entry" -> {
                        val lbQuery = args.reqStr("lorebook").trim()
                        val entryQuery = args.reqStr("entry").trim()
                        val latest = settingsStore.awaitLoaded()
                        val existingBook = latest.lorebooks.firstOrNull {
                            it.id.toString().equals(lbQuery, ignoreCase = true) ||
                                it.name.trim().equals(lbQuery, ignoreCase = true)
                        } ?: error("Lorebook '$lbQuery' not found")
                        val entryToDelete = existingBook.entries.firstOrNull {
                            it.id.toString().equals(entryQuery, ignoreCase = true) ||
                                it.name.trim().equals(entryQuery, ignoreCase = true)
                        } ?: error("Entry '$entryQuery' not found in lorebook '${existingBook.name}'")

                        val snapshotId = autoSnapshotForLorebook(
                            existingBook.id,
                            "rp_lorebook.delete_entry: ${existingBook.name}/${entryToDelete.name}",
                        )
                        settingsStore.update { curr ->
                            curr.copy(
                                lorebooks = curr.lorebooks.map { lb ->
                                    if (lb.id == existingBook.id) {
                                        lb.copy(entries = lb.entries.filterNot { it.id == entryToDelete.id })
                                    } else lb
                                }
                            )
                        }

                        buildJsonObject {
                            put("ok", true)
                            put("lorebook_id", existingBook.id.toString())
                            put("lorebook_name", existingBook.name)
                            put("deleted_entry_id", entryToDelete.id.toString())
                            put("deleted_entry_name", entryToDelete.name)
                            snapshotId?.let { put("snapshot_id", it) }
                        }.asTextPart()
                    }

                    "delete" -> {
                        val lbQuery = args.reqStr("lorebook").trim()
                        val latest = settingsStore.awaitLoaded()
                        val existingBook = latest.lorebooks.firstOrNull {
                            it.id.toString().equals(lbQuery, ignoreCase = true) ||
                                it.name.trim().equals(lbQuery, ignoreCase = true)
                        } ?: error("Lorebook '$lbQuery' not found")

                        val snapshotId = autoSnapshotForLorebook(existingBook.id, "rp_lorebook.delete: ${existingBook.name}")
                        settingsStore.update { curr ->
                            curr.copy(
                                lorebooks = curr.lorebooks.filterNot { it.id == existingBook.id },
                                assistants = curr.assistants.map { a ->
                                    if (existingBook.id in a.lorebookIds) {
                                        a.copy(lorebookIds = a.lorebookIds - existingBook.id)
                                    } else a
                                },
                            )
                        }

                        buildJsonObject {
                            put("ok", true)
                            put("deleted_lorebook_id", existingBook.id.toString())
                            put("deleted_lorebook_name", existingBook.name)
                            snapshotId?.let { put("snapshot_id", it) }
                        }.asTextPart()
                    }

                    "bind" -> {
                        val lbQuery = args.reqStr("lorebook").trim()
                        val hasChars = args.jsonObject["characters"] is JsonArray
                        val charQueries = args.jsonObject.strList("characters")
                        val mode = args.optStr("mode")?.trim()?.lowercase() ?: "replace"
                        val enabledArg = args.optBool("enabled")

                        val targetIds = if (hasChars) charQueries.map { resolveCharacter(it).id }.toSet() else emptySet()
                        val (latest, available) = liveScope()
                        val scopedIds = available.mapTo(HashSet()) { it.id }
                        val existingBook = latest.lorebooks.firstOrNull {
                            it.id.toString().equals(lbQuery, ignoreCase = true) ||
                                it.name.trim().equals(lbQuery, ignoreCase = true)
                        } ?: error("Lorebook '$lbQuery' not found")

                        var finalBoundNames = emptyList<String>()
                        settingsStore.update { curr ->
                            val nextBooks = if (enabledArg != null) {
                                curr.lorebooks.map { lb ->
                                    if (lb.id == existingBook.id) lb.copy(enabled = enabledArg) else lb
                                }
                            } else curr.lorebooks

                            val nextAssistants = if (!hasChars) {
                                curr.assistants
                            } else {
                                curr.assistants.map { a ->
                                    if (a.id !in scopedIds) {
                                        a
                                    } else {
                                        when (mode) {
                                            "add" -> if (a.id in targetIds) a.copy(lorebookIds = a.lorebookIds + existingBook.id) else a
                                            "remove" -> if (a.id in targetIds) a.copy(lorebookIds = a.lorebookIds - existingBook.id) else a
                                            else -> if (a.id in targetIds) a.copy(lorebookIds = a.lorebookIds + existingBook.id)
                                            else a.copy(lorebookIds = a.lorebookIds - existingBook.id)
                                        }
                                    }
                                }
                            }
                            finalBoundNames = nextAssistants
                                .filter { existingBook.id in it.lorebookIds }
                                .map { it.name.ifBlank { it.id.toString() } }
                            curr.copy(lorebooks = nextBooks, assistants = nextAssistants)
                        }

                        buildJsonObject {
                            put("ok", true)
                            put("lorebook_id", existingBook.id.toString())
                            put("lorebook_name", existingBook.name)
                            put("enabled", enabledArg ?: existingBook.enabled)
                            put("mode", mode)
                            put("bound_characters", buildJsonArray { finalBoundNames.forEach { add(it) } })
                        }.asTextPart()
                    }

                    else -> error(
                        "Unknown action '$action' for rp_lorebook. Valid: " +
                            "list, upsert_entry, delete_entry, delete, bind"
                    )
                }
            },
        ),

        // ==================== 6. 玩家人设总控 ====================
        Tool(
            name = "rp_persona",
            description = "Manage user personas in SettingsStore. Actions: list | upsert | delete.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putActionEnum("list", "upsert", "delete")
                        put("id", rpStringSchema("upsert: existing persona UUID"))
                        put("persona", rpStringSchema("delete: persona UUID or exact name"))
                        put("name", rpStringSchema("upsert: persona name (required)"))
                        put("title", rpStringSchema("upsert: label/title"))
                        put("description", rpStringSchema("upsert: prompt description"))
                        put("position", buildJsonObject {
                            put("type", "string")
                            put("enum", buildJsonArray { PersonaInjectionPosition.entries.forEach { add(it.name) } })
                            put("description", "upsert: injection position (default IN_PROMPT)")
                        })
                        put("depth", rpIntSchema("upsert: AT_DEPTH depth (default 2)"))
                        put("role", buildJsonObject {
                            put("type", "string")
                            put("enum", buildJsonArray {
                                add("SYSTEM")
                                add("USER")
                                add("ASSISTANT")
                            })
                            put("description", "upsert: role (default SYSTEM)")
                        })
                        put("enabled", rpBoolSchema("upsert: enabled (default true)"))
                        putStringArray("locked_characters", "upsert: restrict to chars ([] unlocks all)")
                        put("set_active", rpBoolSchema("upsert: set as globally active persona"))
                    },
                    required = listOf("action"),
                )
            },
            execute = { args ->
                when (val action = args.reqAction()) {
                    "list" -> {
                        val latest = settingsStore.awaitLoaded()
                        buildJsonObject {
                            put("active_persona_id", latest.activePersonaId?.toString() ?: "")
                            put("personas", buildJsonArray {
                                latest.personas.forEach { p ->
                                    add(buildJsonObject {
                                        put("id", p.id.toString())
                                        put("name", p.name)
                                        put("title", p.title)
                                        put("description", p.description)
                                        put("position", p.position.name)
                                        put("depth", p.depth)
                                        put("role", p.role.name)
                                        put("enabled", p.enabled)
                                        put("locked_character_ids", buildJsonArray {
                                            p.lockedCharacterIds.forEach { add(it.toString()) }
                                        })
                                    })
                                }
                            })
                        }.asTextPart()
                    }

                    "upsert" -> {
                        val obj = args.jsonObject
                        val idArg = obj.optStr("id")?.trim()?.takeIf { it.isNotEmpty() }
                        val name = obj.reqStr("name").trim()
                        if (name.isEmpty()) error("name is required")
                        val titleArg = obj.optStr("title")
                        val descArg = obj.optStr("description")
                        val posArg = obj.optStr("position")?.let { raw ->
                            PersonaInjectionPosition.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
                                ?: error("Invalid position '$raw'")
                        }
                        val depthArg = obj.optInt("depth")
                        val roleArg = obj.optStr("role")?.let { raw ->
                            runCatching { MessageRole.valueOf(raw.trim().uppercase()) }.getOrNull()
                                ?: error("Invalid role '$raw'")
                        }
                        val enabledArg = obj.optBool("enabled")
                        val hasLockedChars = obj["locked_characters"] is JsonArray
                        val lockedCharIds = if (hasLockedChars) {
                            obj.strList("locked_characters").map { resolveCharacter(it).id }
                        } else null
                        val setActive = obj.optBool("set_active") ?: false

                        var savedPersona: Persona? = null
                        var created = false
                        settingsStore.update { latest ->
                            val existing = if (idArg != null) {
                                latest.personas.firstOrNull { it.id.toString().equals(idArg, ignoreCase = true) }
                            } else {
                                latest.personas.firstOrNull { it.name.trim().equals(name, ignoreCase = true) }
                            }
                            val target = if (existing == null) {
                                created = true
                                Persona(
                                    name = name,
                                    title = titleArg.orEmpty(),
                                    description = descArg.orEmpty(),
                                    position = posArg ?: PersonaInjectionPosition.IN_PROMPT,
                                    depth = depthArg ?: 2,
                                    role = roleArg ?: MessageRole.SYSTEM,
                                    enabled = enabledArg ?: true,
                                    lockedCharacterIds = lockedCharIds.orEmpty(),
                                )
                            } else {
                                existing.copy(
                                    name = name,
                                    title = titleArg ?: existing.title,
                                    description = descArg ?: existing.description,
                                    position = posArg ?: existing.position,
                                    depth = depthArg ?: existing.depth,
                                    role = roleArg ?: existing.role,
                                    enabled = enabledArg ?: existing.enabled,
                                    lockedCharacterIds = lockedCharIds ?: existing.lockedCharacterIds,
                                )
                            }
                            savedPersona = target
                            val nextPersonas = if (existing == null) {
                                latest.personas + target
                            } else {
                                latest.personas.map { if (it.id == target.id) target else it }
                            }
                            latest.copy(
                                personas = nextPersonas,
                                activePersonaId = if (setActive) target.id else latest.activePersonaId,
                            )
                        }

                        buildJsonObject {
                            put("ok", true)
                            put("created", created)
                            put("id", savedPersona!!.id.toString())
                            put("name", savedPersona!!.name)
                            put("set_active", setActive)
                        }.asTextPart()
                    }

                    "delete" -> {
                        val query = args.reqStr("persona").trim()
                        val latest = settingsStore.awaitLoaded()
                        val target = latest.personas.firstOrNull {
                            it.id.toString().equals(query, ignoreCase = true) ||
                                it.name.trim().equals(query, ignoreCase = true)
                        } ?: error("Persona '$query' not found")

                        settingsStore.update { curr ->
                            curr.copy(
                                personas = curr.personas.filterNot { it.id == target.id },
                                activePersonaId = if (curr.activePersonaId == target.id) null else curr.activePersonaId,
                            )
                        }
                        buildJsonObject {
                            put("ok", true)
                            put("deleted_id", target.id.toString())
                            put("deleted_name", target.name)
                        }.asTextPart()
                    }

                    else -> error("Unknown action '$action' for rp_persona. Valid: list, upsert, delete")
                }
            },
        ),

        // ==================== 7. 回滚快照总控 ====================
        Tool(
            name = "rp_snapshot",
            description = "Manage character rollback snapshots (settings, memories, graph, lorebooks, personas). Actions: create | list | restore.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putActionEnum("create", "list", "restore")
                        putCharacterParam()
                        put("reason", rpStringSchema("create: short reason"))
                        put("snapshot_id", rpStringSchema("restore: snapshot ID"))
                    },
                    required = listOf("action"),
                )
            },
            execute = { args ->
                when (val action = args.reqAction()) {
                    "create" -> {
                        val target = resolveCharacter(args.optStr("character"))
                        val reason = args.optStr("reason")?.takeIf { it.isNotBlank() } ?: "manual"
                        val summary = snapshotManager.createSnapshot(target.id, reason)
                        buildJsonObject {
                            put("ok", true)
                            put("snapshot", summary.toJson())
                        }.asTextPart()
                    }

                    "list" -> {
                        val charFilter = args.optStr("character")?.takeIf { it.isNotBlank() }?.let { resolveCharacter(it) }
                        val snapshots = snapshotManager.listSnapshots(charFilter?.id)
                        buildJsonObject {
                            put("count", snapshots.size)
                            put("snapshots", buildJsonArray { snapshots.forEach { add(it.toJson()) } })
                        }.asTextPart()
                    }

                    "restore" -> {
                        val snapshotId = args.reqStr("snapshot_id")
                        val restored = snapshotManager.restoreSnapshot(snapshotId)
                        buildJsonObject {
                            put("ok", true)
                            put("restored", restored.toJson())
                        }.asTextPart()
                    }

                    else -> error("Unknown action '$action' for rp_snapshot. Valid: create, list, restore")
                }
            },
        ),
    )
}

private fun JsonObject.asTextPart(): List<UIMessagePart> = listOf(UIMessagePart.Text(toString()))

private fun RpSnapshotSummary.toJson(): JsonObject = buildJsonObject {
    put("id", id)
    put("assistant_id", assistantId)
    put("assistant_name", assistantName)
    put("reason", reason)
    put("created_at", createdAt)
    put("memory_file_count", memoryFileCount)
    put("graph_node_count", graphNodeCount)
    put("graph_edge_count", graphEdgeCount)
    put("lorebook_count", lorebookCount)
}

private fun UIMessage.withReplacedText(newText: String): UIMessage {
    val nonTextParts = parts.filter { it !is UIMessagePart.Text }
    return copy(parts = listOf(UIMessagePart.Text(newText)) + nonTextParts)
}

private fun JsonObjectBuilder.putActionEnum(vararg actions: String) {
    put("action", buildJsonObject {
        put("type", "string")
        put("enum", buildJsonArray { actions.forEach { add(it) } })
    })
}

private fun JsonObjectBuilder.putCharacterParam() {
    put("character", rpStringSchema("Character name or assistant_id (optional if single in scope)"))
}

private fun JsonObjectBuilder.putStringArray(key: String, description: String) {
    put(key, buildJsonObject {
        put("type", "array")
        put("items", buildJsonObject { put("type", "string") })
        put("description", description)
    })
}

private fun rpStringSchema(description: String) = buildJsonObject {
    put("type", "string")
    put("description", description)
}

private fun rpBoolSchema(description: String) = buildJsonObject {
    put("type", "boolean")
    put("description", description)
}

private fun rpIntSchema(description: String) = buildJsonObject {
    put("type", "integer")
    put("description", description)
}

private fun rpNumberSchema(description: String) = buildJsonObject {
    put("type", "number")
    put("description", description)
}

private fun formatRpMemoryWriteResult(
    character: String,
    path: String,
    result: MemoryWriteResult,
    snapshotId: String? = null,
): List<UIMessagePart> {
    val payload = when (result) {
        is MemoryWriteResult.Success -> buildJsonObject {
            put("ok", true)
            put("character", character)
            put("path", path)
            result.file?.version?.let { put("version", it) }
            snapshotId?.let { put("snapshot_id", it) }
        }

        is MemoryWriteResult.Conflict -> buildJsonObject {
            put("ok", false)
            put("error", "version_conflict")
            put("character", character)
            put("path", path)
            put("message", "File changed since last read; call rp_memory(action=read) again to get latest version.")
            result.current?.let {
                put("current_version", it.version)
                put("current_content", it.content)
            }
        }

        is MemoryWriteResult.Rejected -> buildJsonObject {
            put("ok", false)
            put("error", "rejected")
            put("character", character)
            put("path", path)
            put("message", result.reason)
        }
    }
    return payload.asTextPart()
}

private fun kotlinx.serialization.json.JsonElement.reqAction(): String =
    reqStr("action").trim().lowercase()

private fun kotlinx.serialization.json.JsonElement.optStr(key: String): String? =
    jsonObject[key]?.jsonPrimitive?.contentOrNull

private fun kotlinx.serialization.json.JsonElement.reqStr(key: String): String =
    optStr(key) ?: error("$key is required")

private fun kotlinx.serialization.json.JsonElement.optInt(key: String): Int? =
    (jsonObject[key] as? JsonPrimitive)?.intOrNull

private fun kotlinx.serialization.json.JsonElement.optFloat(key: String): Float? =
    (jsonObject[key] as? JsonPrimitive)?.floatOrNull

private fun kotlinx.serialization.json.JsonElement.optBool(key: String): Boolean? =
    (jsonObject[key] as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.strList(key: String): List<String> =
    (this[key] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
        .orEmpty()
