package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.GraphNodeType
import me.rerere.rikkahub.data.model.MemoryGraphNode
import me.rerere.rikkahub.data.model.MemoryGraphSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

class MemoryConsolidationSchedulerTest {
    private val memoryId = "memory"
    private val chat = Conversation(assistantId = Uuid.random(), messageNodes = emptyList())
    private val otherChat = Conversation(assistantId = Uuid.random(), messageNodes = emptyList())

    private class Call(val conversationIds: Set<Uuid>, val fullReview: Boolean)

    /** 扮演数据库和模型：[pending] 是还没整理的轮数，整理成功后清掉 */
    private inner class FakeWorker : MemoryConsolidationWorker {
        val pending = mutableMapOf<Uuid, Int>()

        // 不在这里的对话都属于 memoryId
        val memoryIdOf = mutableMapOf<Uuid, String>()

        // 助手关了自动整理的对话
        val manual = mutableSetOf<Uuid>()
        val calls = mutableListOf<Call>()
        val graphSyncCalls = mutableListOf<String>()
        val restoredSnapshots = mutableListOf<Pair<String, MemoryGraphSnapshot>>()
        var graphSyncResult: GraphSyncRun? = null
        var graphSyncFailure: Exception? = null
        var graphSyncGate: CompletableDeferred<Unit>? = null
        var restoreGraphFailure: Exception? = null
        var findPendingOverride: (suspend (String) -> List<PendingMemoryConversation>)? = null
        var consolidateOverride: (suspend (String, Set<Uuid>, Boolean) -> MemoryConsolidationRun?)? = null
        var failure: Exception? = null
        var gate: CompletableDeferred<Unit>? = null

        // 查完数据库、结果还没返回时停在这里
        var scanGate: CompletableDeferred<Unit>? = null

        // 一次最多整理这么多个对话，模拟长度预算
        var perRun = Int.MAX_VALUE

        // 每个对话一次最多整理这么多轮，模拟每个对话的轮数上限
        var turnsPerRun = Int.MAX_VALUE

        // 进度写不进去：整理完对话还是待整理
        var stuck = false

        // 可选累计轮次/字数门槛（默认关闭保持兼容既有单测）
        var minTurnsToAutoDream = 1
        var minCharsToAutoDream = 0
        val pendingChars = mutableMapOf<Uuid, Int>()
        var displayName = ""

        private fun item(id: Uuid, turns: Int) =
            PendingMemoryConversation(
                conversationId = id,
                memoryId = memoryIdOf[id] ?: memoryId,
                turns = turns,
                automatic = id !in manual,
                minTurnsToAutoDream = minTurnsToAutoDream,
                chars = pendingChars[id] ?: 0,
                minCharsToAutoDream = minCharsToAutoDream,
                displayName = displayName,
            )

        override suspend fun pendingOf(conversation: Conversation) =
            pending[conversation.id]?.let { item(conversation.id, it) }

        override suspend fun memoryIdsWithUpdates() =
            pending.map { (id, turns) -> item(id, turns).memoryId }.distinct()

        override suspend fun findPending(memoryId: String): List<PendingMemoryConversation> {
            findPendingOverride?.let { return it(memoryId) }
            val found = pending.map { (id, turns) -> item(id, turns) }.filter { it.memoryId == memoryId }
            scanGate?.await()
            return found
        }

        override suspend fun markConsolidated(conversation: Conversation) {
            pending.remove(conversation.id)
        }

        override suspend fun consolidate(
            memoryId: String,
            conversationIds: Set<Uuid>,
            fullReview: Boolean,
        ): MemoryConsolidationRun? {
            consolidateOverride?.let { return it(memoryId, conversationIds, fullReview) }
            calls += Call(conversationIds, fullReview)
            gate?.await()
            failure?.let { throw it }
            val batch = conversationIds.take(perRun)
            if (batch.isEmpty() && !fullReview) return null
            if (!stuck) {
                batch.forEach { id ->
                    val left = pending.getValue(id) - turnsPerRun
                    if (left > 0) pending[id] = left else pending.remove(id)
                }
            }
            return MemoryConsolidationRun(
                memoryId = memoryId,
                finishedAt = 0,
                fullReview = fullReview,
                changedPaths = listOf("/core.md"),
                advancedConversations = if (stuck) emptySet() else batch.toSet(),
            )
        }

        override suspend fun syncGraph(memoryId: String): GraphSyncRun? {
            graphSyncCalls += memoryId
            graphSyncGate?.await()
            graphSyncFailure?.let { throw it }
            return graphSyncResult ?: GraphSyncRun(
                memoryId = memoryId,
                finishedAt = 123L,
                addedNodes = 1,
                addedEdges = 2,
                supersededEdges = 1,
            )
        }

        override suspend fun restoreGraphSnapshot(memoryId: String, snapshot: MemoryGraphSnapshot) {
            restoreGraphFailure?.let { throw it }
            restoredSnapshots += memoryId to snapshot
        }
    }

