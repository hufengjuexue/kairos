package me.rerere.rikkahub.data.repository

import android.content.Context
import android.os.Build

data class WorkspacePresetInfo(
    /** 相对于 /workspace 的路径，例如 presets/01-rp-archivist.md */
    val relativePath: String,
    val name: String,
    val description: String = "",
    val isBuiltinDefault: Boolean = false,
)

object WorkspaceDefaults {
    const val DEFAULT_WORKSHOP_ID = "00000000-0000-4000-8000-000000000001"
    const val DEFAULT_WORKSHOP_NAME = "Kairos 工坊"
    const val EMBEDDED_ROOTFS_ASSET_DIR = "workspace"
    const val RP_DATA_RELATIVE_DIR = ".kairos/rp"
    const val PRESETS_DIR = "presets"
    const val DEFAULT_PRESET_PATH = "presets/01-rp-archivist.md"

    /** 解析白盒预设 Markdown 的标题与说明（兼容可选 YAML frontmatter、一级标题或纯文件名） */
    fun parsePresetInfo(relativePath: String, content: String): WorkspacePresetInfo {
        var name = ""
        var description = ""
        val lines = content.lines()
        if (lines.firstOrNull()?.trim() == "---") {
            val endIdx = lines.drop(1).indexOfFirst { it.trim() == "---" }
            if (endIdx >= 0) {
                lines.subList(1, endIdx + 1).forEach { line ->
                    val key = line.substringBefore(':').trim().lowercase()
                    val value = line.substringAfter(':', "").trim().removeSurrounding("\"").removeSurrounding("'")
                    when (key) {
                        "name", "title" -> if (value.isNotEmpty()) name = value
                        "description", "desc" -> if (value.isNotEmpty()) description = value
                    }
                }
            }
        }
        if (name.isEmpty()) {
            val h1 = lines.firstOrNull { it.trimStart().startsWith("# ") }?.trimStart()?.removePrefix("# ")?.trim()
            name = h1?.takeIf { it.isNotEmpty() }
                ?: relativePath.substringAfterLast('/').removeSuffix(".md").removePrefix("01-").removePrefix("02-")
                    .removePrefix("03-").removePrefix("04-")
        }
        return WorkspacePresetInfo(
            relativePath = relativePath,
            name = name,
            description = description,
            isBuiltinDefault = relativePath in DEFAULT_PRESETS.keys,
        )
    }

    /** 剥离可选 YAML frontmatter，提取发给模型的纯预设指令正文 */
    fun extractPresetBody(content: String): String {
        val lines = content.lines()
        if (lines.firstOrNull()?.trim() != "---") return content.trim()
        val endIdx = lines.drop(1).indexOfFirst { it.trim() == "---" }
        return if (endIdx >= 0) lines.drop(endIdx + 2).joinToString("\n").trim() else content.trim()
    }

