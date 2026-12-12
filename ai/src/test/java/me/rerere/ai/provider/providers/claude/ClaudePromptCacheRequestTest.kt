package me.rerere.ai.provider.providers.claude

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.ClaudePromptCacheTtl
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ClaudePromptCacheRequestTest {
    private lateinit var provider: ClaudeProvider

    @Before
    fun setUp() {
        provider = ClaudeProvider(OkHttpClient())
    }

    private fun buildRequest(
        providerSetting: ProviderSetting.Claude,
        messages: List<UIMessage>,
        params: TextGenerationParams,
        stream: Boolean = false
    ): JsonObject {
        val method = ClaudeProvider::class.java.getDeclaredMethod(
            "buildMessageRequest",
            ProviderSetting.Claude::class.java,
            List::class.java,
            TextGenerationParams::class.java,
            Boolean::class.javaPrimitiveType!!
        )
        method.isAccessible = true
        return method.invoke(provider, providerSetting, messages, params, stream) as JsonObject
    }

    private fun dummyTool(): Tool {
        return Tool(
            name = "dummy_tool",
            description = "dummy",
            parameters = { InputSchema.Obj(properties = JsonObject(emptyMap())) },
            execute = { emptyList() }
        )
    }

    @Test
    fun `promptCaching=false should not add cache_control anywhere`() {
        val providerSetting = ProviderSetting.Claude(promptCaching = false)
        val messages = listOf(
            UIMessage.system("system prompt"),
            UIMessage.user("hello")
        )
        val params = TextGenerationParams(
            model = Model(modelId = "claude-test", abilities = listOf(ModelAbility.TOOL)),
            tools = listOf(dummyTool())
        )

        val request = buildRequest(providerSetting, messages, params)

        // system should not have cache_control
        val system = request["system"]?.jsonArray
        assertNotNull(system)
        assertTrue(system!!.isNotEmpty())
        assertNull(system.last().jsonObject["cache_control"])

        // tools should not have cache_control
        val tools = request["tools"]?.jsonArray
        assertNotNull(tools)
        assertTrue(tools!!.isNotEmpty())
        assertNull(tools.last().jsonObject["cache_control"])

        // messages should not have cache_control
        val msgs = request["messages"]!!.jsonArray
        msgs.forEach { msg ->
            val content = msg.jsonObject["content"]?.jsonArray
            content?.forEach { block ->
                assertNull(block.jsonObject["cache_control"])
            }
        }
    }

    @Test
    fun `promptCaching=true should add cache_control to last system block and last tool`() {
        val providerSetting = ProviderSetting.Claude(promptCaching = true)
        val messages = listOf(
            UIMessage.system("system prompt"),
            UIMessage.user("hello")
        )
        val params = TextGenerationParams(
            model = Model(modelId = "claude-test", abilities = listOf(ModelAbility.TOOL)),
            tools = listOf(dummyTool())
        )

        val request = buildRequest(providerSetting, messages, params)

        // system should have cache_control
        val system = request["system"]!!.jsonArray
        val systemCacheControl = system.last().jsonObject["cache_control"]!!.jsonObject
        assertEquals("ephemeral", systemCacheControl["type"]!!.jsonPrimitive.content)
        assertNull(systemCacheControl["ttl"])

        // tools should have cache_control
        val tools = request["tools"]!!.jsonArray
        val toolsCacheControl = tools.last().jsonObject["cache_control"]!!.jsonObject
        assertEquals("ephemeral", toolsCacheControl["type"]!!.jsonPrimitive.content)
        assertNull(toolsCacheControl["ttl"])
    }

    @Test
    fun `promptCaching=true without system should add cache_control to last tool`() {
        val providerSetting = ProviderSetting.Claude(promptCaching = true)
        val messages = listOf(UIMessage.user("hello"))
        val params = TextGenerationParams(
            model = Model(modelId = "claude-test", abilities = listOf(ModelAbility.TOOL)),
            tools = listOf(dummyTool())
        )

        val request = buildRequest(providerSetting, messages, params)

        assertNull(request["system"])

        val tools = request["tools"]!!.jsonArray
        val cacheControl = tools.last().jsonObject["cache_control"]!!.jsonObject
        assertEquals("ephemeral", cacheControl["type"]!!.jsonPrimitive.content)
        assertNull(cacheControl["ttl"])
    }

    @Test
    fun `promptCaching=true with one hour ttl should add ttl to cache_control`() {
        val providerSetting = ProviderSetting.Claude(
            promptCaching = true,
            promptCacheTtl = ClaudePromptCacheTtl.ONE_HOUR
        )
        val messages = listOf(
            UIMessage.system("system prompt"),
            UIMessage.user("first question"),
            UIMessage.assistant("first answer"),
            UIMessage.user("second question")
        )
        val params = TextGenerationParams(
            model = Model(modelId = "claude-test", abilities = listOf(ModelAbility.TOOL)),
            tools = listOf(dummyTool())
        )

        val request = buildRequest(providerSetting, messages, params)

        val systemCacheControl = request["system"]!!.jsonArray.last().jsonObject["cache_control"]!!.jsonObject
        assertEquals("ephemeral", systemCacheControl["type"]!!.jsonPrimitive.content)
        assertEquals("1h", systemCacheControl["ttl"]!!.jsonPrimitive.content)

        val toolCacheControl = request["tools"]!!.jsonArray.last().jsonObject["cache_control"]!!.jsonObject
        assertEquals("ephemeral", toolCacheControl["type"]!!.jsonPrimitive.content)
        assertEquals("1h", toolCacheControl["ttl"]!!.jsonPrimitive.content)

        val messagesJson = request["messages"]!!.jsonArray
        val firstUserMessage = messagesJson.first { msg ->
            msg.jsonObject["role"]?.jsonPrimitive?.content == "user"
        }.jsonObject
        val messageCacheControl = firstUserMessage["content"]!!
            .jsonArray
            .last()
            .jsonObject["cache_control"]!!
            .jsonObject
        assertEquals("ephemeral", messageCacheControl["type"]!!.jsonPrimitive.content)
        assertEquals("1h", messageCacheControl["ttl"]!!.jsonPrimitive.content)
    }

    @Test
    fun `promptCaching=true should add cache_control to second-to-last real user message`() {
        val providerSetting = ProviderSetting.Claude(promptCaching = true)
        val messages = listOf(
            UIMessage.system("system prompt"),
            UIMessage.user("first question"),
            UIMessage.assistant("first answer"),
            UIMessage.user("second question"),
            UIMessage.assistant("second answer"),
            UIMessage.user("third question")
        )
        val params = TextGenerationParams(
            model = Model(modelId = "claude-test", abilities = emptyList()),
            tools = emptyList()
        )

        val request = buildRequest(providerSetting, messages, params)
        val msgs = request["messages"]!!.jsonArray

        // Find all real user messages (not tool_result)
        val userMsgIndices = msgs.mapIndexedNotNull { index, msg ->
            val obj = msg.jsonObject
            if (obj["role"]?.jsonPrimitive?.content == "user") {
                val content = obj["content"]?.jsonArray
                val isToolResult = content?.any {
                    it.jsonObject["type"]?.jsonPrimitive?.content == "tool_result"
                } == true
                if (!isToolResult) index else null
            } else null
        }

        // Should have 3 real user messages
        assertEquals(3, userMsgIndices.size)

        // Second-to-last (index 1 in userMsgIndices) should have cache_control
        val targetMsg = msgs[userMsgIndices[1]].jsonObject
        val content = targetMsg["content"]!!.jsonArray
        val cacheControl = content.last().jsonObject["cache_control"]!!.jsonObject
        assertEquals("ephemeral", cacheControl["type"]!!.jsonPrimitive.content)

        // Last user message should NOT have cache_control
        val lastMsg = msgs[userMsgIndices[2]].jsonObject
        val lastContent = lastMsg["content"]!!.jsonArray
        assertNull(lastContent.last().jsonObject["cache_control"])

        // First user message should NOT have cache_control
        val firstMsg = msgs[userMsgIndices[0]].jsonObject
        val firstContent = firstMsg["content"]!!.jsonArray
        assertNull(firstContent.last().jsonObject["cache_control"])
    }

    @Test
    fun `promptCaching=true with only one user message should not add cache_control to messages`() {
        val providerSetting = ProviderSetting.Claude(promptCaching = true)
        val messages = listOf(
            UIMessage.system("system prompt"),
            UIMessage.user("only question")
        )
        val params = TextGenerationParams(
            model = Model(modelId = "claude-test", abilities = emptyList()),
            tools = emptyList()
        )

        val request = buildRequest(providerSetting, messages, params)
        val msgs = request["messages"]!!.jsonArray

        // Only one user message, so no cache_control on messages
        msgs.forEach { msg ->
            val content = msg.jsonObject["content"]?.jsonArray
            content?.forEach { block ->
                assertNull(block.jsonObject["cache_control"])
            }
        }
    }

    @Test
    fun `sampling params should respect thinkingEnabled state`() {
        val providerSetting = ProviderSetting.Claude(promptCaching = false)
        val messages = listOf(UIMessage.user("hello"))
        val reasoningModel = Model(modelId = "claude-opus-4-7", abilities = listOf(ModelAbility.REASONING))

        // thinking 开启时：不发 temperature / top_k，且 top_p 超出 [0.95, 1.0] 时不发
        val thinkingRequest = buildRequest(
            providerSetting = providerSetting,
            messages = messages,
            params = TextGenerationParams(
                model = reasoningModel,
                temperature = 0.7f,
                topP = 0.8f,
                topK = 40,
                reasoningLevel = ReasoningLevel.HIGH,
                disableReasoning = false,
            ),
        )
        assertNull(thinkingRequest["temperature"])
        assertNull(thinkingRequest["top_k"])
        assertNull(thinkingRequest["top_p"])
        assertEquals("adaptive", thinkingRequest["thinking"]?.jsonObject?.get("type")?.jsonPrimitive?.content)

        // thinking 开启且 top_p 在 [0.95, 1.0] 时允许发送 top_p
        val thinkingHighTopP = buildRequest(
            providerSetting = providerSetting,
            messages = messages,
            params = TextGenerationParams(
                model = reasoningModel,
                temperature = 0.7f,
                topP = 0.96f,
                topK = 40,
                reasoningLevel = ReasoningLevel.HIGH,
                disableReasoning = false,
            ),
        )
        assertNull(thinkingHighTopP["temperature"])
        assertNull(thinkingHighTopP["top_k"])
        assertNotNull(thinkingHighTopP["top_p"])

        // disableReasoning=true 时：thinking 关闭，允许发送 temperature / top_p / top_k
        val disabledThinkingRequest = buildRequest(
            providerSetting = providerSetting,
            messages = messages,
            params = TextGenerationParams(
                model = reasoningModel,
                temperature = 0.7f,
                topP = 0.8f,
                topK = 40,
                reasoningLevel = ReasoningLevel.HIGH,
                disableReasoning = true,
            ),
        )
        assertNotNull(disabledThinkingRequest["temperature"])
        assertNotNull(disabledThinkingRequest["top_p"])
        assertNotNull(disabledThinkingRequest["top_k"])
        assertEquals("disabled", disabledThinkingRequest["thinking"]?.jsonObject?.get("type")?.jsonPrimitive?.content)

        // 非推理模型即使默认 reasoningLevel=AUTO 也应正常发送 temperature / top_p / top_k
        val nonReasoningRequest = buildRequest(
            providerSetting = providerSetting,
            messages = messages,
            params = TextGenerationParams(
                model = Model(modelId = "claude-haiku", abilities = emptyList()),
                temperature = 0.5f,
                topP = 0.9f,
                topK = 20,
                reasoningLevel = ReasoningLevel.AUTO,
            ),
        )
        assertNotNull(nonReasoningRequest["temperature"])
        assertNotNull(nonReasoningRequest["top_p"])
        assertNotNull(nonReasoningRequest["top_k"])
    }
}