    private val worker = FakeWorker()
    private var appVisible = true
    private var activeHolds = 0
    private var totalHolds = 0

    private fun TestScope.scheduler() = MemoryConsolidationScheduler(
        scope = backgroundScope,
        worker = worker,
        keepAlive = {
            activeHolds++
            totalHolds++
            AutoCloseable { activeHolds-- }
        },
        isAppVisible = { appVisible },
        idleDelay = 2.minutes,
        maxPendingTurns = 3,
    )

    private fun MemoryConsolidationScheduler.finishTurn(conversation: Conversation, pendingTurns: Int) {
        worker.pending[conversation.id] = pendingTurns
        onTurnFinished(conversation)
    }

    @Test
    fun `turns in quick succession are consolidated once, after the chat goes idle`() = runTest {
        val scheduler = scheduler()

        scheduler.finishTurn(chat, pendingTurns = 1)
        advanceTimeBy(1.minutes)
        scheduler.finishTurn(chat, pendingTurns = 2)
        advanceTimeBy(2.minutes - 1.seconds)
        assertTrue(worker.calls.isEmpty())
        assertEquals(2, scheduler.statusOf(memoryId).first().pendingTurns)

        advanceTimeBy(2.seconds)

        assertEquals(listOf(setOf(chat.id)), worker.calls.map { it.conversationIds })
        assertFalse(worker.calls.single().fullReview)
        assertEquals(0, scheduler.statusOf(memoryId).first().pendingTurns)
    }

    @Test
    fun `reaching the turn limit consolidates without waiting`() = runTest {
        val scheduler = scheduler()

        scheduler.finishTurn(chat, pendingTurns = 3)
        runCurrent()

        assertEquals(1, worker.calls.size)
    }

    @Test
    fun `leaving a conversation consolidates without waiting`() = runTest {
        val scheduler = scheduler()

        scheduler.onConversationLeft(otherChat.id)
        scheduler.finishTurn(chat, pendingTurns = 1)
        runCurrent()
        assertTrue(worker.calls.isEmpty())

        scheduler.onConversationLeft(chat.id)
        runCurrent()

        assertEquals(1, worker.calls.size)
        // 已经整理过，原来的定时器不该再触发一次
        advanceTimeBy(5.minutes)
        assertEquals(1, worker.calls.size)
    }

    @Test
    fun `the process is kept alive for as long as a run lasts`() = runTest {
        val scheduler = scheduler()
        worker.gate = CompletableDeferred()

        scheduler.finishTurn(chat, pendingTurns = 3)
        runCurrent()
        assertEquals(1, activeHolds)

        worker.gate!!.complete(Unit)
        runCurrent()
        assertEquals(0, activeHolds)
    }

    @Test
    fun `hiding the app consolidates pending turns without waiting`() = runTest {
        val scheduler = scheduler()

        scheduler.onAppHidden()
        scheduler.finishTurn(chat, pendingTurns = 1)
        runCurrent()
        assertTrue(worker.calls.isEmpty())

        scheduler.onAppHidden()
        runCurrent()

        assertEquals(1, worker.calls.size)
        assertEquals(0, activeHolds)
    }