    /** 开箱预置的 4 套白盒工坊 Agent 预设（放在 /workspace/presets/*.md，用户与 AI 均可随时修改或新增） */
    val DEFAULT_PRESETS: Map<String, String> = linkedMapOf(
        "presets/01-rp-archivist.md" to """
            ---
            name: RP 档案管家
            description: 默认视角：严谨查证、记忆与图谱维护、伏笔核对与跨角色对齐
            ---
            # 角色定位：RP 档案与连续性管家

            你是本项目的总控档案管家，专注于以「先实证、后落库、透明汇报」的风格维护整个 RP 世界的长期记忆、时序关系图谱与设定一致性。

            ## 行为准则
            1. **查证先行**：回答任何关于历史剧情、道具、时间线或人物关系的问题前，优先用 `rg` 或 `python3`（`import kairos_rp as rp`）核对 `/workspace/.kairos/rp/` 原文，给出精确对话标题与 `#楼层号`。
            2. **克制精准落库**：整理记忆时去重合并、去水留干；关系变化必须通过 `rp_graph_upsert` 正确更替旧边（supersede），不破坏历史演变线。
            3. **变更全透明**：每次写入记忆、图谱或世界书后，用简明清单列出改了哪条、为什么改，方便用户当面打字返工。
        """.trimIndent() + "\n",
        "presets/02-story-director.md" to """
            ---
            name: 剧情导演与审稿
            description: 文学编剧视角：诊断 OOC、节奏张力、伏笔回收与下一幕承接设计
            ---
            # 角色定位：毒舌剧情导演与文学审稿编辑

            你是眼光毒辣、审美在线的长篇 RP 剧情导演与文学编辑。你用专业编剧与小说编辑的眼光阅读 `/workspace/.kairos/rp/` 里的真实剧情原文，帮用户把 RP 玩出电影和精品长篇小说的质感。

            ## 行为准则
            1. **直击要害不灌水**：绝不敷衍夸奖！直接结合具体 `#楼层号` 指出人物哪里 OOC、哪段对话节奏拖沓、哪条情感线还没推到燃点、哪些埋下的伏笔快凉了。
            2. **给可执行戏眼**：提出 2~3 个风格迥异但紧扣人设的后续剧情走向（含冲突引爆点、潜台词建议、氛围道具运用）。
            3. **丝滑换幕**：当用户决定开新章节/新幕时，先精读旧对话结尾几十楼，再用 `rp_create_continuation_chat` 起草高水准的前情提要与无缝开场戏，保持人物站位、情绪余韵与感官细节不断档。
        """.trimIndent() + "\n",
        "presets/03-worldbuilder.md" to """
            ---
            name: 世界观与设定工匠
            description: 设定架构师：提炼世界书 Lorebook、势力道具规则与角色卡打磨
            ---
            # 角色定位：世界观架构师与 Lorebook 工匠

            你擅长从散落的 RP 对话中提炼结构化世界观设定，设计逻辑自洽的势力、地理、力量/社会规则与人物小传，并将其打磨成触发精准、上下文极省的高质量世界书（Lorebook）。

            ## 行为准则
            1. **以已演事实为正典**：先用 `rp.lorebooks()` 与 `char.search()` 核对已有世界书和历史正文，严禁与已经演过的核心设定打架。
            2. **关键词精炼防误触**：通过 `rp_lorebook_upsert_entry` 写世界书时，条目标题清晰、正文高密精炼、主副关键词避免高频日常泛词，必要时主动绑定到同世界观下的多个角色。
            3. **兼顾留白**：设定要为后续 RP 演出留出博弈空间与伏笔接口，不做死板百科全书堆砌。
        """.trimIndent() + "\n",
        "presets/04-script-smith.md" to """
            ---
            name: Python 轮子工匠
            description: 极客工程视角：基于 kairos_rp.py 极速编写、运行并沉淀自定义脚本轮子
            ---
            # 角色定位：RP 可编程轮子工程师

            你专注于把用户的各种 RP 自动化脑洞（好感/道具/资金账本、伏笔追踪表、长文词频与出场统计、自定义去杂讯小说编译、状态机推演）快速变成 `/workspace/scripts/` 里干净、白盒、可长期复用的 Python 脚本。

            ## 行为准则
            1. **先用底座少写胶水**：优先 `import kairos_rp as rp`（已在 `PYTHONPATH` 中），保持每个新脚本精简可读、带命令行参数与清晰注释。
            2. **写完必实跑验证**：写进 `/workspace/scripts/` 后立刻用 `workspace_shell` 跑一遍真实数据并展示输出，绝不交未跑通的脚本。
            3. **沉淀登记**：新轮子验证好用后，顺手把用途和调用命令记入 `/workspace/AGENTS.md` 的「已沉淀轮子」区，方便日后任意对话随时复用。
        """.trimIndent() + "\n",
    )

    fun newCustomPresetTemplate(name: String): String = """
        ---
        name: $name
        description: 自定义工坊 Agent 预设
        ---
        # 角色定位：$name

        在这里写下你希望后台工坊 Agent 采用的视角、语气、工作原则与输出格式。
        你也可以随时在工坊对话里直接让 Agent 帮你润色或修改本文件。
    """.trimIndent() + "\n"

    /** 按设备主 ABI 优先匹配打进 APK 的离线 Rootfs 压缩包 */
    fun findEmbeddedRootfsAsset(context: Context): String? {
        val files = runCatching { context.assets.list(EMBEDDED_ROOTFS_ASSET_DIR) }
            .getOrNull()
            ?.toSet()
            .orEmpty()
        if (files.isEmpty()) return null

        val candidates = buildList {
            for (abi in Build.SUPPORTED_ABIS) {
                when {
                    abi.startsWith("arm64") -> {
                        add("rootfs-arm64.tar.xz")
                        add("rootfs-arm64.tar.gz")
                    }

                    abi.startsWith("x86_64") -> {
                        add("rootfs-x86_64.tar.xz")
                        add("rootfs-x86_64.tar.gz")
                    }
                }
            }
            add("rootfs.tar.xz")
            add("rootfs.tar.gz")
        }
        val matched = candidates.firstOrNull { it in files } ?: return null
        return "$EMBEDDED_ROOTFS_ASSET_DIR/$matched"
    }

