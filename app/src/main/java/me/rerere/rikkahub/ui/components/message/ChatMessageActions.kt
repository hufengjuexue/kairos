package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import kotlinx.datetime.toJavaLocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.SlidersHorizontal
import me.rerere.hugeicons.stroke.StopCircle
import me.rerere.hugeicons.stroke.VolumeHigh
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.MessageActionItem
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalTTSState
import me.rerere.rikkahub.utils.toLocalString
import me.rerere.rikkahub.utils.toMessageTimeString

/**
 * 统一封装单条消息的全部动作回调，让每个动作在「快捷操作栏」和「三个点更多菜单」之间自由挪动后都能无缝工作。
 */
internal class MessageActionCallbacks(
    val onCopy: () -> Unit,
    val onRequestRegenerate: () -> Unit,
    val onContinue: (() -> Unit)?,
    val onToggleTts: (shouldSpeak: Boolean) -> Unit,
    val onRequestTranslate: (() -> Unit)?,
    val onSelectAndCopy: () -> Unit,
    val onWebViewPreview: () -> Unit,
    val onEdit: () -> Unit,
    val onShare: () -> Unit,
    val onFork: () -> Unit,
    val isFavorite: Boolean,
    val onToggleFavorite: (() -> Unit)?,
    val onDelete: () -> Unit,
    val onRequestDeleteConfirm: () -> Unit,
)

internal fun isMessageActionAvailable(
    item: MessageActionItem,
    message: UIMessage,
    callbacks: MessageActionCallbacks,
    hasTextContent: Boolean,
): Boolean = when (item) {
    MessageActionItem.COPY,
    MessageActionItem.REGENERATE,
    MessageActionItem.SELECT_AND_COPY,
    MessageActionItem.EDIT,
    MessageActionItem.SHARE,
    MessageActionItem.FORK,
    MessageActionItem.DELETE -> true
    MessageActionItem.CONTINUE -> message.role == MessageRole.ASSISTANT && callbacks.onContinue != null
    MessageActionItem.TTS -> message.role == MessageRole.ASSISTANT
    MessageActionItem.TRANSLATE -> message.role == MessageRole.ASSISTANT && callbacks.onRequestTranslate != null
    MessageActionItem.WEBVIEW_PREVIEW -> hasTextContent
    MessageActionItem.FAVORITE -> callbacks.onToggleFavorite != null
}

@Composable
internal fun ColumnScope.ChatMessageActionButtons(
    message: UIMessage,
    node: MessageNode,
    onUpdate: (MessageNode) -> Unit,
    callbacks: MessageActionCallbacks,
    onOpenActionSheet: () -> Unit,
) {
    val settings = LocalSettings.current
    val config = settings.displaySetting.messageActionsConfig.normalized()
    val hasTextContent = message.parts.filterIsInstance<UIMessagePart.Text>()
        .any { it.text.isNotBlank() }
    val tts = LocalTTSState.current
    val isSpeaking by tts.isSpeaking.collectAsState()
    val isTtsAvailable by tts.isAvailable.collectAsState()

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        config.quickActions.fastForEach { item ->
            if (!isMessageActionAvailable(item, message, callbacks, hasTextContent)) return@fastForEach

            if (item == MessageActionItem.TTS) {
                // 朗读中换成带底色的方角按钮
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                    IconToggleButton(
                        checked = isSpeaking,
                        onCheckedChange = callbacks.onToggleTts,
                        shapes = IconButtonDefaults.toggleableShapes(),
                        modifier = Modifier.size(IconButtonDefaults.extraSmallContainerSize()),
                        enabled = isTtsAvailable,
                        colors = IconButtonDefaults.iconToggleButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    ) {
                        Icon(
                            imageVector = if (isSpeaking) HugeIcons.StopCircle else HugeIcons.VolumeHigh,
                            contentDescription = stringResource(R.string.tts),
                            modifier = Modifier.size(ActionIconSize),
                        )
                    }
                }
            } else {
                val contentColor = when {
                    item == MessageActionItem.DELETE -> MaterialTheme.colorScheme.error
                    item == MessageActionItem.FAVORITE && callbacks.isFavorite -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                ChatMessageActionButton(
                    icon = item.iconVector(),
                    contentDescription = item.displayLabel(
                        isFavorite = callbacks.isFavorite,
                        isSpeaking = isSpeaking,
                    ),
                    contentColor = contentColor,
                    onClick = {
                        when (item) {
                            MessageActionItem.COPY -> callbacks.onCopy()
                            MessageActionItem.REGENERATE -> callbacks.onRequestRegenerate()
                            MessageActionItem.CONTINUE -> callbacks.onContinue?.invoke()
                            MessageActionItem.TRANSLATE -> callbacks.onRequestTranslate?.invoke()
                            MessageActionItem.SELECT_AND_COPY -> callbacks.onSelectAndCopy()
                            MessageActionItem.WEBVIEW_PREVIEW -> callbacks.onWebViewPreview()
                            MessageActionItem.EDIT -> callbacks.onEdit()
                            MessageActionItem.SHARE -> callbacks.onShare()
                            MessageActionItem.FORK -> callbacks.onFork()
                            MessageActionItem.FAVORITE -> callbacks.onToggleFavorite?.invoke()
                            // 删除外露到快捷栏时弹确认，防止手滑误删
                            MessageActionItem.DELETE -> callbacks.onRequestDeleteConfirm()
                            MessageActionItem.TTS -> Unit
                        }
                    },
                )
            }
        }

        ChatMessageActionButton(
            icon = HugeIcons.MoreVertical,
            contentDescription = stringResource(R.string.more_options),
            onClick = onOpenActionSheet,
        )

        ChatMessageBranchSelector(
            node = node,
            onUpdate = onUpdate,
        )

        if (settings.displaySetting.showDateTimeInMessage) {
            val displayTime = if (message.role == MessageRole.ASSISTANT) {
                message.finishedAt ?: message.createdAt
            } else {
                message.createdAt
            }
            Text(
                text = displayTime.toJavaLocalDateTime().toMessageTimeString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

private val ActionIconSize = 18.dp

// 消息下方的小号图标按钮，按下时圆形收成方角
@Composable
internal fun ChatMessageActionButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    // 按钮排得密，不让 48dp 的最小触控尺寸把间距撑开
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        IconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = modifier.size(IconButtonDefaults.extraSmallContainerSize()),
            enabled = enabled,
            colors = IconButtonDefaults.iconButtonColors(
                contentColor = contentColor,
            ),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(ActionIconSize),
            )
        }
    }
}