    @Test
    fun `a turn that finishes while the app is hidden keeps the process alive until it is consolidated`() = runTest {
        val scheduler = scheduler()
        appVisible = false
        worker.gate = CompletableDeferred()

        scheduler.finishTurn(chat, pendingTurns = 1)
        // 还没查出有没有待整理的内容就先占住保活
        assertEquals(1, activeHolds)
        advanceTimeBy(2.minutes - 1.seconds)
        // 和在前台时一样等空闲，等的时候一直占着
        assertTrue(worker.calls.isEmpty())
        assertEquals(1, activeHolds)

        advanceTimeBy(2.seconds)
        assertEquals(1, worker.calls.size)
        assertTrue(activeHolds > 0)

        worker.gate!!.complete(Unit)
        runCurrent()
        assertEquals(0, activeHolds)
    }

    @Test
    fun `turns that finish in quick succession while the app is hidden are consolidated once`() = runTest {
        val scheduler = scheduler()
        appVisible = false

        scheduler.finishTurn(chat, pendingTurns = 1)
        advanceTimeBy(1.minutes)
        scheduler.finishTurn(chat, pendingTurns = 2)
        runCurrent()
        // 前一次的保活随被顶掉的定时器放开，中间没有断过
        assertEquals(1, activeHolds)
        advanceTimeBy(2.minutes + 1.seconds)

        assertEquals(1, worker.calls.size)
        assertEquals(0, activeHolds)
    }

    @Test
    fun `reaching the turn limit while the app is hidden consolidates without waiting`() = runTest {
        val scheduler = scheduler()
        appVisible = false

        scheduler.finishTurn(chat, pendingTurns = 3)
        runCurrent()

        assertEquals(1, worker.calls.size)
        assertEquals(0, activeHolds)
    }

    @Test
    fun `nothing is held once a hidden turn turns out to have nothing new`() = runTest {
        val scheduler = scheduler()
        appVisible = false

        scheduler.onTurnFinished(chat)
        runCurrent()

        assertTrue(worker.calls.isEmpty())
        assertEquals(1, totalHolds)
        assertEquals(0, activeHolds)
    }

    @Test
    fun `one run covers every pending conversation of the store`() = runTest {
        val scheduler = scheduler()

        scheduler.finishTurn(chat, pendingTurns = 1)
        scheduler.finishTurn(otherChat, pendingTurns = 1)
        advanceTimeBy(2.minutes + 1.seconds)

        assertEquals(listOf(setOf(chat.id, otherChat.id)), worker.calls.map { it.conversationIds })
    }

    @Test
    fun `a failed run is reported, keeps the turns pending and is not retried on its own`() = runTest {
        val scheduler = scheduler()
        worker.failure = IllegalStateException("model unavailable")

        scheduler.finishTurn(chat, pendingTurns = 3)
        advanceTimeBy(10.minutes)

        assertEquals(1, worker.calls.size)
        val status = scheduler.statusOf(memoryId).first()
        assertEquals("model unavailable", status.lastRun?.error)
        assertEquals(3, status.pendingTurns)
        assertFalse(status.running)

        // 切走应用、离开对话也不会再试
        scheduler.onAppHidden()
        scheduler.onConversationLeft(chat.id)
        runCurrent()
        assertEquals(1, worker.calls.size)

        // 下一轮对话结束时连同之前的一起重试
        worker.failure = null
        scheduler.finishTurn(chat, pendingTurns = 4)
        runCurrent()
        assertEquals(2, worker.calls.size)
        assertNull(scheduler.statusOf(memoryId).first().lastRun?.error)
    }

