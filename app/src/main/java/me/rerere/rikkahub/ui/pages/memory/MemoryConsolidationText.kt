package me.rerere.rikkahub.ui.pages.memory

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.MemoryConsolidationRun
import me.rerere.rikkahub.data.model.memoryTitleOf

/** 一句话说明一次整理的结果（含 Markdown 文件与时序关系图谱变更） */
@Composable
internal fun MemoryConsolidationRun.resultText(): String = when {
    error != null -> stringResource(R.string.assistant_page_memory_dream_failed, error)
    viaWorkshop -> stringResource(R.string.assistant_page_memory_dream_workshop_done)
    !hasChanges -> stringResource(R.string.assistant_page_memory_dream_no_changes)
    else -> {
        val fileSummary = (changedPaths.map { titles[it] ?: memoryFileTitle(it) } +
            deletedPaths.map { stringResource(R.string.assistant_page_memory_dream_removed, memoryFileTitle(it)) })
            .joinToString(", ")
        val graphSummary = if (hasGraphChanges) {
            stringResource(R.string.assistant_page_memory_dream_graph_delta, addedNodes, addedEdges, supersededEdges)
        } else {
            ""
        }
        when {
            fileSummary.isNotEmpty() && graphSummary.isNotEmpty() ->
                "${stringResource(R.string.assistant_page_memory_dream_updated, fileSummary)} · $graphSummary"
            fileSummary.isNotEmpty() ->
                stringResource(R.string.assistant_page_memory_dream_updated, fileSummary)
            else -> graphSummary
        }
    }
}

// 删掉的文件读不到标题，从文件名推
private fun memoryFileTitle(path: String): String = memoryTitleOf(path.substringAfterLast('/').removeSuffix(".md"))