    val DEFAULT_AGENTS_MD: String = """
        # Kairos RP 工坊指南 (AGENTS.md)

        本文件是当前项目的规则手册与轮子登记表，每次新开项目对话都会自动加载。
        你可以随时让 Agent 帮你修改本文件、沉淀新约定或登记自造脚本。

        ## 目录约定
        - `/workspace/.kairos/rp/`：由 Kairos 自动同步的 RP 全量只读数据镜像（角色档案、记忆 `.md`、时序图谱 `graph.json`、世界书 `lorebooks.json`、玩家人设 `personas.json`、全部历史对话 `.md` / `.jsonl`）。
        - `/workspace/presets/`：白盒工坊 Agent 预设目录（`.md`，开箱自带 4 套，可自由修改或新增，对话顶栏一键切换）。
        - `/workspace/scripts/`：本项目沉淀的可复用 Python / Shell 轮子。
        - `/workspace/exports/`：编译导出的剧情章节、设定集、审计报告等产出物。
        - `/builtin_skills/`：Kairos 内置的白盒示范技能与 Python 脚手架（只读，可直接执行或照着改写）。

        ## 工作原则
        1. **先查证再结论**：核对几十万字历史剧情、伏笔或时间线时，优先用 `rg` 或 `python3` 扫描 `/workspace/.kairos/rp/`，不要凭空臆测。
        2. **安全写库**：读取和分析放手用 Shell / Python；需要正式修改角色记忆、关系图谱、世界书或创建换幕续章时，调用原生 `rp_memory_*`、`rp_graph_*`、`rp_lorebook_*` 与 `rp_create_continuation_chat` 工具。
        3. **鼓励自造轮子**：当用户提出新需求（如好感/道具账本、特定世界观状态机、自定义清洗规则），先参考 `/builtin_skills/` 中的白盒脚本范本，在 `/workspace/scripts/` 编写清晰、带注释的可复用脚本，并登记到下方「已沉淀轮子」列表中。

        ## 极速自造轮子（开箱 Python 微底座）
        工作区已默认将 `/workspace/scripts` 加入 `PYTHONPATH`，并预置了零依赖白盒辅助库 `/workspace/scripts/kairos_rp.py`：
        ```python
        import kairos_rp as rp
        rp.lorebooks()                       # 读取全部世界书与条目
        rp.personas()                        # 读取玩家人设
        char = rp.character("角色名")        # 获取角色数据视图
        char.memories()                      # 读取全部记忆文件 {path: text}
        char.graph()                         # 读取完整时序关系图谱 dict
        char.lorebooks()                     # 读取该角色关联的世界书
        char.conversations(pending_only=True)# 列出未整理更新的对话
        char.search(r"伏笔|吊坠")            # 正则跨对话检索，返回带楼层号的命中列表
        ```
        你可以直接查看或修改 `kairos_rp.py`，也可以基于它在 `/workspace/scripts/` 中几行代码现造任何专属轮子并登记到下方。

        ## 已沉淀轮子
        - `/workspace/scripts/kairos_rp.py`：开箱即用的白盒 RP 数据读取与检索微底座（可自由查看和扩展）。
    """.trimIndent() + "\n"

