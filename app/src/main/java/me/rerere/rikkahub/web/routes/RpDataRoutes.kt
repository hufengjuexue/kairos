package me.rerere.rikkahub.web.routes

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.ai.tools.dialogueMessages
import me.rerere.rikkahub.data.ai.workspace.RpSnapshotManager
import me.rerere.rikkahub.data.ai.workspace.RpSnapshotSummary
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.model.GraphNodeType
import me.rerere.rikkahub.data.model.Lorebook
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.model.MemoryGraphEdge
import me.rerere.rikkahub.data.model.MemoryGraphNode
import me.rerere.rikkahub.data.model.MemoryGraphSnapshot
import me.rerere.rikkahub.data.model.Persona
import me.rerere.rikkahub.data.model.PromptInjection
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.MemoryGraphRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.MemoryWriteResult
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.web.BadRequestException
import me.rerere.rikkahub.web.NotFoundException
import me.rerere.rikkahub.web.dto.ErrorResponse
import me.rerere.rikkahub.web.extractBearerToken
import me.rerere.rikkahub.web.secureEquals
import me.rerere.rikkahub.web.verifyWebJwt
import kotlin.uuid.Uuid

const val RP_BRIDGE_TOKEN_HEADER = "X-Kairos-Token"
const val RP_BRIDGE_TOKEN_QUERY = "token"
private const val MAX_CONVERSATION_LIMIT = 10_000

@Serializable
data class RpCharacterSummaryDto(
    val id: String,
    val name: String,
    val avatar: String? = null,
    val enableMemory: Boolean,
    val memoryEnabled: Boolean = false,
    val lorebookIds: List<String> = emptyList(),
    val workspaceId: String? = null,
    val memoryFileCount: Int,
    val graphNodeCount: Int,
    val graphEdgeCount: Int,
)

@Serializable
data class RpCharacterBasicDto(
    val id: String,
    val name: String,
    val avatar: String? = null,
    val systemPrompt: String,
    val enableMemory: Boolean,
    val memoryEnabled: Boolean = false,
    val workspaceId: String? = null,
    val lorebookIds: List<String> = emptyList(),
    val cardDescription: String = "",
    val cardPersonality: String = "",
    val cardScenario: String = "",
    val cardCreatorNotes: String = "",
)

@Serializable
data class RpMemoryFileDto(
    val path: String,
    val content: String,
    val updatedAt: Long = 0L,
)

