package me.rerere.rikkahub.data.ai.tools

import android.content.Context
import android.util.Log
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.MemoryConsolidationScheduler
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.mcp.mcpToolName
import me.rerere.rikkahub.data.ai.tools.local.LocalTools
import me.rerere.rikkahub.data.ai.workspace.RpSnapshotManager
import me.rerere.rikkahub.data.ai.workspace.WorkspaceRpDataExporter
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.dao.MemoryConsolidationDAO
import me.rerere.rikkahub.data.db.entity.MemoryConsolidationEntity
import me.rerere.rikkahub.data.files.DocumentReader
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.MemoryGraphRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.data.skills.BuiltinSkills
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.rikkahub.web.WebServerManager
import me.rerere.workspace.WorkspaceShellStatus
import java.io.File
import kotlin.uuid.Uuid

private const val TAG = "ChatToolFactory"
private const val MAX_TOOL_OUTPUT_CHARS = 32 * 1024
private const val TOOL_OUTPUT_PREVIEW_CHARS = 4 * 1024
private const val FALLBACK_TRUNCATE_HEAD_CHARS = 24 * 1024
private const val FALLBACK_TRUNCATE_TAIL_CHARS = 6 * 1024

// 搜索结果的体积由用户设置的结果数决定，且结果列表 UI 与引用跳转都依赖完整的 JSON 结构，不参与截断
private val TOOLS_WITHOUT_OUTPUT_TRUNCATION = setOf("search_web")

internal fun shouldUseExternalWebSearch(assistant: Assistant, model: Model): Boolean {
    return assistant.enableWebSearch && BuiltInTools.Search !in model.tools
}

class InvalidMcpServerNamesException(val names: List<String>) :
    IllegalStateException("Invalid MCP server names: ${names.joinToString(", ")}")

