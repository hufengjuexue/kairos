package me.rerere.rikkahub.data.model

import kotlinx.serialization.Serializable

/**
 * 每条消息支持的可配置操作项（可自由分配到「三个点前的快捷栏」「三个点更多菜单」或「已隐藏」）。
 */
@Serializable
enum class MessageActionItem {
    COPY,
    REGENERATE,
    CONTINUE,
    TTS,
    TRANSLATE,
    SELECT_AND_COPY,
    WEBVIEW_PREVIEW,
    EDIT,
    SHARE,
    FORK,
    FAVORITE,
    DELETE,
}

/**
 * 消息底部快捷操作栏与「三个点」更多菜单的自定义布局配置。
 *
 * 约定：
 * - 「三个点」按钮固定位于快捷栏末尾，不可移除；
 * - 更多菜单底部固定保留「自定义操作栏与菜单」入口，避免误藏后无法找回；
 * - 三个分区（quickActions / menuActions / hiddenActions）互斥；未来新增枚举项会自动归入其默认分区。
 */
@Serializable
data class MessageActionsConfig(
    val quickActions: List<MessageActionItem> = DEFAULT_QUICK_ACTIONS,
    val menuActions: List<MessageActionItem> = DEFAULT_MENU_ACTIONS,
    val hiddenActions: List<MessageActionItem> = emptyList(),
) {
    /**
     * 归一化配置：按 quick -> menu -> hidden 顺序去重，并把未登记的新增枚举项补回默认分区。
     */
    fun normalized(): MessageActionsConfig {
        val seen = linkedSetOf<MessageActionItem>()
        val cleanQuick = mutableListOf<MessageActionItem>()
        val cleanMenu = mutableListOf<MessageActionItem>()
        val cleanHidden = mutableListOf<MessageActionItem>()

        quickActions.forEach { if (seen.add(it)) cleanQuick.add(it) }
        menuActions.forEach { if (seen.add(it)) cleanMenu.add(it) }
        hiddenActions.forEach { if (seen.add(it)) cleanHidden.add(it) }

        DEFAULT_QUICK_ACTIONS.forEach { if (seen.add(it)) cleanQuick.add(it) }
        DEFAULT_MENU_ACTIONS.forEach { if (seen.add(it)) cleanMenu.add(it) }
        MessageActionItem.entries.forEach { if (seen.add(it)) cleanMenu.add(it) }

        return MessageActionsConfig(
            quickActions = cleanQuick,
            menuActions = cleanMenu,
            hiddenActions = cleanHidden,
        )
    }

    fun moveInQuick(item: MessageActionItem, delta: Int): MessageActionsConfig {
        val norm = normalized()
        val moved = norm.quickActions.moveItem(item, delta)
        return norm.copy(quickActions = moved)
    }

    fun moveInMenu(item: MessageActionItem, delta: Int): MessageActionsConfig {
        val norm = normalized()
        val moved = norm.menuActions.moveItem(item, delta)
        return norm.copy(menuActions = moved)
    }

    fun moveToQuick(item: MessageActionItem): MessageActionsConfig {
        val norm = normalized()
        if (item in norm.quickActions) return norm
        return norm.copy(
            quickActions = norm.quickActions + item,
            menuActions = norm.menuActions - item,
            hiddenActions = norm.hiddenActions - item,
        )
    }

    fun moveToMenu(item: MessageActionItem): MessageActionsConfig {
        val norm = normalized()
        if (item in norm.menuActions) return norm
        val fromQuick = item in norm.quickActions
        val nextMenu = if (fromQuick) {
            listOf(item) + norm.menuActions
        } else {
            norm.menuActions + item
        }
        return norm.copy(
            quickActions = norm.quickActions - item,
            menuActions = nextMenu,
            hiddenActions = norm.hiddenActions - item,
        )
    }

    fun hide(item: MessageActionItem): MessageActionsConfig {
        val norm = normalized()
        if (item in norm.hiddenActions) return norm
        return norm.copy(
            quickActions = norm.quickActions - item,
            menuActions = norm.menuActions - item,
            hiddenActions = norm.hiddenActions + item,
        )
    }

    companion object {
        val DEFAULT_QUICK_ACTIONS: List<MessageActionItem> = listOf(
            MessageActionItem.COPY,
            MessageActionItem.REGENERATE,
            MessageActionItem.CONTINUE,
            MessageActionItem.TTS,
            MessageActionItem.TRANSLATE,
        )

        val DEFAULT_MENU_ACTIONS: List<MessageActionItem> = listOf(
            MessageActionItem.SELECT_AND_COPY,
            MessageActionItem.WEBVIEW_PREVIEW,
            MessageActionItem.EDIT,
            MessageActionItem.SHARE,
            MessageActionItem.FORK,
            MessageActionItem.FAVORITE,
            MessageActionItem.DELETE,
        )

        fun default(): MessageActionsConfig = MessageActionsConfig()
    }
}

private fun List<MessageActionItem>.moveItem(item: MessageActionItem, delta: Int): List<MessageActionItem> {
    val index = indexOf(item)
    if (index < 0) return this
    val target = (index + delta).coerceIn(0, lastIndex)
    if (target == index) return this
    return toMutableList().apply {
        val removed = removeAt(index)
        add(target, removed)
    }
}