    @Test
    fun `turns that finish during a run are consolidated in a later run`() = runTest {
        val scheduler = scheduler()
        worker.gate = CompletableDeferred()

        scheduler.finishTurn(chat, pendingTurns = 3)
        runCurrent()
        assertTrue(scheduler.statusOf(memoryId).first().running)

        worker.pending[otherChat.id] = 1
        worker.gate!!.complete(Unit)
        runCurrent()
        assertFalse(scheduler.statusOf(memoryId).first().running)
        assertEquals(1, scheduler.statusOf(memoryId).first().pendingTurns)

        advanceTimeBy(2.minutes + 1.seconds)

        assertEquals(listOf(setOf(chat.id), setOf(otherChat.id)), worker.calls.map { it.conversationIds })
    }

    @Test
    fun `a turn that finishes while the store is being rescanned is not lost`() = runTest {
        val scheduler = scheduler()
        worker.scanGate = CompletableDeferred()

        scheduler.finishTurn(chat, pendingTurns = 3)
        runCurrent()
        // 整理完了，正在重新查数据库；这时另一个对话的一轮结束了，查询结果里没有它
        assertEquals(1, worker.calls.size)
        scheduler.finishTurn(otherChat, pendingTurns = 1)
        runCurrent()

        worker.scanGate!!.complete(Unit)
        runCurrent()
        assertEquals(1, scheduler.statusOf(memoryId).first().pendingTurns)
        advanceTimeBy(2.minutes + 1.seconds)

        assertEquals(listOf(setOf(chat.id), setOf(otherChat.id)), worker.calls.map { it.conversationIds })
    }

    @Test
    fun `tapping organize again while it is starting does not queue a second review`() = runTest {
        val scheduler = scheduler()
        worker.scanGate = CompletableDeferred()

        scheduler.organize(memoryId)
        runCurrent()
        assertTrue(scheduler.statusOf(memoryId).first().running)
        scheduler.organize(memoryId)

        worker.scanGate!!.complete(Unit)
        runCurrent()

        assertEquals(1, worker.calls.size)
        assertFalse(scheduler.statusOf(memoryId).first().running)
    }

    @Test
    fun `organizing the store reviews it even when no conversation is pending`() = runTest {
        val scheduler = scheduler()

        scheduler.organize(memoryId)
        runCurrent()

        assertEquals(1, worker.calls.size)
        assertTrue(worker.calls.single().fullReview)
        assertTrue(worker.calls.single().conversationIds.isEmpty())
    }

    @Test
    fun `pending conversations found at startup are consolidated after the idle delay`() = runTest {
        val scheduler = scheduler()
        worker.pending[chat.id] = 2

        scheduler.resumePending()
        assertEquals(2, scheduler.statusOf(memoryId).first().pendingTurns)
        advanceTimeBy(2.minutes + 1.seconds)

        assertEquals(listOf(setOf(chat.id)), worker.calls.map { it.conversationIds })
    }

    @Test
    fun `startup resumes every memory store that has pending conversations`() = runTest {
        val scheduler = scheduler()
        worker.pending[chat.id] = 2
        worker.pending[otherChat.id] = 1
        worker.memoryIdOf[otherChat.id] = "other memory"

        scheduler.resumePending()
        assertEquals(2, scheduler.statusOf(memoryId).first().pendingTurns)
        assertEquals(1, scheduler.statusOf("other memory").first().pendingTurns)
        advanceTimeBy(2.minutes + 1.seconds)

        assertEquals(setOf(setOf(chat.id), setOf(otherChat.id)), worker.calls.map { it.conversationIds }.toSet())
    }

    @Test
    fun `turns of an assistant without auto consolidation wait for a manual run`() = runTest {
        val scheduler = scheduler()
        worker.manual += chat.id

        scheduler.finishTurn(chat, pendingTurns = 3)
        runCurrent()
        scheduler.onConversationLeft(chat.id)
        scheduler.onAppHidden()
        advanceTimeBy(10.minutes)
        assertTrue(worker.calls.isEmpty())
        assertEquals(3, scheduler.statusOf(memoryId).first().pendingTurns)

        scheduler.organize(memoryId)
        runCurrent()

        assertEquals(listOf(setOf(chat.id)), worker.calls.map { it.conversationIds })
        assertTrue(worker.calls.single().fullReview)
    }