/** Creates the complete tool set for one generation run, including approval resumption. */
class ChatToolFactory(
    private val context: Context,
    private val memoryRepository: MemoryRepository,
    private val memoryGraphRepository: MemoryGraphRepository,
    private val conversationRepository: ConversationRepository,
    private val localTools: LocalTools,
    private val mcpManager: McpManager,
    private val skillManager: SkillManager,
    private val workspaceRepository: WorkspaceRepository,
    private val backgroundShellManager: BackgroundShellManager,
    private val workspaceRpDataExporter: WorkspaceRpDataExporter,
    private val memoryConsolidationDAO: MemoryConsolidationDAO,
    private val memoryConsolidationScheduler: MemoryConsolidationScheduler,
    private val settingsStore: SettingsStore,
    private val rpSnapshotManager: RpSnapshotManager,
    private val webServerManager: Lazy<WebServerManager>,
    private val documentReader: DocumentReader,
) {
    suspend fun createTools(
        settings: Settings,
        assistant: Assistant,
        model: Model,
        conversationId: Uuid,
        workspaceCwd: String? = null,
        isWorkspaceChat: Boolean = false,
        workspaceId: String? = null,
        documents: List<UIMessagePart.Document> = emptyList(),
    ): List<Tool> {
        val effectiveWorkspaceId = workspaceId ?: assistant.workspaceId?.toString()
        val mountWorkspaceTools = isWorkspaceChat || assistant.enableWorkspaceToolsInChat
        val workspaces = if (!mountWorkspaceTools) {
            emptyList()
        } else if (isWorkspaceChat && !effectiveWorkspaceId.isNullOrBlank()) {
            val primary = workspaceRepository.getById(effectiveWorkspaceId)
            val primaryBound = primary
                ?.takeIf { it.shellStatus == WorkspaceShellStatus.READY.name }
                ?.let { ws -> workspaceRepository.layout(ws.id)?.let { BoundWorkspace(ws, it, workspaceCwd) } }
            val extras = workspaceRepository.readyWorkspacesOf(assistant, workspaceCwd)
                .filter { it.id != effectiveWorkspaceId && it.entity.isRemote() }
            listOfNotNull(primaryBound) + extras
        } else {
            workspaceRepository.readyWorkspacesOf(assistant, workspaceCwd)
        }
        val workspaceTools = if (workspaces.isNotEmpty()) {
            val localWorkspaceId = workspaces.firstOrNull { !it.entity.isRemote() }?.id
            createWorkspaceTools(
                workspaces = workspaces,
                workspaceRepository = workspaceRepository,
                conversationId = conversationId,
                backgroundShellManager = backgroundShellManager,
                beforeShellExecute = localWorkspaceId?.let { localId ->
                    {
                        val latestSettings = settingsStore.awaitLoaded()
                        runCatching { workspaceRpDataExporter.sync(localId, latestSettings) }
                    }
                },
                rpBridgeEnvProvider = if (isWorkspaceChat) {
                    {
                        webServerManager.value.ensureLocalRpBridge()?.let { endpoint ->
                            mapOf(
                                "KAIROS_RP_API" to "${endpoint.baseUrl.trimEnd('/')}/api/rp",
                                "KAIROS_RP_TOKEN" to endpoint.token,
                            )
                        }.orEmpty()
                    }
                } else {
                    null
                },
            )
        } else {
            emptyList()
        }
        val tools = buildList {
            if (isWorkspaceChat && !effectiveWorkspaceId.isNullOrBlank()) {
                addAll(
                    createWorkspaceRpTools(
                        workspaceId = effectiveWorkspaceId,
                        settings = settings,
                        settingsStore = settingsStore,
                        exporter = workspaceRpDataExporter,
                        memoryRepository = memoryRepository,
                        memoryGraphRepository = memoryGraphRepository,
                        conversationRepository = conversationRepository,
                        consolidationDAO = memoryConsolidationDAO,
                        snapshotManager = rpSnapshotManager,
                        sourceConversationId = conversationId.toString(),
                        onDreamMarkedDone = { memId, convIds ->
                            memoryConsolidationScheduler.markExternallyDone(memId, convIds)
                        },
                    )
                )
            } else if (assistant.enableMemory) {
                addAll(
                    buildMemoryTools(
                        repository = memoryRepository,
                        assistantId = assistant.memoryId,
                        onMemoryMutated = {
                            advanceCursorAfterForegroundMemoryWrite(
                                assistantMemoryId = assistant.memoryId,
                                conversationId = conversationId,
                            )
                        },
                    )
                )
                addAll(
                    buildMemoryGraphTools(
                        repository = memoryGraphRepository,
                        assistantId = assistant.memoryId,
                        sourceConversationId = conversationId.toString(),
                    )
                )
            }
            if (shouldUseExternalWebSearch(assistant, model)) {
                addAll(createSearchTools(settings))
            }
            if (!isWorkspaceChat) {
                addAll(localTools.getTools(assistant.localTools))
                if (assistant.enableRecentChatsReference) {
                    addAll(createConversationTools(conversationRepository, assistant.id))
                }
            }
            // 模型不支持工具时长附件仍然直接附上全文
            if (ModelAbility.TOOL in model.abilities) {
                addAll(createDocumentTools(documents) { documentReader.read(it) })
            }
            addAll(workspaceTools)
            val skillNames = if (isWorkspaceChat) {
                // 工坊对话默认可用除前台记忆技能外的所有技能：current-conversation-memory 引用的是前台专属的
                // memory_* / graph_* 工具（工坊仅挂载 rp_memory / rp_graph），避免模型误载后调错工具名报错
                skillManager.listSkills().mapNotNullTo(LinkedHashSet()) { skill ->
                    skill.name.takeUnless { it == BuiltinSkills.DEFAULT_MEMORY_SKILL_NAME }
                }
            } else {
                assistant.enabledSkills
            }
            addAll(
                createSkillTools(
                    enabledSkills = skillNames,
                    allSkills = if (skillNames.isEmpty()) emptyList() else skillManager.listSkills(),
                    mcpSkills = mcpManager.getAvailableSkills(assistant),
                    readMcpSkill = mcpManager::readSkill,
                )
            )

            val mcpTools = mcpManager.getAllAvailableTools(assistant)
            val invalidNames = mcpTools
                .map { it.second }
                .distinct()
                .filter { name -> name.isEmpty() || !name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } }
            if (invalidNames.isNotEmpty()) {
                throw InvalidMcpServerNamesException(invalidNames)
            }
            mcpTools.forEach { (serverId, serverName, tool) ->
                add(
                    Tool(
                        name = mcpToolName(serverName, tool.name),
                        description = tool.description ?: "",
                        parameters = { tool.inputSchema },
                        needsApproval = { tool.needsApproval },
                        execute = { mcpManager.callTool(serverId, tool.name, it.jsonObject) },
                    )
                )
            }
        }
        // 过长的输出存成文件让模型用 shell 按需读取；没有本地 Rootfs 时做头尾安全截断，防止单次巨型输出顶爆上下文。
        // 文件放在本机，只有本地 Rootfs 挂载了 /tool_outputs，远程工作区同样读不到。
        val local = workspaces.takeIf { workspaceTools.isNotEmpty() }?.find { !it.entity.isRemote() }
        val location = if (workspaces.size > 1 && local != null) " in workspace \"${local.label}\"" else ""
        return tools.map { withOutputTruncation(it, saveToFile = local != null, location = location) }
    }

    private fun withOutputTruncation(tool: Tool, saveToFile: Boolean, location: String): Tool {
        if (tool.name in TOOLS_WITHOUT_OUTPUT_TRUNCATION) return tool
        val execute = tool.execute
        return tool.copy(execute = { truncateOutput(execute(it), saveToFile = saveToFile, location = location) })
    }

    private fun truncateOutput(output: List<UIMessagePart>, saveToFile: Boolean, location: String): List<UIMessagePart> {
        val textParts = output.filterIsInstance<UIMessagePart.Text>()
        val totalChars = textParts.sumOf { it.text.length }
        if (totalChars <= MAX_TOOL_OUTPUT_CHARS) return output

        val fullText = textParts.joinToString("\n") { it.text }
        if (!saveToFile) {
            val omitted = totalChars - FALLBACK_TRUNCATE_HEAD_CHARS - FALLBACK_TRUNCATE_TAIL_CHARS
            Log.i(TAG, "truncateOutput: inline head/tail truncation for $totalChars chars (omitted $omitted)")
            return listOf(
                UIMessagePart.Text(
                    buildString {
                        append(fullText.take(FALLBACK_TRUNCATE_HEAD_CHARS))
                        appendLine()
                        appendLine("[... Output truncated: $omitted of $totalChars characters omitted to protect context window ...]")
                        append(fullText.takeLast(FALLBACK_TRUNCATE_TAIL_CHARS))
                    }
                )
            ) + output.filter { it !is UIMessagePart.Text }
        }

        val fileName = "${Uuid.random()}.txt"
        Log.i(TAG, "truncateOutput: saving $totalChars chars to $fileName")
        val outputDir = File(context.filesDir, FileFolders.TOOL_OUTPUTS).apply { mkdirs() }
        File(outputDir, fileName).writeText(fullText)

        return listOf(
            UIMessagePart.Text(
                buildString {
                    appendLine("[Tool output truncated: $totalChars characters total]")
                    appendLine("Full output saved to: /tool_outputs/$fileName$location")
                    appendLine("Use shell to read: `cat /tool_outputs/$fileName`")
                    appendLine("Use shell to search: `grep \"pattern\" /tool_outputs/$fileName`")
                    appendLine()
                    append(fullText.take(TOOL_OUTPUT_PREVIEW_CHARS))
                }
            )
        ) + output.filter { it !is UIMessagePart.Text }
    }
    private suspend fun advanceCursorAfterForegroundMemoryWrite(
        assistantMemoryId: String,
        conversationId: Uuid,
    ) {
        val conv = conversationRepository.getConversationById(conversationId) ?: return
        val latestMsgTime = conv.dialogueMessages()
            .maxOfOrNull { it.createdAt.toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds() }
            ?: 0L
        val cutoff = maxOf(conv.updateAt.toEpochMilli(), latestMsgTime)
        if (cutoff > 0L) {
            val existingAt = runCatching {
                memoryConsolidationDAO.getConsolidatedAt(conversationId.toString())
            }.getOrNull() ?: 0L
            if (cutoff >= existingAt) {
                runCatching {
                    memoryConsolidationDAO.upsert(MemoryConsolidationEntity(conversationId.toString(), cutoff))
                }
            }
        }
        memoryConsolidationScheduler.markExternallyDone(assistantMemoryId, setOf(conversationId))
    }
}
