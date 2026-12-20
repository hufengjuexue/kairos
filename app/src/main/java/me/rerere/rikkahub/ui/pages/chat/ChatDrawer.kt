package me.rerere.rikkahub.ui.pages.chat

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Book01
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.CloudServer
import me.rerere.hugeicons.stroke.Code
import me.rerere.hugeicons.stroke.Codesandbox
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Favourite
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.FolderCode
import me.rerere.hugeicons.stroke.FolderAdd
import me.rerere.hugeicons.stroke.ImageToVideo
import me.rerere.hugeicons.stroke.LanguageCircle
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.MagicWand01
import me.rerere.hugeicons.stroke.McpServer
import me.rerere.hugeicons.stroke.Message01
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.Moon02
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Pin
import me.rerere.hugeicons.stroke.PinOff
import me.rerere.hugeicons.stroke.Play
import me.rerere.hugeicons.stroke.Puzzle
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Sorting01
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.hugeicons.stroke.TransactionHistory
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.WorkshopDreamThreadStore
import me.rerere.rikkahub.data.datastore.ConversationSortOrder
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.Folder
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.ui.components.ai.AssistantPicker
import me.rerere.rikkahub.ui.components.ui.BackupReminderCard
import me.rerere.rikkahub.ui.components.ui.Greeting
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.components.ui.UpdateCard
import androidx.compose.ui.draw.clip
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.ui.toast.ToastType
import me.rerere.rikkahub.ui.hooks.EditStateContent
import me.rerere.rikkahub.ui.hooks.readBooleanPreference
import me.rerere.rikkahub.ui.hooks.useEditState
import me.rerere.rikkahub.ui.modifier.onClick
import me.rerere.rikkahub.utils.navigateToChatPage
import me.rerere.rikkahub.utils.toDp
import me.rerere.ui.components.Tooltip
import me.rerere.workspace.WorkspaceShellStatus
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

private enum class DrawerMode {
    CHARACTER,
    WORKSHOP,
}