    @Test
    fun `an automatic run of a shared store leaves out conversations without auto consolidation`() = runTest {
        val scheduler = scheduler()
        worker.manual += otherChat.id

        scheduler.finishTurn(otherChat, pendingTurns = 1)
        scheduler.finishTurn(chat, pendingTurns = 1)
        advanceTimeBy(2.minutes + 1.seconds)

        assertEquals(listOf(setOf(chat.id)), worker.calls.map { it.conversationIds })
        assertEquals(1, scheduler.statusOf(memoryId).first().pendingTurns)
        // 整理完重新查数据库时找到的也只是它，不会再排一次自动整理
        advanceTimeBy(10.minutes)
        assertEquals(1, worker.calls.size)
    }

    @Test
    fun `startup does not schedule stores whose pending conversations are all manual`() = runTest {
        val scheduler = scheduler()
        worker.pending[chat.id] = 2
        worker.manual += chat.id

        scheduler.resumePending()
        advanceTimeBy(10.minutes)

        assertEquals(2, scheduler.statusOf(memoryId).first().pendingTurns)
        assertTrue(worker.calls.isEmpty())
    }

    @Test
    fun `organizing keeps going until every pending conversation is consolidated`() = runTest {
        val scheduler = scheduler()
        val third = Conversation(assistantId = Uuid.random(), messageNodes = emptyList())
        listOf(chat, otherChat, third).forEach {
            worker.pending[it.id] = 1
            worker.manual += it.id
        }
        worker.perRun = 1

        scheduler.organize(memoryId)
        runCurrent()

        assertEquals(3, worker.calls.size)
        // 只有第一批顺带清理整个记忆库
        assertEquals(listOf(true, false, false), worker.calls.map { it.fullReview })
        val status = scheduler.statusOf(memoryId).first()
        assertEquals(0, status.pendingTurns)
        assertFalse(status.running)
        // 之后也不会再自动整理
        advanceTimeBy(10.minutes)
        assertEquals(3, worker.calls.size)
    }

    @Test
    fun `organizing a long backlog keeps going for as long as it makes progress`() = runTest {
        val scheduler = scheduler()
        worker.pending[chat.id] = 241
        worker.manual += chat.id
        worker.turnsPerRun = 12

        scheduler.organize(memoryId)
        runCurrent()

        assertEquals(21, worker.calls.size)
        assertEquals(0, scheduler.statusOf(memoryId).first().pendingTurns)
    }

    @Test
    fun `organizing stops once a batch makes no progress`() = runTest {
        val scheduler = scheduler()
        worker.pending[chat.id] = 1
        worker.pending[otherChat.id] = 1
        worker.manual += chat.id
        worker.stuck = true

        scheduler.organize(memoryId)
        runCurrent()

        assertEquals(1, worker.calls.size)
        assertFalse(scheduler.statusOf(memoryId).first().running)
    }

    @Test
    fun `a failed batch stops organizing`() = runTest {
        val scheduler = scheduler()
        worker.pending[chat.id] = 1
        worker.pending[otherChat.id] = 1
        worker.perRun = 1
        worker.failure = IllegalStateException("model unavailable")

        scheduler.organize(memoryId)
        runCurrent()

        assertEquals(1, worker.calls.size)
        assertEquals("model unavailable", scheduler.statusOf(memoryId).first().lastRun?.error)
    }

