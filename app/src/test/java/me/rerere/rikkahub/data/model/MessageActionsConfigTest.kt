package me.rerere.rikkahub.data.model

import me.rerere.rikkahub.utils.removeBracketedContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageActionsConfigTest {
    @Test
    fun `normalized deduplicates across sections and restores missing items`() {
        val raw = MessageActionsConfig(
            quickActions = listOf(MessageActionItem.EDIT, MessageActionItem.EDIT, MessageActionItem.COPY),
            menuActions = listOf(MessageActionItem.COPY, MessageActionItem.DELETE),
            hiddenActions = listOf(MessageActionItem.SHARE, MessageActionItem.DELETE),
        )
        val norm = raw.normalized()

        assertEquals(listOf(MessageActionItem.EDIT, MessageActionItem.COPY), norm.quickActions.take(2))
        // COPY 已在 quick 中，不得重复出现在 menu；DELETE 已在 menu 中，不得重复出现在 hidden
        assertTrue(MessageActionItem.COPY !in norm.menuActions)
        assertTrue(MessageActionItem.DELETE !in norm.hiddenActions)
        assertEquals(
            MessageActionItem.entries.toSet(),
            (norm.quickActions + norm.menuActions + norm.hiddenActions).toSet(),
        )
        assertEquals(
            MessageActionItem.entries.size,
            norm.quickActions.size + norm.menuActions.size + norm.hiddenActions.size,
        )
    }

    @Test
    fun `reordering and moving between quick menu and hidden works deterministically`() {
        val base = MessageActionsConfig.default()
        val moved = base
            .moveToQuick(MessageActionItem.EDIT)
            .moveInQuick(MessageActionItem.EDIT, -2)
            .moveToMenu(MessageActionItem.TRANSLATE)
            .hide(MessageActionItem.SHARE)

        assertTrue(MessageActionItem.EDIT in moved.quickActions)
        assertEquals(MessageActionItem.TRANSLATE, moved.menuActions.first())
        assertTrue(MessageActionItem.TRANSLATE !in moved.quickActions)
        assertEquals(listOf(MessageActionItem.SHARE), moved.hiddenActions)

        val restored = moved.moveToMenu(MessageActionItem.SHARE)
        assertTrue(restored.hiddenActions.isEmpty())
        assertEquals(MessageActionItem.SHARE, restored.menuActions.last())
    }

    @Test
    fun `removeBracketedContent isolates unmatched brackets per line`() {
        val text = "（未闭合动作描述\n“这句正常对白绝不能被吞掉！”（轻笑）"
        val cleaned = text.removeBracketedContent()
        assertEquals("（未闭合动作描述\n“这句正常对白绝不能被吞掉！”", cleaned)
    }
}