private class MessageSheetAction(
    val icon: ImageVector,
    val label: String,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

@Composable
internal fun ChatMessageActionsSheet(
    message: UIMessage,
    model: Model?,
    callbacks: MessageActionCallbacks,
    onCustomizeActions: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val settings = LocalSettings.current
    val config = settings.displaySetting.messageActionsConfig.normalized()
    val tts = LocalTTSState.current
    val isSpeaking by tts.isSpeaking.collectAsState()
    val isTtsAvailable by tts.isAvailable.collectAsState()
    val maxSheetHeight = (LocalWindowInfo.current.containerDpSize.height * 0.80f).coerceAtLeast(360.dp)
    val scrollState = rememberScrollState()
    val scrollGuard = rememberSheetScrollGuard(scrollState)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        val hasTextContent = message.parts.filterIsInstance<UIMessagePart.Text>()
            .any { it.text.isNotBlank() }

        val actions = config.menuActions.mapNotNull { item ->
            if (!isMessageActionAvailable(item, message, callbacks, hasTextContent)) return@mapNotNull null
            val icon = if (item == MessageActionItem.TTS && isSpeaking) {
                HugeIcons.StopCircle
            } else {
                item.iconVector()
            }
            val label = item.displayLabel(
                isFavorite = callbacks.isFavorite,
                isSpeaking = isSpeaking,
            )
            MessageSheetAction(
                icon = icon,
                label = label,
                destructive = item == MessageActionItem.DELETE,
                enabled = item != MessageActionItem.TTS || isTtsAvailable,
                onClick = {
                    when (item) {
                        MessageActionItem.COPY -> callbacks.onCopy()
                        MessageActionItem.REGENERATE -> callbacks.onRequestRegenerate()
                        MessageActionItem.CONTINUE -> callbacks.onContinue?.invoke()
                        MessageActionItem.TTS -> callbacks.onToggleTts(!isSpeaking)
                        MessageActionItem.TRANSLATE -> callbacks.onRequestTranslate?.invoke()
                        MessageActionItem.SELECT_AND_COPY -> callbacks.onSelectAndCopy()
                        MessageActionItem.WEBVIEW_PREVIEW -> callbacks.onWebViewPreview()
                        MessageActionItem.EDIT -> callbacks.onEdit()
                        MessageActionItem.SHARE -> callbacks.onShare()
                        MessageActionItem.FORK -> callbacks.onFork()
                        MessageActionItem.FAVORITE -> callbacks.onToggleFavorite?.invoke()
                        MessageActionItem.DELETE -> callbacks.onDelete()
                    }
                },
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .nestedScroll(scrollGuard)
                .verticalScroll(scrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (actions.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    actions.fastForEachIndexed { index, action ->
                        SegmentedListItem(
                            onClick = {
                                if (action.enabled) {
                                    onDismissRequest()
                                    action.onClick()
                                }
                            },
                            enabled = action.enabled,
                            shapes = ListItemDefaults.segmentedShapes(index = index, count = actions.size),
                            colors = if (action.destructive) {
                                ListItemDefaults.segmentedColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    leadingContentColor = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            } else {
                                ListItemDefaults.segmentedColors()
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = action.icon,
                                    contentDescription = null,
                                )
                            },
                        ) {
                            Text(action.label)
                        }
                    }
                }
            }

            // 固定保留在菜单底部：自由编辑快捷操作栏与菜单布局
            SegmentedListItem(
                onClick = {
                    onDismissRequest()
                    onCustomizeActions()
                },
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                colors = ListItemDefaults.segmentedColors(),
                leadingContent = {
                    Icon(
                        imageVector = HugeIcons.SlidersHorizontal,
                        contentDescription = null,
                    )
                },
            ) {
                Text(stringResource(R.string.chat_message_actions_customize))
            }

            // Message Info
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ProvideTextStyle(MaterialTheme.typography.labelSmall) {
                    val displayTime = if (message.role == MessageRole.ASSISTANT) {
                        message.finishedAt ?: message.createdAt
                    } else {
                        message.createdAt
                    }
                    Text(displayTime.toJavaLocalDateTime().toLocalString())
                    val modelLabel = model?.displayName?.takeIf { it.isNotBlank() }
                        ?: model?.modelId?.takeIf { it.isNotBlank() }
                        ?: message.modelSnapshot?.displayName?.takeIf { it.isNotBlank() }
                        ?: message.modelSnapshot?.modelId?.takeIf { it.isNotBlank() }
                    if (modelLabel != null) {
                        Text(modelLabel)
                    }
                }
            }
        }
    }
}
