package me.rerere.rikkahub.ui.pages.assistant.detail

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.ChartScatter
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.GitFork
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Refresh03
import me.rerere.hugeicons.stroke.Search01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.GraphSyncRun
import me.rerere.rikkahub.data.ai.GraphSyncStatus
import me.rerere.rikkahub.data.model.GraphNodeType
import me.rerere.rikkahub.data.model.MemoryGraphEdge
import me.rerere.rikkahub.data.model.MemoryGraphNode
import me.rerere.rikkahub.data.model.MemoryGraphSnapshot
import me.rerere.rikkahub.ui.components.ai.ExtensionEmptyState
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.ui.components.RikkaConfirmDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val MAX_CANVAS_NODES = 40

@Composable
fun MemoryGraphTab(
    snapshot: MemoryGraphSnapshot,
    enableMemory: Boolean,
    graphSync: GraphSyncStatus?,
    onSyncGraph: () -> Unit,
    onUndoGraphSync: () -> Unit,
    showAddRelationDialog: Boolean,
    onDismissAddRelationDialog: () -> Unit,
    onOpenAddRelationDialog: () -> Unit,
    onUpsertRelation: (
        fromName: String,
        toName: String,
        relation: String,
        fromType: GraphNodeType,
        toType: GraphNodeType,
        excerpt: String,
        replaceRelations: List<String>,
    ) -> Unit,
    onUpdateNode: (
        nodeId: String,
        name: String,
        type: GraphNodeType,
        aliases: List<String>,
        summary: String,
    ) -> Unit,
    onUpdateEdge: (
        edgeId: String,
        relation: String,
        excerpt: String,
    ) -> Unit,
    onSupersedeEdge: (edgeId: String) -> Unit,
    onRestoreEdge: (edgeId: String) -> Unit,
    onDeleteEdge: (edgeId: String) -> Unit,
    onDeleteNode: (nodeId: String) -> Unit,
    onMergeNodes: (sourceNodeId: String, targetNodeId: String) -> Unit = { _, _ -> },
    onOpenSettings: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf<GraphNodeType?>(null) }
    var selectedNodeId by remember { mutableStateOf<String?>(null) }
    var showHistoricalSection by remember { mutableStateOf(true) }
    var pendingDeleteNode by remember { mutableStateOf<MemoryGraphNode?>(null) }
    var pendingDeleteEdge by remember { mutableStateOf<MemoryGraphEdge?>(null) }
    var editingNode by remember { mutableStateOf<MemoryGraphNode?>(null) }
    var mergingNode by remember { mutableStateOf<MemoryGraphNode?>(null) }
    var editingEdge by remember { mutableStateOf<MemoryGraphEdge?>(null) }
    var prefillFromNode by remember { mutableStateOf<MemoryGraphNode?>(null) }

    val filteredNodes = remember(snapshot, searchQuery, selectedType) {
        val base = if (searchQuery.isBlank() && selectedType == null) {
            snapshot.nodes
        } else {
            snapshot.matchNodes(searchQuery, selectedType)
        }
        val degreeMap = mutableMapOf<String, Int>()
        snapshot.currentEdges().forEach { edge ->
            degreeMap[edge.fromId] = (degreeMap[edge.fromId] ?: 0) + 1
            degreeMap[edge.toId] = (degreeMap[edge.toId] ?: 0) + 1
        }
        base.sortedWith(
            compareByDescending<MemoryGraphNode> { degreeMap[it.id] ?: 0 }
                .thenByDescending { it.updatedAt }
        )
    }

    val selectedNode = remember(snapshot, selectedNodeId) {
        selectedNodeId?.let { snapshot.nodeMap[it] }
    }

    if (showAddRelationDialog || prefillFromNode != null) {
        AddGraphRelationDialog(
            initialFromName = prefillFromNode?.name.orEmpty(),
            initialFromType = prefillFromNode?.type ?: GraphNodeType.CHARACTER,
            onDismiss = {
                prefillFromNode = null
                onDismissAddRelationDialog()
            },
            onConfirm = { fromName, toName, relation, fromType, toType, excerpt, replaceRelations ->
                onUpsertRelation(
                    fromName,
                    toName,
                    relation,
                    fromType,
                    toType,
                    excerpt,
                    replaceRelations,
                )
                prefillFromNode = null
                onDismissAddRelationDialog()
            },
        )
    }

    editingNode?.let { targetNode ->
        EditGraphNodeDialog(
            node = targetNode,
            onDismiss = { editingNode = null },
            onConfirm = { name, type, aliases, summary ->
                onUpdateNode(targetNode.id, name, type, aliases, summary)
                editingNode = null
            },
        )
    }

    editingEdge?.let { targetEdge ->
        EditGraphEdgeDialog(
            edge = targetEdge,
            snapshot = snapshot,
            onDismiss = { editingEdge = null },
            onConfirm = { relation, excerpt ->
                onUpdateEdge(targetEdge.id, relation, excerpt)
                editingEdge = null
            },
        )
    }

    if (snapshot.nodes.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (graphSync != null) {
                GraphSyncSection(
                    status = graphSync,
                    onSync = onSyncGraph,
                    onUndo = onUndoGraphSync,
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                ExtensionEmptyState(
                    message = stringResource(R.string.assistant_page_graph_empty),
                    description = stringResource(
                        if (enableMemory) {
                            R.string.assistant_page_graph_empty_hint
                        } else {
                            R.string.assistant_page_memory_empty_disabled_hint
                        }
                    ),
                    buttonText = stringResource(
                        if (enableMemory) {
                            R.string.assistant_page_graph_add_relation
                        } else {
                            R.string.settings
                        }
                    ),
                    onAction = if (enableMemory) onOpenAddRelationDialog else onOpenSettings,
                    icon = HugeIcons.ChartScatter,
                )
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (graphSync != null) {
            GraphSyncSection(
                status = graphSync,
                onSync = onSyncGraph,
                onUndo = onUndoGraphSync,
            )
        }

        // 顶部统计胶囊
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
            ) {
                Text(
                    text = stringResource(
                        R.string.assistant_page_graph_stats,
                        snapshot.nodes.size,
                        snapshot.currentEdges().size,
                        snapshot.historicalEdges().size,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        // 交互式星系网络画布（仅展示当前生效关系边，点击节点聚焦时间线）
        val canvasNodes = remember(filteredNodes) { filteredNodes.take(MAX_CANVAS_NODES) }
        val canvasNodeIds = remember(canvasNodes) { canvasNodes.map { it.id }.toSet() }
        val canvasEdges = remember(snapshot, canvasNodeIds) {
            snapshot.currentEdges().filter { it.fromId in canvasNodeIds && it.toId in canvasNodeIds }
        }
        GraphNetworkCanvasCard(
            nodes = canvasNodes,
            edges = canvasEdges,
            selectedNodeId = selectedNodeId,
            onSelectNode = { nodeId ->
                selectedNodeId = if (selectedNodeId == nodeId) null else nodeId
            },
        )

        // 搜索框与实体类型过滤栏
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            leadingIcon = { Icon(HugeIcons.Search01, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(HugeIcons.Cancel01, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            } else null,
            placeholder = { Text(stringResource(R.string.assistant_page_graph_search_hint)) },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = selectedType == null,
                onClick = { selectedType = null },
                label = { Text(stringResource(R.string.assistant_page_graph_type_all)) },
            )
            GraphNodeType.entries.forEach { type ->
                val count = snapshot.nodes.count { it.type == type }
                if (count > 0) {
                    val chipColor = nodeTypeColor(type)
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { selectedType = if (selectedType == type) null else type },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(chipColor),
                            )
                        },
                        label = { Text("${nodeTypeLabel(type)} ($count)") },
                    )
                }
            }
        }

        // 选中实体详情与“当前关系 vs 历史时间线”面板
        if (selectedNode != null) {
            SelectedNodeTimelineCard(
                node = selectedNode,
                snapshot = snapshot,
                showHistorical = showHistoricalSection,
                onToggleHistorical = { showHistoricalSection = !showHistoricalSection },
                onAddRelationFromNode = { prefillFromNode = selectedNode },
                onEditNode = { editingNode = selectedNode },
                onMergeNode = if (snapshot.nodes.size >= 2) {
                    { mergingNode = selectedNode }
                } else {
                    null
                },
                onEditEdge = { editingEdge = it },
                onSupersedeEdge = onSupersedeEdge,
                onRestoreEdge = onRestoreEdge,
                onDeleteEdge = { pendingDeleteEdge = it },
                onDeleteNode = { pendingDeleteNode = selectedNode },
                onSelectRelatedNode = { selectedNodeId = it },
            )
        }

        mergingNode?.let { source ->
            val candidates = remember(snapshot.nodes, source.id) {
                snapshot.nodes.filter { it.id != source.id }
            }
            if (candidates.isNotEmpty()) {
                MergeGraphNodeDialog(
                    sourceNode = source,
                    candidates = candidates,
                    onDismiss = { mergingNode = null },
                    onConfirm = { target ->
                        onMergeNodes(source.id, target.id)
                        selectedNodeId = target.id
                        mergingNode = null
                    },
                )
            } else {
                mergingNode = null
            }
        }

        // 实体目录列表
        Text(
            text = stringResource(R.string.assistant_page_graph_entities_title, filteredNodes.size),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp),
        )

        if (filteredNodes.isEmpty()) {
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.assistant_page_graph_no_match),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            CardGroup {
                filteredNodes.forEach { node ->
                    val allEdges = snapshot.edgesOf(node.id, includeHistorical = true)
                    val activeCount = allEdges.count { it.isCurrent }
                    val pastCount = allEdges.size - activeCount
                    val isSelected = node.id == selectedNodeId
                    item(
                        headlineContent = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(nodeTypeColor(node.type))
                                )
                                Text(
                                    text = node.name,
                                    modifier = Modifier.weight(1f, fill = false),
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                GraphNodeTypeBadge(type = node.type)
                            }
                        },
                        supportingContent = {
                            val parts = buildList {
                                if (node.aliases.isNotEmpty()) {
                                    add(node.aliases.joinToString(", "))
                                }
                                if (node.summary.isNotBlank()) {
                                    add(node.summary)
                                }
                                add(
                                    stringResource(
                                        R.string.assistant_page_graph_node_edge_counts,
                                        activeCount,
                                        pastCount,
                                    )
                                )
                            }
                            Text(
                                text = parts.joinToString(" · "),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        onClick = {
                            selectedNodeId = if (selectedNodeId == node.id) null else node.id
                        },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    RikkaConfirmDialog(
        show = pendingDeleteNode != null,
        title = stringResource(R.string.confirm_delete),
        confirmText = stringResource(R.string.confirm),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            pendingDeleteNode?.let {
                onDeleteNode(it.id)
                if (selectedNodeId == it.id) selectedNodeId = null
            }
            pendingDeleteNode = null
        },
        onDismiss = { pendingDeleteNode = null },
        text = {
            Text(
                text = pendingDeleteNode?.let {
                    stringResource(R.string.assistant_page_graph_delete_node_confirm, it.name)
                }.orEmpty(),
            )
        },
    )

    RikkaConfirmDialog(
        show = pendingDeleteEdge != null,
        title = stringResource(R.string.confirm_delete),
        confirmText = stringResource(R.string.confirm),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            pendingDeleteEdge?.let { onDeleteEdge(it.id) }
            pendingDeleteEdge = null
        },
        onDismiss = { pendingDeleteEdge = null },
        text = {
            val edge = pendingDeleteEdge
            val fromName = edge?.let { snapshot.nodeMap[it.fromId]?.name ?: it.fromId }.orEmpty()
            val toName = edge?.let { snapshot.nodeMap[it.toId]?.name ?: it.toId }.orEmpty()
            Text(text = if (edge != null) "$fromName --[${edge.relation}]--> $toName" else "")
        },
    )
}

@Composable
private fun GraphNetworkCanvasCard(
    nodes: List<MemoryGraphNode>,
    edges: List<MemoryGraphEdge>,
    selectedNodeId: String?,
    onSelectNode: (String) -> Unit,
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    val textMeasurer = rememberTextMeasurer()

    val positions = remember(nodes, edges, canvasSize) {
        if (canvasSize.width <= 0 || canvasSize.height <= 0 || nodes.isEmpty()) {
            emptyMap()
        } else {
            computeGraphLayout(
                nodes = nodes,
                edges = edges,
                width = canvasSize.width.toFloat(),
                height = canvasSize.height.toFloat(),
            )
        }
    }

    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
    val surfaceBadgeColor = MaterialTheme.colorScheme.surface
    val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val typeColorMap = remember(isDarkTheme) {
        GraphNodeType.entries.associateWith { resolveNodeTypeColor(it, isDarkTheme) }
    }
    val labelStyle = remember(onSurfaceColor) {
        TextStyle(color = onSurfaceColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
    val edgeLabelStyle = remember(onSurfaceColor) {
        TextStyle(color = onSurfaceColor.copy(alpha = 0.78f), fontSize = 9.sp)
    }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, outlineColor.copy(alpha = 0.6f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
                .background(surfaceColor),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(positions) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            val nextZoom = (zoom * gestureZoom).coerceIn(0.45f, 3.0f)
                            zoom = nextZoom
                            panOffset += pan
                        }
                    }
                    .pointerInput(positions, panOffset, zoom) {
                        detectTapGestures { tapOffset ->
                            if (positions.isEmpty()) return@detectTapGestures
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val worldTap = center + (tapOffset - center - panOffset) / zoom
                            val hitRadius = 46f / zoom
                            val hit = positions.entries.minByOrNull { (_, pos) ->
                                hypot(worldTap.x - pos.x, worldTap.y - pos.y)
                            }?.takeIf { (_, pos) ->
                                hypot(worldTap.x - pos.x, worldTap.y - pos.y) <= hitRadius
                            }
                            if (hit != null) {
                                onSelectNode(hit.key)
                            }
                        }
                    },
            ) {
                val center = Offset(size.width / 2f, size.height / 2f)
                fun toScreen(world: Offset): Offset = center + panOffset + (world - center) * zoom

                data class OccupiedBox(val rect: Rect, val ownerNodeId: String? = null)
                val occupiedRects = mutableListOf<OccupiedBox>()
                val pillBg = surfaceColor.copy(alpha = 0.88f)
                val pillCorner = CornerRadius(6f, 6f)

                fun overlapArea(a: Rect, b: Rect): Float {
                    val ow = (minOf(a.right, b.right) - maxOf(a.left, b.left)).coerceAtLeast(0f)
                    val oh = (minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)).coerceAtLeast(0f)
                    return ow * oh
                }

                fun tryReserveRect(
                    rect: Rect,
                    padding: Float = 2f,
                    ignoreOwnerId: String? = null,
                ): Boolean {
                    val inflated = Rect(
                        left = rect.left - padding,
                        top = rect.top - padding,
                        right = rect.right + padding,
                        bottom = rect.bottom + padding,
                    )
                    val collides = occupiedRects.any { box ->
                        (ignoreOwnerId == null || box.ownerNodeId != ignoreOwnerId) &&
                            box.rect.overlaps(inflated)
                    }
                    if (collides) return false
                    occupiedRects += OccupiedBox(inflated, ownerNodeId = ignoreOwnerId)
                    return true
                }

                // 预先把所有节点圆区域记为禁放区，防止标签压到其他节点圆点本体
                val nodeScreenPos = HashMap<String, Offset>(nodes.size)
                val nodeRadii = HashMap<String, Float>(nodes.size)
                nodes.forEach { node ->
                    val pos = positions[node.id]?.let(::toScreen) ?: return@forEach
                    val isSelected = node.id == selectedNodeId
                    val radius = if (isSelected) (22f * zoom).coerceIn(16f, 32f) else (16f * zoom).coerceIn(11f, 26f)
                    nodeScreenPos[node.id] = pos
                    nodeRadii[node.id] = radius
                    occupiedRects += OccupiedBox(
                        rect = Rect(
                            left = pos.x - radius - 2f,
                            top = pos.y - radius - 2f,
                            right = pos.x + radius + 2f,
                            bottom = pos.y + radius + 2f,
                        ),
                        ownerNodeId = node.id,
                    )
                }

                // 统计同对节点之间的并行边数量，用于法线错开避免重线和叠字
                val pairCounts = HashMap<Pair<String, String>, Int>()
                val pairSeen = HashMap<Pair<String, String>, Int>()
                edges.forEach { edge ->
                    val key = if (edge.fromId <= edge.toId) edge.fromId to edge.toId else edge.toId to edge.fromId
                    pairCounts[key] = (pairCounts[key] ?: 0) + 1
                }

                data class PendingEdgeLabel(
                    val text: String,
                    val anchor: Offset,
                    val normal: Offset,
                    val highlighted: Boolean,
                )
                val pendingEdgeLabels = mutableListOf<PendingEdgeLabel>()

                // 1. 绘制当前生效的关系边与方向箭头（并行边自动法线错开）
                edges.forEach { edge ->
                    val p1 = nodeScreenPos[edge.fromId] ?: return@forEach
                    val p2 = nodeScreenPos[edge.toId] ?: return@forEach
                    val isHighlighted = selectedNodeId == null ||
                        edge.fromId == selectedNodeId ||
                        edge.toId == selectedNodeId
                    val edgeAlpha = if (isHighlighted) 0.72f else 0.14f
                    val edgeColor = if (selectedNodeId != null && isHighlighted) {
                        primaryColor.copy(alpha = edgeAlpha)
                    } else {
                        onSurfaceColor.copy(alpha = edgeAlpha)
                    }

                    val dx = p2.x - p1.x
                    val dy = p2.y - p1.y
                    val dist = hypot(dx, dy)
                    if (dist <= 8f) return@forEach

                    val ux = dx / dist
                    val uy = dy / dist
                    val nx = -uy
                    val ny = ux

                    val pairKey = if (edge.fromId <= edge.toId) edge.fromId to edge.toId else edge.toId to edge.fromId
                    val totalParallel = pairCounts[pairKey] ?: 1
                    val parallelIndex = pairSeen[pairKey] ?: 0
                    pairSeen[pairKey] = parallelIndex + 1
                    val curveOffset = if (totalParallel > 1) {
                        (parallelIndex - (totalParallel - 1) / 2f) * 26f * zoom.coerceIn(0.75f, 1.4f)
                    } else {
                        0f
                    }
                    val mid = Offset((p1.x + p2.x) / 2f, (p1.y + p2.y) / 2f)
                    val control = Offset(mid.x + nx * curveOffset, mid.y + ny * curveOffset)
                    val labelAnchor = Offset(mid.x + nx * (curveOffset * 0.5f), mid.y + ny * (curveOffset * 0.5f))

                    val strokeWidth = if (selectedNodeId != null && isHighlighted) 3f else 2f
                    if (curveOffset == 0f) {
                        drawLine(
                            color = edgeColor,
                            start = p1,
                            end = p2,
                            strokeWidth = strokeWidth,
                        )
                    } else {
                        val curvePath = Path().apply {
                            moveTo(p1.x, p1.y)
                            quadraticTo(control.x, control.y, p2.x, p2.y)
                        }
                        drawPath(
                            path = curvePath,
                            color = edgeColor,
                            style = Stroke(width = strokeWidth),
                        )
                    }

                    if (dist > 36f) {
                        val targetRadius = nodeRadii[edge.toId] ?: 16f
                        val tangentX = if (curveOffset == 0f) ux else {
                            val tx = p2.x - control.x
                            val ty = p2.y - control.y
                            val td = max(1f, hypot(tx, ty))
                            tx / td
                        }
                        val tangentY = if (curveOffset == 0f) uy else {
                            val tx = p2.x - control.x
                            val ty = p2.y - control.y
                            val td = max(1f, hypot(tx, ty))
                            ty / td
                        }
                        val tip = Offset(
                            p2.x - tangentX * (targetRadius + 4f),
                            p2.y - tangentY * (targetRadius + 4f),
                        )
                        val angle = atan2(tangentY, tangentX)
                        val arrowLen = 10f
                        val wing1 = Offset(
                            tip.x - arrowLen * cos(angle - 0.45f),
                            tip.y - arrowLen * sin(angle - 0.45f),
                        )
                        val wing2 = Offset(
                            tip.x - arrowLen * cos(angle + 0.45f),
                            tip.y - arrowLen * sin(angle + 0.45f),
                        )
                        val arrowPath = Path().apply {
                            moveTo(tip.x, tip.y)
                            lineTo(wing1.x, wing1.y)
                            lineTo(wing2.x, wing2.y)
                            close()
                        }
                        drawPath(arrowPath, color = edgeColor)

                        val showEdgeLabel = isHighlighted &&
                            dist > 82f &&
                            (selectedNodeId != null || edges.size <= 16)
                        if (showEdgeLabel) {
                            pendingEdgeLabels += PendingEdgeLabel(
                                text = edge.relation.take(10),
                                anchor = labelAnchor,
                                normal = Offset(nx, ny),
                                highlighted = selectedNodeId != null && isHighlighted,
                            )
                        }
                    }
                }

                // 2. 先画全部节点圆点，再按优先级避让绘制节点名称（选中/相连优先）
                val orderedNodes = nodes.sortedByDescending { node ->
                    when {
                        node.id == selectedNodeId -> 2
                        selectedNodeId != null && edges.any {
                            (it.fromId == selectedNodeId && it.toId == node.id) ||
                                (it.toId == selectedNodeId && it.fromId == node.id)
                        } -> 1
                        else -> 0
                    }
                }

                nodes.forEach { node ->
                    val pos = nodeScreenPos[node.id] ?: return@forEach
                    val radius = nodeRadii[node.id] ?: 16f
                    val baseColor = typeColorMap[node.type] ?: primaryColor
                    val isSelected = node.id == selectedNodeId
                    val isConnected = selectedNodeId == null || isSelected || edges.any {
                        (it.fromId == selectedNodeId && it.toId == node.id) ||
                            (it.toId == selectedNodeId && it.fromId == node.id)
                    }
                    val alpha = if (isConnected) 1f else 0.35f

                    if (isSelected) {
                        drawCircle(
                            color = primaryColor.copy(alpha = 0.22f),
                            radius = radius + 9f,
                            center = pos,
                        )
                        drawCircle(
                            color = primaryColor,
                            radius = radius + 3f,
                            center = pos,
                            style = Stroke(width = 3f),
                        )
                    }
                    drawCircle(
                        color = surfaceBadgeColor,
                        radius = radius,
                        center = pos,
                    )
                    drawCircle(
                        color = baseColor.copy(alpha = alpha),
                        radius = radius - 2f,
                        center = pos,
                    )
                }

                orderedNodes.forEach { node ->
                    val pos = nodeScreenPos[node.id] ?: return@forEach
                    val radius = nodeRadii[node.id] ?: 16f
                    val isSelected = node.id == selectedNodeId
                    val isConnected = selectedNodeId == null || isSelected || edges.any {
                        (it.fromId == selectedNodeId && it.toId == node.id) ||
                            (it.toId == selectedNodeId && it.fromId == node.id)
                    }
                    val alpha = if (isConnected) 1f else 0.38f
                    val measured = textMeasurer.measure(
                        text = node.name.take(10),
                        style = labelStyle.copy(
                            color = onSurfaceColor.copy(alpha = alpha),
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                    val tw = measured.size.width.toFloat()
                    val th = measured.size.height.toFloat()
                    val padH = 5f
                    val padV = 2f

                    // 下 -> 上 -> 右 -> 左依次寻找不与其他节点/文字重叠的落位（跳过自身圆点禁放区）
                    val candidateTopLefts = listOf(
                        Offset(pos.x - tw / 2f, pos.y + radius + 8f),
                        Offset(pos.x - tw / 2f, pos.y - radius - th - 8f),
                        Offset(pos.x + radius + 8f, pos.y - th / 2f),
                        Offset(pos.x - radius - tw - 8f, pos.y - th / 2f),
                    )
                    var chosen: Offset? = null
                    for (cand in candidateTopLefts) {
                        val rect = Rect(
                            left = cand.x - padH,
                            top = cand.y - padV,
                            right = cand.x + tw + padH,
                            bottom = cand.y + th + padV,
                        )
                        if (tryReserveRect(rect, padding = 2f, ignoreOwnerId = node.id)) {
                            chosen = cand
                            break
                        }
                    }
                    // 节点称呼必须可见：即使局部非常拥挤，也选与其他元素重叠面积最小的方向落位，并登记供边标签避让
                    val finalPos = chosen ?: candidateTopLefts.minBy { cand ->
                        val rect = Rect(
                            left = cand.x - padH,
                            top = cand.y - padV,
                            right = cand.x + tw + padH,
                            bottom = cand.y + th + padV,
                        )
                        occupiedRects.sumOf { box ->
                            if (box.ownerNodeId == node.id) 0.0 else overlapArea(box.rect, rect).toDouble()
                        }
                    }.also { fallback ->
                        occupiedRects += OccupiedBox(
                            rect = Rect(
                                left = fallback.x - padH - 2f,
                                top = fallback.y - padV - 2f,
                                right = fallback.x + tw + padH + 2f,
                                bottom = fallback.y + th + padV + 2f,
                            ),
                            ownerNodeId = node.id,
                        )
                    }
                    drawRoundRect(
                        color = pillBg,
                        topLeft = Offset(finalPos.x - padH, finalPos.y - padV),
                        size = Size(tw + padH * 2f, th + padV * 2f),
                        cornerRadius = pillCorner,
                    )
                    drawText(
                        textLayoutResult = measured,
                        topLeft = finalPos,
                    )
                }

                // 3. 避让绘制关系边标签（绝不压盖节点名或其他边标签）
                pendingEdgeLabels.forEach { label ->
                    val measured = textMeasurer.measure(
                        text = label.text,
                        style = edgeLabelStyle.copy(
                            color = if (label.highlighted) primaryColor else onSurfaceColor.copy(alpha = 0.78f),
                        ),
                        maxLines = 1,
                    )
                    val tw = measured.size.width.toFloat()
                    val th = measured.size.height.toFloat()
                    val padH = 4f
                    val padV = 1.5f
                    val shifts = listOf(0f, 14f, -14f, 26f, -26f)
                    for (shift in shifts) {
                        val cxLabel = label.anchor.x + label.normal.x * shift
                        val cyLabel = label.anchor.y + label.normal.y * shift
                        val tl = Offset(cxLabel - tw / 2f, cyLabel - th / 2f)
                        val rect = Rect(
                            left = tl.x - padH,
                            top = tl.y - padV,
                            right = tl.x + tw + padH,
                            bottom = tl.y + th + padV,
                        )
                        if (tryReserveRect(rect, padding = 2f)) {
                            drawRoundRect(
                                color = pillBg,
                                topLeft = Offset(tl.x - padH, tl.y - padV),
                                size = Size(tw + padH * 2f, th + padV * 2f),
                                cornerRadius = pillCorner,
                            )
                            drawText(
                                textLayoutResult = measured,
                                topLeft = tl,
                            )
                            break
                        }
                    }
                }
            }

            // 角落重置视角按钮与提示
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (zoom != 1f || panOffset != Offset.Zero) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    ) {
                        IconButton(
                            onClick = {
                                zoom = 1f
                                panOffset = Offset.Zero
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = HugeIcons.Refresh03,
                                contentDescription = stringResource(R.string.assistant_page_graph_reset_view),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedNodeTimelineCard(
    node: MemoryGraphNode,
    snapshot: MemoryGraphSnapshot,
    showHistorical: Boolean,
    onToggleHistorical: () -> Unit,
    onAddRelationFromNode: () -> Unit,
    onEditNode: () -> Unit,
    onMergeNode: (() -> Unit)? = null,
    onEditEdge: (MemoryGraphEdge) -> Unit,
    onSupersedeEdge: (String) -> Unit,
    onRestoreEdge: (String) -> Unit,
    onDeleteEdge: (MemoryGraphEdge) -> Unit,
    onDeleteNode: () -> Unit,
    onSelectRelatedNode: (String) -> Unit,
) {
    val allEdges = remember(snapshot, node.id) {
        snapshot.edgesOf(node.id, includeHistorical = true)
            .sortedWith(compareByDescending<MemoryGraphEdge> { it.isCurrent }.thenByDescending { it.validFrom })
    }
    val currentEdges = remember(allEdges) { allEdges.filter { it.isCurrent } }
    val pastEdges = remember(allEdges) { allEdges.filter { !it.isCurrent } }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 顶部元信息栏：左侧类型圆点 + 类型标签，右侧操作按钮，避免挤压下方标题与长摘要
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(nodeTypeColor(node.type)),
                    )
                    GraphNodeTypeBadge(type = node.type)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(onClick = onEditNode, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = HugeIcons.PencilEdit01,
                            contentDescription = stringResource(R.string.assistant_page_graph_edit_node),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (onMergeNode != null) {
                        IconButton(onClick = onMergeNode, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = HugeIcons.GitFork,
                                contentDescription = stringResource(R.string.assistant_page_graph_merge_node),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    IconButton(onClick = onAddRelationFromNode, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = HugeIcons.Add01,
                            contentDescription = stringResource(R.string.assistant_page_graph_add_relation),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(onClick = onDeleteNode, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = HugeIcons.Delete01,
                            contentDescription = stringResource(R.string.delete),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // 实体名称、别名与完整摘要占满 100% 宽度
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (node.aliases.isNotEmpty()) {
                    Text(
                        text = node.aliases.joinToString(" / "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (node.summary.isNotBlank()) {
                    Text(
                        text = node.summary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            HorizontalDivider()

            Text(
                text = stringResource(R.string.assistant_page_graph_current_relations, currentEdges.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            if (currentEdges.isEmpty()) {
                Text(
                    text = stringResource(R.string.assistant_page_graph_no_current_relations),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                currentEdges.forEach { edge ->
                    GraphEdgeRow(
                        edge = edge,
                        focusNodeId = node.id,
                        snapshot = snapshot,
                        onSelectRelatedNode = onSelectRelatedNode,
                        onEdit = { onEditEdge(edge) },
                        onToggleState = { onSupersedeEdge(edge.id) },
                        onDelete = { onDeleteEdge(edge) },
                    )
                }
            }

            if (pastEdges.isNotEmpty()) {
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onToggleHistorical() }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = HugeIcons.Clock01,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.assistant_page_graph_historical_timeline, pastEdges.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = if (showHistorical) HugeIcons.ArrowDown01 else HugeIcons.ArrowRight01,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                AnimatedVisibility(visible = showHistorical) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pastEdges.forEach { edge ->
                            GraphEdgeRow(
                                edge = edge,
                                focusNodeId = node.id,
                                snapshot = snapshot,
                                onSelectRelatedNode = onSelectRelatedNode,
                                onEdit = { onEditEdge(edge) },
                                onToggleState = { onRestoreEdge(edge.id) },
                                onDelete = { onDeleteEdge(edge) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GraphEdgeRow(
    edge: MemoryGraphEdge,
    focusNodeId: String,
    snapshot: MemoryGraphSnapshot,
    onSelectRelatedNode: (String) -> Unit,
    onEdit: () -> Unit,
    onToggleState: () -> Unit,
    onDelete: () -> Unit,
) {
    val fromNode = snapshot.nodeMap[edge.fromId]
    val toNode = snapshot.nodeMap[edge.toId]
    val otherNodeId = if (edge.fromId == focusNodeId) edge.toId else edge.fromId
    val timeRange = remember(edge.validFrom, edge.validTo, edge.isCurrent) {
        val fromText = formatGraphDate(edge.validFrom)
        if (edge.isCurrent) {
            fromText
        } else {
            val toText = edge.validTo?.let(::formatGraphDate) ?: "?"
            "$fromText -> $toText"
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (edge.isCurrent) {
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onSelectRelatedNode(otherNodeId) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "${fromNode?.name ?: edge.fromId}  --[${edge.relation}]-->  ${toNode?.name ?: edge.toId}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (edge.isCurrent) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (edge.excerpt.isNotBlank()) {
                Text(
                    text = edge.excerpt,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (edge.isCurrent) {
                        stringResource(R.string.assistant_page_graph_valid_since, timeRange)
                    } else {
                        stringResource(R.string.assistant_page_graph_valid_span, timeRange)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    TextButton(
                        onClick = onToggleState,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (edge.isCurrent) {
                                    R.string.assistant_page_graph_mark_past
                                } else {
                                    R.string.assistant_page_graph_restore
                                }
                            ),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = HugeIcons.PencilEdit01,
                            contentDescription = stringResource(R.string.assistant_page_graph_edit_edge),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = HugeIcons.Delete01,
                            contentDescription = stringResource(R.string.delete),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddGraphRelationDialog(
    initialFromName: String,
    initialFromType: GraphNodeType,
    onDismiss: () -> Unit,
    onConfirm: (
        fromName: String,
        toName: String,
        relation: String,
        fromType: GraphNodeType,
        toType: GraphNodeType,
        excerpt: String,
        replaceRelations: List<String>,
    ) -> Unit,
) {
    var fromName by remember(initialFromName) { mutableStateOf(initialFromName) }
    var fromType by remember(initialFromType) { mutableStateOf(initialFromType) }
    var relation by remember { mutableStateOf("") }
    var toName by remember { mutableStateOf("") }
    var toType by remember { mutableStateOf(GraphNodeType.CHARACTER) }
    var excerpt by remember { mutableStateOf("") }
    var replaceOld by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.assistant_page_graph_add_relation)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = fromName,
                    onValueChange = { fromName = it },
                    label = { Text(stringResource(R.string.assistant_page_graph_field_from)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GraphNodeType.entries.forEach { type ->
                        FilterChip(
                            selected = fromType == type,
                            onClick = { fromType = type },
                            label = { Text(nodeTypeLabel(type)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = relation,
                    onValueChange = { relation = it },
                    label = { Text(stringResource(R.string.assistant_page_graph_field_relation)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = toName,
                    onValueChange = { toName = it },
                    label = { Text(stringResource(R.string.assistant_page_graph_field_to)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GraphNodeType.entries.forEach { type ->
                        FilterChip(
                            selected = toType == type,
                            onClick = { toType = type },
                            label = { Text(nodeTypeLabel(type)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = replaceOld,
                    onValueChange = { replaceOld = it },
                    label = { Text(stringResource(R.string.assistant_page_graph_field_replace_old)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = excerpt,
                    onValueChange = { excerpt = it },
                    label = { Text(stringResource(R.string.assistant_page_graph_field_excerpt)) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = fromName.isNotBlank() && relation.isNotBlank() && toName.isNotBlank(),
                onClick = {
                    val replaceList = replaceOld
                        .split(',', '，', ';')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    onConfirm(
                        fromName.trim(),
                        toName.trim(),
                        relation.trim(),
                        fromType,
                        toType,
                        excerpt.trim(),
                        replaceList,
                    )
                },
            ) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditGraphNodeDialog(
    node: MemoryGraphNode,
    onDismiss: () -> Unit,
    onConfirm: (name: String, type: GraphNodeType, aliases: List<String>, summary: String) -> Unit,
) {
    var name by remember(node.id) { mutableStateOf(node.name) }
    var type by remember(node.id) { mutableStateOf(node.type) }
    var aliasesText by remember(node.id) { mutableStateOf(node.aliases.joinToString(", ")) }
    var summary by remember(node.id) { mutableStateOf(node.summary) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.assistant_page_graph_edit_node)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.assistant_page_graph_field_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GraphNodeType.entries.forEach { candidate ->
                        FilterChip(
                            selected = type == candidate,
                            onClick = { type = candidate },
                            label = { Text(nodeTypeLabel(candidate)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = aliasesText,
                    onValueChange = { aliasesText = it },
                    label = { Text(stringResource(R.string.assistant_page_graph_field_aliases)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text(stringResource(R.string.assistant_page_graph_field_summary)) },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    val aliases = aliasesText
                        .split(',', '，', ';', '；', '/')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    onConfirm(name.trim(), type, aliases, summary.trim())
                },
            ) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun EditGraphEdgeDialog(
    edge: MemoryGraphEdge,
    snapshot: MemoryGraphSnapshot,
    onDismiss: () -> Unit,
    onConfirm: (relation: String, excerpt: String) -> Unit,
) {
    var relation by remember(edge.id) { mutableStateOf(edge.relation) }
    var excerpt by remember(edge.id) { mutableStateOf(edge.excerpt) }
    val fromName = snapshot.nodeMap[edge.fromId]?.name ?: edge.fromId
    val toName = snapshot.nodeMap[edge.toId]?.name ?: edge.toId

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.assistant_page_graph_edit_edge)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "$fromName  →  $toName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = relation,
                    onValueChange = { relation = it },
                    label = { Text(stringResource(R.string.assistant_page_graph_field_relation)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = excerpt,
                    onValueChange = { excerpt = it },
                    label = { Text(stringResource(R.string.assistant_page_graph_field_excerpt)) },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = relation.isNotBlank(),
                onClick = { onConfirm(relation.trim(), excerpt.trim()) },
            ) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun nodeTypeLabel(type: GraphNodeType): String = when (type) {
    GraphNodeType.CHARACTER -> stringResource(R.string.assistant_page_graph_type_character)
    GraphNodeType.LOCATION -> stringResource(R.string.assistant_page_graph_type_location)
    GraphNodeType.FACTION -> stringResource(R.string.assistant_page_graph_type_faction)
    GraphNodeType.ITEM -> stringResource(R.string.assistant_page_graph_type_item)
    GraphNodeType.VOW -> stringResource(R.string.assistant_page_graph_type_vow)
    GraphNodeType.EVENT -> stringResource(R.string.assistant_page_graph_type_event)
    GraphNodeType.CONCEPT -> stringResource(R.string.assistant_page_graph_type_concept)
}

@Composable
private fun GraphNodeTypeBadge(
    type: GraphNodeType,
    modifier: Modifier = Modifier,
) {
    val color = nodeTypeColor(type)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.16f),
    ) {
        Text(
            text = nodeTypeLabel(type),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun nodeTypeColor(type: GraphNodeType): Color {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return resolveNodeTypeColor(type, isDark)
}

private fun resolveNodeTypeColor(type: GraphNodeType, isDark: Boolean): Color = if (isDark) {
    when (type) {
        GraphNodeType.CHARACTER -> Color(0xFFB69DF8)
        GraphNodeType.LOCATION -> Color(0xFF5DD39E)
        GraphNodeType.FACTION -> Color(0xFFFF897D)
        GraphNodeType.ITEM -> Color(0xFFFFB74D)
        GraphNodeType.VOW -> Color(0xFFF48FB1)
        GraphNodeType.EVENT -> Color(0xFF64B5F6)
        GraphNodeType.CONCEPT -> Color(0xFFB0BEC5)
    }
} else {
    when (type) {
        GraphNodeType.CHARACTER -> Color(0xFF6750A4)
        GraphNodeType.LOCATION -> Color(0xFF0B8043)
        GraphNodeType.FACTION -> Color(0xFFC5221F)
        GraphNodeType.ITEM -> Color(0xFFD97706)
        GraphNodeType.VOW -> Color(0xFFAD1457)
        GraphNodeType.EVENT -> Color(0xFF0284C7)
        GraphNodeType.CONCEPT -> Color(0xFF5F6368)
    }
}

private fun formatGraphDate(timestamp: Long): String {
    if (timestamp <= 0L) return "-"
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
}

/**
 * 轻量力导向环形布局（零运行时分配，仅在节点/边/尺寸变化时重算）
 */
private fun computeGraphLayout(
    nodes: List<MemoryGraphNode>,
    edges: List<MemoryGraphEdge>,
    width: Float,
    height: Float,
): Map<String, Offset> {
    if (nodes.isEmpty()) return emptyMap()
    val cx = width / 2f
    val cy = height / 2f
    if (nodes.size == 1) return mapOf(nodes.first().id to Offset(cx, cy))

    // 节点多时自动按平方根舒展世界坐标，避免强行挤在有限画布里导致文字重叠
    val spread = max(1f, sqrt(nodes.size / 6f))
    val worldWidth = width * spread
    val worldHeight = height * spread
    val padX = 72f.coerceAtMost(width * 0.22f)
    val padY = 58f.coerceAtMost(height * 0.22f)
    val minX = cx - worldWidth / 2f + padX
    val maxX = cx + worldWidth / 2f - padX
    val minY = cy - worldHeight / 2f + padY
    val maxY = cy + worldHeight / 2f - padY
    val rx = (worldWidth - padX * 2f) * 0.40f
    val ry = (worldHeight - padY * 2f) * 0.40f

    val posX = FloatArray(nodes.size)
    val posY = FloatArray(nodes.size)
    val indexById = HashMap<String, Int>(nodes.size)

    nodes.forEachIndexed { idx, node ->
        indexById[node.id] = idx
        val angle = (2.0 * PI * idx) / nodes.size
        posX[idx] = cx + (cos(angle) * rx).toFloat()
        posY[idx] = cy + (sin(angle) * ry).toFloat()
    }

    val edgePairs = edges.mapNotNull { edge ->
        val a = indexById[edge.fromId] ?: return@mapNotNull null
        val b = indexById[edge.toId] ?: return@mapNotNull null
        if (a != b) a to b else null
    }

    val idealLen = max(140f, min(worldWidth, worldHeight) * 0.34f)
    val minDx = 128f
    val minDy = 84f
    val dispX = FloatArray(nodes.size)
    val dispY = FloatArray(nodes.size)

    repeat(64) { step ->
        dispX.fill(0f)
        dispY.fill(0f)
        val temp = (1f - step / 64f) * 22f + 2f

        for (i in nodes.indices) {
            for (j in i + 1 until nodes.size) {
                val dx = posX[i] - posX[j]
                val dy = posY[i] - posY[j]
                val dist = max(12f, hypot(dx, dy))
                val rep = (idealLen * idealLen) / (dist * 1.15f)
                var fx = (dx / dist) * rep * 0.10f
                var fy = (dy / dist) * rep * 0.10f
                // 节点矩形防重叠强斥力（预留水平名称胶囊宽度）
                val adx = kotlin.math.abs(dx)
                val ady = kotlin.math.abs(dy)
                if (adx < minDx && ady < minDy) {
                    val pushX = (minDx - adx) * 0.45f * if (dx >= 0f) 1f else -1f
                    val pushY = (minDy - ady) * 0.45f * if (dy >= 0f) 1f else -1f
                    fx += pushX
                    fy += pushY
                }
                dispX[i] += fx
                dispY[i] += fy
                dispX[j] -= fx
                dispY[j] -= fy
            }
        }

        for ((a, b) in edgePairs) {
            val dx = posX[a] - posX[b]
            val dy = posY[a] - posY[b]
            val dist = max(12f, hypot(dx, dy))
            val attr = (dist - idealLen) * 0.12f
            val fx = (dx / dist) * attr
            val fy = (dy / dist) * attr
            dispX[a] -= fx
            dispY[a] -= fy
            dispX[b] += fx
            dispY[b] += fy
        }

        for (i in nodes.indices) {
            dispX[i] += (cx - posX[i]) * 0.02f
            dispY[i] += (cy - posY[i]) * 0.02f
            val mag = max(1f, hypot(dispX[i], dispY[i]))
            val clamp = min(mag, temp)
            posX[i] = (posX[i] + (dispX[i] / mag) * clamp).coerceIn(minX, maxX)
            posY[i] = (posY[i] + (dispY[i] / mag) * clamp).coerceIn(minY, maxY)
        }
    }

    return buildMap(nodes.size) {
        nodes.forEachIndexed { idx, node ->
            put(node.id, Offset(posX[idx], posY[idx]))
        }
    }
}

@Composable
private fun MergeGraphNodeDialog(
    sourceNode: MemoryGraphNode,
    candidates: List<MemoryGraphNode>,
    onDismiss: () -> Unit,
    onConfirm: (MemoryGraphNode) -> Unit,
) {
    var selectedTargetId by remember(candidates) { mutableStateOf(candidates.firstOrNull()?.id) }
    val selectedTarget = candidates.firstOrNull { it.id == selectedTargetId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.assistant_page_graph_merge_node_title, sourceNode.name)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.assistant_page_graph_merge_node_desc, sourceNode.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                candidates.forEach { candidate ->
                    val isSelected = candidate.id == selectedTargetId
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { selectedTargetId = candidate.id },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(nodeTypeColor(candidate.type))
                            )
                            Text(
                                text = candidate.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = nodeTypeLabel(candidate.type),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selectedTarget != null,
                onClick = { selectedTarget?.let(onConfirm) },
            ) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

/** 独立关系图谱手动同步卡片：与记忆页「整理记忆」样式一致，但仅读取记忆库/对话、绝不改写记忆文件 */
@Composable
private fun GraphSyncSection(
    status: GraphSyncStatus,
    onSync: () -> Unit,
    onUndo: () -> Unit,
) {
    val lastRun = status.lastRun
    var showUndoConfirm by remember { mutableStateOf(false) }

    CardGroup {
        item(
            headlineContent = { Text(stringResource(R.string.assistant_page_graph_sync_title)) },
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(graphSyncSummary(status))
                    if (!status.running && lastRun?.canUndo == true) {
                        TextButton(
                            onClick = { showUndoConfirm = true },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.assistant_page_graph_sync_undo),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            },
            trailingContent = {
                if (status.running) {
                    ContainedLoadingIndicator(modifier = Modifier.size(32.dp))
                } else {
                    FilledTonalButton(onClick = onSync) {
                        Text(
                            stringResource(
                                if (lastRun?.error != null) {
                                    R.string.assistant_page_memory_dream_retry
                                } else {
                                    R.string.assistant_page_graph_sync_now
                                }
                            )
                        )
                    }
                }
            },
        )
    }

    RikkaConfirmDialog(
        show = showUndoConfirm,
        title = stringResource(R.string.assistant_page_graph_sync_undo),
        confirmText = stringResource(R.string.confirm),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            showUndoConfirm = false
            onUndo()
        },
        onDismiss = { showUndoConfirm = false },
        text = {
            Text(stringResource(R.string.assistant_page_graph_sync_undo_confirm))
        },
    )
}

@Composable
private fun graphSyncSummary(status: GraphSyncStatus): String {
    val lastRun = status.lastRun
    return when {
        status.running -> stringResource(R.string.assistant_page_graph_sync_running)
        lastRun?.error != null -> lastRun.error
        lastRun?.undone == true -> {
            val time = DateUtils.getRelativeTimeSpanString(
                lastRun.finishedAt,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_MONTH,
            ).toString()
            "$time: ${stringResource(R.string.assistant_page_graph_sync_undone)}"
        }
        lastRun != null -> {
            val time = DateUtils.getRelativeTimeSpanString(
                lastRun.finishedAt,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_MONTH,
            ).toString()
            val detail = graphSyncResultText(lastRun)
            val duration = graphDurationTextOf(lastRun.duration)
            "$time: $detail ($duration)"
        }
        else -> stringResource(R.string.assistant_page_graph_sync_hint)
    }
}

@Composable
private fun graphSyncResultText(run: GraphSyncRun): String {
    if (!run.hasChanges) return stringResource(R.string.assistant_page_graph_sync_no_changes)
    return buildList {
        if (run.addedNodes > 0) add(stringResource(R.string.assistant_page_graph_sync_added_nodes, run.addedNodes))
        if (run.addedEdges > 0) add(stringResource(R.string.assistant_page_graph_sync_added_edges, run.addedEdges))
        if (run.supersededEdges > 0) add(stringResource(R.string.assistant_page_graph_sync_superseded_edges, run.supersededEdges))
    }.joinToString(" · ")
}

private fun graphDurationTextOf(duration: Duration): String =
    duration.inWholeSeconds.coerceAtLeast(1).seconds.toString()