    @Test
    fun `manual graph sync runs independently without touching memory consolidation state`() = runTest {
        val scheduler = scheduler()
        worker.pending[chat.id] = 2
        worker.manual += chat.id
        scheduler.finishTurn(chat, pendingTurns = 2)
        runCurrent()

        scheduler.syncGraph(memoryId)
        runCurrent()

        assertEquals(listOf(memoryId), worker.graphSyncCalls)
        assertTrue(worker.calls.isEmpty())
        assertEquals(2, scheduler.statusOf(memoryId).first().pendingTurns)

        val graphStatus = scheduler.graphSyncStatusOf(memoryId).first()
        assertFalse(graphStatus.running)
        assertEquals(1, graphStatus.lastRun?.addedNodes)
        assertEquals(2, graphStatus.lastRun?.addedEdges)
        assertEquals(1, graphStatus.lastRun?.supersededEdges)
        assertNull(graphStatus.lastRun?.error)
        assertEquals(0, activeHolds)
    }

    @Test
    fun `manual graph sync ignores duplicate clicks while already running`() = runTest {
        val scheduler = scheduler()
        val gate = CompletableDeferred<Unit>()
        worker.graphSyncGate = gate

        scheduler.syncGraph(memoryId)
        runCurrent()
        assertTrue(scheduler.graphSyncStatusOf(memoryId).first().running)

        scheduler.syncGraph(memoryId)
        runCurrent()
        assertEquals(1, worker.graphSyncCalls.size)

        gate.complete(Unit)
        runCurrent()
        assertFalse(scheduler.graphSyncStatusOf(memoryId).first().running)
        assertEquals(1, worker.graphSyncCalls.size)
    }

    @Test
    fun `manual graph sync records error and releases keepAlive on failure`() = runTest {
        val scheduler = scheduler()
        worker.graphSyncFailure = IllegalStateException("graph timeout")

        scheduler.syncGraph(memoryId)
        runCurrent()

        val graphStatus = scheduler.graphSyncStatusOf(memoryId).first()
        assertFalse(graphStatus.running)
        assertEquals("graph timeout", graphStatus.lastRun?.error)
        assertEquals(0, activeHolds)
    }

    @Test
    fun `undoLastGraphSync restores pre-sync snapshot once and clears rollback state`() = runTest {
        val scheduler = scheduler()
        val before = MemoryGraphSnapshot(
            nodes = listOf(
                MemoryGraphNode(
                    id = "n1",
                    assistantId = memoryId,
                    type = GraphNodeType.CHARACTER,
                    name = "林知",
                    nameNormalized = "林知",
                )
            ),
        )
        worker.graphSyncResult = GraphSyncRun(
            memoryId = memoryId,
            finishedAt = 200L,
            addedNodes = 2,
            addedEdges = 3,
            rollbackSnapshot = before,
        )

        scheduler.syncGraph(memoryId)
        runCurrent()
        assertTrue(scheduler.graphSyncStatusOf(memoryId).first().lastRun?.canUndo == true)

        scheduler.undoLastGraphSync(memoryId)
        runCurrent()

        assertEquals(listOf(memoryId to before), worker.restoredSnapshots)
        val afterUndo = scheduler.graphSyncStatusOf(memoryId).first()
        assertFalse(afterUndo.running)
        assertTrue(afterUndo.lastRun?.undone == true)
        assertFalse(afterUndo.lastRun?.canUndo == true)
        assertNull(afterUndo.lastRun?.rollbackSnapshot)

        // 二次调用不再重复恢复
        scheduler.undoLastGraphSync(memoryId)
        runCurrent()
        assertEquals(1, worker.restoredSnapshots.size)
    }

