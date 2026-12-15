package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.data.db.dao.MemoryGraphDAO
import me.rerere.rikkahub.data.db.entity.MemoryGraphEdgeEntity
import me.rerere.rikkahub.data.db.entity.MemoryGraphNodeEntity
import me.rerere.rikkahub.data.model.GraphNodeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryGraphRepositoryTest {

    private class FakeMemoryGraphDAO : MemoryGraphDAO {
        val nodes = LinkedHashMap<String, MemoryGraphNodeEntity>()
        val edges = LinkedHashMap<String, MemoryGraphEdgeEntity>()

        override fun getNodesFlow(assistantId: String): Flow<List<MemoryGraphNodeEntity>> =
            flowOf(nodes.values.filter { it.assistantId == assistantId })

        override suspend fun getNodes(assistantId: String): List<MemoryGraphNodeEntity> =
            nodes.values.filter { it.assistantId == assistantId }

        override suspend fun getNodeById(id: String): MemoryGraphNodeEntity? = nodes[id]

        override fun getEdgesFlow(assistantId: String): Flow<List<MemoryGraphEdgeEntity>> =
            flowOf(edges.values.filter { it.assistantId == assistantId })

        override suspend fun getEdges(assistantId: String): List<MemoryGraphEdgeEntity> =
            edges.values.filter { it.assistantId == assistantId }

        override suspend fun getEdgeById(id: String): MemoryGraphEdgeEntity? = edges[id]

        override suspend fun upsertNode(node: MemoryGraphNodeEntity) {
            nodes[node.id] = node
        }

        override suspend fun upsertNodes(nodes: List<MemoryGraphNodeEntity>) {
            nodes.forEach { this.nodes[it.id] = it }
        }

        override suspend fun upsertEdge(edge: MemoryGraphEdgeEntity) {
            edges[edge.id] = edge
        }

        override suspend fun upsertEdges(edges: List<MemoryGraphEdgeEntity>) {
            edges.forEach { this.edges[it.id] = it }
        }

        override suspend fun markEdgeSuperseded(id: String, validTo: Long, updatedAt: Long) {
            edges[id]?.let { edges[id] = it.copy(isCurrent = false, validTo = validTo, updatedAt = updatedAt) }
        }

        override suspend fun restoreEdge(id: String, updatedAt: Long) {
            edges[id]?.let { edges[id] = it.copy(isCurrent = true, validTo = null, updatedAt = updatedAt) }
        }

        override suspend fun deleteEdgeById(id: String) {
            edges.remove(id)
        }

        override suspend fun deleteEdgesByNode(nodeId: String) {
            edges.entries.removeAll { it.value.fromId == nodeId || it.value.toId == nodeId }
        }

        override suspend fun deleteNodeById(id: String) {
            nodes.remove(id)
        }

        override suspend fun deleteEdgesOfAssistant(assistantId: String) {
            edges.entries.removeAll { it.value.assistantId == assistantId }
        }

        override suspend fun deleteNodesOfAssistant(assistantId: String) {
            nodes.entries.removeAll { it.value.assistantId == assistantId }
        }
    }

    @Test
    fun `manual node edit locks summary against subsequent AI upsertGraph overwrite`() = runTest {
        val repo = MemoryGraphRepository(FakeMemoryGraphDAO())
        repo.upsertGraph(
            assistantId = "a1",
            entities = listOf(GraphEntityInput(name = "「温既白」", type = GraphNodeType.CHARACTER, summary = "AI初始概述")),
            edges = emptyList(),
        )
        val created = repo.getSnapshot("a1").nodes.single()
        assertEquals("温既白", created.name)
        assertFalse(created.summaryLocked)

        // 用户手工精修概述 -> 自动加锁
        repo.updateNode(
            nodeId = created.id,
            name = "温既白",
            type = GraphNodeType.CHARACTER,
            aliases = listOf("既白"),
            summary = "我亲手写的精准人物设定",
        )
        val locked = repo.getSnapshot("a1").nodes.single()
        assertTrue(locked.summaryLocked)
        assertEquals(listOf("既白"), locked.aliases)

        // 后续 AI 自动做梦尝试覆盖概述 -> 概述被保护不覆写，但新别名仍正常合并
        repo.upsertGraph(
            assistantId = "a1",
            entities = listOf(
                GraphEntityInput(
                    name = "温既白",
                    type = GraphNodeType.CHARACTER,
                    aliases = listOf("温老师"),
                    summary = "AI试图覆盖成水词",
                )
            ),
            edges = emptyList(),
        )
        val afterAi = repo.getSnapshot("a1").nodes.single()
        assertEquals("我亲手写的精准人物设定", afterAi.summary)
        assertTrue(afterAi.aliases.containsAll(listOf("既白", "温老师")))
    }

    @Test
    fun `mergeNodes merges aliases remaps edges removes self loops and deduplicates active edges`() = runTest {
        val repo = MemoryGraphRepository(FakeMemoryGraphDAO())
        repo.upsertGraph(
            assistantId = "a1",
            entities = listOf(
                GraphEntityInput(name = "林知", type = GraphNodeType.CHARACTER, summary = "主节点概述"),
                GraphEntityInput(name = "知哥", type = GraphNodeType.CHARACTER, aliases = listOf("阿知")),
                GraphEntityInput(name = "沈川", type = GraphNodeType.CHARACTER),
                GraphEntityInput(name = "铜钥匙", type = GraphNodeType.ITEM),
            ),
            edges = listOf(
                GraphEdgeInput(fromName = "林知", toName = "沈川", relation = "信任"),
                GraphEdgeInput(fromName = "知哥", toName = "沈川", relation = "信任"),
                GraphEdgeInput(fromName = "知哥", toName = "铜钥匙", relation = "持有"),
                GraphEdgeInput(fromName = "知哥", toName = "林知", relation = "同一人"),
            ),
        )
        val before = repo.getSnapshot("a1")
        val target = before.nodes.first { it.name == "林知" }
        val source = before.nodes.first { it.name == "知哥" }

        val merged = repo.mergeNodes(assistantId = "a1", sourceNodeId = source.id, targetNodeId = target.id)
        assertTrue(merged)

        val after = repo.getSnapshot("a1")
        assertEquals(3, after.nodes.size)
        val updatedTarget = after.nodes.first { it.id == target.id }
        assertTrue(updatedTarget.aliases.containsAll(listOf("知哥", "阿知")))
        assertEquals("主节点概述", updatedTarget.summary)
        // 自环「同一人」和重复现行边「信任」已清理，保留 1 条「信任」和 1 条「持有」
        assertEquals(2, after.edges.size)
        assertTrue(after.edges.any { it.fromId == target.id && it.relation == "信任" })
        assertTrue(after.edges.any { it.fromId == target.id && it.relation == "持有" })
    }

    @Test
    fun `upsertGraph silently skips pronoun and pure date noise entities`() = runTest {
        val repo = MemoryGraphRepository(FakeMemoryGraphDAO())
        repo.upsertGraph(
            assistantId = "a1",
            entities = listOf(
                GraphEntityInput(name = "我", type = GraphNodeType.CHARACTER),
                GraphEntityInput(name = "2026-12-15", type = GraphNodeType.EVENT),
                GraphEntityInput(name = "主人", type = GraphNodeType.CHARACTER),
            ),
            edges = emptyList(),
        )
        val names = repo.getSnapshot("a1").nodes.map { it.name }
        assertEquals(listOf("主人"), names)
    }
}
