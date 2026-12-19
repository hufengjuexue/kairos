package me.rerere.rikkahub.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class GraphNodeType(val wireName: String) {
    CHARACTER("character"),
    LOCATION("location"),
    FACTION("faction"),
    ITEM("item"),
    VOW("vow"),
    EVENT("event"),
    CONCEPT("concept");

    companion object {
        fun fromWire(raw: String?): GraphNodeType {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return when (normalized) {
                "character", "person", "人物", "角色" -> CHARACTER
                "location", "place", "地点", "场所" -> LOCATION
                "faction", "organization", "org", "势力", "组织" -> FACTION
                "item", "object", "artifact", "物品", "道具" -> ITEM
                "vow", "promise", "secret", "约定", "誓约", "伏笔" -> VOW
                "event", "arc", "plot", "事件", "剧情" -> EVENT
                else -> entries.find { it.wireName == normalized } ?: CONCEPT
            }
        }
    }
}

data class MemoryGraphNode(
    val id: String,
    val assistantId: String,
    val type: GraphNodeType,
    val name: String,
    val nameNormalized: String,
    val aliases: List<String> = emptyList(),
    val summary: String = "",
    val summaryLocked: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

data class MemoryGraphEdge(
    val id: String,
    val assistantId: String,
    val fromId: String,
    val toId: String,
    val relation: String,
    val excerpt: String = "",
    val validFrom: Long = 0L,
    val validTo: Long? = null,
    val isCurrent: Boolean = true,
    val sourceConversationId: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

data class MemoryGraphSnapshot(
    val nodes: List<MemoryGraphNode> = emptyList(),
    val edges: List<MemoryGraphEdge> = emptyList(),
) {
    val nodeMap: Map<String, MemoryGraphNode> by lazy { nodes.associateBy { it.id } }

    private val edgesByNodeId: Map<String, List<MemoryGraphEdge>> by lazy {
        val map = HashMap<String, MutableList<MemoryGraphEdge>>()
        for (edge in edges) {
            map.getOrPut(edge.fromId) { mutableListOf() }.add(edge)
            if (edge.toId != edge.fromId) {
                map.getOrPut(edge.toId) { mutableListOf() }.add(edge)
            }
        }
        map
    }

    private val activeAdj: Map<String, List<MemoryGraphEdge>> by lazy {
        val map = HashMap<String, MutableList<MemoryGraphEdge>>()
        for (edge in edges) {
            if (!edge.isCurrent) continue
            map.getOrPut(edge.fromId) { mutableListOf() }.add(edge)
            if (edge.toId != edge.fromId) {
                map.getOrPut(edge.toId) { mutableListOf() }.add(edge)
            }
        }
        map
    }

    fun currentEdges(): List<MemoryGraphEdge> = edges.filter { it.isCurrent }

    fun historicalEdges(): List<MemoryGraphEdge> = edges.filter { !it.isCurrent }

    fun edgesOf(nodeId: String, includeHistorical: Boolean = true): List<MemoryGraphEdge> =
        if (includeHistorical) {
            edgesByNodeId[nodeId].orEmpty()
        } else {
            activeAdj[nodeId].orEmpty()
        }

    fun matchNodes(query: String, typeFilter: GraphNodeType? = null): List<MemoryGraphNode> {
        val norm = normalizeGraphName(query)
        val filtered = if (typeFilter == null) nodes else nodes.filter { it.type == typeFilter }
        if (norm.isEmpty()) return filtered

        val exact = mutableListOf<MemoryGraphNode>()
        val prefixOrAlias = mutableListOf<MemoryGraphNode>()
        val substring = mutableListOf<MemoryGraphNode>()

        for (node in filtered) {
            val aliasNorms = node.aliases.map(::normalizeGraphName)
            when {
                node.nameNormalized == norm || aliasNorms.any { it == norm } -> exact += node
                node.nameNormalized.startsWith(norm) || aliasNorms.any { it.startsWith(norm) } -> prefixOrAlias += node
                node.nameNormalized.contains(norm) ||
                    aliasNorms.any { it.contains(norm) } ||
                    normalizeGraphName(node.summary).contains(norm) -> substring += node
            }
        }
        return exact + prefixOrAlias + substring
    }

    /**
     * 在当前有效边（isCurrent = true）上进行 BFS 邻域与多跳路径探索，返回最短连通路径。
     */
    fun findNetworkPaths(
        anchorIds: Set<String>,
        maxDepth: Int = 3,
        limit: Int = 12,
    ): List<List<MemoryGraphEdge>> {
        if (anchorIds.isEmpty()) return emptyList()
        if (activeAdj.isEmpty()) return emptyList()

        val paths = mutableListOf<List<MemoryGraphEdge>>()
        val seenEdgeSeq = HashSet<String>()
        val queue = ArrayDeque<Pair<String, List<MemoryGraphEdge>>>()
        val visitedPerAnchor = HashMap<String, Int>()

        for (startId in anchorIds.take(4)) {
            queue.addLast(startId to emptyList())
            visitedPerAnchor[startId] = 0
        }

        while (queue.isNotEmpty() && paths.size < limit) {
            val (current, path) = queue.removeFirst()
            if (path.isNotEmpty()) {
                val sig = path.joinToString("->") { it.id }
                if (seenEdgeSeq.add(sig)) {
                    paths += path
                    if (paths.size >= limit) break
                }
            }
            if (path.size >= maxDepth) continue
            for (edge in activeAdj[current].orEmpty()) {
                if (path.any { it.id == edge.id }) continue
                val nextId = if (edge.fromId == current) edge.toId else edge.fromId
                val nextDepth = path.size + 1
                val prevBest = visitedPerAnchor[nextId]
                if (prevBest == null || nextDepth <= prevBest + 1) {
                    if (prevBest == null || nextDepth < prevBest) {
                        visitedPerAnchor[nextId] = nextDepth
                    }
                    queue.addLast(nextId to (path + edge))
                }
            }
        }
        return paths
    }

    companion object {
        private val PAIRED_WRAPPERS: List<Pair<Char, Char>> = listOf(
            '「' to '」',
            '『' to '』',
            '“' to '”',
            '‘' to '’',
            '"' to '"',
            '\'' to '\'',
            '（' to '）',
            '(' to ')',
            '【' to '】',
            '[' to ']',
            '《' to '》',
            '<' to '>',
        )

        /**
         * 禁止作为独立图谱实体或别名入图的裸代词、泛指占位称呼与相对时间词（归一化全词匹配）。
         * 保留 RP 场景下的高频亲密/角色称呼（如主人、姐姐、师尊等），避免误杀。
         */
        private val DISALLOWED_ENTITY_NORMS: Set<String> = setOf(
            // 中文裸人称与泛指占位词
            "我", "本人", "自己", "俺", "咱", "咱们", "我们", "吾", "在下",
            "你", "您", "你们", "您们", "汝",
            "他", "她", "它", "牠", "祂", "ta", "tā",
            "他们", "她们", "它们", "ta们",
            "大家", "大伙", "众人", "别人", "他人", "旁人", "外人",
            "对方", "那个人", "那人", "这个人", "这人",
            "某人", "某某", "某某某", "某位", "那位", "这位", "该人", "此人",
            "当事者", "当事人", "匿名", "未知", "无名氏", "路人", "陌生人",
            "作者", "作者本人", "用户", "用户本人", "助手", "ai", "assistant",
            // 英文裸人称与泛指占位词
            "i", "me", "my", "mine", "myself",
            "you", "your", "yours", "yourself", "yourselves",
            "he", "him", "his", "himself",
            "she", "her", "hers", "herself",
            "it", "its", "itself",
            "we", "us", "our", "ours", "ourselves",
            "they", "them", "their", "theirs", "themselves",
            "someone", "somebody", "anyone", "anybody", "everyone", "everybody", "nobody", "noone",
            "thisperson", "thatperson", "theotherperson", "author", "user", "self", "unknown",
            // 日文裸人称
            "わたし", "ワタシ", "ぼく", "ボク", "僕", "おれ", "オレ", "自分",
            "あなた", "アナタ", "きみ", "彼女", "彼ら", "彼女ら", "相手", "誰か",
            // 相对时间词
            "今天", "昨天", "前天", "明天", "今日", "昨日", "明日",
            "上周", "本周", "这周", "下周", "上个月", "这个月", "本月", "下个月",
            "今年", "去年", "明年", "today", "yesterday", "tomorrow",
        ).mapTo(HashSet()) { normalizeGraphName(it) }

        private val PURE_DATE_PATTERNS: List<Regex> = listOf(
            Regex("""^\d{4}([-/.])(?:0?[1-9]|1[0-2])\1(?:0?[1-9]|[12]\d|3[01])$"""),
            Regex("""^\d{4}\s*年\s*(?:0?[1-9]|1[0-2])\s*月\s*(?:0?[1-9]|[12]\d|3[01])\s*[日号]$"""),
            Regex("""^(?:0?[1-9]|1[0-2])\s*月\s*(?:0?[1-9]|[12]\d|3[01])\s*[日号]$"""),
        )

        /**
         * 剥离实体名称最外层的成对引号、书名号或括号（如「林知」→ 林知），防止因包装符号不同产生重复节点。
         */
        fun sanitizeEntityName(raw: String): String {
            var current = raw.trim()
            var changed = true
            while (changed && current.length >= 2) {
                changed = false
                for ((open, close) in PAIRED_WRAPPERS) {
                    if (current.first() == open && current.last() == close) {
                        current = current.substring(1, current.length - 1).trim()
                        changed = true
                        break
                    }
                }
            }
            return current
        }

        /**
         * 判断候选名称是否属于裸代词、泛指占位词或纯日期噪音（禁止作为独立图谱实体或别名入图）。
         */
        fun isDisallowedEntityName(raw: String): Boolean {
            val cleaned = sanitizeEntityName(raw)
            if (cleaned.isEmpty()) return true
            if (PURE_DATE_PATTERNS.any { it.matches(cleaned) }) return true
            val norm = normalizeGraphName(cleaned)
            return norm.isEmpty() || norm in DISALLOWED_ENTITY_NORMS
        }

        /**
         * 折叠大小写、空白与标点/符号，只保留字母和数字，确保跨格式命名稳定对齐。
         */
        fun normalizeGraphName(raw: String): String = buildString(raw.length) {
            for (ch in raw) {
                if (ch.isLetterOrDigit()) {
                    append(ch.lowercaseChar())
                }
            }
        }
    }
}