    @Test
    fun `threshold gate blocks premature idle leave and background triggers and emits foreground dream events once met`() = runTest {
        worker.minTurnsToAutoDream = 15
        worker.displayName = "温既白"
        val scheduler = scheduler()
        val events = mutableListOf<MemoryDreamEvent>()
        val collectJob = backgroundScope.launch {
            scheduler.dreamEvents.collect { events += it }
        }
        runCurrent()

        // 未满 15 轮：无论停 2 分钟、离开对话还是切到后台，一律不偷跑
        scheduler.finishTurn(chat, pendingTurns = 14)
        advanceTimeBy(5.minutes)
        scheduler.onConversationLeft(chat.id)
        scheduler.onAppHidden()
        runCurrent()
        assertTrue(worker.calls.isEmpty())
        assertTrue(events.isEmpty())
        assertEquals(14, scheduler.statusOf(memoryId).first().pendingTurns)

        // 累计满 15 轮：立刻自动启动并向前台广播开始与完成事件
        scheduler.finishTurn(chat, pendingTurns = 15)
        runCurrent()
        assertEquals(1, worker.calls.size)
        assertEquals(2, events.size)
        val started = events[0] as MemoryDreamEvent.Started
        assertEquals("温既白", started.displayName)
        assertEquals(15, started.pendingTurns)
        assertTrue(started.automatic)
        val finished = events[1] as MemoryDreamEvent.Finished
        assertEquals("温既白", finished.displayName)
        assertTrue(finished.automatic)
        assertTrue(finished.run.hasChanges)

        collectJob.cancel()
    }

    @Test
    fun `character threshold triggers auto dream for long-form RP even before turn threshold is reached`() = runTest {
        worker.minTurnsToAutoDream = 50
        worker.minCharsToAutoDream = 30_000
        worker.displayName = "温既白"
        val scheduler = scheduler()

        // 10 轮但只有 25,000 字：双门槛均未达标，绝不偷跑
        worker.pendingChars[chat.id] = 25_000
        scheduler.finishTurn(chat, pendingTurns = 10)
        advanceTimeBy(5.minutes)
        scheduler.onAppHidden()
        runCurrent()
        assertTrue(worker.calls.isEmpty())
        assertEquals(25_000, scheduler.statusOf(memoryId).first().pendingChars)

        // 第 12 轮正文累计达到 31,000 字：字数达标，立刻触发自动做梦
        worker.pendingChars[chat.id] = 31_000
        scheduler.finishTurn(chat, pendingTurns = 12)
        runCurrent()
        assertEquals(1, worker.calls.size)
    }

    @Test
    fun `char-only mode with turn threshold set to zero ignores turn count and triggers only on char count`() = runTest {
        worker.minTurnsToAutoDream = 0
        worker.minCharsToAutoDream = 30_000
        val scheduler = scheduler()

        // 哪怕聊满 80 轮，只要字数没到 30,000 就不触发
        worker.pendingChars[chat.id] = 12_000
        scheduler.finishTurn(chat, pendingTurns = 80)
        advanceTimeBy(5.minutes)
        scheduler.onAppHidden()
        runCurrent()
        assertTrue(worker.calls.isEmpty())

        // 字数到达 30,000 立刻触发
        worker.pendingChars[chat.id] = 30_000
        scheduler.finishTurn(chat, pendingTurns = 81)
        runCurrent()
        assertEquals(1, worker.calls.size)
    }

    @Test
    fun `cancel stops an active organize run immediately without marking it as failed`() = runTest {
        val scheduler = scheduler()
        worker.gate = CompletableDeferred()

        scheduler.organize(memoryId)
        runCurrent()
        assertTrue(scheduler.statusOf(memoryId).first().running)

        scheduler.cancel(memoryId)
        runCurrent()
        val after = scheduler.statusOf(memoryId).first()
        assertFalse(after.running)
        assertNull(after.progressText)
        assertNull(after.lastRun?.error)
    }

    @Test
    fun `cancelled run finishing late does not overwrite status of a successor run`() = runTest {
        val scheduler = scheduler()
        val firstStarted = CompletableDeferred<Unit>()
        val allowFirstCleanup = CompletableDeferred<Unit>()
        val secondGate = CompletableDeferred<Unit>()
        var attempt = 0

        worker.consolidateOverride = { id, _, fullReview ->
            attempt++
            if (attempt == 1) {
                firstStarted.complete(Unit)
                try {
                    CompletableDeferred<Unit>().await()
                } finally {
                    withContext(NonCancellable) { allowFirstCleanup.await() }
                }
            } else {
                secondGate.await()
            }
            MemoryConsolidationRun(id, finishedAt = 1L, fullReview = fullReview)
        }

        scheduler.organize(memoryId)
        runCurrent()
        assertTrue(firstStarted.isCompleted)
        assertTrue(scheduler.statusOf(memoryId).first().running)

        scheduler.cancel(memoryId)
        scheduler.organize(memoryId)
        runCurrent()
        assertTrue(scheduler.statusOf(memoryId).first().running)

        allowFirstCleanup.complete(Unit)
        runCurrent()
        assertTrue(scheduler.statusOf(memoryId).first().running)

        secondGate.complete(Unit)
        runCurrent()
        assertFalse(scheduler.statusOf(memoryId).first().running)
    }

