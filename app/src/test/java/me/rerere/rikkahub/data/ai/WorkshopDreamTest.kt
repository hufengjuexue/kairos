package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class)
class WorkshopDreamTest {

    @Test
    fun `thread store encodes decodes and tracks updates cleanly`() {
        val store = WorkshopDreamThreadStore()
        val convId = Uuid.random()
        val ref = DreamThreadRef(conversationId = convId, workspaceId = "ws-kairos")

        val decoded = WorkshopDreamThreadStore.decodeRef(WorkshopDreamThreadStore.encodeRef(ref))
        assertEquals(ref, decoded)
        assertNull(WorkshopDreamThreadStore.decodeRef("invalid-without-pipe"))

        store.set("mem-1", ref)
        assertEquals(ref, store.get("mem-1"))
        assertEquals(ref, store.threadsFlow.value["mem-1"])

        store.clear("mem-1")
        assertNull(store.get("mem-1"))
    }

    @Test
    fun `workshop dream prompt includes pending stats conversation ids and interactive report requirement`() {
        val assistantId = Uuid.random()
        val convId = Uuid.random()
        val prompt = buildWorkshopDreamPrompt(
            assistantName = "温既白",
            assistantId = assistantId,
            pendingTurns = 50,
            pendingChars = 32000,
            pendingConversationIds = setOf(convId),
            automatic = true,
        )

        assertTrue(prompt.contains("自动做梦触发"))
        assertTrue(prompt.contains("温既白"))
        assertTrue(prompt.contains(assistantId.toString()))
        assertTrue(prompt.contains(convId.toString()))
        assertTrue(prompt.contains("rp_mark_dream_done"))
        assertTrue(prompt.contains("变更汇报"))
    }

    @Test
    fun `auto dream runs in workshop runner instead of silent background consolidator and emits clickable thread ids`() = runTest {
        val convId = Uuid.random()
        val dreamConvId = Uuid.random()
        val dreamWsId = "ws-default"
        var silentConsolidateCalled = false

        val worker = object : MemoryConsolidationWorker {
            override suspend fun pendingOf(conversation: Conversation) = PendingMemoryConversation(
                conversationId = conversation.id,
                memoryId = "mem-char",
                turns = 50,
                automatic = true,
                minTurnsToAutoDream = 50,
                chars = 12_000,
                minCharsToAutoDream = 30_000,
                displayName = "温既白",
            )

            override suspend fun memoryIdsWithUpdates(): List<String> = emptyList()
            override suspend fun findPending(memoryId: String): List<PendingMemoryConversation> = emptyList()
            override suspend fun markConsolidated(conversation: Conversation) = Unit
            override suspend fun consolidate(
                memoryId: String,
                conversationIds: Set<Uuid>,
                fullReview: Boolean,
            ): MemoryConsolidationRun? {
                silentConsolidateCalled = true
                return null
            }
        }

        val runner = WorkshopDreamRunner { _, _, pendingIds, _, _, _, onThreadReady, onProgress ->
            onThreadReady(dreamConvId, dreamWsId)
            onProgress("工坊整理中")
            WorkshopDreamRunResult(
                conversationId = dreamConvId,
                workspaceId = dreamWsId,
                advancedConversations = pendingIds,
                summaryPreview = "已更新 /core.md 并同步 2 条关系",
            )
        }

        val scheduler = MemoryConsolidationScheduler(
            scope = backgroundScope,
            worker = worker,
            workshopDreamRunner = { runner },
        )

        val events = mutableListOf<MemoryDreamEvent>()
        val collectJob = backgroundScope.launch {
            scheduler.dreamEvents.collect { events += it }
        }
        runCurrent()

        scheduler.onTurnFinished(Conversation.ofId(id = convId, assistantId = Uuid.random()))
        runCurrent()
        collectJob.cancel()

        assertFalse(silentConsolidateCalled)
        assertEquals(2, events.size)
        val started = events[0] as MemoryDreamEvent.Started
        val finished = events[1] as MemoryDreamEvent.Finished
        assertEquals(dreamConvId, started.conversationId)
        assertEquals(dreamWsId, started.workspaceId)
        assertEquals(dreamConvId, finished.conversationId)
        assertEquals(dreamWsId, finished.workspaceId)
        assertTrue(finished.run.viaWorkshop)

        val status = scheduler.statusOf("mem-char").first()
        assertFalse(status.running)
        assertEquals(0, status.pendingTurns)
        assertEquals(dreamConvId, status.lastDreamConversationId)
        assertEquals(dreamWsId, status.lastDreamWorkspaceId)
        assertNotNull(status.lastRun)
    }

