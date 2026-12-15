package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Edit01
import me.rerere.hugeicons.stroke.FavouriteCircle
import me.rerere.hugeicons.stroke.GitFork
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.Play
import me.rerere.hugeicons.stroke.Refresh03
import me.rerere.hugeicons.stroke.Remove01
import me.rerere.hugeicons.stroke.Share04
import me.rerere.hugeicons.stroke.TextSelection
import me.rerere.hugeicons.stroke.Translate
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.ViewOff
import me.rerere.hugeicons.stroke.VolumeHigh
import me.rerere.hugeicons.stroke.WebDesign01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.MessageActionItem
import me.rerere.rikkahub.data.model.MessageActionsConfig

internal fun MessageActionItem.iconVector(): ImageVector = when (this) {
    MessageActionItem.COPY -> HugeIcons.Copy01
    MessageActionItem.REGENERATE -> HugeIcons.Refresh03
    MessageActionItem.CONTINUE -> HugeIcons.Play
    MessageActionItem.TTS -> HugeIcons.VolumeHigh
    MessageActionItem.TRANSLATE -> HugeIcons.Translate
    MessageActionItem.SELECT_AND_COPY -> HugeIcons.TextSelection
    MessageActionItem.WEBVIEW_PREVIEW -> HugeIcons.WebDesign01
    MessageActionItem.EDIT -> HugeIcons.Edit01
    MessageActionItem.SHARE -> HugeIcons.Share04
    MessageActionItem.FORK -> HugeIcons.GitFork
    MessageActionItem.FAVORITE -> HugeIcons.FavouriteCircle
    MessageActionItem.DELETE -> HugeIcons.Delete01
}

@Composable
internal fun MessageActionItem.displayLabel(
    isFavorite: Boolean = false,
    isSpeaking: Boolean = false,
): String = when (this) {
    MessageActionItem.COPY -> stringResource(R.string.copy)
    MessageActionItem.REGENERATE -> stringResource(R.string.regenerate)
    MessageActionItem.CONTINUE -> stringResource(R.string.chat_message_continue)
    MessageActionItem.TTS -> stringResource(
        if (isSpeaking) R.string.chat_message_tts_stop else R.string.tts
    )
    MessageActionItem.TRANSLATE -> stringResource(R.string.translate)
    MessageActionItem.SELECT_AND_COPY -> stringResource(R.string.select_and_copy)
    MessageActionItem.WEBVIEW_PREVIEW -> stringResource(R.string.render_with_webview)
    MessageActionItem.EDIT -> stringResource(R.string.edit)
    MessageActionItem.SHARE -> stringResource(R.string.share)
    MessageActionItem.FORK -> stringResource(R.string.create_fork)
    MessageActionItem.FAVORITE -> stringResource(
        if (isFavorite) R.string.chat_message_remove_favorite else R.string.chat_message_add_favorite
    )
    MessageActionItem.DELETE -> stringResource(R.string.delete)
}

@Composable
private fun MessageActionItem.scopeHint(): String? = when (this) {
    MessageActionItem.CONTINUE,
    MessageActionItem.TTS,
    MessageActionItem.TRANSLATE -> stringResource(R.string.chat_message_actions_ai_only_hint)
    MessageActionItem.WEBVIEW_PREVIEW -> stringResource(R.string.chat_message_actions_text_only_hint)
    else -> null
}