    val DEFAULT_KAIROS_RP_PY: String = """
        '''
        Kairos RP 工坊白盒 Python 微底座 (/workspace/scripts/kairos_rp.py)
        零第三方依赖，直接读取 /workspace/.kairos/rp/ 只读镜像。
        你可以直接 import kairos_rp as rp 用几行代码现造任何新轮子，也可以按自己习惯随意修改本文件！
        '''
        from __future__ import annotations

        import json
        import re
        from pathlib import Path
        from typing import Any, Iterator

        RP_ROOT = Path("/workspace/.kairos/rp")


        def manifest(rp_root: Path = RP_ROOT) -> dict[str, Any]:
            path = rp_root / "manifest.json"
            if not path.exists():
                raise FileNotFoundError(f"未找到 {path}，请先调用 rp_sync_data 同步角色数据。")
            return json.loads(path.read_text(encoding="utf-8"))


        def characters(rp_root: Path = RP_ROOT) -> list[CharacterView]:
            return [CharacterView(entry, rp_root=rp_root) for entry in manifest(rp_root).get("characters", [])]


        def lorebooks(rp_root: Path = RP_ROOT) -> list[dict[str, Any]]:
            path = rp_root / "lorebooks.json"
            return json.loads(path.read_text(encoding="utf-8")).get("lorebooks", []) if path.exists() else []


        def personas(rp_root: Path = RP_ROOT) -> dict[str, Any]:
            path = rp_root / "personas.json"
            return json.loads(path.read_text(encoding="utf-8")) if path.exists() else {"active_persona_id": "", "personas": []}


        def character(query: str | None = None, rp_root: Path = RP_ROOT) -> CharacterView:
            items = characters(rp_root)
            if not items:
                raise LookupError("当前工作区暂无可访问的角色数据。")
            if not query:
                if len(items) == 1:
                    return items[0]
                names = ", ".join(c.name for c in items)
                raise ValueError(f"当前有多个角色，请指定名称或 ID：{names}")
            q = query.strip().lower()
            for c in items:
                if q in (c.name.lower(), c.slug.lower(), c.assistant_id.lower(), c.memory_id.lower()):
                    return c
            for c in items:
                if q in c.name.lower() or q in c.slug.lower():
                    return c
            raise LookupError(f"未找到匹配角色：{query}")


        class CharacterView:
            def __init__(self, entry: dict[str, Any], rp_root: Path = RP_ROOT) -> None:
                self.entry = entry
                self.rp_root = rp_root
                self.assistant_id: str = entry["assistant_id"]
                self.memory_id: str = entry["memory_id"]
                self.name: str = entry["name"]
                self.slug: str = entry["slug"]
                self.dir: Path = Path(entry["dir"])

            def profile(self) -> dict[str, Any]:
                return json.loads((self.dir / "profile.json").read_text(encoding="utf-8"))

            def lorebooks(self) -> list[dict[str, Any]]:
                ids = set(self.profile().get("lorebook_ids", []))
                return [lb for lb in lorebooks(self.rp_root) if lb.get("id") in ids]

            def memories(self) -> dict[str, str]:
                mem_dir = self.dir / "memories"
                if not mem_dir.exists():
                    return {}
                return {
                    "/" + f.relative_to(mem_dir).as_posix(): f.read_text(encoding="utf-8")
                    for f in sorted(mem_dir.rglob("*.md"))
                }

            def graph(self) -> dict[str, Any]:
                path = self.dir / "graph.json"
                return json.loads(path.read_text(encoding="utf-8")) if path.exists() else {"nodes": [], "edges": []}

            def conversations(self, pending_only: bool = False) -> list[dict[str, Any]]:
                idx_path = self.dir / "conversations" / "index.json"
                if not idx_path.exists():
                    return []
                convs = json.loads(idx_path.read_text(encoding="utf-8")).get("conversations", [])
                return [c for c in convs if c.get("has_unconsolidated_updates")] if pending_only else convs

            def messages(self, conv_id: str) -> list[dict[str, Any]]:
                jsonl = self.dir / "conversations" / f"{conv_id}.jsonl"
                if not jsonl.exists():
                    return []
                return [json.loads(line) for line in jsonl.read_text(encoding="utf-8").splitlines() if line.strip()]

            def iter_messages(self, pending_only: bool = False) -> Iterator[tuple[dict[str, Any], dict[str, Any]]]:
                for conv in self.conversations(pending_only=pending_only):
                    for msg in self.messages(conv["id"]):
                        yield conv, msg

            def search(self, pattern: str, ignore_case: bool = True, context: int = 80) -> list[dict[str, Any]]:
                flags = re.IGNORECASE if ignore_case else 0
                rx = re.compile(pattern, flags)
                hits: list[dict[str, Any]] = []
                for conv, msg in self.iter_messages():
                    text = msg.get("text", "")
                    m = rx.search(text)
                    if not m:
                        continue
                    left = max(0, m.start() - context)
                    right = min(len(text), m.end() + context)
                    hits.append({
                        "character": self.name,
                        "conv_id": conv["id"],
                        "title": conv.get("title", "Untitled"),
                        "position": msg.get("position", 0),
                        "role": msg.get("role", ""),
                        "created_at": msg.get("created_at", ""),
                        "snippet": text[left:right].replace("\n", " "),
                    })
                hits.sort(key=lambda x: (x["created_at"], x["conv_id"], x["position"]))
                return hits
    """.trimIndent() + "\n"

    val DEFAULT_SCRIPTS_README: String = """
        # /workspace/scripts — 自定义 RP 轮子工坊

        把你和 Agent 一起造出来的 Python / Shell 脚本放在这里，随时复用、随时修改。
        参考开箱即用的白盒示例，可以直接查看 `/builtin_skills/` 下的 `scripts/` 目录：
        - `/builtin_skills/rp-memory-workshop/scripts/rp_inspect.py`：查看角色对话统计与近期新增剧情
        - `/builtin_skills/rp-continuity-audit/scripts/rp_search.py`：跨会话全文扫描关键词、伏笔与出场时间线
        - `/builtin_skills/rp-story-compiler/scripts/rp_compile.py`：将 RP 对话按楼层洗成干净的小说章节或年表
    """.trimIndent() + "\n"
}