    @Test
    fun `markExternallyDone clears pending turns and chars in memory immediately`() = runTest {
        val convId = Uuid.random()
        val worker = object : MemoryConsolidationWorker {
            override suspend fun pendingOf(conversation: Conversation) = PendingMemoryConversation(
                conversationId = conversation.id,
                memoryId = "mem-ext",
                turns = 12,
                automatic = false,
                chars = 8500,
                displayName = "角色A",
            )

            override suspend fun memoryIdsWithUpdates(): List<String> = emptyList()
            override suspend fun findPending(memoryId: String): List<PendingMemoryConversation> = emptyList()
            override suspend fun markConsolidated(conversation: Conversation) = Unit
            override suspend fun consolidate(
                memoryId: String,
                conversationIds: Set<Uuid>,
                fullReview: Boolean,
            ): MemoryConsolidationRun? = null
        }

        val scheduler = MemoryConsolidationScheduler(scope = backgroundScope, worker = worker)
        scheduler.onTurnFinished(Conversation.ofId(id = convId, assistantId = Uuid.random()))
        runCurrent()

        assertEquals(12, scheduler.statusOf("mem-ext").first().pendingTurns)

        scheduler.markExternallyDone("mem-ext", setOf(convId))
        val after = scheduler.statusOf("mem-ext").first()
        assertEquals(0, after.pendingTurns)
        assertEquals(0, after.pendingChars)
    }

    @Test
    fun `cancel stops threshold-triggered auto dream job and workshop manual stop suppresses immediate re-trigger`() = runTest {
        val convId = Uuid.random()
        val dreamConvId = Uuid.random()
        val startedGate = CompletableDeferred<Unit>()
        var cancelledByScheduler = false

        val worker = object : MemoryConsolidationWorker {
            override suspend fun pendingOf(conversation: Conversation) = PendingMemoryConversation(
                conversationId = conversation.id,
                memoryId = "mem-stop",
                turns = 50,
                automatic = true,
                minTurnsToAutoDream = 50,
                displayName = "角色B",
            )

            override suspend fun memoryIdsWithUpdates(): List<String> = emptyList()
            override suspend fun findPending(memoryId: String): List<PendingMemoryConversation> = emptyList()
            override suspend fun markConsolidated(conversation: Conversation) = Unit
            override suspend fun consolidate(
                memoryId: String,
                conversationIds: Set<Uuid>,
                fullReview: Boolean,
            ): MemoryConsolidationRun? = null
        }

        val runner = WorkshopDreamRunner { _, _, _, _, _, _, onThreadReady, _ ->
            onThreadReady(dreamConvId, "ws-default")
            startedGate.complete(Unit)
            try {
                CompletableDeferred<Unit>().await()
            } catch (e: CancellationException) {
                cancelledByScheduler = true
                throw e
            }
            WorkshopDreamRunResult(dreamConvId, "ws-default")
        }

        val scheduler = MemoryConsolidationScheduler(
            scope = backgroundScope,
            worker = worker,
            workshopDreamRunner = { runner },
        )

        scheduler.onTurnFinished(Conversation.ofId(id = convId, assistantId = Uuid.random()))
        runCurrent()
        assertTrue(startedGate.isCompleted)
        assertTrue(scheduler.statusOf("mem-stop").first().running)

        scheduler.cancel("mem-stop")
        runCurrent()

        assertTrue(cancelledByScheduler)
        assertFalse(scheduler.statusOf("mem-stop").first().running)
    }

