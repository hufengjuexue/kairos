package me.rerere.rikkahub.data.ai.prompts

import me.rerere.rikkahub.data.model.GraphNodeType
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.model.MemoryGraphEdge
import me.rerere.rikkahub.data.model.MemoryGraphNode
import me.rerere.rikkahub.data.model.MemoryGraphSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryPromptTest {
    private val core = MemoryFile(MemoryFile.CORE_PATH, "- [stated] Name is Lin\n", updatedAt = 0)
    private val food = MemoryFile(
        path = "/topics/food.md",
        content = """
            ---
            name: food
            description: What the user eats and avoids
            aliases: [diet, 饮食]
            ---

            - [stated] Allergic to peanuts
        """.trimIndent(),
        updatedAt = 0,
    )

    private fun String.block(tag: String) = substringAfter("<$tag").substringAfter(">").substringBefore("</$tag>").trim()

    @Test
    fun `core is injected in full with its version and other files only appear in the listing`() {
        val prompt = buildMemoryPrompt(listOf(core, food))

        assertTrue(prompt.contains("<core version=\"${core.version}\">"))
        assertEquals("- [stated] Name is Lin", prompt.block("core"))
        assertFalse(prompt.contains("Under 300 words"))
        assertFalse(prompt.contains("approaches its size limit"))

        val listing = prompt.block("memory_listing")
        assertEquals("/topics/food.md | What the user eats and avoids | aliases: diet, 饮食", listing)
        assertFalse(listing.contains("updated:"))
        assertFalse(listing.contains(MemoryFile.CORE_PATH))
        assertFalse(prompt.contains("Allergic to peanuts"))
    }

    @Test
    fun `legacy profile and preferences paths still populate core and state blocks`() {
        val legacyProfile = MemoryFile(MemoryFile.LEGACY_PROFILE_PATH, "- [stated] Legacy name\n", updatedAt = 0)
        val legacyPrefs = MemoryFile(MemoryFile.LEGACY_PREFERENCES_PATH, "- [stated] Legacy voice\n", updatedAt = 0)

        val prompt = buildMemoryPrompt(listOf(legacyProfile, legacyPrefs, food))

        assertEquals("- [stated] Legacy name", prompt.block("core"))
        assertEquals("- [stated] Legacy voice", prompt.block("state"))
        val listing = prompt.block("memory_listing")
        assertFalse(listing.contains(MemoryFile.LEGACY_PROFILE_PATH))
        assertFalse(listing.contains(MemoryFile.LEGACY_PREFERENCES_PATH))
    }

    @Test
    fun `missing files are shown as empty and creatable`() {
        val prompt = buildMemoryPrompt(emptyList())

        assertTrue(prompt.contains("<state version=\"new\">"))
        assertEquals("(empty)", prompt.block("state"))
        assertEquals("(no files yet)", prompt.block("memory_listing"))
    }

    @Test
    fun `consolidation input carries the memory state and each conversation's new turns`() {
        val input = buildMemoryConsolidationInput(
            files = listOf(core, food),
            conversations = listOf(
                MemoryConsolidationConversation(
                    id = "c1",
                    title = "Moving <to> \"Hangzhou\"",
                    recentContext = "",
                    newTurns = "[USER #4]: I moved to Hangzhou",
                ),
            ),
        )

        assertEquals("- [stated] Name is Lin", input.block("core"))
        assertTrue(input.block("memory_listing").startsWith("/topics/food.md"))
        // 标题里的引号和尖括号不能破坏标签
        assertTrue(input.contains("<conversation id=\"c1\" title=\"Moving  to   Hangzhou\">"))
        assertEquals("(none)", input.block("recent_context"))
        assertEquals("[USER #4]: I moved to Hangzhou", input.block("new_turns"))
    }

    @Test
    fun `consolidation input says so when there is nothing new`() {
        val input = buildMemoryConsolidationInput(files = listOf(core), conversations = emptyList())

        assertTrue(input.endsWith("(no new conversation turns)"))
        assertFalse(input.contains("<conversation"))
    }

    @Test
    fun `whole-store tidying is only asked for in a full review`() {
        assertFalse(buildMemoryConsolidationPrompt(fullReview = false).contains("## Full review"))
        assertTrue(buildMemoryConsolidationPrompt(fullReview = true).contains("## Full review"))
    }

    @Test
    fun `prompts do not force bracketed stated tags or arbitrary two-record caps`() {
        val memoryPrompt = buildMemoryPrompt(emptyList())
        val consolidationPrompt = buildMemoryConsolidationPrompt(fullReview = false)

        assertFalse(memoryPrompt.contains("[stated]"))
        assertFalse(memoryPrompt.contains("topic or preference files"))
        assertFalse(consolidationPrompt.contains("[stated]"))
        assertFalse(consolidationPrompt.contains("zero to two records"))
        assertTrue(memoryPrompt.contains("## Factual & canon grounding"))
        assertTrue(consolidationPrompt.contains("hot-cold sync"))
    }

    @Test
    fun `graph-only sync prompt enforces read-only memory files and includes current graph snapshot`() {
        val prompt = buildGraphOnlySyncPrompt()
        assertTrue(prompt.contains("READ-ONLY access to memory files"))
        assertTrue(prompt.contains("Never attempt to modify Markdown memory files"))
        assertTrue(prompt.contains("graph_upsert_relations"))
        assertTrue(prompt.contains("supersede_edge_ids"))

        val nodeA = MemoryGraphNode(id = "n1", assistantId = "a1", type = GraphNodeType.CHARACTER, name = "林知", nameNormalized = "林知", aliases = listOf("知哥"))
        val nodeB = MemoryGraphNode(id = "n2", assistantId = "a1", type = GraphNodeType.VOW, name = "旧城之约", nameNormalized = "旧城之约")
        val activeEdge = MemoryGraphEdge(
            id = "e1",
            assistantId = "a1",
            fromId = "n1",
            toId = "n2",
            relation = "共同确立",
            excerpt = "返程后再一同开启旧书房",
            isCurrent = true,
        )
        val pastEdge = MemoryGraphEdge(
            id = "e0",
            assistantId = "a1",
            fromId = "n1",
            toId = "n2",
            relation = "旧状态",
            isCurrent = false,
            validTo = 100L,
        )
        val input = buildGraphOnlySyncInput(
            files = listOf(core),
            snapshot = MemoryGraphSnapshot(nodes = listOf(nodeA, nodeB), edges = listOf(activeEdge, pastEdge)),
            conversations = emptyList(),
        )
        assertTrue(input.contains("<current_graph>"))
        assertTrue(input.contains("[character] 林知 [aliases: 知哥]"))
        assertTrue(input.contains("(id=e1) 林知 —[共同确立]→ 旧城之约 | 返程后再一同开启旧书房"))
        assertTrue(input.contains("[past] 林知 —[旧状态]→ 旧城之约"))
        assertTrue(input.contains("(no recent conversations)"))
    }

    @Test
    fun `auto dream prompt and input include RP guidance participants and current graph snapshot`() {
        val prompt = buildMemoryConsolidationPrompt(fullReview = false)
        assertTrue(prompt.contains("roleplay (RP)"))
        assertTrue(prompt.contains("<current_graph>"))
        assertTrue(prompt.contains("<participants>"))
        assertTrue(prompt.contains("supersede_edge_ids"))

        val node = MemoryGraphNode(id = "n1", assistantId = "a1", type = GraphNodeType.CHARACTER, name = "温既白", nameNormalized = "温既白")
        val input = buildMemoryConsolidationInput(
            files = listOf(core),
            conversations = emptyList(),
            graphSnapshot = MemoryGraphSnapshot(nodes = listOf(node), edges = emptyList()),
            assistantName = "温既白",
            userNickname = "阿远",
        )
        assertTrue(input.contains("<participants>"))
        assertTrue(input.contains("Assistant / character name: 温既白"))
        assertTrue(input.contains("User nickname: 阿远"))
        assertTrue(input.contains("<current_graph>"))
        assertTrue(input.contains("[character] 温既白"))
        assertTrue(input.endsWith("(no new conversation turns)"))
    }

    @Test
    fun `auto dream embeds active memory skill playbook when provided`() {
        val prompt = buildMemoryConsolidationPrompt(
            fullReview = false,
            skillPlaybook = "# 当前对话记忆总结\n## 单次事件的固化风险",
        )
        assertTrue(prompt.contains("<memory_skill_playbook>"))
        assertTrue(prompt.contains("单次事件的固化风险"))
        assertTrue(prompt.contains("</memory_skill_playbook>"))
    }
}
