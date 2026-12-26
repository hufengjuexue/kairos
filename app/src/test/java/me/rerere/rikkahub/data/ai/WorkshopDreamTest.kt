package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.MemoryGraphToolNames
import me.rerere.rikkahub.data.ai.tools.MemoryToolNames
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
        assertTrue(prompt.contains("mark_dream_done"))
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

    @Test
    fun `frozen cutoff excludes new turns and replies sent during dream and clamps cursor`() {
        val zone = TimeZone.UTC
        fun at(minute: Int) = LocalDateTime(2026, 12, 20, 12, minute)
        fun ts(minute: Int) = at(minute).toInstant(zone).toEpochMilliseconds()
        fun userMsg(minute: Int, text: String) =
            UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text(text)), createdAt = at(minute))
        fun assistantMsg(minute: Int, text: String) =
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text(text)), createdAt = at(minute))

        // 触发前有 2 轮已完成；做梦期间用户与角色又新聊了第 3 轮
        val messages = listOf(
            userMsg(1, "旧轮次1"),
            assistantMsg(2, "回复1"),
            userMsg(3, "旧轮次2"),
            assistantMsg(4, "回复2"),
            userMsg(6, "做梦期间新聊的话"),
            assistantMsg(7, "做梦期间新回复"),
        )
        val cutoff = ts(4)

        val frozen = pendingMemoryTurnsWithCutoff(
            messages = messages,
            updatedAt = ts(8),
            consolidatedAt = 0L,
            cutoffAt = cutoff,
            timeZone = zone,
            maxTurns = Int.MAX_VALUE,
        )

        assertEquals(2, frozen.totalTurns)
        assertEquals(2, frozen.turns.size)
        assertEquals(listOf("旧轮次1", "旧轮次2"), frozen.turns.map { it.userMessage.toText() })
        assertTrue(frozen.turns.flatMap { it.messages }.none { it.value.toText().contains("做梦期间") })
        assertEquals(cutoff, frozen.consolidatedThrough)

        // 推进游标到 cutoff 后，做梦期间新聊的第 3 轮必须 100% 完好保留在待整理池里
        val remaining = pendingMemoryTurns(
            messages = messages,
            updatedAt = ts(8),
            consolidatedAt = frozen.consolidatedThrough!!,
            timeZone = zone,
            maxTurns = Int.MAX_VALUE,
        )
        assertEquals(1, remaining.totalTurns)
        assertEquals("做梦期间新聊的话", remaining.turns.single().userMessage.toText())
    }

    @Test
    fun `chatting during active dream queues turns silently without duplicate runs or busy errors`() = runTest {
        val convId = Uuid.random()
        val dreamConvId = Uuid.random()
        val dreamGate = CompletableDeferred<Unit>()
        var currentTurns = 50
        var runCount = 0
        val events = mutableListOf<MemoryDreamEvent>()

        val worker = object : MemoryConsolidationWorker {
            override suspend fun pendingOf(conversation: Conversation) = PendingMemoryConversation(
                conversationId = conversation.id,
                memoryId = "mem-live-chat",
                turns = currentTurns,
                automatic = true,
                minTurnsToAutoDream = 50,
                chars = currentTurns * 100,
                displayName = "温既白",
            )

            override suspend fun memoryIdsWithUpdates(): List<String> = emptyList()
            override suspend fun findPending(memoryId: String): List<PendingMemoryConversation> =
                if (currentTurns > 50) {
                    listOf(
                        PendingMemoryConversation(
                            conversationId = convId,
                            memoryId = memoryId,
                            turns = currentTurns - 50,
                            automatic = true,
                            minTurnsToAutoDream = 50,
                            chars = (currentTurns - 50) * 100,
                            displayName = "温既白",
                        )
                    )
                } else {
                    emptyList()
                }

            override suspend fun markConsolidated(conversation: Conversation) = Unit
            override suspend fun consolidate(
                memoryId: String,
                conversationIds: Set<Uuid>,
                fullReview: Boolean,
            ): MemoryConsolidationRun? = null
        }

        val runner = WorkshopDreamRunner { _, _, pendingIds, _, _, _, onThreadReady, _ ->
            runCount += 1
            onThreadReady(dreamConvId, "ws-default")
            dreamGate.await()
            WorkshopDreamRunResult(
                conversationId = dreamConvId,
                workspaceId = "ws-default",
                advancedConversations = pendingIds,
                changedPaths = listOf("/core.md"),
                titles = mapOf("/core.md" to "核心设定"),
                addedEdges = 1,
                inspectedConversations = listOf("「雨夜对话」（新增 50 轮 · 约 5000 字）"),
                assistantReport = "已整理核心记忆并新增 1 条关系。",
                toolTraceSummary = "- 修改记忆 `/core.md`",
            )
        }

        val scheduler = MemoryConsolidationScheduler(
            scope = backgroundScope,
            worker = worker,
            workshopDreamRunner = { runner },
        )
        val collectJob = backgroundScope.launch {
            scheduler.dreamEvents.collect { events += it }
        }
        runCurrent()

        // 触发第 1 次做梦并停在门控处
        scheduler.onTurnFinished(Conversation.ofId(id = convId, assistantId = Uuid.random()))
        runCurrent()
        assertEquals(1, runCount)
        assertTrue(scheduler.isRunning("mem-live-chat"))

        // 做梦期间前台连续聊完 3 轮：只静默记录，绝不重复拉起或抛出错误
        currentTurns = 51
        scheduler.onTurnFinished(Conversation.ofId(id = convId, assistantId = Uuid.random()))
        currentTurns = 52
        scheduler.onTurnFinished(Conversation.ofId(id = convId, assistantId = Uuid.random()))
        currentTurns = 53
        scheduler.onTurnFinished(Conversation.ofId(id = convId, assistantId = Uuid.random()))
        runCurrent()
        assertEquals(1, runCount)
        assertEquals(53, scheduler.statusOf("mem-live-chat").first().pendingTurns)
        assertNull(scheduler.statusOf("mem-live-chat").first().lastRun?.error)

        // 放行做梦结束：白盒详情透传进 run，且做梦期间新聊的 3 轮被完整保留
        dreamGate.complete(Unit)
        runCurrent()
        collectJob.cancel()

        val status = scheduler.statusOf("mem-live-chat").first()
        assertFalse(status.running)
        assertEquals(3, status.pendingTurns)
        val finishedRun = status.lastRun!!
        assertNull(finishedRun.error)
        assertEquals(listOf("/core.md"), finishedRun.changedPaths)
        assertEquals(1, finishedRun.addedEdges)
        assertEquals(listOf("「雨夜对话」（新增 50 轮 · 约 5000 字）"), finishedRun.inspectedConversations)
        assertEquals("已整理核心记忆并新增 1 条关系。", finishedRun.assistantReport)
        assertEquals("- 修改记忆 `/core.md`", finishedRun.toolTraceSummary)
        assertEquals(2, events.size)
    }

    @Test
    fun `manual organize routes through whitebox workshop runner and preserves report details`() = runTest {
        val dreamConvId = Uuid.random()
        var sawManual = false
        var silentConsolidateCalled = false
        val events = mutableListOf<MemoryDreamEvent>()

        val worker = object : MemoryConsolidationWorker {
            override suspend fun pendingOf(conversation: Conversation): PendingMemoryConversation? = null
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

        val runner = WorkshopDreamRunner { _, _, _, _, _, manual, onThreadReady, _ ->
            sawManual = manual
            onThreadReady(dreamConvId, "ws-default")
            WorkshopDreamRunResult(
                conversationId = dreamConvId,
                workspaceId = "ws-default",
                fullReview = true,
                changedPaths = listOf("/state.md"),
                assistantReport = "完成全库去重核查。",
            )
        }

        val scheduler = MemoryConsolidationScheduler(
            scope = backgroundScope,
            worker = worker,
            workshopDreamRunner = { runner },
        )
        val collectJob = backgroundScope.launch {
            scheduler.dreamEvents.collect { events += it }
        }
        runCurrent()

        scheduler.organize("mem-manual-whitebox")
        runCurrent()
        collectJob.cancel()

        assertTrue(sawManual)
        assertFalse(silentConsolidateCalled)
        val finished = events.filterIsInstance<MemoryDreamEvent.Finished>().single()
        assertFalse(finished.automatic)
        assertTrue(finished.run.viaWorkshop)
        assertTrue(finished.run.fullReview)
        assertEquals("完成全库去重核查。", finished.run.assistantReport)
    }

    @Test
    fun `whitebox summary markdown and tool trace stay human readable without uuids or floor numbers`() {
        val trigger = buildWorkshopDreamTriggerSummary(
            assistantName = "温既白",
            manual = false,
            inspectedConversations = listOf("「雨夜重逢」（新增 12 轮 · 约 6400 字）"),
            pendingTurns = 12,
            pendingChars = 6400,
        )
        assertTrue(trigger.contains("自动做梦整理"))
        assertTrue(trigger.contains("「雨夜重逢」"))
        assertFalse(trigger.contains("#"))

        val trace = formatToolTraceSummary(
            listOf(
                UIMessagePart.Tool(
                    toolCallId = "1",
                    toolName = MemoryToolNames.STR_REPLACE,
                    input = """{"path":"/core.md"}""",
                    output = listOf(UIMessagePart.Text("""{"path":"/core.md","version":"v2"}""")),
                ),
                UIMessagePart.Tool(
                    toolCallId = "2",
                    toolName = MemoryGraphToolNames.UPSERT_RELATIONS,
                    input = """{}""",
                    output = listOf(UIMessagePart.Text("""{"nodes_created":1,"edges_created":2,"edges_superseded":1}""")),
                ),
            )
        )
        assertEquals(
            """
                - 修改记忆 `/core.md`
                - 更新关系图谱：新增节点 1、新增关系 2、归档旧关系 1
            """.trimIndent(),
            trace,
        )

        val run = MemoryConsolidationRun(
            memoryId = "mem-1",
            finishedAt = 1L,
            fullReview = false,
            changedPaths = listOf("/core.md"),
            titles = mapOf("/core.md" to "核心设定"),
            addedNodes = 1,
            addedEdges = 2,
            supersededEdges = 1,
            assistantReport = "修正了旧约定并补全角色称呼变化。",
            toolTraceSummary = trace,
        )
        val markdown = buildWorkshopDreamReportMarkdown(run)
        assertTrue(markdown.contains("本次变更概览"))
        assertTrue(markdown.contains("核心设定"))
        assertTrue(markdown.contains("执行明细"))
        assertTrue(markdown.contains("修正了旧约定并补全角色称呼变化。"))
        assertTrue(markdown.contains("直接在这条对话里回复我即可"))
        assertFalse(markdown.contains("已自动留存整理前快照"))

        val withSnapshot = run.copy(rollbackSnapshotId = "1766215000_ab12cd34")
        val markdownWithSnapshot = buildWorkshopDreamReportMarkdown(withSnapshot)
        assertTrue(
            markdownWithSnapshot.contains(
                "已自动留存整理前快照（ID: 1766215000_ab12cd34），不满意可在角色记忆页一键撤销，或直接在这里回复我微调。"
            )
        )
    }

    @Test
    fun `rollbackSnapshotId propagates from workshop runner result and merges via plus preserving latest non-null`() = runTest {
        val dreamConvId = Uuid.random()
        val expectedSnapshotId = "1766215123_deadbeef"
        val events = mutableListOf<MemoryDreamEvent>()

        val worker = object : MemoryConsolidationWorker {
            override suspend fun pendingOf(conversation: Conversation): PendingMemoryConversation? = null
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
            WorkshopDreamRunResult(
                conversationId = dreamConvId,
                workspaceId = "ws-default",
                fullReview = true,
                changedPaths = listOf("/core.md"),
                rollbackSnapshotId = expectedSnapshotId,
            )
        }

        val scheduler = MemoryConsolidationScheduler(
            scope = backgroundScope,
            worker = worker,
            workshopDreamRunner = { runner },
        )
        val collectJob = backgroundScope.launch {
            scheduler.dreamEvents.collect { events += it }
        }
        runCurrent()

        scheduler.organize("mem-rollback")
        runCurrent()
        collectJob.cancel()

        val finished = events.filterIsInstance<MemoryDreamEvent.Finished>().single()
        assertEquals(expectedSnapshotId, finished.run.rollbackSnapshotId)
        val afterDreamStatus = scheduler.statusOf("mem-rollback").first()
        assertEquals(expectedSnapshotId, afterDreamStatus.lastRun?.rollbackSnapshotId)
        assertEquals(expectedSnapshotId, afterDreamStatus.lastDreamSnapshotId)

        // 撤销快照后必须清空 lastDreamSnapshotId 与 lastRun.rollbackSnapshotId，避免记忆页残留过期按钮
        scheduler.clearLastDreamSnapshot("mem-rollback", expectedSnapshotId)
        val afterClearStatus = scheduler.statusOf("mem-rollback").first()
        assertNull(afterClearStatus.lastDreamSnapshotId)
        assertNull(afterClearStatus.lastRun?.rollbackSnapshotId)

        val first = MemoryConsolidationRun(
            memoryId = "mem-rollback",
            finishedAt = 1L,
            fullReview = false,
            rollbackSnapshotId = "snap-1",
        )
        val secondWithoutSnapshot = MemoryConsolidationRun(
            memoryId = "mem-rollback",
            finishedAt = 2L,
            fullReview = false,
            rollbackSnapshotId = null,
        )
        val thirdWithSnapshot = MemoryConsolidationRun(
            memoryId = "mem-rollback",
            finishedAt = 3L,
            fullReview = false,
            rollbackSnapshotId = "snap-3",
        )
        assertEquals("snap-1", (first + secondWithoutSnapshot).rollbackSnapshotId)
        assertEquals("snap-3", (first + thirdWithSnapshot).rollbackSnapshotId)
    }

    @Test
    fun `noop dream run without snapshotId preserves previous lastDreamSnapshotId`() = runTest {
        val dreamConvId = Uuid.random()
        var currentSnapshotId: String? = "snap-before-noop"

        val worker = object : MemoryConsolidationWorker {
            override suspend fun pendingOf(conversation: Conversation): PendingMemoryConversation? = null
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
            WorkshopDreamRunResult(
                conversationId = dreamConvId,
                workspaceId = "ws-default",
                fullReview = true,
                rollbackSnapshotId = currentSnapshotId,
            )
        }

        val scheduler = MemoryConsolidationScheduler(
            scope = backgroundScope,
            worker = worker,
            workshopDreamRunner = { runner },
        )

        scheduler.organize("mem-keep-snap")
        runCurrent()
        assertEquals("snap-before-noop", scheduler.statusOf("mem-keep-snap").first().lastDreamSnapshotId)

        currentSnapshotId = null
        scheduler.organize("mem-keep-snap")
        runCurrent()
        assertEquals("snap-before-noop", scheduler.statusOf("mem-keep-snap").first().lastDreamSnapshotId)
    }

    @Test
    fun `cursorForLastPendingTurns rewinds to exact completed turns and skips unfinished tail`() {
        val zone = TimeZone.UTC
        fun at(minute: Int) = LocalDateTime(2026, 12, 26, 10, minute)
        fun userMsg(minute: Int, text: String) =
            UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text(text)), createdAt = at(minute))
        fun assistantMsg(minute: Int, text: String) =
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text(text)), createdAt = at(minute))

        val messages = buildList {
            for (i in 0 until 10) {
                add(userMsg(i * 2, "u$i"))
                add(assistantMsg(i * 2 + 1, "a$i"))
            }
            // 未完成尾轮：必须被跳过，不能计入已完成的 3 轮内
            add(userMsg(30, "u-pending"))
        }

        val cursor3 = cursorForLastPendingTurns(messages, targetTurns = 3, timeZone = zone)
        assertNotNull(cursor3)
        val pending3 = pendingMemoryTurns(
            messages = messages,
            updatedAt = at(31).toInstant(zone).toEpochMilliseconds(),
            consolidatedAt = cursor3!!,
            timeZone = zone,
            maxTurns = Int.MAX_VALUE,
        )
        assertEquals(3, pending3.totalTurns)
        assertEquals(listOf("u7", "u8", "u9"), pending3.turns.map { it.userMessage.toText() })

        // 目标轮数超过已有轮数时，全部已完成文字轮次都会回到待整理池
        val cursorAll = cursorForLastPendingTurns(messages, targetTurns = 50, timeZone = zone)
        assertNotNull(cursorAll)
        val pendingAll = pendingMemoryTurns(
            messages = messages,
            updatedAt = at(31).toInstant(zone).toEpochMilliseconds(),
            consolidatedAt = cursorAll!!,
            timeZone = zone,
            maxTurns = Int.MAX_VALUE,
        )
        assertEquals(10, pendingAll.totalTurns)
    }

    @Test
    fun `scheduler resetPendingTurns clears to zero clears stale error and reloads target turns`() = runTest {
        val convId = Uuid.random()
        var dbPending = 100
        val worker = object : MemoryConsolidationWorker {
            override suspend fun pendingOf(conversation: Conversation) = PendingMemoryConversation(
                conversationId = conversation.id,
                memoryId = "mem-reset",
                turns = dbPending,
                automatic = false,
                displayName = "角色R",
            )

            override suspend fun memoryIdsWithUpdates(): List<String> = emptyList()
            override suspend fun findPending(memoryId: String): List<PendingMemoryConversation> =
                if (dbPending > 0) {
                    listOf(
                        PendingMemoryConversation(
                            conversationId = convId,
                            memoryId = memoryId,
                            turns = dbPending,
                            automatic = false,
                            displayName = "角色R",
                        )
                    )
                } else {
                    emptyList()
                }

            override suspend fun markConsolidated(conversation: Conversation) = Unit
            override suspend fun resetPendingTurns(
                memoryId: String,
                targetTurns: Int,
                knownConversationIds: Set<Uuid>,
            ): PendingResetResult {
                dbPending = targetTurns
                return PendingResetResult(
                    targetTurns = targetTurns,
                    targetConversationTitle = if (targetTurns > 0) "主线对话" else null,
                    actualPendingTurns = targetTurns,
                )
            }

            override suspend fun consolidate(
                memoryId: String,
                conversationIds: Set<Uuid>,
                fullReview: Boolean,
            ): MemoryConsolidationRun? = null
        }

        val scheduler = MemoryConsolidationScheduler(scope = backgroundScope, worker = worker)
        scheduler.onTurnFinished(Conversation.ofId(id = convId, assistantId = Uuid.random()))
        runCurrent()
        assertEquals(100, scheduler.statusOf("mem-reset").first().pendingTurns)

        val zeroRes = scheduler.resetPendingTurns("mem-reset", 0)
        assertEquals(0, zeroRes?.actualPendingTurns)
        assertEquals(0, scheduler.statusOf("mem-reset").first().pendingTurns)

        val rewindRes = scheduler.resetPendingTurns("mem-reset", 20)
        assertEquals(20, rewindRes?.actualPendingTurns)
        assertEquals(20, scheduler.statusOf("mem-reset").first().pendingTurns)
    }
}