@Composable
fun MessageActionsEditorSheet(
    config: MessageActionsConfig,
    onConfigChange: (MessageActionsConfig) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val normalized = config.normalized()
    val maxSheetHeight = (LocalWindowInfo.current.containerDpSize.height * 0.82f).coerceAtLeast(400.dp)
    val scrollState = rememberScrollState()
    val scrollGuard = rememberSheetScrollGuard(scrollState)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight),
        ) {
            // 顶部固定栏：标题 + 恢复默认 + 完成
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.chat_message_actions_editor_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { onConfigChange(MessageActionsConfig.default()) }) {
                        Text(stringResource(R.string.chat_message_actions_reset))
                    }
                    TextButton(onClick = onDismissRequest) {
                        Text(stringResource(R.string.chat_message_actions_done))
                    }
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            )

            // 内部可滚区域
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .nestedScroll(scrollGuard)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // 快捷栏实时预览
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.chat_message_actions_preview_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            normalized.quickActions.fastForEach { item ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (item == MessageActionItem.DELETE) {
                                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                ) {
                                    Icon(
                                        imageVector = item.iconVector(),
                                        contentDescription = item.displayLabel(),
                                        tint = if (item == MessageActionItem.DELETE) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier
                                            .padding(7.dp)
                                            .size(16.dp),
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Icon(
                                    imageVector = HugeIcons.MoreVertical,
                                    contentDescription = stringResource(R.string.more_options),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier
                                        .padding(7.dp)
                                        .size(16.dp),
                                )
                            }
                        }
                    }
                }

                // 分区 1：三个点前的快捷操作栏
                EditorSectionHeader(
                    title = stringResource(R.string.chat_message_actions_quick_section),
                    count = normalized.quickActions.size,
                )
                if (normalized.quickActions.isEmpty()) {
                    EmptySectionHint(text = stringResource(R.string.chat_message_actions_quick_empty))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        normalized.quickActions.fastForEachIndexed { index, item ->
                            EditorActionRow(
                                item = item,
                                canMoveUp = index > 0,
                                canMoveDown = index < normalized.quickActions.lastIndex,
                                onMoveUp = { onConfigChange(normalized.moveInQuick(item, -1)) },
                                onMoveDown = { onConfigChange(normalized.moveInQuick(item, +1)) },
                                trailingActions = {
                                    SmallEditorIconButton(
                                        icon = HugeIcons.Remove01,
                                        contentDescription = stringResource(R.string.chat_message_actions_move_to_menu),
                                        onClick = { onConfigChange(normalized.moveToMenu(item)) },
                                    )
                                },
                            )
                        }
                    }
                }

                // 分区 2：三个点菜单内
                EditorSectionHeader(
                    title = stringResource(R.string.chat_message_actions_menu_section),
                    count = normalized.menuActions.size,
                )
                if (normalized.menuActions.isEmpty()) {
                    EmptySectionHint(text = stringResource(R.string.chat_message_actions_menu_empty))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        normalized.menuActions.fastForEachIndexed { index, item ->
                            EditorActionRow(
                                item = item,
                                canMoveUp = index > 0,
                                canMoveDown = index < normalized.menuActions.lastIndex,
                                onMoveUp = { onConfigChange(normalized.moveInMenu(item, -1)) },
                                onMoveDown = { onConfigChange(normalized.moveInMenu(item, +1)) },
                                trailingActions = {
                                    SmallEditorIconButton(
                                        icon = HugeIcons.Add01,
                                        contentDescription = stringResource(R.string.chat_message_actions_move_to_quick),
                                        onClick = { onConfigChange(normalized.moveToQuick(item)) },
                                    )
                                    SmallEditorIconButton(
                                        icon = HugeIcons.ViewOff,
                                        contentDescription = stringResource(R.string.chat_message_actions_hide),
                                        onClick = { onConfigChange(normalized.hide(item)) },
                                    )
                                },
                            )
                        }
                    }
                }

                // 分区 3：已隐藏（仅当有隐藏项时展示）
                if (normalized.hiddenActions.isNotEmpty()) {
                    EditorSectionHeader(
                        title = stringResource(R.string.chat_message_actions_hidden_section),
                        count = normalized.hiddenActions.size,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        normalized.hiddenActions.fastForEach { item ->
                            EditorActionRow(
                                item = item,
                                showOrderButtons = false,
                                canMoveUp = false,
                                canMoveDown = false,
                                onMoveUp = {},
                                onMoveDown = {},
                                trailingActions = {
                                    SmallEditorIconButton(
                                        icon = HugeIcons.Add01,
                                        contentDescription = stringResource(R.string.chat_message_actions_move_to_quick),
                                        onClick = { onConfigChange(normalized.moveToQuick(item)) },
                                    )
                                    SmallEditorIconButton(
                                        icon = HugeIcons.View,
                                        contentDescription = stringResource(R.string.chat_message_actions_restore),
                                        onClick = { onConfigChange(normalized.moveToMenu(item)) },
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorSectionHeader(
    title: String,
    count: Int,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptySectionHint(text: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun EditorActionRow(
    item: MessageActionItem,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    showOrderButtons: Boolean = true,
    trailingActions: @Composable () -> Unit,
) {
    val isDestructive = item == MessageActionItem.DELETE
    val hint = item.scopeHint()
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isDestructive) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = item.iconVector(),
                contentDescription = null,
                tint = if (isDestructive) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.displayLabel(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isDestructive) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (hint != null) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showOrderButtons) {
                    SmallEditorIconButton(
                        icon = HugeIcons.ArrowUp01,
                        contentDescription = stringResource(R.string.chat_message_actions_move_up),
                        enabled = canMoveUp,
                        onClick = onMoveUp,
                    )
                    SmallEditorIconButton(
                        icon = HugeIcons.ArrowDown01,
                        contentDescription = stringResource(R.string.chat_message_actions_move_down),
                        enabled = canMoveDown,
                        onClick = onMoveDown,
                    )
                }
                trailingActions()
            }
        }
    }
}

@Composable
private fun SmallEditorIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(32.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
