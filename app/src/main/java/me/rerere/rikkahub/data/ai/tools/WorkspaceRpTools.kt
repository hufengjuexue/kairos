package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.pendingMemoryTurns
import me.rerere.rikkahub.data.ai.workspace.WorkspaceRpDataExporter
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.dao.MemoryConsolidationDAO
import me.rerere.rikkahub.data.db.entity.MemoryConsolidationEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.GraphNodeType
import me.rerere.rikkahub.data.model.Lorebook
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
import kotlin.uuid.Uuid

private const val MAX_RP_READ_PATHS = 20

/**
 * 工作区/项目后台对话专属的多角色 RP 数据安全桥梁工具：
 * - 读取、检索、统计、清洗放手交给工作区内的 python3 / rg / jq 读 `/workspace/.kairos/rp/`；
 * - 真正需要落盘修改角色记忆库、时序关系图谱或推进做梦水位线时，统一走这里，确保向量索引与图谱一致性不脏库。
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
    sourceConversationId: String,
    onDreamMarkedDone: (memoryId: String, conversationIds: Set<Uuid>) -> Unit = { _, _ -> },
): List<Tool> {
    val scope = exporter.resolveScope(settings, workspaceId)
    val availableAssistants = scope.assistants

    fun resolveCharacter(identifier: String?): Assistant {
        if (availableAssistants.isEmpty()) error("No RP characters available in this workspace")
        val raw = identifier?.trim().orEmpty()
        if (raw.isEmpty()) {
            if (availableAssistants.size == 1) return availableAssistants.first()
            error(
                "Multiple characters available; specify `character` (name or assistant_id): " +
                    availableAssistants.joinToString { "${it.name} (${it.id})" }
            )
        }
        return availableAssistants.firstOrNull { it.id.toString().equals(raw, ignoreCase = true) }
            ?: availableAssistants.firstOrNull { it.memoryId.equals(raw, ignoreCase = true) }
            ?: availableAssistants.firstOrNull { it.name.trim().equals(raw, ignoreCase = true) }
            ?: availableAssistants.firstOrNull { it.name.contains(raw, ignoreCase = true) }
            ?: error(
                "Character '$raw' not found in this workspace. Available: " +
                    availableAssistants.joinToString { "${it.name} (${it.id})" }
            )
    }

    return listOf(
        Tool(
            name = "rp_list_characters",
            description = "List all RP characters accessible in this workspace, including their assistant_id, memory_id, and data counts.",
            parameters = { InputSchema.Obj(properties = buildJsonObject {}) },
            execute = {
                val payload = buildJsonObject {
                    put("scope_mode", if (scope.isBoundSubset) "bound_characters" else "all_characters")
                    put("characters", buildJsonArray {
                        availableAssistants.forEach { assistant ->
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
                            })
                        }
                    })
                }
                listOf(UIMessagePart.Text(payload.toString()))
            },
        ),
        Tool(
            name = "rp_sync_data",
            description = "Refresh the read-only RP data mirror at /workspace/.kairos/rp/ (characters, memories, relationship graphs, full conversation transcripts and dream cursors) for python3/rg/jq analysis.",
            parameters = { InputSchema.Obj(properties = buildJsonObject {}) },
            execute = {
                val latestSettings = settingsStore.awaitLoaded()
                val summary = exporter.sync(workspaceId, latestSettings)
                val payload = buildJsonObject {
                    put("synced_at", summary.syncedAt)
                    put("base_dir", summary.rootfsBaseDir)
                    put("scope_mode", if (summary.isBoundSubset) "bound_characters" else "all_characters")
                    summary.skippedReason?.let { put("skipped", it) }
                    put("characters", buildJsonArray {
                        summary.characters.forEach { c ->
                            add(buildJsonObject {
                                put("name", c.name)
                                put("assistant_id", c.assistantId)
                                put("dir", c.rootfsDir)
                                put("conversations", c.conversationCount)
                                put("updated_conversations", c.updatedConversations)
                                put("memories", c.memoryFileCount)
                                put("graph_nodes", c.graphNodeCount)
                                put("graph_edges", c.graphEdgeCount)
                            })
                        }
                    })
                }
                listOf(UIMessagePart.Text(payload.toString()))
            },
        ),
        Tool(
            name = "rp_memory_list",
            description = "List all memory files of a specified RP character (returns paths, versions, and sizes).",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putCharacterParam()
                    },
                )
            },
            execute = { args ->
                val target = resolveCharacter(args.optStr("character"))
                val files = memoryRepository.getFiles(target.memoryId)
                val payload = buildJsonObject {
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
                }
                listOf(UIMessagePart.Text(payload.toString()))
            },
        ),
        Tool(
            name = "rp_memory_read",
            description = "Read one or more memory files of a specified RP character, returning content and current version (required before writing).",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putCharacterParam()
                        put("path", buildJsonObject {
                            put("type", "array")
                            put("items", buildJsonObject { put("type", "string") })
                            put("maxItems", MAX_RP_READ_PATHS)
                            put("description", "Memory paths to read, e.g. [\"/core.md\", \"/state.md\"]")
                        })
                    },
                    required = listOf("path"),
                )
            },
            execute = { args ->
                val target = resolveCharacter(args.optStr("character"))
                val paths = when (val p = args.jsonObject["path"]) {
                    is JsonArray -> p.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    is JsonPrimitive -> listOfNotNull(p.contentOrNull)
                    else -> emptyList()
                }.take(MAX_RP_READ_PATHS)
                if (paths.isEmpty()) error("path is required")

                val found = paths.associateWith { memoryRepository.getFile(target.memoryId, it) }
                val payload = buildJsonObject {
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
                }
                listOf(UIMessagePart.Text(payload.toString()))
            },
        ),
        Tool(
            name = "rp_memory_write",
            description = "Create or completely overwrite a memory file for a specified RP character. Pass if_version=\"new\" for new files, or the latest version from rp_memory_read.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putCharacterParam()
                        put("path", rpStringSchema("Memory file path, e.g. /core.md or /topics/world.md"))
                        put("content", rpStringSchema("Complete UTF-8 markdown content of the memory file"))
                        put("if_version", rpStringSchema("\"new\" for a new file, or the current version from rp_memory_read"))
                    },
                    required = listOf("path", "content", "if_version"),
                )
            },
            execute = { args ->
                val target = resolveCharacter(args.optStr("character"))
                val path = args.reqStr("path")
                val content = args.reqStr("content")
                val ifVersion = args.reqStr("if_version")
                val result = memoryRepository.writeFile(target.memoryId, path, content, ifVersion)
                formatRpMemoryWriteResult(target.name, path, result)
            },
        ),
        Tool(
            name = "rp_memory_str_replace",
            description = "Replace a single exact occurrence of old_str with new_str in a character's memory file.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putCharacterParam()
                        put("path", rpStringSchema("Memory file path"))
                        put("old_str", rpStringSchema("Exact text to replace (must occur once)"))
                        put("new_str", rpStringSchema("Replacement text (empty to delete)"))
                        put("if_version", rpStringSchema("Current file version from rp_memory_read"))
                    },
                    required = listOf("path", "old_str", "new_str", "if_version"),
                )
            },
            execute = { args ->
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
            },
        ),
        Tool(
            name = "rp_memory_append",
            description = "Append a line to the end of an existing memory file for a specified RP character.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putCharacterParam()
                        put("path", rpStringSchema("Memory file path"))
                        put("content", rpStringSchema("Text line to append"))
                        put("if_version", rpStringSchema("Current file version from rp_memory_read"))
                    },
                    required = listOf("path", "content", "if_version"),
                )
            },
            execute = { args ->
                val target = resolveCharacter(args.optStr("character"))
                val path = args.reqStr("path")
                val content = args.reqStr("content")
                if (content.isBlank()) error("content must not be blank")
                val result = memoryRepository.appendToFile(target.memoryId, path, content, args.reqStr("if_version"))
                formatRpMemoryWriteResult(target.name, path, result)
            },
        ),
        Tool(
            name = "rp_memory_delete",
            description = "Delete a memory file for a specified RP character.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putCharacterParam()
                        put("path", rpStringSchema("Memory file path to delete"))
                        put("if_version", rpStringSchema("Current file version from rp_memory_read"))
                    },
                    required = listOf("path", "if_version"),
                )
            },
            execute = { args ->
                val target = resolveCharacter(args.optStr("character"))
                val path = args.reqStr("path")
                val result = memoryRepository.deleteFile(target.memoryId, path, args.reqStr("if_version"))
                formatRpMemoryWriteResult(target.name, path, result)
            },
        ),
        Tool(
            name = "rp_graph_recall",
            description = "Query the temporal relationship graph of a specified RP character (modes: network, timeline, neighbors, search).",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putCharacterParam()
                        put("entity", rpStringSchema("Entity name, alias, or search keyword"))
                        put("mode", buildJsonObject {
                            put("type", "string")
                            put("enum", buildJsonArray {
                                add("network")
                                add("timeline")
                                add("neighbors")
                                add("search")
                            })
                            put("description", "Query mode (default: network)")
                        })
                        put("depth", buildJsonObject {
                            put("type", "integer")
                            put("description", "Traversal depth 1-3 (default 3)")
                        })
                        put("limit", buildJsonObject {
                            put("type", "integer")
                            put("description", "Max matched nodes/edges 1-30 (default 12)")
                        })
                    },
                    required = listOf("entity"),
                )
            },
            execute = { args ->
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
                val payload = buildJsonObject {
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
                }
                listOf(UIMessagePart.Text(payload.toString()))
            },
        ),
        Tool(
            name = "rp_graph_upsert",
            description = "Insert, update, or supersede entities and temporal relationship edges in a specified RP character's memory graph.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putCharacterParam()
                        put("entities", buildJsonObject {
                            put("type", "array")
                            put("items", buildJsonObject {
                                put("type", "object")
                                put("properties", buildJsonObject {
                                    put("name", rpStringSchema("Canonical entity name"))
                                    put("type", rpStringSchema("character | location | faction | item | vow | event | concept"))
                                    put("aliases", buildJsonObject {
                                        put("type", "array")
                                        put("items", buildJsonObject { put("type", "string") })
                                    })
                                    put("summary", rpStringSchema("Brief canon note"))
                                })
                                put("required", buildJsonArray { add("name") })
                            })
                        })
                        put("edges", buildJsonObject {
                            put("type", "array")
                            put("items", buildJsonObject {
                                put("type", "object")
                                put("properties", buildJsonObject {
                                    put("from", rpStringSchema("Source entity name"))
                                    put("to", rpStringSchema("Target entity name"))
                                    put("relation", rpStringSchema("Concise relation label"))
                                    put("from_type", rpStringSchema("Optional source node type"))
                                    put("to_type", rpStringSchema("Optional target node type"))
                                    put("excerpt", rpStringSchema("Short evidence snippet"))
                                    put("supersede_edge_ids", buildJsonObject {
                                        put("type", "array")
                                        put("items", buildJsonObject { put("type", "string") })
                                    })
                                    put("replace_relation_types", buildJsonObject {
                                        put("type", "array")
                                        put("items", buildJsonObject { put("type", "string") })
                                    })
                                })
                                put("required", buildJsonArray {
                                    add("from")
                                    add("to")
                                    add("relation")
                                })
                            })
                        })
                        put("supersede_edge_ids", buildJsonObject {
                            put("type", "array")
                            put("items", buildJsonObject { put("type", "string") })
                        })
                    },
                )
            },
            execute = { args ->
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
                val payload = buildJsonObject {
                    put("character", target.name)
                    put("ok", true)
                    put("created_nodes", result.nodesCreated)
                    put("updated_nodes", result.nodesUpdated)
                    put("created_edges", result.edgesCreated)
                    put("updated_edges", result.edgesUpdated)
                    put("superseded_edges", result.edgesSuperseded)
                }
                listOf(UIMessagePart.Text(payload.toString()))
            },
        ),
        Tool(
            name = "rp_mark_dream_done",
            description = "Advance the memory consolidation cursor for a character's conversations after you finish organizing their memories in the workshop, preventing duplicate background consolidation.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putCharacterParam()
                        put("conversation_ids", buildJsonObject {
                            put("type", "array")
                            put("items", buildJsonObject { put("type", "string") })
                            put("description", "Optional list of conversation IDs to mark as consolidated. Omit to mark all current conversations of this character.")
                        })
                    },
                )
            },
            execute = { args ->
                val target = resolveCharacter(args.optStr("character"))
                val explicitIds = args.jsonObject.strList("conversation_ids")
                val targets = if (explicitIds.isNotEmpty()) {
                    explicitIds.mapNotNull { raw ->
                        runCatching { Uuid.parse(raw) }.getOrNull()?.let { conversationRepository.getConversationById(it) }
                    }.filter { it.assistantId == target.id && !it.isWorkspaceChat }
                } else {
                    conversationRepository.getAllConversationsOfAssistantFull(target.id)
                }
                var markedCount = 0
                var skippedUnfinishedCount = 0
                val markedIds = HashSet<Uuid>()
                targets.forEach { conv ->
                    val existingAt = runCatching { consolidationDAO.getConsolidatedAt(conv.id.toString()) }.getOrNull() ?: 0L
                    val pending = pendingMemoryTurns(
                        messages = conv.dialogueMessages(),
                        updatedAt = conv.updateAt.toEpochMilli(),
                        consolidatedAt = existingAt,
                        maxTurns = Int.MAX_VALUE,
                    )
                    val cutoff = pending.consolidatedThrough
                    if (cutoff != null && cutoff > existingAt) {
                        val ok = runCatching {
                            consolidationDAO.upsert(MemoryConsolidationEntity(conv.id.toString(), cutoff))
                        }.isSuccess
                        if (ok) {
                            markedCount++
                            markedIds += conv.id
                        }
                    } else if (cutoff == null) {
                        // 不回退 conv.updateAt 跳过未结束轮次；仅在没有未结束尾部更新时视为已整理
                        val hasUnfinishedTail = conv.updateAt.toEpochMilli() > existingAt && pending.turns.isEmpty()
                        if (hasUnfinishedTail) {
                            skippedUnfinishedCount++
                        } else {
                            markedCount++
                            markedIds += conv.id
                        }
                    } else {
                        markedCount++
                        markedIds += conv.id
                    }
                }
                if (markedIds.isNotEmpty()) {
                    onDreamMarkedDone(target.memoryId, markedIds)
                }
                val payload = buildJsonObject {
                    put("ok", true)
                    put("character", target.name)
                    put("marked_conversations", markedCount)
                    if (skippedUnfinishedCount > 0) {
                        put("skipped_unfinished", skippedUnfinishedCount)
                    }
                }
                listOf(UIMessagePart.Text(payload.toString()))
            },
        ),
        Tool(
            name = "rp_lorebook_list",
            description = "List lorebooks and their entries. Optionally filter by a target character.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putCharacterParam()
                    },
                )
            },
            execute = { args ->
                val latest = settingsStore.awaitLoaded()
                val filterChar = args.optStr("character")?.takeIf { it.isNotBlank() }?.let(::resolveCharacter)
                val books = if (filterChar != null) {
                    val liveChar = latest.assistants.firstOrNull { it.id == filterChar.id } ?: filterChar
                    latest.lorebooks.filter { it.id in liveChar.lorebookIds }
                } else {
                    latest.lorebooks
                }
                val payload = buildJsonObject {
                    filterChar?.let { put("character", it.name) }
                    put("lorebooks", buildJsonArray {
                        books.forEach { lb ->
                            add(buildJsonObject {
                                put("id", lb.id.toString())
                                put("name", lb.name)
                                put("description", lb.description)
                                put("enabled", lb.enabled)
                                put("entries", buildJsonArray {
                                    lb.entries.forEach { e ->
                                        add(buildJsonObject {
                                            put("id", e.id.toString())
                                            put("name", e.name)
                                            put("enabled", e.enabled)
                                            put("priority", e.priority)
                                            put("constant_active", e.constantActive)
                                            put("keywords", buildJsonArray { e.keywords.forEach { add(it) } })
                                        })
                                    }
                                })
                            })
                        }
                    })
                }
                listOf(UIMessagePart.Text(payload.toString()))
            },
        ),
        Tool(
            name = "rp_lorebook_upsert_entry",
            description = "Create or update an entry in a lorebook (creates the lorebook automatically if not found, and binds it to the specified character if provided).",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        put("lorebook", rpStringSchema("Lorebook name or UUID (created automatically if it does not exist)"))
                        put("entry_name", rpStringSchema("Entry title/name; matches existing entry by name if present"))
                        put("content", rpStringSchema("Full lore content injected when triggered"))
                        put("keywords", buildJsonObject {
                            put("type", "array")
                            put("items", buildJsonObject { put("type", "string") })
                            put("description", "Primary trigger keywords")
                        })
                        put("secondary_keys", buildJsonObject {
                            put("type", "array")
                            put("items", buildJsonObject { put("type", "string") })
                            put("description", "Optional secondary trigger keywords (pass [] to clear on update; omit to keep existing)")
                        })
                        put("selective", buildJsonObject {
                            put("type", "boolean")
                            put("description", "Whether secondary keyword filtering is enabled (defaults to secondary_keys non-empty on create; omit to keep existing on update)")
                        })
                        put("constant_active", buildJsonObject {
                            put("type", "boolean")
                            put("description", "Whether always active without keywords (default false on create; omit to keep existing on update)")
                        })
                        put("priority", buildJsonObject {
                            put("type", "integer")
                            put("description", "Priority order (default 10 on create; omit to keep existing on update)")
                        })
                        put("enabled", buildJsonObject {
                            put("type", "boolean")
                            put("description", "Whether enabled (default true on create; omit to keep existing on update)")
                        })
                        put("bind_characters", buildJsonObject {
                            put("type", "array")
                            put("items", buildJsonObject { put("type", "string") })
                            put("description", "Optional character names or assistant_ids to bind this lorebook to")
                        })
                    },
                    required = listOf("lorebook", "entry_name", "content"),
                )
            },
            execute = { args ->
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

                val payload = buildJsonObject {
                    put("ok", true)
                    put("lorebook_id", targetBookId.toString())
                    put("lorebook_name", lbQuery)
                    put("entry_name", entryName)
                    put("created_lorebook", createdBook)
                    put("created_entry", createdEntry)
                    put("bound_characters", bindCharIds.size)
                }
                listOf(UIMessagePart.Text(payload.toString()))
            },
        ),
        Tool(
            name = "rp_create_continuation_chat",
            description = "Create a fresh foreground RP conversation for a character to smoothly continue into a new arc/chapter (carrying over a concise recap and opening scene without bloated old context).",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        putCharacterParam()
                        put("title", rpStringSchema("Title for the new chapter/arc conversation"))
                        put("recap_user_note", rpStringSchema("Optional concise story-so-far recap placed as the opening user scene-setting message"))
                        put("opening_scene", rpStringSchema("Optional in-character opening narration/dialogue placed as the first assistant message to seamlessly resume play"))
                    },
                    required = listOf("title"),
                )
            },
            execute = { args ->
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
                    workspaceId = null, // 明确归属前台 RP 对话列表
                )
                conversationRepository.insertConversation(newConv)
                val payload = buildJsonObject {
                    put("ok", true)
                    put("character", target.name)
                    put("conversation_id", newConv.id.toString())
                    put("title", title)
                    put("message_nodes", nodes.size)
                }
                listOf(UIMessagePart.Text(payload.toString()))
            },
        ),
    )
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putCharacterParam() {
    put("character", buildJsonObject {
        put("type", "string")
        put("description", "Target RP character name or assistant_id (optional if only one character is in scope)")
    })
}

private fun rpStringSchema(description: String) = buildJsonObject {
    put("type", "string")
    put("description", description)
}

private fun formatRpMemoryWriteResult(character: String, path: String, result: MemoryWriteResult): List<UIMessagePart> {
    val payload = when (result) {
        is MemoryWriteResult.Success -> buildJsonObject {
            put("ok", true)
            put("character", character)
            put("path", path)
            result.file?.version?.let { put("version", it) }
        }

        is MemoryWriteResult.Conflict -> buildJsonObject {
            put("ok", false)
            put("error", "version_conflict")
            put("character", character)
            put("path", path)
            put("message", "File changed since last read; call rp_memory_read again to get latest version.")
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
    return listOf(UIMessagePart.Text(payload.toString()))
}

private fun kotlinx.serialization.json.JsonElement.optStr(key: String): String? =
    jsonObject[key]?.jsonPrimitive?.contentOrNull

private fun kotlinx.serialization.json.JsonElement.reqStr(key: String): String =
    optStr(key) ?: error("$key is required")

private fun kotlinx.serialization.json.JsonElement.optInt(key: String): Int? =
    (jsonObject[key] as? JsonPrimitive)?.intOrNull

private fun kotlinx.serialization.json.JsonElement.optBool(key: String): Boolean? =
    (jsonObject[key] as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.strList(key: String): List<String> =
    (this[key] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
        .orEmpty()