    @Test
    fun `workshop manual stop suppresses immediate re-trigger on app hidden until next turn`() = runTest {
        val convId = Uuid.random()
        var runs = 0

        val worker = object : MemoryConsolidationWorker {
            override suspend fun pendingOf(conversation: Conversation) = PendingMemoryConversation(
                conversationId = conversation.id,
                memoryId = "mem-manual-stop",
                turns = 50,
                automatic = true,
                minTurnsToAutoDream = 50,
                displayName = "角色C",
            )

            override suspend fun memoryIdsWithUpdates(): List<String> = emptyList()
            override suspend fun findPending(memoryId: String): List<PendingMemoryConversation> = emptyList()
            override suspend fun markConsolidated(conversation: Conversation) = Unit
            override suspend fun consolidate(
                memoryId: String,
                conversationIds: Set<Uuid>,
                fullReview: Boolean,
            ): MemoryConsolidationRun? = null
        }

        val runner = WorkshopDreamRunner { _, _, _, _, _, _, _, _ ->
            runs += 1
            throw CancellationException("user stopped in workshop")
        }

        val scheduler = MemoryConsolidationScheduler(
            scope = backgroundScope,
            worker = worker,
            workshopDreamRunner = { runner },
        )

        scheduler.onTurnFinished(Conversation.ofId(id = convId, assistantId = Uuid.random()))
        runCurrent()
        assertEquals(1, runs)
        assertFalse(scheduler.statusOf("mem-manual-stop").first().running)

        // 切后台或离页不应立刻死循环重拉
        scheduler.onAppHidden()
        scheduler.onConversationLeft(convId)
        runCurrent()
        assertEquals(1, runs)
    }

    @Test
    fun `workshop run with empty advancedConversations keeps pending counts and suppresses immediate re-trigger`() = runTest {
        val convId = Uuid.random()
        val dreamConvId = Uuid.random()
        var runs = 0

        val worker = object : MemoryConsolidationWorker {
            override suspend fun pendingOf(conversation: Conversation) = PendingMemoryConversation(
                conversationId = conversation.id,
                memoryId = "mem-empty-adv",
                turns = 50,
                automatic = true,
                minTurnsToAutoDream = 50,
                chars = 20_000,
                displayName = "角色D",
            )

            override suspend fun memoryIdsWithUpdates(): List<String> = emptyList()
            override suspend fun findPending(memoryId: String): List<PendingMemoryConversation> = emptyList()
            override suspend fun markConsolidated(conversation: Conversation) = Unit
            override suspend fun consolidate(
                memoryId: String,
                conversationIds: Set<Uuid>,
                fullReview: Boolean,
            ): MemoryConsolidationRun? = null
        }

        val runner = WorkshopDreamRunner { _, _, _, _, _, _, onThreadReady, _ ->
            runs += 1
            onThreadReady(dreamConvId, "ws-default")
            WorkshopDreamRunResult(
                conversationId = dreamConvId,
                workspaceId = "ws-default",
                advancedConversations = emptySet(),
                summaryPreview = "",
            )
        }

        val scheduler = MemoryConsolidationScheduler(
            scope = backgroundScope,
            worker = worker,
            workshopDreamRunner = { runner },
        )

        scheduler.onTurnFinished(Conversation.ofId(id = convId, assistantId = Uuid.random()))
        runCurrent()
        assertEquals(1, runs)

        val status = scheduler.statusOf("mem-empty-adv").first()
        assertEquals(50, status.pendingTurns)
        assertEquals(20_000, status.pendingChars)

        scheduler.onAppHidden()
        scheduler.onConversationLeft(convId)
        runCurrent()
        assertEquals(1, runs)
    }
}