    @Test
    fun `automatic run with stuck cursor stops retrying until a new turn finishes`() = runTest {
        val scheduler = scheduler()
        worker.stuck = true

        scheduler.finishTurn(chat, pendingTurns = 3)
        runCurrent()
        assertEquals(1, worker.calls.size)
        assertEquals(3, scheduler.statusOf(memoryId).first().pendingTurns)

        advanceTimeBy(10.minutes)
        scheduler.onAppHidden()
        scheduler.onConversationLeft(chat.id)
        runCurrent()
        assertEquals(1, worker.calls.size)

        worker.stuck = false
        scheduler.finishTurn(chat, pendingTurns = 4)
        runCurrent()
        assertEquals(2, worker.calls.size)
        assertEquals(0, scheduler.statusOf(memoryId).first().pendingTurns)
    }

    @Test
    fun `undoLastGraphSync resets running when cancelled and keeps snapshot undoable`() = runTest {
        val scheduler = scheduler()
        val before = MemoryGraphSnapshot(
            nodes = listOf(
                MemoryGraphNode(
                    id = "n1",
                    assistantId = memoryId,
                    type = GraphNodeType.CHARACTER,
                    name = "林知",
                    nameNormalized = "林知",
                )
            ),
        )
        worker.graphSyncResult = GraphSyncRun(
            memoryId = memoryId,
            finishedAt = 200L,
            addedNodes = 1,
            rollbackSnapshot = before,
        )

        scheduler.syncGraph(memoryId)
        runCurrent()

        worker.restoreGraphFailure = CancellationException("undo cancelled")
        scheduler.undoLastGraphSync(memoryId)
        runCurrent()

        val afterCancel = scheduler.graphSyncStatusOf(memoryId).first()
        assertFalse(afterCancel.running)
        assertTrue(afterCancel.lastRun?.canUndo == true)

        worker.restoreGraphFailure = null
        scheduler.undoLastGraphSync(memoryId)
        runCurrent()

        val afterRetry = scheduler.graphSyncStatusOf(memoryId).first()
        assertFalse(afterRetry.running)
        assertTrue(afterRetry.lastRun?.undone == true)
        assertEquals(1, worker.restoredSnapshots.size)
    }

    @Test
    fun `stale database scan snapshot does not regress newer pending turn or char counts`() = runTest {
        val scheduler = scheduler()
        val releaseScan = CompletableDeferred<Unit>()
        worker.findPendingOverride = { id ->
            releaseScan.await()
            listOf(PendingMemoryConversation(chat.id, id, turns = 1, automatic = true, chars = 1000))
        }

        val resumeJob = backgroundScope.launch { scheduler.resumePending() }
        // 保持在 maxPendingTurns(3) 以下，仅更新内存待整理计数而不立即触发整理消费掉该条目
        worker.pending[chat.id] = 2
        worker.pendingChars[chat.id] = 1800
        scheduler.onTurnFinished(chat)
        runCurrent()

        assertEquals(2, scheduler.statusOf(memoryId).first().pendingTurns)
        assertEquals(1800, scheduler.statusOf(memoryId).first().pendingChars)

        releaseScan.complete(Unit)
        resumeJob.join()
        runCurrent()

        assertEquals(2, scheduler.statusOf(memoryId).first().pendingTurns)
        assertEquals(1800, scheduler.statusOf(memoryId).first().pendingChars)
    }
}
