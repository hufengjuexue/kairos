package me.rerere.rikkahub.ui.pages.chat

import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.PromptDebugCache
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findArchivedModel
import me.rerere.rikkahub.data.datastore.normalized
import me.rerere.rikkahub.data.datastore.resolveModelDisplayName
import me.rerere.rikkahub.data.datastore.withPreservedArchivedModels
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MessageNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ChatToolboxAndArchivedModelsTest {
    @Test
    fun `deleting a model preserves its archived displayName for messages and stats`() {
        val deletedModelId = Uuid.random()
        val provider = ProviderSetting.OpenAI(
            name = "Relay",
            models = listOf(
                Model(
                    id = deletedModelId,
                    modelId = "glm-5.4-preview",
                    displayName = "glm5.4 五分",
                )
            ),
        )
        val before = Settings(providers = listOf(provider)).normalized()
        // 删除提供商里的模型
        val after = before.copy(
            providers = listOf(provider.copy(models = emptyList()))
        ).withPreservedArchivedModels(before).normalized()

        val restoredModel = after.findArchivedModel(deletedModelId)
        assertNotNull(restoredModel)
        assertEquals("glm5.4 五分", restoredModel?.displayName)
        assertEquals("glm-5.4-preview", restoredModel?.modelId)
        assertEquals("glm5.4 五分", after.resolveModelDisplayName(deletedModelId.toString(), null))
    }

    @Test
    fun `analyzeContextBreakdown separates system memory history tools and prefix stability`() {
        val sys = UIMessage.system("你是温既白，一个温柔克制的角色。\n<memory_context>上周一起去看过海。</memory_context>")
        val u1 = UIMessage.user("早安")
        val a1 = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Reasoning("思考一下"),
                UIMessagePart.Text("早安，睡得好吗？"),
            ),
        )
        val u2 = UIMessage.user("还不错")
        val snapshot = PromptDebugCache.DebugSnapshot(
            current = listOf(sys, u1, a1, u2),
            previous = listOf(sys, u1, a1),
            commonPrefixCount = 3,
        )
        val report = analyzeContextBreakdown(
            snapshot = snapshot,
            conversation = Conversation.ofId(Uuid.random()),
            assistant = Assistant(name = "温既白"),
        )

        assertTrue(report.isLiveRequest)
        assertTrue(report.hasPreviousTurn)
        assertEquals(3, report.commonPrefixCount)
        assertTrue(report.prefixStabilityPercent > 0)
        val byKind = report.segments.associateBy { it.kind }
        assertTrue((byKind[ContextSegmentKind.SYSTEM_PROMPT]?.chars ?: 0) > 0)
        assertTrue((byKind[ContextSegmentKind.MEMORY_AND_GRAPH]?.chars ?: 0) > 0)
        assertTrue((byKind[ContextSegmentKind.HISTORY_DIALOGUE]?.chars ?: 0) > 0)
    }

    @Test
    fun `buildStoryScript strips reasoning tools and checkpoints and toggles speaker names`() {
        val conv = Conversation(
            id = Uuid.random(),
            assistantId = Uuid.random(),
            title = "晨起拥抱",
            messageNodes = listOf(
                MessageNode.of(UIMessage.user("早安")),
                MessageNode.of(
                    UIMessage(
                        role = MessageRole.ASSISTANT,
                        parts = listOf(
                            UIMessagePart.Reasoning("内心规划不该出现在剧本里"),
                            UIMessagePart.Text("“醒了？过来抱一下。”"),
                        ),
                    )
                ),
            ),
        )

        val withSpeakers = buildStoryScript(
            conversation = conv,
            assistantName = "温既白",
            userNickname = "阿枝",
            includeSpeakerNames = true,
            includeUserMessages = true,
        )
        assertTrue(withSpeakers.fullText.contains("【阿枝】"))
        assertTrue(withSpeakers.fullText.contains("【温既白】"))
        assertFalse(withSpeakers.fullText.contains("内心规划"))

        val aiOnlyClean = buildStoryScript(
            conversation = conv,
            assistantName = "温既白",
            userNickname = "阿枝",
            includeSpeakerNames = false,
            includeUserMessages = false,
        )
        assertFalse(aiOnlyClean.fullText.contains("【温既白】"))
        assertFalse(aiOnlyClean.fullText.contains("早安"))
        assertTrue(aiOnlyClean.fullText.contains("“醒了？过来抱一下。”"))
    }
}