@Composable
fun ChatDrawerContent(
    navController: Navigator,
    vm: ChatVM,
    settings: Settings,
    current: Conversation,
    activeWorkspaceChatId: String? = null,
    onCloseDrawer: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val repo = koinInject<ConversationRepository>()
    val dreamThreadStore = koinInject<WorkshopDreamThreadStore>()

    val activity = context as ComponentActivity
    val drawerVm: ChatDrawerVM = koinViewModel(viewModelStoreOwner = activity)

    var drawerMode by remember {
        mutableStateOf(if (activeWorkspaceChatId != null) DrawerMode.WORKSHOP else DrawerMode.CHARACTER)
    }
    LaunchedEffect(activeWorkspaceChatId, current.id) {
        drawerVm.rememberCurrentChat(current, activeWorkspaceChatId)
        if (activeWorkspaceChatId != null) {
            drawerMode = DrawerMode.WORKSHOP
            drawerVm.selectWorkspace(activeWorkspaceChatId)
        } else {
            drawerMode = DrawerMode.CHARACTER
        }
    }

    val conversations = drawerVm.conversations.collectAsLazyPagingItems()
    val folders by drawerVm.folders.collectAsStateWithLifecycle()
    val selectedFolderId by drawerVm.selectedFolderId.collectAsStateWithLifecycle()
    val memoryDreamStatus by drawerVm.memoryDreamStatus.collectAsStateWithLifecycle()
    val memoryDreaming = memoryDreamStatus.running
    val workspaces by drawerVm.workspaces.collectAsStateWithLifecycle()
    val effectiveWorkspace by drawerVm.effectiveWorkspace.collectAsStateWithLifecycle()
    val workspaceConversations by drawerVm.workspaceConversations.collectAsStateWithLifecycle()
    val dreamThreads by dreamThreadStore.threadsFlow.collectAsStateWithLifecycle()
    val dreamConversationCharacters = remember(dreamThreads, settings.assistants) {
        val byMemoryId = settings.assistants.associateBy { it.memoryId }
        dreamThreads.entries.associate { (memId, ref) ->
            val charName = byMemoryId[memId]?.name?.ifBlank { "未命名角色" } ?: ""
            ref.conversationId to charName
        }
    }
    val dreamConversationAssistants = remember(dreamThreads, settings.assistants) {
        val byMemoryId = settings.assistants.associateBy { it.memoryId }
        dreamThreads.entries.mapNotNull { (memId, ref) ->
            byMemoryId[memId]?.let { assistant -> ref.conversationId to assistant }
        }.toMap()
    }
    var isCreatingDreamThread by remember { mutableStateOf(false) }
    val workspaceCharacterSummary = remember(effectiveWorkspace, settings.assistants) {
        val ws = effectiveWorkspace
        if (ws == null) {
            ""
        } else {
            val bound = settings.assistants.filter { it.workspaceId?.toString() == ws.id }
            when {
                bound.isNotEmpty() -> "已关联 ${bound.size} 个角色"
                settings.assistants.isNotEmpty() -> "互通全部角色（${settings.assistants.size} 个）"
                else -> "暂无角色"
            }
        }
    }
    var renamingWorkspaceConv by remember { mutableStateOf<Conversation?>(null) }
    var renameWorkspaceTitle by remember { mutableStateOf("") }
    var showCreateWorkspaceDialog by remember { mutableStateOf(false) }
    var newWorkspaceName by remember { mutableStateOf("") }
    val conversationListState = rememberLazyListState(
        initialFirstVisibleItemIndex = drawerVm.scrollIndex,
        initialFirstVisibleItemScrollOffset = drawerVm.scrollOffset,
    )

    LaunchedEffect(conversationListState) {
        snapshotFlow {
            conversationListState.firstVisibleItemIndex to
                conversationListState.firstVisibleItemScrollOffset
        }
            .distinctUntilChanged()
            .collectLatest { (index, offset) ->
                drawerVm.saveScrollPosition(index, offset)
            }
    }

    val conversationJobs by vm.conversationJobs.collectAsStateWithLifecycle(
        initialValue = emptyMap(),
    )

    // 昵称编辑状态
    val nicknameEditState = useEditState<String> { newNickname ->
        vm.updateSettings {
            it.copy(
                displaySetting = it.displaySetting.copy(
                    userNickname = newNickname
                )
            )
        }
    }

    // 移动对话状态
    var showMoveToAssistantSheet by remember { mutableStateOf(false) }
    var conversationToMove by remember { mutableStateOf<Conversation?>(null) }
    val bottomSheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

    // 文件夹相关状态
    var showMoveToFolderSheet by remember { mutableStateOf(false) }
    var conversationToMoveFolder by remember { mutableStateOf<Conversation?>(null) }
    val folderSheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var folderToRename by remember { mutableStateOf<Folder?>(null) }
    var folderToDelete by remember { mutableStateOf<Folder?>(null) }

    // Menu popup 状态
    var showMenuPopup by remember { mutableStateOf(false) }
    var showContextBreakdownSheet by remember { mutableStateOf(false) }
    var showStoryScriptSheet by remember { mutableStateOf(false) }

    val updateCheckDisabledUntil = settings.displaySetting.updateCheckDisabledUntilEpochMillis
    var updateChecksEnabled by remember(updateCheckDisabledUntil) {
        mutableStateOf(updateCheckDisabledUntil <= System.currentTimeMillis())
    }
    LaunchedEffect(updateCheckDisabledUntil) {
        while (true) {
            val remaining = updateCheckDisabledUntil - System.currentTimeMillis()
            if (remaining <= 0) {
                updateChecksEnabled = true
                break
            }
            updateChecksEnabled = false
            delay(minOf(remaining, 60 * 60 * 1_000L))
        }
    }

    // 矮屏（如手表、横屏手机）上顶部固定会把会话列表挤没，改为跟随列表一起滚动
    val windowHeight = LocalWindowInfo.current.containerDpSize.height
    val scrollableHeader = windowHeight < 640.dp

    // 抽屉顶部：更新/备份提醒、用户信息、常用入口和文件夹栏
    val drawerHeader: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (updateChecksEnabled && !BuildConfig.IS_PLAY_STORE) {
                val updateState by vm.updateState.collectAsStateWithLifecycle()
                UpdateCard(updateState)
            }

            BackupReminderCard(
                settings = settings,
                onClick = { navController.navigate(Screen.Backup) },
            )

            // 用户头像和昵称自定义区域
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                UIAvatar(
                    name = settings.displaySetting.userNickname.ifBlank { stringResource(R.string.user_default_name) },
                    value = settings.displaySetting.userAvatar,
                    onUpdate = { newAvatar ->
                        vm.updateSettings {
                            it.copy(
                                displaySetting = it.displaySetting.copy(
                                    userAvatar = newAvatar
                                )
                            )
                        }
                    },
                    modifier = Modifier.size(50.dp),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = settings.displaySetting.userNickname.ifBlank { stringResource(R.string.user_default_name) },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable {
                                nicknameEditState.open(settings.displaySetting.userNickname)
                            }
                        )

                        Icon(
                            imageVector = HugeIcons.PencilEdit01,
                            contentDescription = stringResource(R.string.edit),
                            modifier = Modifier
                                .onClick {
                                    nicknameEditState.open(settings.displaySetting.userNickname)
                                }
                                .size(LocalTextStyle.current.fontSize.toDp())
                        )
                    }
                    Greeting(
                        style = MaterialTheme.typography.labelMedium,
                    )
                    val activePersona = settings.resolveActivePersona(settings.assistantId)
                    Text(
                        text = stringResource(
                            R.string.drawer_persona_chip,
                            activePersona?.name?.ifBlank { activePersona.title }
                                ?: stringResource(R.string.drawer_persona_none),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (activePersona != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable {
                            navController.navigate(Screen.Persona)
                        },
                    )
                }
            }

            if (drawerMode == DrawerMode.CHARACTER) {
                DrawerActions(navController = navController)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FolderBar(
                        folders = folders,
                        selectedFolderId = selectedFolderId,
                        onSelect = { drawerVm.selectFolder(it) },
                        onCreate = { showCreateFolderDialog = true },
                        onRename = { folderToRename = it },
                        onDelete = { folderToDelete = it },
                        modifier = Modifier.weight(1f),
                    )

                    ConversationSortButton(
                        sortOrder = settings.displaySetting.conversationSortOrder,
                        onSortOrderChange = { sortOrder ->
                            vm.updateSettings {
                                it.copy(
                                    displaySetting = it.displaySetting.copy(
                                        conversationSortOrder = sortOrder
                                    )
                                )
                            }
                            // 换排序后回到顶部，否则会停留在原来滚动到的位置
                            scope.launch { conversationListState.scrollToItem(0) }
                        },
                    )
                }
            } else {
                WorkshopDrawerQuickActions(
                    workspace = effectiveWorkspace,
                    onNewChat = {
                        scope.launch {
                            val wsId = drawerVm.ensureTargetWorkspaceId()
                            onCloseDrawer()
                            navigateToChatPage(
                                navigator = navController,
                                chatId = Uuid.random(),
                                workspaceId = wsId,
                            )
                        }
                    },
                    onOpenTerminal = { ws ->
                        onCloseDrawer()
                        navController.navigate(Screen.WorkspaceTerminal(ws.id))
                    },
                )
            }
        }
    }

    val currentAssistantName = settings.getCurrentAssistant().name
        .ifBlank { stringResource(R.string.assistant_page_default_assistant) }
    val currentWorkshopName = effectiveWorkspace?.name
        ?: stringResource(R.string.home_page_tab_workshop)
    var isPhaseJumping by remember { mutableStateOf(false) }
    val triggerPhaseJump: () -> Unit = {
        if (!isPhaseJumping && KairosPhaseTransitionController.active.value == null) {
            isPhaseJumping = true
            val toWorkshop = drawerMode != DrawerMode.WORKSHOP
            val animatePhase = settings.displaySetting.enablePhaseTransitionAnimation
            scope.launch {
                try {
                    if (toWorkshop) {
                        val (wsId, targetChatId) = drawerVm.resolveWorkshopJumpTarget()
                        val commitAction = {
                            drawerMode = DrawerMode.WORKSHOP
                            onCloseDrawer()
                            navigateToChatPage(
                                navigator = navController,
                                chatId = targetChatId,
                                workspaceId = wsId,
                            )
                        }
                        if (animatePhase) {
                            KairosPhaseTransitionController.trigger(
                                toWorkshop = true,
                                subtitle = "Agent 工坊 · $currentWorkshopName",
                                onCommit = commitAction,
                            )
                        } else {
                            commitAction()
                        }
                    } else {
                        val targetChatId = drawerVm.resolveCharacterJumpTarget()
                        val commitAction = {
                            drawerMode = DrawerMode.CHARACTER
                            onCloseDrawer()
                            navigateToChatPage(
                                navigator = navController,
                                chatId = targetChatId,
                            )
                        }
                        if (animatePhase) {
                            KairosPhaseTransitionController.trigger(
                                toWorkshop = false,
                                subtitle = "角色剧场 · $currentAssistantName",
                                onCommit = commitAction,
                            )
                        } else {
                            commitAction()
                        }
                    }
                } finally {
                    isPhaseJumping = false
                }
            }
        }
    }

    ModalDrawerSheet(
        modifier = Modifier.width(300.dp)
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KairosPhaseHeaderStrip(
                isWorkshopMode = drawerMode == DrawerMode.WORKSHOP,
                onClick = triggerPhaseJump,
            )
            if (!scrollableHeader) {
                drawerHeader()
            }

            if (drawerMode == DrawerMode.CHARACTER) {
                ConversationList(
                    current = current,
                    conversations = conversations,
                    conversationJobs = conversationJobs.keys,
                    listState = conversationListState,
                    header = if (scrollableHeader) drawerHeader else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    onClick = {
                        onCloseDrawer()
                        navigateToChatPage(navController, it.id)
                    },
                    onRegenerateTitle = {
                        vm.generateTitle(it, true)
                    },
                    onDelete = {
                        scope.launch {
                            vm.deleteConversation(it).join()
                            conversations.refresh()
                            if (it.id == current.id) {
                                onCloseDrawer()
                                navigateToChatPage(navController)
                            }
                        }
                    },
                    onPin = {
                        vm.updatePinnedStatus(it)
                    },
                    onMoveToAssistant = {
                        conversationToMove = it
                        showMoveToAssistantSheet = true
                    },
                    onMoveToFolder = {
                        conversationToMoveFolder = it
                        showMoveToFolderSheet = true
                    }
                )

                if (memoryDreaming) {
                    MemoryDreamingEntry(
                        onClick = {
                            onCloseDrawer()
                            val dreamConvId = memoryDreamStatus.activeDreamConversationId
                            val dreamWsId = memoryDreamStatus.activeDreamWorkspaceId
                            if (dreamConvId != null && !dreamWsId.isNullOrBlank()) {
                                drawerMode = DrawerMode.WORKSHOP
                                navigateToChatPage(
                                    navigator = navController,
                                    chatId = dreamConvId,
                                    workspaceId = dreamWsId,
                                )
                            } else {
                                navController.navigate(Screen.AssistantMemory(settings.assistantId.toString()))
                            }
                        },
                    )
                }
            } else {
                WorkspaceDrawerConversationList(
                    current = current,
                    conversations = workspaceConversations,
                    conversationJobs = conversationJobs.keys,
                    assistants = settings.assistants,
                    dreamConversationCharacters = dreamConversationCharacters,
                    dreamConversationAssistants = dreamConversationAssistants,
                    header = if (scrollableHeader) drawerHeader else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    onClick = { conv ->
                        val wsId = conv.workspaceId ?: effectiveWorkspace?.id
                        onCloseDrawer()
                        if (wsId != null) {
                            navigateToChatPage(
                                navigator = navController,
                                chatId = conv.id,
                                workspaceId = wsId,
                            )
                        }
                    },
                    onNewDreamChat = { assistant ->
                        if (!isCreatingDreamThread) {
                            isCreatingDreamThread = true
                            scope.launch {
                                try {
                                    val ref = drawerVm.startNewDreamThread(assistant)
                                    drawerVm.selectWorkspace(ref.workspaceId)
                                    onCloseDrawer()
                                    navigateToChatPage(
                                        navigator = navController,
                                        chatId = ref.conversationId,
                                        workspaceId = ref.workspaceId,
                                    )
                                } catch (e: Exception) {
                                    toaster.show(
                                        "新开做梦对话失败：${e.message ?: "未知错误"}",
                                        type = ToastType.Error,
                                    )
                                } finally {
                                    isCreatingDreamThread = false
                                }
                            }
                        }
                    },
                    onNewChat = {
                        scope.launch {
                            val wsId = drawerVm.ensureTargetWorkspaceId()
                            onCloseDrawer()
                            navigateToChatPage(
                                navigator = navController,
                                chatId = Uuid.random(),
                                workspaceId = wsId,
                            )
                        }
                    },
                    onPin = { drawerVm.togglePinWorkspaceConversation(it) },
                    onRename = { conv ->
                        renamingWorkspaceConv = conv
                        renameWorkspaceTitle = conv.title
                    },
                    onDelete = { conv ->
                        scope.launch {
                            drawerVm.deleteWorkspaceConversation(conv).join()
                            if (conv.id == current.id) {
                                val wsId = conv.workspaceId ?: effectiveWorkspace?.id
                                onCloseDrawer()
                                if (wsId != null) {
                                    navigateToChatPage(
                                        navigator = navController,
                                        chatId = Uuid.random(),
                                        workspaceId = wsId,
                                    )
                                } else {
                                    navigateToChatPage(navController)
                                }
                            }
                        }
                    },
                )
            }

            if (drawerMode == DrawerMode.CHARACTER) {
                // 角色选择器（点击条切角色，点击角色头像进角色设定，紧贴头像左侧镶嵌 Kairos 双弧圆徽章直切 Agent 工坊）
                AssistantPicker(
                    settings = settings,
                    onSelectAssistant = { assistant ->
                        val updateJob = vm.updateSettings { it.copy(assistantId = assistant.id) }
                        scope.launch {
                            updateJob.join()
                            val id = if (context.readBooleanPreference("create_new_conversation_on_start", true)) {
                                Uuid.random()
                            } else {
                                repo.getConversationsOfAssistant(assistant.id)
                                    .first()
                                    .firstOrNull()
                                    ?.id ?: Uuid.random()
                            }
                            onCloseDrawer()
                            navigateToChatPage(navigator = navController, chatId = id)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    onClickSetting = {
                        val currentAssistantId = settings.assistantId
                        onCloseDrawer()
                        navController.navigate(Screen.AssistantDetail(id = currentAssistantId.toString()))
                    },
                    trailingAction = {
                        KairosPhaseMedallionButton(
                            isWorkshopMode = false,
                            onClick = triggerPhaseJump,
                        )
                    },
                )
            } else {
                // 工坊选择器：点击条切项目，右侧唯一「管理项目」入口直达 4 分区项目空间，左侧 Kairos 双弧徽章直切回角色
                WorkshopPicker(
                    workspaces = workspaces,
                    currentWorkspace = effectiveWorkspace,
                    characterSummary = workspaceCharacterSummary,
                    allAssistants = settings.assistants,
                    onSelectWorkspace = { ws ->
                        drawerVm.selectWorkspace(ws.id)
                    },
                    onCreateWorkspace = {
                        newWorkspaceName = ""
                        showCreateWorkspaceDialog = true
                    },
                    onManageAll = {
                        onCloseDrawer()
                        navController.navigate(Screen.Workspaces)
                    },
                    onClickDetail = { ws ->
                        onCloseDrawer()
                        navController.navigate(Screen.WorkspaceDetail(ws.id))
                    },
                    trailingAction = {
                        KairosPhaseMedallionButton(
                            isWorkshopMode = true,
                            onClick = triggerPhaseJump,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            ) {
                if (drawerMode == DrawerMode.CHARACTER) {
                    DrawerAction(
                        icon = {
                            Icon(
                                imageVector = HugeIcons.LookTop,
                                contentDescription = stringResource(R.string.assistant_page_title)
                            )
                        },
                        label = {
                            Text(stringResource(R.string.assistant_page_title))
                        },
                        onClick = {
                            onCloseDrawer()
                            navController.navigate(Screen.Assistant)
                        },
                    )

                    Box {
                        DrawerAction(
                            icon = {
                                Icon(HugeIcons.MagicWand01, null)
                            },
                            label = {
                                Text(stringResource(R.string.menu))
                            },
                            onClick = {
                                showMenuPopup = true
                            },
                        )
                        DropdownMenu(
                            expanded = showMenuPopup,
                            onDismissRequest = { showMenuPopup = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_toolbox_context_breakdown)) },
                                leadingIcon = { Icon(HugeIcons.Layers01, null) },
                                onClick = {
                                    showMenuPopup = false
                                    showContextBreakdownSheet = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_toolbox_story_title)) },
                                leadingIcon = { Icon(HugeIcons.Book01, null) },
                                onClick = {
                                    showMenuPopup = false
                                    showStoryScriptSheet = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_page_menu_view_prompt)) },
                                leadingIcon = { Icon(HugeIcons.Code, null) },
                                onClick = {
                                    showMenuPopup = false
                                    openPromptDebugWebView(context, navController, toaster, current.id)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("统计数据") },
                                leadingIcon = { Icon(HugeIcons.ChartColumn, null) },
                                onClick = {
                                    showMenuPopup = false
                                    navController.navigate(Screen.Stats)
                                }
                            )
                        }
                    }

                    DrawerAction(
                        icon = {
                            Icon(HugeIcons.Favourite, stringResource(R.string.favorite_page_title))
                        },
                        label = {
                            Text(stringResource(R.string.favorite_page_title))
                        },
                        onClick = {
                            onCloseDrawer()
                            navController.navigate(Screen.Favorite)
                        },
                    )
                } else {
                    // Agent 工坊模式专属底部设置胶囊：项目、技能、MCP，与角色模式彻底区分且零重复图标
                    DrawerAction(
                        icon = {
                            Icon(HugeIcons.FolderCode, contentDescription = "工坊项目")
                        },
                        label = { Text("项目") },
                        onClick = {
                            onCloseDrawer()
                            navController.navigate(Screen.Workspaces)
                        },
                    )

                    DrawerAction(
                        icon = {
                            Icon(HugeIcons.Puzzle, contentDescription = "Agent 技能")
                        },
                        label = { Text("技能") },
                        onClick = {
                            onCloseDrawer()
                            navController.navigate(Screen.Skills)
                        },
                    )

                    DrawerAction(
                        icon = {
                            Icon(HugeIcons.McpServer, contentDescription = "MCP 工具")
                        },
                        label = { Text("MCP") },
                        onClick = {
                            onCloseDrawer()
                            navController.navigate(Screen.SettingMcp)
                        },
                    )
                }

                Spacer(Modifier.weight(1f))

                // 总设置永远保留
                DrawerAction(
                    icon = {
                        Icon(HugeIcons.Settings03, null)
                    },
                    label = { Text(stringResource(R.string.settings)) },
                    onClick = {
                        onCloseDrawer()
                        navController.navigate(Screen.Setting)
                    },
                )
            }
        }
    }

    if (showContextBreakdownSheet) {
        val activeAssistant = settings.getAssistantById(current.assistantId)
            ?: settings.getCurrentAssistant()
        ContextBreakdownSheet(
            conversation = current,
            assistant = activeAssistant,
            onDismissRequest = { showContextBreakdownSheet = false },
        )
    }

    if (showStoryScriptSheet) {
        val activeAssistant = settings.getAssistantById(current.assistantId)
            ?: settings.getCurrentAssistant()
        StoryScriptSheet(
            conversation = current,
            assistantName = activeAssistant.name,
            userNickname = settings.displaySetting.userNickname,
            onDismissRequest = { showStoryScriptSheet = false },
        )
    }

    renamingWorkspaceConv?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingWorkspaceConv = null },
            title = { Text("重命名工坊对话") },
            text = {
                OutlinedTextField(
                    value = renameWorkspaceTitle,
                    onValueChange = { renameWorkspaceTitle = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameWorkspaceTitle.isNotBlank(),
                    onClick = {
                        drawerVm.renameWorkspaceConversation(target, renameWorkspaceTitle)
                        renamingWorkspaceConv = null
                    }
                ) {
                    Text(stringResource(R.string.chat_page_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingWorkspaceConv = null }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            },
        )
    }

    if (showCreateWorkspaceDialog) {
        AlertDialog(
            onDismissRequest = { showCreateWorkspaceDialog = false },
            title = { Text("新建工坊项目") },
            text = {
                OutlinedTextField(
                    value = newWorkspaceName,
                    onValueChange = { newWorkspaceName = it },
                    label = { Text("项目名称") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newWorkspaceName.isNotBlank(),
                    onClick = {
                        val name = newWorkspaceName.trim()
                        showCreateWorkspaceDialog = false
                        drawerVm.createWorkspace(name)
                    }
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateWorkspaceDialog = false }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            },
        )
    }

    // 昵称编辑对话框
    nicknameEditState.EditStateContent { nickname, onUpdate ->
        AlertDialog(
            onDismissRequest = {
                nicknameEditState.dismiss()
            },
            title = {
                Text(stringResource(R.string.chat_page_edit_nickname))
            },
            text = {
                OutlinedTextField(
                    value = nickname,
                    onValueChange = onUpdate,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.chat_page_nickname_placeholder)) }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        nicknameEditState.confirm()
                    }
                ) {
                    Text(stringResource(R.string.chat_page_save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        nicknameEditState.dismiss()
                    }
                ) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // 移动到文件夹 Bottom Sheet
    if (showMoveToFolderSheet) {
        val doMove: (Uuid?) -> Unit = { folderId ->
            conversationToMoveFolder?.let { conversation ->
                drawerVm.moveConversationToFolder(conversation.id, folderId)
                scope.launch {
                    folderSheetState.hide()
                    showMoveToFolderSheet = false
                    conversationToMoveFolder = null
                    conversations.refresh()
                }
            }
        }
        ModalBottomSheet(
            onDismissRequest = {
                showMoveToFolderSheet = false
                conversationToMoveFolder = null
            },
            sheetState = folderSheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.chat_page_move_to_folder),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                // 移出文件夹（未归类）
                Surface(
                    onClick = { doMove(null) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = if (conversationToMoveFolder?.folderId == null) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(HugeIcons.Folder01, null)
                        Text(
                            text = stringResource(R.string.chat_page_remove_from_folder),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(folders) { folder ->
                        val isCurrent = folder.id == conversationToMoveFolder?.folderId
                        Surface(
                            onClick = { doMove(folder.id) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.surfaceVariant
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            tonalElevation = if (isCurrent) 2.dp else 0.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(HugeIcons.Folder01, null)
                                Text(
                                    text = folder.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 新建文件夹对话框
    if (showCreateFolderDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text(stringResource(R.string.chat_page_create_folder)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.chat_page_folder_name)) }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        drawerVm.createFolder(name)
                        showCreateFolderDialog = false
                    },
                    enabled = name.isNotBlank()
                ) { Text(stringResource(R.string.chat_page_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // 重命名文件夹对话框
    folderToRename?.let { folder ->
        var name by remember(folder.id) { mutableStateOf(folder.name) }
        AlertDialog(
            onDismissRequest = { folderToRename = null },
            title = { Text(stringResource(R.string.chat_page_rename_folder)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        drawerVm.renameFolder(folder.id, name)
                        folderToRename = null
                    },
                    enabled = name.isNotBlank()
                ) { Text(stringResource(R.string.chat_page_save)) }
            },
            dismissButton = {
                TextButton(onClick = { folderToRename = null }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // 删除文件夹确认
    folderToDelete?.let { folder ->
        AlertDialog(
            onDismissRequest = { folderToDelete = null },
            title = { Text(stringResource(R.string.chat_page_delete_folder)) },
            text = { Text(stringResource(R.string.chat_page_delete_folder_confirm, folder.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (drawerVm.deleteFolder(folder.id)) {
                            folderToDelete = null
                            conversations.refresh()
                        } else {
                            toaster.show(context.getString(R.string.chat_page_delete_folder_generating), type = ToastType.Warning)
                        }
                    }
                ) { Text(stringResource(R.string.chat_page_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { folderToDelete = null }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // 移动到助手 Bottom Sheet
    if (showMoveToAssistantSheet) {
        ModalBottomSheet(
            onDismissRequest = {
                showMoveToAssistantSheet = false
                conversationToMove = null
            },
            sheetState = bottomSheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.chat_page_move_to_assistant),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(settings.assistants) { assistant ->
                        AssistantItem(
                            assistant = assistant,
                            isCurrentAssistant = assistant.id == conversationToMove?.assistantId,
                            onClick = {
                                conversationToMove?.let { conversation ->
                                    vm.moveConversationToAssistant(conversation, assistant.id)
                                    scope.launch {
                                        bottomSheetState.hide()
                                        showMoveToAssistantSheet = false
                                        conversationToMove = null
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerActions(navController: Navigator) {
    Column {
        // 历史记录入口，行尾是搜索入口
        DrawerEntry(
            icon = HugeIcons.TransactionHistory,
            text = stringResource(R.string.chat_page_history),
            onClick = { navController.navigate(Screen.History) },
            trailingIcon = HugeIcons.Search01,
            trailingDescription = stringResource(R.string.chat_page_search_chats),
            onTrailingClick = { navController.navigate(Screen.MessageSearch) },
        )

        // 媒体创作入口
        DrawerEntry(
            icon = HugeIcons.ImageToVideo,
            text = stringResource(R.string.media_creation_title),
            onClick = { navController.navigate(Screen.MediaCreationSessions) },
        )

        // 翻译入口
        DrawerEntry(
            icon = HugeIcons.LanguageCircle,
            text = stringResource(R.string.chat_page_menu_ai_translator),
            onClick = { navController.navigate(Screen.Translator) },
        )
    }
}

@Composable
private fun DrawerEntry(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    trailingIcon: ImageVector? = null,
    trailingDescription: String? = null,
    onTrailingClick: () -> Unit = {},
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (trailingIcon != null) {
                // 不用 IconButton，它的 48dp 最小尺寸会把这一行撑得比其他行高
                Box(
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onTrailingClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = trailingIcon,
                        contentDescription = trailingDescription,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// 后台正在整理当前助手的记忆，点开是记忆页
@Composable
private fun MemoryDreamingEntry(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ContainedLoadingIndicator(modifier = Modifier.size(18.dp))
            Text(
                text = stringResource(R.string.memory_dreaming),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun DrawerAction(
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    label: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = CircleShape,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Tooltip(
            tooltip = {
                label()
            }
        ) {
            Box(
                modifier = Modifier
                    .padding(10.dp)
                    .size(20.dp),
            ) {
                icon()
            }
        }
    }
}

@Composable
private fun FolderBar(
    folders: List<Folder>,
    selectedFolderId: Uuid?,
    onSelect: (Uuid?) -> Unit,
    onCreate: () -> Unit,
    onRename: (Folder) -> Unit,
    onDelete: (Folder) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item {
            FolderChip(
                label = stringResource(R.string.chat_page_folder_default),
                selected = selectedFolderId == null,
                onClick = { onSelect(null) },
                onLongClick = {},
            )
        }
        items(folders) { folder ->
            var menuExpanded by remember { mutableStateOf(false) }
            Box {
                FolderChip(
                    label = folder.name,
                    icon = HugeIcons.Folder01,
                    selected = selectedFolderId == folder.id,
                    onClick = { onSelect(folder.id) },
                    onLongClick = { menuExpanded = true },
                )
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_page_rename)) },
                        leadingIcon = { Icon(HugeIcons.PencilEdit01, null) },
                        onClick = {
                            onRename(folder)
                            menuExpanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_page_delete)) },
                        leadingIcon = { Icon(HugeIcons.Delete01, null) },
                        onClick = {
                            onDelete(folder)
                            menuExpanded = false
                        }
                    )
                }
            }
        }
        item {
            FolderChip(
                label = stringResource(R.string.chat_page_folder_add),
                icon = HugeIcons.FolderAdd,
                selected = false,
                onClick = onCreate,
                onLongClick = {},
            )
        }
    }
}

@Composable
private fun ConversationSortButton(
    sortOrder: ConversationSortOrder,
    onSortOrderChange: (ConversationSortOrder) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { menuExpanded = true },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Tooltip(
                tooltip = { Text(stringResource(R.string.chat_page_sort_conversations)) }
            ) {
                Icon(
                    imageVector = HugeIcons.Sorting01,
                    contentDescription = stringResource(R.string.chat_page_sort_conversations),
                    modifier = Modifier
                        .padding(8.dp)
                        .size(16.dp),
                )
            }
        }
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
        ) {
            ConversationSortOrder.entries.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                when (option) {
                                    ConversationSortOrder.UPDATE_TIME -> R.string.chat_page_sort_by_update_time
                                    ConversationSortOrder.CREATE_TIME -> R.string.chat_page_sort_by_create_time
                                }
                            )
                        )
                    },
                    trailingIcon = {
                        if (option == sortOrder) {
                            Icon(HugeIcons.Tick01, null, modifier = Modifier.size(18.dp))
                        }
                    },
                    onClick = {
                        menuExpanded = false
                        if (option != sortOrder) onSortOrderChange(option)
                    }
                )
            }
        }
    }
}

@Composable
private fun FolderChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    icon: ImageVector? = null,
) {
    Surface(
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier
            .clip(CircleShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (icon != null) {
                Icon(icon, null, modifier = Modifier.size(14.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AssistantItem(
    assistant: Assistant,
    isCurrentAssistant: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (isCurrentAssistant) {
            MaterialTheme.colorScheme.surfaceVariant
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = if (isCurrentAssistant) 2.dp else 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UIAvatar(
                name = assistant.name,
                value = assistant.avatar,
                onUpdate = {},
                modifier = Modifier.size(40.dp),
            )
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isCurrentAssistant) {
                    Text(
                        text = stringResource(R.string.assistant_page_current_assistant),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkshopDrawerQuickActions(
    workspace: WorkspaceEntity?,
    onNewChat: () -> Unit,
    onOpenTerminal: (WorkspaceEntity) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = onNewChat,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.weight(1f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = HugeIcons.MessageAdd01,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = "新建工坊对话",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                )
            }
        }
        if (workspace != null && workspace.shellStatus == WorkspaceShellStatus.READY.name) {
            Surface(
                onClick = { onOpenTerminal(workspace) },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Tooltip(tooltip = { Text("打开终端") }) {
                    Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                        Icon(
                            HugeIcons.ComputerTerminal01,
                            contentDescription = "打开终端",
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun isDreamConversation(
    conv: Conversation,
    dreamConversationCharacters: Map<Uuid, String>,
): Boolean = conv.id in dreamConversationCharacters || conv.title.contains("做梦整理")

private fun resolveConversationCharacterLabel(
    conv: Conversation,
    assistants: List<Assistant>,
    dreamConversationCharacters: Map<Uuid, String>,
    isDream: Boolean,
): String {
    dreamConversationCharacters[conv.id]?.takeIf { it.isNotBlank() }?.let { return it }
    if (isDream && conv.title.contains("·")) {
        val afterDot = conv.title.substringAfterLast('·').trim()
        if (afterDot.isNotBlank()) return afterDot
    }
    return assistants.firstOrNull { it.id == conv.assistantId }?.name?.ifBlank { "" }.orEmpty()
}

private fun resolveDreamAssistant(
    conv: Conversation,
    assistants: List<Assistant>,
    dreamConversationAssistants: Map<Uuid, Assistant>,
): Assistant? {
    dreamConversationAssistants[conv.id]?.let { return it }
    assistants.firstOrNull { it.id == conv.assistantId }?.let { return it }
    if (conv.title.contains("·")) {
        val afterDot = conv.title.substringAfterLast('·').trim()
        if (afterDot.isNotBlank()) {
            assistants.firstOrNull { it.name.trim() == afterDot }?.let { return it }
        }
    }
    return null
}

@Composable
private fun WorkspaceDrawerSectionHeader(
    icon: ImageVector,
    title: String,
    count: Int,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(13.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }
}

@Composable
private fun WorkspaceDrawerConversationRow(
    conv: Conversation,
    isSelected: Boolean,
    isRunning: Boolean,
    isDream: Boolean,
    characterLabel: String,
    onClick: () -> Unit,
    onNewDream: (() -> Unit)? = null,
    onPin: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var showMenu by remember(conv.id) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            Color.Transparent
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = { showMenu = true },
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = when {
                    conv.isPinned -> HugeIcons.Pin
                    isDream -> HugeIcons.Moon02
                    else -> HugeIcons.Message01
                },
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (isSelected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = conv.title.ifBlank { stringResource(R.string.chat_page_new_chat) },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (characterLabel.isNotBlank()) {
                    Text(
                        text = if (isDream) "做梦对象：$characterLabel" else "关联角色：$characterLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isRunning) {
                ContainedLoadingIndicator(modifier = Modifier.size(18.dp))
            }
            if (isDream && onNewDream != null) {
                Tooltip(tooltip = { Text("新开做梦对话") }) {
                    IconButton(
                        onClick = onNewDream,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = HugeIcons.MessageAdd01,
                            contentDescription = "新开做梦对话",
                            modifier = Modifier.size(16.dp),
                            tint = if (isSelected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
            Box {
                IconButton(
                    onClick = { showMenu = true },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = HugeIcons.MoreVertical,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(if (conv.isPinned) "取消置顶" else "置顶") },
                        leadingIcon = {
                            Icon(if (conv.isPinned) HugeIcons.PinOff else HugeIcons.Pin, null)
                        },
                        onClick = {
                            showMenu = false
                            onPin()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("重命名") },
                        leadingIcon = { Icon(HugeIcons.PencilEdit01, null) },
                        onClick = {
                            showMenu = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete)) },
                        leadingIcon = { Icon(HugeIcons.Delete01, null) },
                        onClick = {
                            showMenu = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceDrawerConversationList(
    current: Conversation,
    conversations: List<Conversation>,
    conversationJobs: Set<Uuid>,
    assistants: List<Assistant>,
    dreamConversationCharacters: Map<Uuid, String>,
    dreamConversationAssistants: Map<Uuid, Assistant>,
    header: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: (Conversation) -> Unit,
    onNewDreamChat: (Assistant) -> Unit,
    onNewChat: () -> Unit,
    onPin: (Conversation) -> Unit,
    onRename: (Conversation) -> Unit,
    onDelete: (Conversation) -> Unit,
) {
    val (dreamConversations, regularConversations) = remember(conversations, dreamConversationCharacters) {
        conversations.partition { isDreamConversation(it, dreamConversationCharacters) }
    }

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (header != null) {
            item(key = "ws_drawer_header") {
                header()
            }
        }
        if (conversations.isEmpty()) {
            item(key = "ws_empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = HugeIcons.Codesandbox,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    )
                    Text(
                        text = "当前项目还没有工坊对话",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(onClick = onNewChat) {
                        Icon(HugeIcons.Play, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("开始工坊对话")
                    }
                }
            }
        } else {
            if (dreamConversations.isNotEmpty()) {
                item(key = "ws_section_dream") {
                    WorkspaceDrawerSectionHeader(
                        icon = HugeIcons.Moon02,
                        title = "自动/手动做梦记录",
                        count = dreamConversations.size,
                    )
                }
                items(dreamConversations, key = { it.id.toString() }) { conv ->
                    val dreamAssistant = remember(conv, assistants, dreamConversationAssistants) {
                        resolveDreamAssistant(conv, assistants, dreamConversationAssistants)
                    }
                    WorkspaceDrawerConversationRow(
                        conv = conv,
                        isSelected = conv.id == current.id,
                        isRunning = conv.id in conversationJobs,
                        isDream = true,
                        characterLabel = resolveConversationCharacterLabel(
                            conv = conv,
                            assistants = assistants,
                            dreamConversationCharacters = dreamConversationCharacters,
                            isDream = true,
                        ),
                        onClick = { onClick(conv) },
                        onNewDream = dreamAssistant?.let { assistant -> { onNewDreamChat(assistant) } },
                        onPin = { onPin(conv) },
                        onRename = { onRename(conv) },
                        onDelete = { onDelete(conv) },
                    )
                }
            }
            if (regularConversations.isNotEmpty()) {
                item(key = "ws_section_regular") {
                    WorkspaceDrawerSectionHeader(
                        icon = HugeIcons.Message01,
                        title = "工坊对话",
                        count = regularConversations.size,
                    )
                }
                items(regularConversations, key = { it.id.toString() }) { conv ->
                    WorkspaceDrawerConversationRow(
                        conv = conv,
                        isSelected = conv.id == current.id,
                        isRunning = conv.id in conversationJobs,
                        isDream = false,
                        characterLabel = resolveConversationCharacterLabel(
                            conv = conv,
                            assistants = assistants,
                            dreamConversationCharacters = dreamConversationCharacters,
                            isDream = false,
                        ),
                        onClick = { onClick(conv) },
                        onPin = { onPin(conv) },
                        onRename = { onRename(conv) },
                        onDelete = { onDelete(conv) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkshopPicker(
    workspaces: List<WorkspaceEntity>,
    currentWorkspace: WorkspaceEntity?,
    characterSummary: String,
    allAssistants: List<Assistant>,
    onSelectWorkspace: (WorkspaceEntity) -> Unit,
    onCreateWorkspace: () -> Unit,
    onManageAll: () -> Unit,
    onClickDetail: (WorkspaceEntity) -> Unit,
    trailingAction: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var showPicker by remember { mutableStateOf(false) }

    NavigationDrawerItem(
        icon = {
            Icon(
                imageVector = if (currentWorkspace?.isSsh() == true) HugeIcons.CloudServer else HugeIcons.Folder01,
                contentDescription = null,
            )
        },
        label = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = currentWorkspace?.name ?: stringResource(R.string.home_page_tab_workshop),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (characterSummary.isNotBlank()) {
                        Text(
                            text = characterSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (trailingAction != null) {
                    Spacer(Modifier.width(4.dp))
                    trailingAction()
                }
                if (currentWorkspace != null) {
                    Spacer(Modifier.width(6.dp))
                    Tooltip(tooltip = { Text("管理项目") }) {
                        Surface(
                            onClick = { onClickDetail(currentWorkspace) },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = HugeIcons.Settings03,
                                    contentDescription = "管理项目",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        },
        onClick = { showPicker = true },
        modifier = modifier,
        selected = false,
    )

    if (showPicker) {
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
        ModalBottomSheet(
            onDismissRequest = { showPicker = false },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "切换工坊项目",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            showPicker = false
                            onCreateWorkspace()
                        }
                    ) {
                        Icon(HugeIcons.Add01, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("新建")
                    }
                    TextButton(
                        onClick = {
                            showPicker = false
                            onManageAll()
                        }
                    ) {
                        Text("全部")
                    }
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(workspaces, key = { it.id }) { ws ->
                        val selected = ws.id == currentWorkspace?.id
                        val boundCount = allAssistants.count { it.workspaceId?.toString() == ws.id }
                        val roleLabel = when {
                            boundCount > 0 -> "已关联 $boundCount 个角色"
                            allAssistants.isNotEmpty() -> "互通全部角色"
                            else -> "暂无角色"
                        }
                        Surface(
                            onClick = {
                                showPicker = false
                                onSelectWorkspace(ws)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = if (ws.isSsh()) HugeIcons.CloudServer else HugeIcons.FolderCode,
                                    contentDescription = null,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ws.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = buildString {
                                            append(if (ws.isSsh()) "SSH 远程项目" else if (ws.shellStatus == WorkspaceShellStatus.READY.name) "本地项目 · 环境就绪" else "本地项目")
                                            append(" · ")
                                            append(roleLabel)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (selected) {
                                    Icon(HugeIcons.Tick01, null, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