@Serializable
data class RpGraphNodeDto(
    val id: String,
    val name: String,
    val type: String,
    val aliases: List<String> = emptyList(),
    val summary: String = "",
    val summaryLocked: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
data class RpGraphEdgeDto(
    val id: String,
    val fromId: String,
    val from: String,
    val toId: String,
    val to: String,
    val relation: String,
    val excerpt: String = "",
    val isCurrent: Boolean = true,
    val validFrom: Long = 0L,
    val validTo: Long? = null,
    val sourceConversationId: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
data class RpGraphDto(
    val nodes: List<RpGraphNodeDto> = emptyList(),
    val edges: List<RpGraphEdgeDto> = emptyList(),
)

@Serializable
data class RpCharacterBundleDto(
    val character: RpCharacterBasicDto,
    val memories: List<RpMemoryFileDto> = emptyList(),
    val graph: RpGraphDto = RpGraphDto(),
    val lorebooks: List<Lorebook> = emptyList(),
    val personas: List<Persona> = emptyList(),
    val activePersonaId: String? = null,
)

@Serializable
data class RpGraphNodeUpdateDto(
    val id: String? = null,
    val name: String,
    val type: String = GraphNodeType.CHARACTER.wireName,
    val aliases: List<String> = emptyList(),
    val summary: String = "",
    val summaryLocked: Boolean = false,
    val createdAt: Long? = null,
    val updatedAt: Long? = null,
)

@Serializable
data class RpGraphEdgeUpdateDto(
    val id: String? = null,
    val fromId: String? = null,
    val from: String? = null,
    val toId: String? = null,
    val to: String? = null,
    val relation: String,
    val excerpt: String = "",
    val isCurrent: Boolean = true,
    val validFrom: Long? = null,
    val validTo: Long? = null,
    val sourceConversationId: String? = null,
    val createdAt: Long? = null,
    val updatedAt: Long? = null,
)

@Serializable
data class RpGraphUpdateDto(
    val nodes: List<RpGraphNodeUpdateDto> = emptyList(),
    val edges: List<RpGraphEdgeUpdateDto> = emptyList(),
)

@Serializable
data class RpCharacterPatchDto(
    val name: String? = null,
    val systemPrompt: String? = null,
    val enableMemory: Boolean? = null,
    val memoryEnabled: Boolean? = null,
    val cardDescription: String? = null,
    val cardPersonality: String? = null,
    val cardScenario: String? = null,
    val cardCreatorNotes: String? = null,
    val alternateGreetings: List<String>? = null,
    val lorebookIds: List<String>? = null,
)

@Serializable
data class RpLorebookEntryUpsertDto(
    val lorebook: String,
    val id: String? = null,
    val name: String,
    val content: String,
    val keywords: List<String>? = null,
    val secondaryKeys: List<String>? = null,
    val selective: Boolean? = null,
    val constantActive: Boolean? = null,
    val priority: Int? = null,
    val enabled: Boolean? = null,
    val bindToCharacter: Boolean = true,
)

@Serializable
data class RpBundleUpdateRequest(
    val name: String? = null,
    val systemPrompt: String? = null,
    val character: RpCharacterPatchDto? = null,
    val memories: List<RpMemoryFileDto>? = null,
    val replaceAllMemories: Boolean = false,
    val graph: RpGraphUpdateDto? = null,
    val lorebooks: List<Lorebook>? = null,
    val lorebookEntries: List<RpLorebookEntryUpsertDto>? = null,
    val personas: List<Persona>? = null,
    val activePersonaId: String? = null,
    val reason: String? = null,
)

@Serializable
data class RpSnapshotCreateRequest(
    val reason: String? = null,
)

@Serializable
data class RpBundleUpdateResponse(
    val ok: Boolean,
    @SerialName("snapshot_id")
    val snapshotId: String,
    val summary: RpSnapshotSummary,
)

@Serializable
data class RpConversationSummaryDto(
    val id: String,
    val title: String,
    val isPinned: Boolean,
    val messageCount: Int,
    val updatedAt: Long,
)

@Serializable
data class RpMessageDto(
    val id: String = "",
    val position: Int,
    val role: String,
    val createdAt: String,
    val text: String,
)

@Serializable
data class RpConversationDetailDto(
    val id: String,
    val assistantId: String,
    val title: String,
    val total: Int,
    val offset: Int,
    val limit: Int,
    val messages: List<RpMessageDto>,
)

/**
 * 轻量纯文本 RP 直连 API（挂载在 `/api/rp` 下，不含任何图片/二进制附件）。
 *
 * 无论全局 JWT 是否开启，本路由组始终强制校验以下任一凭据：
 * 1. 请求头 `X-Kairos-Token` 或查询参数 `?token=` 匹配本次服务启动生成的一次性 [rpBridgeToken]；
 * 2. 若已开启 JWT，标准 `Authorization: Bearer <jwt>` 同样放行。
 */
fun Route.rpDataRoutes(
    settingsStore: SettingsStore,
    conversationRepo: ConversationRepository,
    memoryRepository: MemoryRepository,
    memoryGraphRepository: MemoryGraphRepository,
    rpSnapshotManager: RpSnapshotManager,
    rpBridgeToken: String?,
    allowJwt: Boolean = true,
) {
    suspend fun ApplicationCall.authorizeRp(): Boolean {
        val tokenCandidate = request.headers[RP_BRIDGE_TOKEN_HEADER]?.trim()?.takeIf { it.isNotEmpty() }
            ?: request.queryParameters[RP_BRIDGE_TOKEN_QUERY]?.trim()?.takeIf { it.isNotEmpty() }
        val bridgeAuthorized = !rpBridgeToken.isNullOrBlank() &&
            tokenCandidate != null &&
            secureEquals(tokenCandidate, rpBridgeToken)

        val jwtAuthorized = if (!bridgeAuthorized && allowJwt) {
            val settings = settingsStore.settingsFlow.value
            val bearer = extractBearerToken(request.headers[HttpHeaders.Authorization])
            settings.webServerJwtEnabled &&
                settings.webServerAccessPassword.isNotBlank() &&
                bearer != null &&
                verifyWebJwt(bearer, settings.webServerAccessPassword)
        } else {
            false
        }

        if (!bridgeAuthorized && !jwtAuthorized) {
            respond(
                HttpStatusCode.Unauthorized,
                ErrorResponse("Unauthorized", HttpStatusCode.Unauthorized.value),
            )
            return false
        }
        return true
    }

    route("/rp") {
        // GET /api/rp/characters
        get("/characters") {
            if (!call.authorizeRp()) return@get
            val settings = settingsStore.awaitLoaded()
            val items = settings.assistants.map { assistant ->
                val memoryId = assistant.memoryId
                val memoryCount = memoryRepository.getFiles(memoryId).size
                val graph = memoryGraphRepository.getSnapshot(memoryId)
                RpCharacterSummaryDto(
                    id = assistant.id.toString(),
                    name = assistant.name.ifBlank { "Unnamed" },
                    avatar = assistant.avatar.toWireString(),
                    enableMemory = assistant.enableMemory,
                    memoryEnabled = assistant.enableMemory,
                    lorebookIds = assistant.lorebookIds.map { it.toString() },
                    workspaceId = assistant.workspaceId?.toString(),
                    memoryFileCount = memoryCount,
                    graphNodeCount = graph.nodes.size,
                    graphEdgeCount = graph.edges.size,
                )
            }
            call.respond(HttpStatusCode.OK, items)
        }

        // GET /api/rp/characters/{id}/bundle
        get("/characters/{id}/bundle") {
            if (!call.authorizeRp()) return@get
            val assistantId = call.parameters["id"].toUuid("character id")
            val settings = settingsStore.awaitLoaded()
            val assistant = settings.assistants.firstOrNull { it.id == assistantId }
                ?: throw NotFoundException("Character not found")
            val memoryId = assistant.memoryId
            val memories = memoryRepository.getFiles(memoryId).map { mem ->
                RpMemoryFileDto(
                    path = mem.path,
                    content = mem.content,
                    updatedAt = mem.updatedAt,
                )
            }
            val graph = memoryGraphRepository.getSnapshot(memoryId)
            val nodeNameById = graph.nodes.associate { it.id to it.name }
            val lorebooks = settings.lorebooks.filter { it.id in assistant.lorebookIds }
            call.respond(
                HttpStatusCode.OK,
                RpCharacterBundleDto(
                    character = RpCharacterBasicDto(
                        id = assistant.id.toString(),
                        name = assistant.name,
                        avatar = assistant.avatar.toWireString(),
                        systemPrompt = assistant.systemPrompt,
                        enableMemory = assistant.enableMemory,
                        memoryEnabled = assistant.enableMemory,
                        workspaceId = assistant.workspaceId?.toString(),
                        lorebookIds = assistant.lorebookIds.map { it.toString() },
                        cardDescription = assistant.cardDescription,
                        cardPersonality = assistant.cardPersonality,
                        cardScenario = assistant.cardScenario,
                        cardCreatorNotes = assistant.cardCreatorNotes,
                    ),
                    memories = memories,
                    graph = RpGraphDto(
                        nodes = graph.nodes.map { n ->
                            RpGraphNodeDto(
                                id = n.id,
                                name = n.name,
                                type = n.type.wireName,
                                aliases = n.aliases,
                                summary = n.summary,
                                summaryLocked = n.summaryLocked,
                                createdAt = n.createdAt,
                                updatedAt = n.updatedAt,
                            )
                        },
                        edges = graph.edges.map { e ->
                            RpGraphEdgeDto(
                                id = e.id,
                                fromId = e.fromId,
                                from = nodeNameById[e.fromId] ?: e.fromId,
                                toId = e.toId,
                                to = nodeNameById[e.toId] ?: e.toId,
                                relation = e.relation,
                                excerpt = e.excerpt,
                                isCurrent = e.isCurrent,
                                validFrom = e.validFrom,
                                validTo = e.validTo,
                                sourceConversationId = e.sourceConversationId,
                                createdAt = e.createdAt,
                                updatedAt = e.updatedAt,
                            )
                        },
                    ),
                    lorebooks = lorebooks,
                    personas = settings.personas,
                    activePersonaId = settings.activePersonaId?.toString(),
                ),
            )
        }

        // PUT /api/rp/characters/{id}/bundle
        put("/characters/{id}/bundle") {
            if (!call.authorizeRp()) return@put
            val assistantId = call.parameters["id"].toUuid("character id")
            val request = call.receive<RpBundleUpdateRequest>()
            val settings = settingsStore.awaitLoaded()
            val assistant = settings.assistants.firstOrNull { it.id == assistantId }
                ?: throw NotFoundException("Character not found")

            val normalizedMemories = request.memories?.map { mem ->
                val path = MemoryFile.normalizePath(mem.path)
                    ?: throw BadRequestException("Invalid memory path: ${mem.path}")
                val canonical = MemoryFile.canonicalPinnedPath(path)
                val size = mem.content.toByteArray(Charsets.UTF_8).size
                if (size > MemoryFile.MAX_BYTES) {
                    throw BadRequestException("Memory file exceeds ${MemoryFile.MAX_BYTES / 1024}KB limit: $canonical")
                }
                canonical to mem.content
            }
            val parsedCharacterLorebookIds = request.character?.lorebookIds?.mapTo(LinkedHashSet()) {
                it.toUuid("character.lorebookIds")
            }
            val parsedActivePersonaId = request.activePersonaId?.let { raw ->
                raw.trim().takeIf { it.isNotEmpty() }?.toUuid("activePersonaId")
            }
            request.lorebookEntries?.forEach { entry ->
                if (entry.lorebook.isBlank()) throw BadRequestException("lorebookEntries.lorebook is required")
                if (entry.name.isBlank()) throw BadRequestException("lorebookEntries.name is required")
                if (!entry.id.isNullOrBlank()) entry.id.toUuid("lorebookEntries.id")
            }

            // 写入前强制落盘轻量回滚快照
            val snapshot = rpSnapshotManager.createSnapshot(
                assistantId = assistantId,
                reason = request.reason?.takeIf { it.isNotBlank() } ?: "web_api_bundle_update",
            )

            val memoryId = assistant.memoryId

            // 1. 写回记忆文件
            if (normalizedMemories != null) {
                val keepPaths = normalizedMemories.mapTo(HashSet()) { it.first }
                if (request.replaceAllMemories) {
                    val existing = memoryRepository.getFiles(memoryId)
                    for (file in existing) {
                        val canonicalExisting = MemoryFile.canonicalPinnedPath(file.path)
                        if (file.path !in keepPaths && canonicalExisting !in keepPaths) {
                            memoryRepository.deleteFile(memoryId, file.path, ifVersion = null)
                        }
                    }
                }
                for ((path, content) in normalizedMemories) {
                    when (val result = memoryRepository.writeFile(memoryId, path, content, ifVersion = null)) {
                        is MemoryWriteResult.Success -> Unit
                        is MemoryWriteResult.Rejected -> throw BadRequestException(result.reason)
                        is MemoryWriteResult.Conflict -> throw BadRequestException("Conflict writing $path")
                    }
                }
            }

            // 2. 原子写回时序关系图谱
            request.graph?.let { graphUpdate ->
                val now = System.currentTimeMillis()
                val nextNodes = graphUpdate.nodes.mapNotNull { input ->
                    val cleanName = MemoryGraphSnapshot.sanitizeEntityName(input.name)
                    if (cleanName.isEmpty()) return@mapNotNull null
                    val norm = MemoryGraphSnapshot.normalizeGraphName(cleanName)
                    if (norm.isEmpty()) return@mapNotNull null
                    val cleanAliases = input.aliases
                        .map { MemoryGraphSnapshot.sanitizeEntityName(it) }
                        .filter { it.isNotEmpty() && MemoryGraphSnapshot.normalizeGraphName(it) != norm }
                        .distinctBy { MemoryGraphSnapshot.normalizeGraphName(it) }
                    MemoryGraphNode(
                        id = input.id?.takeIf { it.isNotBlank() } ?: Uuid.random().toString(),
                        assistantId = memoryId,
                        type = GraphNodeType.fromWire(input.type),
                        name = cleanName,
                        nameNormalized = norm,
                        aliases = cleanAliases,
                        summary = input.summary.trim(),
                        summaryLocked = input.summaryLocked,
                        createdAt = input.createdAt ?: now,
                        updatedAt = input.updatedAt ?: now,
                    )
                }.distinctBy { it.id }

                val nodeIdSet = nextNodes.mapTo(HashSet()) { it.id }
                val nodeIdByNameNorm = nextNodes.associateBy({ it.nameNormalized }, { it.id })

                fun resolveNodeId(idCandidate: String?, nameCandidate: String?): String? {
                    if (!idCandidate.isNullOrBlank() && idCandidate in nodeIdSet) return idCandidate
                    val candidateName = nameCandidate ?: idCandidate ?: return null
                    val norm = MemoryGraphSnapshot.normalizeGraphName(MemoryGraphSnapshot.sanitizeEntityName(candidateName))
                    return nodeIdByNameNorm[norm]
                }

                val nextEdges = graphUpdate.edges.mapNotNull { input ->
                    val relation = input.relation.trim()
                    if (relation.isEmpty()) return@mapNotNull null
                    val fromId = resolveNodeId(input.fromId, input.from) ?: return@mapNotNull null
                    val toId = resolveNodeId(input.toId, input.to) ?: return@mapNotNull null
                    MemoryGraphEdge(
                        id = input.id?.takeIf { it.isNotBlank() } ?: Uuid.random().toString(),
                        assistantId = memoryId,
                        fromId = fromId,
                        toId = toId,
                        relation = relation,
                        excerpt = input.excerpt.trim(),
                        validFrom = input.validFrom ?: now,
                        validTo = input.validTo,
                        isCurrent = input.isCurrent,
                        sourceConversationId = input.sourceConversationId?.takeIf { it.isNotBlank() },
                        createdAt = input.createdAt ?: now,
                        updatedAt = input.updatedAt ?: now,
                    )
                }.distinctBy { it.id }

                memoryGraphRepository.restoreSnapshot(
                    assistantId = memoryId,
                    snapshot = MemoryGraphSnapshot(nodes = nextNodes, edges = nextEdges),
                )
            }

            // 3. 原子写回 Settings（角色基本信息 / 世界书 / 玩家人设，仅覆盖传入的非空字段）
            val effName = request.character?.name ?: request.name
            val effSystemPrompt = request.character?.systemPrompt ?: request.systemPrompt
            val effEnableMemory = request.character?.enableMemory ?: request.character?.memoryEnabled
            val hasCharacterPatch = effName != null ||
                effSystemPrompt != null ||
                effEnableMemory != null ||
                request.character?.cardDescription != null ||
                request.character?.cardPersonality != null ||
                request.character?.cardScenario != null ||
                request.character?.cardCreatorNotes != null ||
                request.character?.alternateGreetings != null ||
                parsedCharacterLorebookIds != null

            if (
                hasCharacterPatch ||
                request.lorebooks != null ||
                !request.lorebookEntries.isNullOrEmpty() ||
                request.personas != null ||
                request.activePersonaId != null
            ) {
                settingsStore.update { current ->
                    var nextLorebooks = if (request.lorebooks != null) {
                        val incomingById = request.lorebooks.associateBy { it.id }
                        val updatedExisting = current.lorebooks.map { existing ->
                            incomingById[existing.id] ?: existing
                        }
                        val existingIds = current.lorebooks.mapTo(HashSet()) { it.id }
                        updatedExisting + request.lorebooks.filter { it.id !in existingIds }
                    } else {
                        current.lorebooks
                    }

                    val addedLorebookIds = HashSet<Uuid>()
                    request.lorebooks?.forEach { addedLorebookIds += it.id }

                    if (!request.lorebookEntries.isNullOrEmpty()) {
                        val mutableBooks = nextLorebooks.toMutableList()
                        for (entryDto in request.lorebookEntries) {
                            val lbQuery = entryDto.lorebook.trim()
                            val entryName = entryDto.name.trim()
                            val entryUuid = entryDto.id?.trim()?.takeIf { it.isNotEmpty() }?.let { Uuid.parse(it) }
                            val bookIdx = mutableBooks.indexOfFirst {
                                it.id.toString().equals(lbQuery, ignoreCase = true) ||
                                    it.name.trim().equals(lbQuery, ignoreCase = true)
                            }
                            if (bookIdx < 0) {
                                val secKeys = entryDto.secondaryKeys.orEmpty()
                                val newEntry = PromptInjection.RegexInjection(
                                    id = entryUuid ?: Uuid.random(),
                                    name = entryName,
                                    enabled = entryDto.enabled ?: true,
                                    priority = entryDto.priority ?: 10,
                                    content = entryDto.content,
                                    keywords = entryDto.keywords.orEmpty(),
                                    secondaryKeys = secKeys,
                                    selective = entryDto.selective ?: secKeys.isNotEmpty(),
                                    constantActive = entryDto.constantActive ?: false,
                                )
                                val newBook = Lorebook(
                                    name = lbQuery,
                                    enabled = true,
                                    entries = listOf(newEntry),
                                )
                                mutableBooks += newBook
                                if (entryDto.bindToCharacter) addedLorebookIds += newBook.id
                            } else {
                                val book = mutableBooks[bookIdx]
                                val existingEntryIdx = book.entries.indexOfFirst { existing ->
                                    (entryUuid != null && existing.id == entryUuid) ||
                                        existing.name.trim().equals(entryName, ignoreCase = true)
                                }
                                val nextEntries = if (existingEntryIdx >= 0) {
                                    book.entries.toMutableList().also { list ->
                                        val prev = list[existingEntryIdx]
                                        val nextSecKeys = entryDto.secondaryKeys ?: prev.secondaryKeys
                                        val nextSelective = when {
                                            entryDto.selective != null -> entryDto.selective
                                            entryDto.secondaryKeys != null -> nextSecKeys.isNotEmpty()
                                            else -> prev.selective
                                        }
                                        list[existingEntryIdx] = prev.copy(
                                            name = entryName,
                                            enabled = entryDto.enabled ?: prev.enabled,
                                            priority = entryDto.priority ?: prev.priority,
                                            content = entryDto.content,
                                            keywords = entryDto.keywords ?: prev.keywords,
                                            secondaryKeys = nextSecKeys,
                                            selective = nextSelective,
                                            constantActive = entryDto.constantActive ?: prev.constantActive,
                                        )
                                    }
                                } else {
                                    val secKeys = entryDto.secondaryKeys.orEmpty()
                                    book.entries + PromptInjection.RegexInjection(
                                        id = entryUuid ?: Uuid.random(),
                                        name = entryName,
                                        enabled = entryDto.enabled ?: true,
                                        priority = entryDto.priority ?: 10,
                                        content = entryDto.content,
                                        keywords = entryDto.keywords.orEmpty(),
                                        secondaryKeys = secKeys,
                                        selective = entryDto.selective ?: secKeys.isNotEmpty(),
                                        constantActive = entryDto.constantActive ?: false,
                                    )
                                }
                                mutableBooks[bookIdx] = book.copy(entries = nextEntries)
                                if (entryDto.bindToCharacter) addedLorebookIds += book.id
                            }
                        }
                        nextLorebooks = mutableBooks
                    }

                    val nextPersonas = if (request.personas != null) {
                        val incomingById = request.personas.associateBy { it.id }
                        val updatedExisting = current.personas.map { existing ->
                            incomingById[existing.id] ?: existing
                        }
                        val existingIds = current.personas.mapTo(HashSet()) { it.id }
                        updatedExisting + request.personas.filter { it.id !in existingIds }
                    } else {
                        current.personas
                    }

                    val nextAssistants = current.assistants.map { item ->
                        if (item.id != assistantId) {
                            item
                        } else {
                            val baseLorebooks = parsedCharacterLorebookIds ?: item.lorebookIds
                            val mergedLorebooks = if (addedLorebookIds.isNotEmpty()) {
                                baseLorebooks + addedLorebookIds
                            } else {
                                baseLorebooks
                            }
                            item.copy(
                                name = effName ?: item.name,
                                systemPrompt = effSystemPrompt ?: item.systemPrompt,
                                enableMemory = effEnableMemory ?: item.enableMemory,
                                cardDescription = request.character?.cardDescription ?: item.cardDescription,
                                cardPersonality = request.character?.cardPersonality ?: item.cardPersonality,
                                cardScenario = request.character?.cardScenario ?: item.cardScenario,
                                cardCreatorNotes = request.character?.cardCreatorNotes ?: item.cardCreatorNotes,
                                alternateGreetings = request.character?.alternateGreetings ?: item.alternateGreetings,
                                lorebookIds = mergedLorebooks,
                            )
                        }
                    }

                    current.copy(
                        assistants = nextAssistants,
                        lorebooks = nextLorebooks,
                        personas = nextPersonas,
                        activePersonaId = if (request.activePersonaId != null) {
                            parsedActivePersonaId
                        } else {
                            current.activePersonaId
                        },
                    )
                }
            }

            call.respond(
                HttpStatusCode.OK,
                RpBundleUpdateResponse(
                    ok = true,
                    snapshotId = snapshot.id,
                    summary = snapshot,
                ),
            )
        }

        // GET /api/rp/characters/{id}/conversations
        get("/characters/{id}/conversations") {
            if (!call.authorizeRp()) return@get
            val assistantId = call.parameters["id"].toUuid("character id")
            val settings = settingsStore.awaitLoaded()
            if (settings.assistants.none { it.id == assistantId }) {
                throw NotFoundException("Character not found")
            }
            val conversations = conversationRepo.getAllConversationsOfAssistantFull(assistantId)
                .filter { !it.isWorkspaceChat }
                .map { conv ->
                    RpConversationSummaryDto(
                        id = conv.id.toString(),
                        title = conv.title.ifBlank { "Untitled" },
                        isPinned = conv.isPinned,
                        messageCount = conv.dialogueMessages().size,
                        updatedAt = conv.updateAt.toEpochMilli(),
                    )
                }
            call.respond(HttpStatusCode.OK, conversations)
        }

        // GET /api/rp/conversations/{convId}?offset=&limit= (omit limit to return all messages)
        get("/conversations/{convId}") {
            if (!call.authorizeRp()) return@get
            val convId = call.parameters["convId"].toUuid("conversation id")
            val offset = call.request.queryParameters["offset"]?.toIntOrNull() ?: 0
            val rawLimit = call.request.queryParameters["limit"]
            if (offset < 0) {
                throw BadRequestException("offset must be >= 0")
            }
            val parsedLimit = if (rawLimit != null && rawLimit.isNotBlank()) {
                val n = rawLimit.toIntOrNull()
                    ?: throw BadRequestException("Invalid limit")
                if (n !in 1..MAX_CONVERSATION_LIMIT) {
                    throw BadRequestException("limit must be in 1..$MAX_CONVERSATION_LIMIT")
                }
                n
            } else {
                null
            }

            val conversation = conversationRepo.getConversationById(convId)
                ?: throw NotFoundException("Conversation not found")
            val dialogue = conversation.dialogueMessages()
            val effectiveLimit = parsedLimit ?: (dialogue.size - offset).coerceAtLeast(0)
            val messages = dialogue
                .drop(offset)
                .take(effectiveLimit)
                .mapIndexed { idx, message ->
                    RpMessageDto(
                        id = message.id.toString(),
                        position = offset + idx,
                        role = message.role.name,
                        createdAt = message.createdAt.toString(),
                        text = message.toText(),
                    )
                }

            call.respond(
                HttpStatusCode.OK,
                RpConversationDetailDto(
                    id = conversation.id.toString(),
                    assistantId = conversation.assistantId.toString(),
                    title = conversation.title.ifBlank { "Untitled" },
                    total = dialogue.size,
                    offset = offset,
                    limit = effectiveLimit,
                    messages = messages,
                ),
            )
        }

        // GET /api/rp/characters/{id}/snapshots
        get("/characters/{id}/snapshots") {
            if (!call.authorizeRp()) return@get
            val assistantId = call.parameters["id"].toUuid("character id")
            val settings = settingsStore.awaitLoaded()
            if (settings.assistants.none { it.id == assistantId }) {
                throw NotFoundException("Character not found")
            }
            call.respond(HttpStatusCode.OK, rpSnapshotManager.listSnapshots(assistantId))
        }

        // POST /api/rp/characters/{id}/snapshots
        post("/characters/{id}/snapshots") {
            if (!call.authorizeRp()) return@post
            val assistantId = call.parameters["id"].toUuid("character id")
            val settings = settingsStore.awaitLoaded()
            if (settings.assistants.none { it.id == assistantId }) {
                throw NotFoundException("Character not found")
            }
            val rawBody = runCatching { call.receiveText() }.getOrNull().orEmpty().trim()
            val bodyReason = if (rawBody.isNotEmpty()) {
                runCatching {
                    JsonInstant.decodeFromString<RpSnapshotCreateRequest>(rawBody).reason
                }.getOrNull()
            } else {
                null
            }
            val reason = bodyReason?.takeIf { it.isNotBlank() }
                ?: call.request.queryParameters["reason"]?.takeIf { it.isNotBlank() }
                ?: "manual_api"
            val summary = rpSnapshotManager.createSnapshot(assistantId, reason)
            call.respond(HttpStatusCode.OK, summary)
        }

        // GET /api/rp/snapshots?assistantId=
        get("/snapshots") {
            if (!call.authorizeRp()) return@get
            val assistantId = call.request.queryParameters["assistantId"]
                ?.takeIf { it.isNotBlank() }
                ?.toUuid("assistantId")
            call.respond(HttpStatusCode.OK, rpSnapshotManager.listSnapshots(assistantId))
        }

        // POST /api/rp/snapshots/{snapshotId}/restore
        post("/snapshots/{snapshotId}/restore") {
            if (!call.authorizeRp()) return@post
            val snapshotId = call.parameters["snapshotId"]?.trim().orEmpty()
            if (snapshotId.isEmpty()) {
                throw BadRequestException("Missing snapshotId")
            }
            val summary = try {
                rpSnapshotManager.restoreSnapshot(snapshotId)
            } catch (e: IllegalArgumentException) {
                val message = e.message ?: "Invalid snapshot"
                if (message.contains("not found", ignoreCase = true)) {
                    throw NotFoundException(message)
                }
                throw BadRequestException(message)
            }
            call.respond(HttpStatusCode.OK, summary)
        }
    }
}

private fun Avatar.toWireString(): String? = when (this) {
    is Avatar.Dummy -> null
    is Avatar.Emoji -> content.takeIf { it.isNotBlank() }
    is Avatar.Image -> url.takeIf { it.isNotBlank() }
}
