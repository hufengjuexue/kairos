package me.rerere.rikkahub.data.ai.transformers

import me.rerere.ai.provider.DecisionAnswer
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.data.ai.resolveDecisionModel
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.GraphNodeType
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.model.MemoryGraphEdge
import me.rerere.rikkahub.data.model.MemoryGraphNode
import me.rerere.rikkahub.data.model.MemoryGraphSnapshot
import me.rerere.ai.ui.UIMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryVectorTailTransformerTest {
    private val sampleChunks = listOf(
        MemoryVectorTailTransformer.RecallChunk(
            namespace = "mem_chunk",
            path = "/topics/life.md",
            title = "生活日常",
            order = 0,
            text = "平时喜欢喝冰美式和深夜写 Kotlin 代码。",
        ),
        MemoryVectorTailTransformer.RecallChunk(
            namespace = "mem_chunk",
            path = "/topics/fetish.md",
            title = "衣着偏好",
            order = 1,
            text = "在实验室那次穿着白袜和百褶裙。",
        ),
        MemoryVectorTailTransformer.RecallChunk(
            namespace = "dialog_chunk",
            path = "/history/dialogue",
            title = "早期对话回顾",
            order = 2,
            text = "用户: 上次我们约好去海边看日出。\n角色: 好，我记得带防晒。",
        ),
    )

    @Test
    fun `lexical fallback recalls relevant Chinese and English chunks in order`() {
        val hits = MemoryVectorTailTransformer.recallByLexical(
            query = "还记得实验室和白袜那件事吗？",
            chunks = sampleChunks,
        )

        assertEquals(1, hits.size)
        assertEquals("/topics/fetish.md", hits.first().path)
    }

    @Test
    fun `lexical fallback returns empty for unrelated query`() {
        val hits = MemoryVectorTailTransformer.recallByLexical(
            query = "量子纠缠超导实验报告",
            chunks = sampleChunks.take(1),
        )

        assertTrue(hits.isEmpty())
    }

    @Test
    fun `rankDecisionAnswers filters low scores and preserves path-order sorting`() {
        val questions = MemoryVectorTailTransformer.buildDecisionQuestions(sampleChunks)
        assertEquals(setOf("c_0", "c_1", "c_2"), questions.keys)

        val ranked = MemoryVectorTailTransformer.rankDecisionAnswers(
            candidates = sampleChunks,
            answers = mapOf(
                "c_0" to DecisionAnswer(score = 0.4, confidence = 0.9),
                "c_1" to DecisionAnswer(score = 2.7, confidence = 0.85),
                "c_2" to DecisionAnswer(score = 1.9, confidence = 0.8),
            ),
        )

        assertEquals(listOf("/history/dialogue", "/topics/fetish.md"), ranked.map { it.path })
    }

    @Test
    fun `parseListwiseIndices extracts valid indices handles NONE and rejects noise`() {
        assertEquals(
            listOf(2, 0),
            MemoryVectorTailTransformer.parseListwiseIndices("2, 0, 99, 2", candidateCount = 3),
        )
        assertEquals(
            emptyList<Int>(),
            MemoryVectorTailTransformer.parseListwiseIndices("NONE", candidateCount = 3),
        )
        assertNull(
            MemoryVectorTailTransformer.parseListwiseIndices("sorry I cannot decide", candidateCount = 3),
        )
    }

    @Test
    fun `buildCoarseCandidatePool unions embedding and lexical without duplicates`() {
        val pool = MemoryVectorTailTransformer.buildCoarseCandidatePool(
            query = "冰美式 白袜",
            chunks = sampleChunks,
            scoredEmbed = listOf(
                sampleChunks[0] to 0.5f,
                sampleChunks[1] to 0.05f,
            ),
            threshold = 0.25f,
        )

        assertEquals(2, pool.size)
        assertTrue(sampleChunks[0] in pool)
        assertTrue(sampleChunks[1] in pool)
    }

    @Test
    fun `resolveDecisionModel picks explicit chat or decision model and auto-picks decision only`() {
        val chatModel = Model(modelId = "gemini-2.5-flash-lite", displayName = "Flash Lite", type = ModelType.CHAT)
        val decisionModel = Model(modelId = "gemini-decision-1", displayName = "Decision 1", type = ModelType.DECISION)
        val google = ProviderSetting.Google(
            name = "Google",
            enabled = true,
            models = listOf(chatModel, decisionModel),
        )
        val googleChatOnly = ProviderSetting.Google(
            name = "Google Chat Only",
            enabled = true,
            models = listOf(chatModel),
        )

        // 未指定时自动发现 Decision 模型，不擅自劫持普通 Chat 模型
        assertEquals(
            decisionModel.id,
            Settings(providers = listOf(google)).resolveDecisionModel()?.second?.id,
        )
        assertNull(
            Settings(providers = listOf(googleChatOnly)).resolveDecisionModel(),
        )

        // 显式指定轻量 Chat 模型作精排时正常解析
        assertEquals(
            chatModel.id,
            Settings(providers = listOf(googleChatOnly), vectorDecisionModelId = chatModel.id)
                .resolveDecisionModel()?.second?.id,
        )
    }

    @Test
    fun `chunkOverflowDialogue preserves full tail of long RP turns without 420-char truncation`() {
        val tailMarker = "TAIL_CLIMAX_RESOLUTION_KEEP_INTACT"
        val longBody = "开场铺垫。".repeat(120) + "\n\n" + "转折推进。".repeat(120) + "\n\n" + tailMarker
        val chunks = MemoryVectorTailTransformer.chunkOverflowDialogue(
            overflowMessages = listOf(UIMessage.assistant(longBody)),
            assistantName = "温既白",
        )

        assertTrue(chunks.isNotEmpty())
        assertTrue(chunks.joinToString("\n") { it.text }.contains(tailMarker))
    }

    @Test
    fun `chunkMemoryFiles keeps mid-sized sections intact and preserves heading when splitting oversized sections`() {
        val midSection = "## 阶段演变\n" + "- [2026-10] 早期边界规则。\n".repeat(30) // ~600-900 chars, stays intact
        val hugeSection = "## 长期脉络\n" + List(65) { i -> "- [2026-11-${(i % 28) + 1}] 第 $i 条连续演化记录内容，用来测试超过 2200 字后的分段与标题保留。\n\n" }.joinToString("")
        val file = MemoryFile(
            path = "/topics/relationship.md",
            content = "---\nname: relationship\ntitle: 关系动态\n---\n\n$midSection\n\n$hugeSection",
            updatedAt = 0,
        )

        val chunks = MemoryVectorTailTransformer.chunkMemoryFiles(listOf(file))

        assertTrue(chunks.any { it.text.contains("## 阶段演变") && it.text.count { c -> c == '\n' } >= 25 })
        val longChunks = chunks.filter { it.text.contains("第 ") }
        assertTrue(longChunks.size >= 2)
        assertTrue(longChunks.all { it.text.startsWith("## 长期脉络\n") })
    }

    @Test
    fun `chunkMatchedGraph recalls entity current relations, 2-hop paths and historical transitions by name or alias`() {
        val snapshot = MemoryGraphSnapshot(
            nodes = listOf(
                MemoryGraphNode(
                    id = "n1",
                    assistantId = "a1",
                    type = GraphNodeType.CHARACTER,
                    name = "岩仓玲音",
                    nameNormalized = MemoryGraphSnapshot.normalizeGraphName("岩仓玲音"),
                    aliases = listOf("Lain"),
                    summary = "连接现实与连线的少女",
                    updatedAt = 200L,
                ),
                MemoryGraphNode(
                    id = "n2",
                    assistantId = "a1",
                    type = GraphNodeType.CHARACTER,
                    name = "爱丽丝",
                    nameNormalized = MemoryGraphSnapshot.normalizeGraphName("爱丽丝"),
                    updatedAt = 150L,
                ),
                MemoryGraphNode(
                    id = "n3",
                    assistantId = "a1",
                    type = GraphNodeType.VOW,
                    name = "不被遗忘的约定",
                    nameNormalized = MemoryGraphSnapshot.normalizeGraphName("不被遗忘的约定"),
                    updatedAt = 180L,
                ),
            ),
            edges = listOf(
                MemoryGraphEdge(
                    id = "e1",
                    assistantId = "a1",
                    fromId = "n1",
                    toId = "n2",
                    relation = "挚友",
                    excerpt = "无论记忆是否重置都不会忘记对方",
                    isCurrent = true,
                    updatedAt = 200L,
                ),
                MemoryGraphEdge(
                    id = "e2",
                    assistantId = "a1",
                    fromId = "n1",
                    toId = "n2",
                    relation = "同班同学",
                    excerpt = "最初只是普通同学",
                    isCurrent = false,
                    validTo = 100L,
                    updatedAt = 100L,
                ),
                MemoryGraphEdge(
                    id = "e3",
                    assistantId = "a1",
                    fromId = "n2",
                    toId = "n3",
                    relation = "守护",
                    isCurrent = true,
                    updatedAt = 180L,
                ),
            ),
        )

        val chunks = MemoryVectorTailTransformer.chunkMatchedGraph(
            snapshot = snapshot,
            query = "刚才提到 Lain 的时候，她突然安静了下来。",
        )

        assertEquals(1, chunks.size)
        val chunk = chunks.single()
        assertEquals("graph", chunk.namespace)
        assertEquals("/graph/岩仓玲音", chunk.path)
        assertTrue(chunk.text.contains("[现行生效] 岩仓玲音 —挚友→ 爱丽丝"))
        assertTrue(chunk.text.contains("[关联脉络] 岩仓玲音 —挚友→ 爱丽丝 ； 爱丽丝 —守护→ 不被遗忘的约定"))
        assertTrue(chunk.text.contains("[历史已变更/已撤销，非现状] 岩仓玲音 —同班同学→ 爱丽丝"))

        // 全图谱节点均可切片进入向量/词法召回，即使不直呼大名也能按语义匹配，且 key 与直命去重一致
        val allGraphChunks = MemoryVectorTailTransformer.chunkAllGraphNodes(snapshot)
        assertEquals(3, allGraphChunks.size)
        val vowChunk = allGraphChunks.first { it.path == "/graph/不被遗忘的约定" }
        assertEquals(0, vowChunk.order)
        assertTrue(vowChunk.text.contains("[现行生效] 爱丽丝 —守护→ 不被遗忘的约定"))
        val matchedSame = allGraphChunks.first { it.path == chunk.path }
        assertEquals(chunk.order, matchedSame.order)
    }

    @Test
    fun `buildCoarseCandidatePool reserves stratified quotas so memory and graph are not crowded out by dialogue`() {
        val dialogChunks = (0 until 50).map { i ->
            MemoryVectorTailTransformer.RecallChunk(
                namespace = "dialog_chunk",
                path = "/history/dialogue",
                title = "早期对话回顾",
                order = i,
                text = "早年日常对话片段 $i",
            )
        }
        val memoryChunk = MemoryVectorTailTransformer.RecallChunk(
            namespace = "mem_chunk",
            path = "/topics/secret.md",
            title = "禁忌秘密",
            order = 0,
            text = "她从未对别人提起过的核心秘密。",
        )
        val graphChunk = MemoryVectorTailTransformer.RecallChunk(
            namespace = "graph",
            path = "/graph/旧约定",
            title = "关系图谱·旧约定",
            order = 0,
            text = "[现行生效] 她 —约定→ 冬日重逢",
        )
        val allChunks = dialogChunks + memoryChunk + graphChunk
        val scoredEmbed = dialogChunks.mapIndexed { idx, c -> c to (0.95f - idx * 0.005f) } +
            listOf(memoryChunk to 0.42f, graphChunk to 0.38f)

        val pool = MemoryVectorTailTransformer.buildCoarseCandidatePool(
            query = "随便聊聊今天天气",
            chunks = allChunks,
            scoredEmbed = scoredEmbed,
            threshold = 0.25f,
        )

        assertEquals(48, pool.size)
        assertTrue("Memory chunk must survive via stratified quota", memoryChunk in pool)
        assertTrue("Graph chunk must survive via stratified quota", graphChunk in pool)
    }

    @Test
    fun `buildCoarseCandidatePool reserves lexical blind-spot slots ahead of full vector overflow`() {
        val dialogChunks = (0 until 55).map { i ->
            MemoryVectorTailTransformer.RecallChunk(
                namespace = "dialog_chunk",
                path = "/history/dialogue",
                title = "早期对话回顾",
                order = i,
                text = "普通寒暄天气聊天片段 $i",
            )
        }
        val lexicalHitChunk = MemoryVectorTailTransformer.RecallChunk(
            namespace = "mem_chunk",
            path = "/topics/vow.md",
            title = "加密暗语",
            order = 0,
            text = "绝密暗号是蓝鲸星轨观测站。",
        )
        val allChunks = dialogChunks + lexicalHitChunk
        // 向量全给对话高分，未给词法命中片段高分，验证专属词法补盲席位生效
        val scoredEmbed = dialogChunks.mapIndexed { idx, c -> c to (0.95f - idx * 0.005f) } +
            listOf(lexicalHitChunk to 0.05f)

        val pool = MemoryVectorTailTransformer.buildCoarseCandidatePool(
            query = "还记得蓝鲸星轨观测站的暗号吗",
            chunks = allChunks,
            scoredEmbed = scoredEmbed,
            threshold = 0.25f,
        )

        assertEquals(48, pool.size)
        assertTrue("Lexical hit must survive via reserved lexical slots", lexicalHitChunk in pool)
    }

    @Test
    fun `buildCoarseCandidatePool applies stratified quotas on pure lexical fallback path`() {
        val dialogChunks = (0 until 50).map { i ->
            MemoryVectorTailTransformer.RecallChunk(
                namespace = "dialog_chunk",
                path = "/history/dialogue",
                title = "早期对话回顾",
                order = i,
                text = "樱花 咖啡 樱花 咖啡 片段 $i",
            )
        }
        val memoryChunk = MemoryVectorTailTransformer.RecallChunk(
            namespace = "mem_chunk",
            path = "/topics/cafe.md",
            title = "咖啡店记忆",
            order = 0,
            text = "第一次在街角见到樱花飘落，还点了一杯苦咖啡，后来聊了整整一下午关于旧书店与雨夜重逢的往事。",
        )
        val graphChunk = MemoryVectorTailTransformer.RecallChunk(
            namespace = "graph",
            path = "/graph/樱花约定",
            title = "关系图谱·樱花约定",
            order = 0,
            text = "概述：樱花季的咖啡馆重逢约定，记录了双方在旧城区留下的纪念信物与未兑现的承诺。",
        )
        val allChunks = dialogChunks + memoryChunk + graphChunk

        val pool = MemoryVectorTailTransformer.buildCoarseCandidatePool(
            query = "樱花 咖啡",
            chunks = allChunks,
            scoredEmbed = null,
            threshold = 0.25f,
        )

        assertEquals(48, pool.size)
        assertTrue("Memory chunk must survive pure lexical stratified quota", memoryChunk in pool)
        assertTrue("Graph chunk must survive pure lexical stratified quota", graphChunk in pool)
    }

    @Test
    fun `computeGraphHash reflects node updatedAt even when edges exist with older timestamps`() {
        val edge = MemoryGraphEdge(
            id = "e1",
            assistantId = "a1",
            fromId = "n1",
            toId = "n2",
            relation = "认识",
            isCurrent = true,
            updatedAt = 100L,
        )
        val snapBefore = MemoryGraphSnapshot(
            nodes = listOf(
                MemoryGraphNode("n1", "a1", GraphNodeType.CHARACTER, "林知", "林知", updatedAt = 100L),
                MemoryGraphNode("n2", "a1", GraphNodeType.CHARACTER, "温既白", "温既白", updatedAt = 100L),
            ),
            edges = listOf(edge),
        )
        val snapAfter = snapBefore.copy(
            nodes = listOf(
                MemoryGraphNode("n1", "a1", GraphNodeType.CHARACTER, "林知", "林知", summary = "更新概述", updatedAt = 250L),
                MemoryGraphNode("n2", "a1", GraphNodeType.CHARACTER, "温既白", "温既白", updatedAt = 100L),
            ),
        )

        assertNotEquals(
            MemoryVectorTailTransformer.computeGraphHash(snapBefore),
            MemoryVectorTailTransformer.computeGraphHash(snapAfter),
        )
    }

    @Test
    fun `same-name graph nodes with different ids do not collide and preformatted chunks are reused`() {
        val snapshot = MemoryGraphSnapshot(
            nodes = listOf(
                MemoryGraphNode(
                    id = "node-a",
                    assistantId = "a1",
                    type = GraphNodeType.CHARACTER,
                    name = "青鸟",
                    nameNormalized = MemoryGraphSnapshot.normalizeGraphName("青鸟"),
                    summary = "北境驿站的情报员青鸟",
                    updatedAt = 100L,
                ),
                MemoryGraphNode(
                    id = "node-b",
                    assistantId = "a1",
                    type = GraphNodeType.ITEM,
                    name = "青鸟",
                    nameNormalized = MemoryGraphSnapshot.normalizeGraphName("青鸟"),
                    summary = "能传递密信的银质青鸟胸针",
                    updatedAt = 200L,
                ),
            ),
            edges = emptyList(),
        )

        val byId = MemoryVectorTailTransformer.chunkAllGraphNodesById(snapshot)
        assertEquals(2, byId.size)
        val matched = MemoryVectorTailTransformer.chunkMatchedGraph(
            snapshot = snapshot,
            query = "还记得青鸟吗",
            preformattedChunksByNodeId = byId,
        )
        assertEquals(2, matched.size)
        assertSame(byId["node-b"], matched[0])
        assertSame(byId["node-a"], matched[1])
        assertNotEquals(matched[0].uniqueKey, matched[1].uniqueKey)

        val pool = MemoryVectorTailTransformer.buildCoarseCandidatePool(
            query = "青鸟",
            chunks = byId.values.toList(),
            scoredEmbed = null,
            threshold = 0.2f,
            priorityChunks = matched,
        )
        assertEquals(2, pool.size)
    }

    @Test
    fun `chunkOverflowDialogueCached reuses cached chunks and refreshes when overflow changes`() {
        MemoryVectorTailTransformer.clearAllFrozenRecalls()
        val m1 = UIMessage.user("第一句旧对话内容")
        val m2 = UIMessage.assistant("第二句旧对话内容")
        val first = MemoryVectorTailTransformer.chunkOverflowDialogueCached("conv-cache-test", listOf(m1), "玲音")
        val second = MemoryVectorTailTransformer.chunkOverflowDialogueCached("conv-cache-test", listOf(m1), "玲音")
        assertSame(first, second)

        val third = MemoryVectorTailTransformer.chunkOverflowDialogueCached("conv-cache-test", listOf(m1, m2), "玲音")
        assertTrue(third.joinToString("\n") { it.text }.contains("第二句旧对话内容"))
        MemoryVectorTailTransformer.clearAllFrozenRecalls()
    }
}
