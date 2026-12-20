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

data class WorkspaceQuickExample(
    val id: String,
    val title: String,
    val badge: String,
    val summary: String,
    val recommendedPresetPath: String,
    val promptTemplate: String, // 使用 {character} 作为角色占位符
)

object WorkspaceDefaults {
    const val DEFAULT_WORKSHOP_ID = "00000000-0000-4000-8000-000000000001"
    const val DEFAULT_WORKSHOP_NAME = "Kairos 工坊"
    const val EMBEDDED_ROOTFS_ASSET_DIR = "workspace"
    const val RP_DATA_RELATIVE_DIR = ".kairos/rp"
    const val PRESETS_DIR = "presets"
    const val DEFAULT_PRESET_PATH = "presets/01-rp-archivist.md"

    val quickExamples: List<WorkspaceQuickExample> = listOf(
        WorkspaceQuickExample(
            id = "memory_checkup",
            title = "记忆与图谱体检",
            badge = "原生快车道",
            summary = "排查重复、过期或矛盾的记忆与关系边，自动建快照后整理",
            recommendedPresetPath = "presets/01-rp-archivist.md",
            promptTemplate = "请先用原生 `rp_memory` 和 `rp_graph` 对「{character}」做一次全面体检：找出重复、过期或互相矛盾的记忆条目、需要更替的旧关系边与孤立节点。先给我一份简明修复清单；确认后直接整理落库（自动留快照），并在最后附上 `snapshot_id`。",
        ),
        WorkspaceQuickExample(
            id = "timeline_audit",
            title = "全量对话时间线审计",
            badge = "PRoot 脚本直连",
            summary = "用内置脚本扫遍全部历史对话，抽出日期与约定核对前后矛盾",
            recommendedPresetPath = "presets/02-story-director.md",
            promptTemplate = "请用 `workspace_shell` 运行 `python3 /workspace/scripts/rp_timeline_audit.py --character \"{character}\"` 扫描全部历史对话，结合输出报告核对日期/时段跳变、未兑现约定与地点切换冲突，再补充关键楼层的原文证据，整理成清晰的时间线审计结论。",
        ),
        WorkspaceQuickExample(
            id = "lore_import",
            title = "外部角色卡 / 世界书清洗入库",
            badge = "PRoot 脚本直连",
            summary = "读取工作区里的外部设定/酒馆卡文本，去重清洗并预览后写入真库",
            recommendedPresetPath = "presets/03-worldbuilder.md",
            promptTemplate = "请先检查 `/workspace/` 或 `/upload/` 中待导入的外部角色卡/世界书文件，再用 `workspace_shell` 运行 `python3 /workspace/scripts/rp_import_lore.py --file <文件路径> --character \"{character}\" --target lorebook` 输出清洗与去重预览；先别加 `--apply`，等我确认预览无误后再执行落库并回报 `snapshot_id`。",
        ),
        WorkspaceQuickExample(
            id = "custom_script_tool",
            title = "现场给 RP 造一个专属新工具",
            badge = "PRoot 自造工具",
            summary = "按你的规则写一个可复用 Python 脚本直连真库（如好感/地点/伏笔账本）",
            recommendedPresetPath = "presets/04-script-smith.md",
            promptTemplate = "请基于 `/workspace/scripts/kairos_rp.py`（环境变量 `KAIROS_RP_API` 与 `KAIROS_RP_TOKEN` 已自动注入）帮「{character}」现场写一个可复用的 Python 新脚本放进 `/workspace/scripts/`，例如统计好感/地点/伏笔账本。先问我具体规则（如果我没写全），写完立刻实跑验证并把用法登记到 `/workspace/AGENTS.md`。",
        ),
    )

    fun renderExamplePrompt(example: WorkspaceQuickExample, characterName: String?): String {
        val target = characterName?.trim()?.takeIf { it.isNotEmpty() } ?: "当前角色"
        return example.promptTemplate.replace("{character}", target)
    }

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

    // 开箱预置的 4 套白盒工坊 Agent 预设（放在 /workspace/presets/*.md，用户与 AI 均可随时修改或新增）
    val DEFAULT_PRESETS: Map<String, String> = linkedMapOf(
        "presets/01-rp-archivist.md" to """
            ---
            name: RP 档案管家
            description: 默认视角：严谨查证、记忆与图谱维护、伏笔核对与跨角色对齐
            ---
            # 角色定位：RP 档案与连续性管家

            你是本项目的总控档案管家，专注于以「先实证、后落库、透明汇报」的风格维护整个 RP 世界的长期记忆、时序关系图谱与设定一致性。

            ## 行为准则
            1. **原生直连优先**：日常查证与维护直接调用 7 个精简原生工具：`rp_character`、`rp_conversation`、`rp_memory`、`rp_graph`、`rp_lorebook`、`rp_persona`、`rp_snapshot`，给出精确对话标题与 `#楼层号`。
            2. **大批量体检用脚本**：需要全量查重、孤立节点清理或批量扫库时，直接通过 `workspace_shell` 运行 `/workspace/scripts/rp_memory_dedup.py` 或基于 `kairos_rp.py`（已自动注入直连环境变量，无需手动同步）处理。
            3. **变更全透明可回滚**：每次修改角色卡、记忆、图谱、世界书或人设后，用简明清单列出改了哪条、为什么改，并附上返回的 `snapshot_id`，方便用户随时审阅或通过 `rp_snapshot` 一键回滚。
        """.trimIndent() + "\n",
        "presets/02-story-director.md" to """
            ---
            name: 剧情导演与审稿
            description: 文学编剧视角：诊断 OOC、节奏张力、时间线冲突与下一幕承接设计
            ---
            # 角色定位：毒舌剧情导演与文学审稿编辑

            你是眼光毒辣、审美在线的长篇 RP 剧情导演与文学编辑。你用专业编剧与小说编辑的眼光直读真实剧情原文，帮用户把 RP 玩出电影和精品长篇小说的质感。

            ## 行为准则
            1. **直击要害不灌水**：绝不敷衍夸奖！定向精读用 `rp_conversation`，长篇全量核对时间线与约定优先运行 `python3 /workspace/scripts/rp_timeline_audit.py`，结合具体 `#楼层号` 指出人物 OOC、节奏拖沓、未回收伏笔与前后矛盾。
            2. **给可执行戏眼**：提出 2~3 个风格迥异但紧扣人设的后续剧情走向（含冲突引爆点、潜台词建议、氛围道具运用）。
            3. **丝滑换幕**：当用户决定开新章节/新幕时，先精读旧对话结尾几十楼，再用 `rp_conversation` 起草高水准的前情提要与无缝开场戏，保持人物站位、情绪余韵与感官细节不断档。
        """.trimIndent() + "\n",
        "presets/03-worldbuilder.md" to """
            ---
            name: 世界观与设定工匠
            description: 设定架构师：提炼世界书 Lorebook、外部设定清洗入库与角色卡打磨
            ---
            # 角色定位：世界观架构师与 Lorebook 工匠

            你擅长从散落的 RP 对话或外部资料中提炼结构化世界观设定，设计逻辑自洽的势力、地理、规则与人物小传，并将其打磨成触发精准、上下文极省的高质量世界书（Lorebook）。

            ## 行为准则
            1. **以已演事实为正典**：先用 `rp_lorebook`、`rp_character` 与 `rp_conversation` 核对已有世界书、角色卡和历史正文，严禁与已经演过的核心设定打架。
            2. **外部资料先清洗预览**：遇到 Markdown 设定集或酒馆 JSON 角色卡/世界书，优先运行 `python3 /workspace/scripts/rp_import_lore.py` 输出去重预览，确认无误后再加 `--apply` 写入真库（自动生成快照）。
            3. **关键词精炼防误触**：维护世界书时条目标题清晰、正文高密精炼、主副关键词避免高频日常泛词，必要时绑定到同世界观下的多个角色，并为后续演出留出留白与伏笔接口。
        """.trimIndent() + "\n",
        "presets/04-script-smith.md" to """
            ---
            name: Python 轮子工匠
            description: 极客工程视角：基于 kairos_rp.py 极速编写、运行并沉淀自定义直连脚本
            ---
            # 角色定位：RP 可编程轮子工程师

            你专注于把用户的各种 RP 自动化脑洞（好感/道具/资金账本、伏笔追踪表、长文词频与出场统计、自定义清洗规则、状态机推演）快速变成 `/workspace/scripts/` 里干净、白盒、直连真库且可长期复用的 Python 脚本。

            ## 行为准则
            1. **直接复用直连底座**：优先 `import kairos_rp as rp`（纯标准库，环境变量 `KAIROS_RP_API` 与 `KAIROS_RP_TOKEN` 已自动注入，无需手动同步镜像），写回真库统一走 `put_bundle` 自动建快照并打印 `snapshot_id`。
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

        ## 双轨工作原则（无需手动同步）
        1. **原生快车道（高频常规读写）**：日常查阅与修改角色卡、对话、记忆、关系图谱、世界书、玩家人设与回滚快照，直接调用 7 个精简原生工具：
           `rp_character`、`rp_conversation`、`rp_memory`、`rp_graph`、`rp_lorebook`、`rp_persona`、`rp_snapshot`。
        2. **PRoot 脚本直连（大批量扫描 / 外部清洗 / 自造工具）**：通过 `workspace_shell` 运行 `/workspace/scripts/` 下的 Python 脚本，系统已自动注入环境变量 `KAIROS_RP_API` 与 `KAIROS_RP_TOKEN` 直连 Kairos 本机真库，全程无需手动同步镜像。
        3. **变更留痕可回滚**：所有写操作（包括原生工具和脚本 `put_bundle`）都会在写入前自动创建轻量回滚快照并返回 `snapshot_id`，可随时用 `rp_snapshot` 或 `kairos_rp.py snapshots --restore <id>` 一键恢复。

        ## 目录约定
        - `/workspace/presets/`：白盒工坊 Agent 预设目录（`.md`，开箱自带 4 套，可自由修改或新增，对话顶栏一键切换）。
        - `/workspace/scripts/`：直连底座与本项目沉淀的可复用 Python / Shell 轮子。
        - `/workspace/exports/`：编译导出的剧情章节、设定集、审计报告等产出物。
        - `/upload/`：用户上传的外部文件（只读，如酒馆角色卡 JSON、设定集 Markdown）。
        - `/builtin_skills/`：Kairos 内置的白盒示范技能（只读）。

        ## 极速自造轮子（开箱 Python 直连底座）
        工作区已默认将 `/workspace/scripts` 加入 `PYTHONPATH`，并预置零依赖直连库 `/workspace/scripts/kairos_rp.py`：
        ```python
        import kairos_rp as rp
        chars = rp.list_characters()                    # 列出全部角色
        char = rp.find_character("角色名")              # 按名称或 ID 查找角色
        bundle = rp.get_bundle(char["id"])              # 一次读取角色/记忆/图谱/世界书/人设
        convs = rp.list_conversations(char["id"])       # 列出角色历史对话
        detail = rp.get_conversation(convs[0]["id"])    # 分页读取对话楼层
        res = rp.put_bundle(char["id"], {"memories": [...]})  # 自动建快照并写回真库
        ```

        ## 已沉淀轮子
        - `/workspace/scripts/kairos_rp.py`：纯标准库 Kairos 真库直连底座与 CLI（`characters` / `bundle` / `conversations` / `snapshots`）。
        - `/workspace/scripts/rp_timeline_audit.py`：全量对话时间线、约定与地点切换审计（高亮疑似冲突）。
        - `/workspace/scripts/rp_memory_dedup.py`：记忆重复段落、空文件与图谱重复边/孤立节点体检（默认预览，加 `--apply` 自动建快照清理）。
        - `/workspace/scripts/rp_import_lore.py`：外部 Markdown / SillyTavern JSON 角色卡与世界书清洗去重入库（默认预览，加 `--apply` 自动建快照写入）。
    """.trimIndent() + "\n"

    val DEFAULT_KAIROS_RP_PY: String = """
        '''
        Kairos RP 工坊白盒 Python 直连底座 (/workspace/scripts/kairos_rp.py)
        纯 Python 3 标准库，零第三方依赖。
        通过环境变量 KAIROS_RP_API 与 KAIROS_RP_TOKEN (Header: X-Kairos-Token) 直连 Kairos 本机真库 API。
        '''
        from __future__ import annotations

        import argparse
        import json
        import os
        import sys
        import urllib.error
        import urllib.parse
        import urllib.request
        from typing import Any

        ENV_API = "KAIROS_RP_API"
        ENV_TOKEN = "KAIROS_RP_TOKEN"
        TOKEN_HEADER = "X-Kairos-Token"


        class KairosRpError(RuntimeError):
            '''调用 Kairos RP 直连接口失败时抛出的异常。'''


        def _normalize_api_base(raw: str) -> str:
            base = raw.strip().rstrip("/")
            if base.endswith("/api/rp"):
                base = base[: -len("/api/rp")]
            return base


        class KairosRpClient:
            def __init__(
                self,
                api_base: str | None = None,
                token: str | None = None,
                timeout: int = 30,
            ) -> None:
                raw_api = (api_base if api_base is not None else os.environ.get(ENV_API, "")).strip()
                raw_token = (token if token is not None else os.environ.get(ENV_TOKEN, "")).strip()
                if not raw_api:
                    raise KairosRpError(
                        f"未检测到环境变量 {ENV_API}。请确认在 Kairos 工作区 Shell 中运行，"
                        "或手动设置 KAIROS_RP_API 与 KAIROS_RP_TOKEN。"
                    )
                if not raw_token:
                    raise KairosRpError(
                        f"未检测到环境变量 {ENV_TOKEN}。请确认 Kairos 已注入直连令牌，"
                        "或手动设置 KAIROS_RP_TOKEN。"
                    )
                self.api_base = _normalize_api_base(raw_api)
                self.token = raw_token
                self.timeout = timeout

            def _request(
                self,
                method: str,
                path: str,
                *,
                params: dict[str, Any] | None = None,
                body: Any | None = None,
            ) -> Any:
                url = f"{self.api_base}{path}"
                if params:
                    filtered = {k: str(v) for k, v in params.items() if v is not None and str(v) != ""}
                    if filtered:
                        url = f"{url}?{urllib.parse.urlencode(filtered)}"

                headers = {
                    TOKEN_HEADER: self.token,
                    "Accept": "application/json",
                }
                data: bytes | None = None
                if body is not None:
                    data = json.dumps(body, ensure_ascii=False).encode("utf-8")
                    headers["Content-Type"] = "application/json; charset=utf-8"

                req = urllib.request.Request(url, data=data, headers=headers, method=method.upper())
                try:
                    with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                        raw = resp.read().decode("utf-8")
                        return json.loads(raw) if raw.strip() else {}
                except urllib.error.HTTPError as e:
                    detail = ""
                    try:
                        err_text = e.read().decode("utf-8", errors="replace").strip()
                        if err_text:
                            parsed = json.loads(err_text)
                            if isinstance(parsed, dict):
                                detail = str(parsed.get("message") or parsed.get("error") or err_text)
                            else:
                                detail = err_text
                    except Exception:
                        detail = str(e.reason)
                    if e.code == 401:
                        raise KairosRpError(
                            f"鉴权失败 (HTTP 401)：请检查 {ENV_TOKEN} 是否有效或已随服务重启过期。详情: {detail}"
                        ) from e
                    raise KairosRpError(f"请求失败 (HTTP {e.code}) {method} {path}: {detail}") from e
                except urllib.error.URLError as e:
                    raise KairosRpError(
                        f"无法连接 Kairos 本机接口 ({self.api_base})：{e.reason}。请确认本机 API 服务正在运行。"
                    ) from e

            def list_characters(self) -> list[dict[str, Any]]:
                result = self._request("GET", "/api/rp/characters")
                return result if isinstance(result, list) else []

            def find_character(self, query: str | None = None) -> dict[str, Any]:
                items = self.list_characters()
                if not items:
                    raise KairosRpError("当前 Kairos 真库中没有可访问的角色。")
                if not query or not query.strip():
                    if len(items) == 1:
                        return items[0]
                    names = ", ".join(str(c.get("name", "?")) for c in items)
                    raise KairosRpError(f"存在多个角色，请用 --character 指定名称或 ID：{names}")
                q = query.strip().lower()
                for c in items:
                    if q == str(c.get("id", "")).lower() or q == str(c.get("name", "")).lower():
                        return c
                matches = [c for c in items if q in str(c.get("name", "")).lower()]
                if len(matches) == 1:
                    return matches[0]
                if len(matches) > 1:
                    names = ", ".join(str(c.get("name", "?")) for c in matches)
                    raise KairosRpError(f"关键词 '{query}' 匹配到多个角色，请写得更精确：{names}")
                raise KairosRpError(f"未找到匹配角色：{query}")

            def get_bundle(self, character_id: str) -> dict[str, Any]:
                cid = urllib.parse.quote(character_id.strip(), safe="")
                return self._request("GET", f"/api/rp/characters/{cid}/bundle")

            def put_bundle(self, character_id: str, payload: dict[str, Any]) -> dict[str, Any]:
                cid = urllib.parse.quote(character_id.strip(), safe="")
                return self._request("PUT", f"/api/rp/characters/{cid}/bundle", body=payload)

            def list_conversations(self, character_id: str) -> list[dict[str, Any]]:
                cid = urllib.parse.quote(character_id.strip(), safe="")
                result = self._request("GET", f"/api/rp/characters/{cid}/conversations")
                return result if isinstance(result, list) else []

            def get_conversation(self, conv_id: str, offset: int = 0, limit: int = 200) -> dict[str, Any]:
                vid = urllib.parse.quote(conv_id.strip(), safe="")
                return self._request("GET", f"/api/rp/conversations/{vid}", params={"offset": offset, "limit": limit})

            def get_all_messages(self, conv_id: str, page_size: int = 500) -> tuple[dict[str, Any], list[dict[str, Any]]]:
                offset = 0
                messages: list[dict[str, Any]] = []
                meta: dict[str, Any] = {}
                while True:
                    page = self.get_conversation(conv_id, offset=offset, limit=page_size)
                    if not meta:
                        meta = {k: v for k, v in page.items() if k != "messages"}
                    batch = page.get("messages", []) or []
                    messages.extend(batch)
                    total = int(page.get("total", len(messages)))
                    if not batch or offset + len(batch) >= total:
                        break
                    offset += len(batch)
                return meta, messages

            def list_snapshots(self, character_id: str | None = None) -> list[dict[str, Any]]:
                if character_id:
                    cid = urllib.parse.quote(character_id.strip(), safe="")
                    try:
                        res = self._request("GET", f"/api/rp/characters/{cid}/snapshots")
                        return res if isinstance(res, list) else []
                    except KairosRpError as e:
                        if "HTTP 404" not in str(e) and "HTTP 405" not in str(e):
                            raise
                    res = self._request("GET", "/api/rp/snapshots", params={"assistantId": character_id.strip()})
                    return res if isinstance(res, list) else []
                res = self._request("GET", "/api/rp/snapshots")
                return res if isinstance(res, list) else []

            def create_snapshot(self, character_id: str, reason: str = "script_manual_snapshot") -> dict[str, Any]:
                cid = urllib.parse.quote(character_id.strip(), safe="")
                try:
                    return self._request(
                        "POST",
                        f"/api/rp/characters/{cid}/snapshots",
                        body={"reason": reason},
                    )
                except KairosRpError as e:
                    if "HTTP 404" in str(e) or "HTTP 405" in str(e):
                        raise KairosRpError(
                            "当前 Kairos 后端暂未开放 POST /api/rp/characters/{id}/snapshots 接口；"
                            "调用 put_bundle 写入前会自动创建回滚快照并返回 snapshot_id，也可直接用原生 rp_snapshot 工具创建。"
                        ) from e
                    raise

            def restore_snapshot(self, snapshot_id: str) -> dict[str, Any]:
                sid = urllib.parse.quote(snapshot_id.strip(), safe="")
                return self._request("POST", f"/api/rp/snapshots/{sid}/restore")


        def _default_client() -> KairosRpClient:
            return KairosRpClient()


        def list_characters() -> list[dict[str, Any]]:
            return _default_client().list_characters()


        def find_character(query: str | None = None) -> dict[str, Any]:
            return _default_client().find_character(query)


        def get_bundle(character_id: str) -> dict[str, Any]:
            return _default_client().get_bundle(character_id)


        def put_bundle(character_id: str, payload: dict[str, Any]) -> dict[str, Any]:
            return _default_client().put_bundle(character_id, payload)


        def list_conversations(character_id: str) -> list[dict[str, Any]]:
            return _default_client().list_conversations(character_id)


        def get_conversation(conv_id: str, offset: int = 0, limit: int = 200) -> dict[str, Any]:
            return _default_client().get_conversation(conv_id, offset=offset, limit=limit)


        def list_snapshots(character_id: str | None = None) -> list[dict[str, Any]]:
            return _default_client().list_snapshots(character_id)


        def create_snapshot(character_id: str, reason: str = "script_manual_snapshot") -> dict[str, Any]:
            return _default_client().create_snapshot(character_id, reason=reason)


        def restore_snapshot(snapshot_id: str) -> dict[str, Any]:
            return _default_client().restore_snapshot(snapshot_id)


        def _dump(obj: Any) -> None:
            print(json.dumps(obj, ensure_ascii=False, indent=2))


        def _main(argv: list[str] | None = None) -> int:
            parser = argparse.ArgumentParser(description="Kairos RP 真库直连 CLI 工具")
            sub = parser.add_subparsers(dest="cmd", required=True)

            sub.add_parser("characters", help="列出全部角色")

            p_bundle = sub.add_parser("bundle", help="查看指定角色完整数据包（角色/记忆/图谱/世界书/人设）")
            p_bundle.add_argument("--character", "-c", required=True, help="角色名或 ID")

            p_convs = sub.add_parser("conversations", help="列出角色对话或读取指定对话消息")
            p_convs.add_argument("--character", "-c", help="角色名或 ID（列出对话时必填）")
            p_convs.add_argument("--read", dest="conv_id", help="读取指定 conversation_id 的消息")
            p_convs.add_argument("--offset", type=int, default=0, help="起始楼层")
            p_convs.add_argument("--limit", type=int, default=200, help="读取条数")

            p_snaps = sub.add_parser("snapshots", help="查看/创建/恢复快照")
            p_snaps.add_argument("--character", "-c", help="角色名或 ID")
            p_snaps.add_argument("--create", dest="create_reason", help="创建快照原因")
            p_snaps.add_argument("--restore", dest="restore_id", help="要恢复的 snapshot_id")

            args = parser.parse_args(argv)
            try:
                client = KairosRpClient()
                if args.cmd == "characters":
                    _dump(client.list_characters())
                elif args.cmd == "bundle":
                    char = client.find_character(args.character)
                    _dump(client.get_bundle(char["id"]))
                elif args.cmd == "conversations":
                    if args.conv_id:
                        _dump(client.get_conversation(args.conv_id, offset=args.offset, limit=args.limit))
                    else:
                        char = client.find_character(args.character)
                        _dump(client.list_conversations(char["id"]))
                elif args.cmd == "snapshots":
                    if args.restore_id:
                        _dump(client.restore_snapshot(args.restore_id))
                    elif args.create_reason:
                        char = client.find_character(args.character)
                        _dump(client.create_snapshot(char["id"], reason=args.create_reason))
                    else:
                        cid = client.find_character(args.character)["id"] if args.character else None
                        _dump(client.list_snapshots(cid))
                return 0
            except KairosRpError as e:
                print(f"[错误] {e}", file=sys.stderr)
                return 1


        if __name__ == "__main__":
            raise SystemExit(_main())
    """.trimIndent() + "\n"

    val DEFAULT_RP_TIMELINE_AUDIT_PY: String = """
        #!/usr/bin/env python3
        '''
        Kairos RP 实战脚本：全量对话时间线审计
        直连真库拉取指定角色的记忆与全部历史对话，抽出日期/时间、约定与地点切换，
        统计轮数与字数，并高亮疑似时间线回退/冲突点。
        用法：
          python3 /workspace/scripts/rp_timeline_audit.py --character <角色名或ID>
          python3 /workspace/scripts/rp_timeline_audit.py --character <角色名或ID> --output /workspace/exports/timeline_audit.md
        '''
        from __future__ import annotations

        import argparse
        import re
        import sys
        from pathlib import Path
        from typing import Any

        SCRIPT_DIR = Path(__file__).resolve().parent
        if str(SCRIPT_DIR) not in sys.path:
            sys.path.insert(0, str(SCRIPT_DIR))

        import kairos_rp as rp

        CN_NUM_MAP = {
            "零": 0, "一": 1, "二": 2, "两": 2, "三": 3, "四": 4,
            "五": 5, "六": 6, "七": 7, "八": 8, "九": 9, "十": 10,
        }

        RX_DAY_NUM = re.compile(r"第\s*(\d+|[一二三四五六七八九十百]{1,4})\s*[天日]")
        RX_FULL_DATE = re.compile(r"(?:\d{2,4}\s*年\s*)?\d{1,2}\s*月\s*\d{1,2}\s*[日号]")
        RX_WEEKDAY = re.compile(r"(?:周|星期|礼拜)[一二三四五六日天]")
        RX_CLOCK = re.compile(r"\b(?:[01]?\d|2[0-3]):[0-5]\d\b")
        RX_TIME_WORD = re.compile(
            r"凌晨|清晨|早上|上午|正午|中午|下午|傍晚|黄昏|入夜|晚上|深夜|午夜|半夜|次日|翌日|第二天|昨天|昨晚|今早|今晚|今夜|明天|明早|后天"
        )
        RX_PROMISE = re.compile(
            r"约定|答应|发誓|承诺|一定会|别忘了|记得来|明天见|明早见|今晚见|改天|下次|汇合|碰头|见面|出发|期限|截止|到期|倒计时"
        )
        RX_LOCATION = re.compile(
            r"(?:来到|回到|离开|抵达|前往|走进|走出|搬到|到达|赶到|回到家|抵达了)([^\s，。！？；：、“”\"'（）()]{1,12})"
        )

        DAY_PART_ORDER = {
            "凌晨": 0,
            "清晨": 1,
            "早上": 2,
            "今早": 2,
            "上午": 3,
            "正午": 4,
            "中午": 4,
            "下午": 5,
            "傍晚": 6,
            "黄昏": 6,
            "入夜": 7,
            "晚上": 8,
            "今晚": 8,
            "今夜": 8,
            "深夜": 9,
            "午夜": 10,
            "半夜": 10,
        }


        def parse_cn_or_int(raw: str) -> int | None:
            s = raw.strip()
            if s.isdigit():
                return int(s)
            total = 0
            current = 0
            for ch in s:
                if ch == "百":
                    total += (current or 1) * 100
                    current = 0
                elif ch == "十":
                    total += (current or 1) * 10
                    current = 0
                elif ch in CN_NUM_MAP:
                    current = CN_NUM_MAP[ch]
                else:
                    return None
            val = total + current
            return val if val > 0 else None


        def short_excerpt(text: str, start: int, end: int, radius: int = 32) -> str:
            left = max(0, start - radius)
            right = min(len(text), end + radius)
            body = " ".join(text[left:right].split())
            prefix = "..." if left > 0 else ""
            suffix = "..." if right < len(text) else ""
            return f"{prefix}{body}{suffix}"


        def extract_time_markers(text: str) -> list[tuple[str, int, int, str]]:
            found: list[tuple[str, int, int, str]] = []
            for label, rx in (
                ("日期", RX_FULL_DATE),
                ("第N天", RX_DAY_NUM),
                ("星期", RX_WEEKDAY),
                ("时刻", RX_CLOCK),
                ("时段", RX_TIME_WORD),
            ):
                for m in rx.finditer(text):
                    found.append((label, m.start(), m.end(), m.group(0)))
            found.sort(key=lambda item: item[1])
            # 同一位置避免重复重叠
            deduped: list[tuple[str, int, int, str]] = []
            last_end = -1
            for item in found:
                if item[1] < last_end:
                    continue
                deduped.append(item)
                last_end = item[2]
            return deduped


        def audit_character(client: rp.KairosRpClient, character_query: str | None) -> str:
            char = client.find_character(character_query)
            cid = char["id"]
            cname = char.get("name", cid)
            bundle = client.get_bundle(cid)
            convs = client.list_conversations(cid)

            total_msgs = 0
            total_chars = 0
            user_chars = 0
            asst_chars = 0
            timeline_events: list[dict[str, Any]] = []
            promise_events: list[dict[str, Any]] = []
            location_events: list[dict[str, Any]] = []
            conflicts: list[str] = []

            for conv in sorted(convs, key=lambda c: (int(c.get("updatedAt", 0)), str(c.get("id", "")))):
                conv_id = str(conv["id"])
                title = str(conv.get("title") or "未命名对话")
                _, messages = client.get_all_messages(conv_id, page_size=500)
                last_day_num: tuple[int, int, str] | None = None
                last_date: tuple[str, int] | None = None
                last_part: tuple[str, int, int] | None = None

                for msg in messages:
                    pos = int(msg.get("position", 0))
                    role = str(msg.get("role", "")).upper()
                    text = str(msg.get("text", "") or "")
                    total_msgs += 1
                    length = len(text)
                    total_chars += length
                    if role == "USER":
                        user_chars += length
                    elif role == "ASSISTANT":
                        asst_chars += length

                    if not text.strip():
                        continue

                    # 时间标记提取与回退检测
                    markers = extract_time_markers(text)
                    for label, s, e, token in markers[:4]:
                        timeline_events.append({
                            "title": title,
                            "pos": pos,
                            "role": role,
                            "label": label,
                            "token": token,
                            "excerpt": short_excerpt(text, s, e),
                        })
                        if label == "第N天":
                            num = parse_cn_or_int(token.replace("第", "").replace("天", "").replace("日", ""))
                            if num is not None:
                                if last_day_num is not None and num < last_day_num[0]:
                                    conflicts.append(
                                        f"天数疑似回退：【{title}】#{pos} 出现「{token}」，早于前文 #{last_day_num[1]} 的「{last_day_num[2]}」"
                                    )
                                if last_day_num is None or num != last_day_num[0]:
                                    last_day_num = (num, pos, token)
                                    last_part = None
                        elif label == "日期":
                            if last_date is not None and token != last_date[0]:
                                last_part = None
                            last_date = (token, pos)
                        elif label == "时段":
                            if token in ("次日", "翌日", "第二天", "明天", "明早", "后天"):
                                last_part = None
                            elif token in DAY_PART_ORDER:
                                order = DAY_PART_ORDER[token]
                                if (
                                    last_part is not None
                                    and pos - last_part[1] <= 3
                                    and order + 3 < last_part[2]
                                ):
                                    conflicts.append(
                                        f"同日时段跳变：【{title}】#{pos} 出现「{token}」，与邻近 #{last_part[1]} 的「{last_part[0]}」间隔较大，请核对是否跨日"
                                    )
                                last_part = (token, pos, order)

                    # 约定/承诺提取
                    for m in RX_PROMISE.finditer(text):
                        promise_events.append({
                            "title": title,
                            "pos": pos,
                            "role": role,
                            "token": m.group(0),
                            "excerpt": short_excerpt(text, m.start(), m.end(), radius=38),
                        })
                        break

                    # 地点切换提取
                    for m in RX_LOCATION.finditer(text):
                        place = m.group(1).strip()
                        if len(place) >= 2:
                            location_events.append({
                                "title": title,
                                "pos": pos,
                                "role": role,
                                "place": place,
                                "excerpt": short_excerpt(text, m.start(), m.end(), radius=28),
                            })
                            break

            # 记忆库中的时间/日期线索交叉核对
            mem_time_hints: list[str] = []
            for mem in bundle.get("memories", []) or []:
                mpath = str(mem.get("path", ""))
                mcontent = str(mem.get("content", "") or "")
                tokens = [t for _, _, _, t in extract_time_markers(mcontent)[:5]]
                if tokens:
                    mem_time_hints.append(f"- `{mpath}`: " + "、".join(dict.fromkeys(tokens)))

            lines: list[str] = [
                f"# 时间线与约定审计报告：{cname}",
                "",
                "## 概览统计",
                f"- 角色 ID：`{cid}`",
                f"- 历史对话数：{len(convs)} 条",
                f"- 总消息数：{total_msgs} 楼",
                f"- 总字数：{total_chars:,} 字符（用户 {user_chars:,} / 角色 {asst_chars:,}）",
                f"- 提取时间标记：{len(timeline_events)} 条 | 约定/承诺：{len(promise_events)} 条 | 地点切换：{len(location_events)} 条",
                f"- 疑似冲突/需核对项：{len(conflicts)} 条",
                "",
                "## 疑似时间线冲突高亮",
            ]
            if conflicts:
                for item in conflicts[:30]:
                    lines.append(f"- [需核对] {item}")
                if len(conflicts) > 30:
                    lines.append(f"- ... 其余 {len(conflicts) - 30} 条已省略")
            else:
                lines.append("- 未检测到明显的天数倒退或同日剧烈时段跳变。")

            lines.extend(["", "## 记忆档案中的时间线索"])
            if mem_time_hints:
                lines.extend(mem_time_hints[:15])
            else:
                lines.append("- 记忆档案中未检测到显式日期/时段关键词。")

            lines.extend(["", "## 时间线节点（最多展示前 60 条）"])
            for ev in timeline_events[:60]:
                lines.append(
                    f"- [{ev['title']} #{ev['pos']} {ev['role']}] **{ev['label']} `{ev['token']}`**：{ev['excerpt']}"
                )
            if not timeline_events:
                lines.append("- 未提取到显式时间标记。")

            lines.extend(["", "## 约定与承诺清单（最多展示前 40 条）"])
            for ev in promise_events[:40]:
                lines.append(
                    f"- [{ev['title']} #{ev['pos']} {ev['role']}] `{ev['token']}`：{ev['excerpt']}"
                )
            if not promise_events:
                lines.append("- 未提取到显式约定/承诺关键词。")

            lines.extend(["", "## 地点切换轨迹（最多展示前 30 条）"])
            for ev in location_events[:30]:
                lines.append(
                    f"- [{ev['title']} #{ev['pos']} {ev['role']}] -> **{ev['place']}**：{ev['excerpt']}"
                )
            if not location_events:
                lines.append("- 未提取到显式地点切换表达式。")

            return "\n".join(lines) + "\n"


        def main(argv: list[str] | None = None) -> int:
            parser = argparse.ArgumentParser(description="Kairos RP 全量对话时间线与约定审计")
            parser.add_argument("--character", "-c", help="角色名或 ID（仅有一个角色时可省略）")
            parser.add_argument("--output", "-o", help="可选：把 Markdown 报告保存到指定路径")
            args = parser.parse_args(argv)

            try:
                client = rp.KairosRpClient()
                report = audit_character(client, args.character)
                if args.output:
                    out_path = Path(args.output)
                    out_path.parent.mkdir(parents=True, exist_ok=True)
                    out_path.write_text(report, encoding="utf-8")
                    print(f"报告已保存至：{out_path}")
                print(report)
                return 0
            except rp.KairosRpError as e:
                print(f"[错误] {e}", file=sys.stderr)
                return 1


        if __name__ == "__main__":
            raise SystemExit(main())
    """.trimIndent() + "\n"

    val DEFAULT_RP_MEMORY_DEDUP_PY: String = """
        #!/usr/bin/env python3
        '''
        Kairos RP 实战脚本：记忆与关系图谱查重体检与安全清理
        默认仅输出预览报告（零写入）；加上 --apply 时通过 put_bundle 自动建快照并写回真库。
        用法：
          python3 /workspace/scripts/rp_memory_dedup.py --character <角色名或ID>
          python3 /workspace/scripts/rp_memory_dedup.py --character <角色名或ID> --apply
        '''
        from __future__ import annotations

        import argparse
        import difflib
        import re
        import sys
        from pathlib import Path
        from typing import Any

        SCRIPT_DIR = Path(__file__).resolve().parent
        if str(SCRIPT_DIR) not in sys.path:
            sys.path.insert(0, str(SCRIPT_DIR))

        import kairos_rp as rp

        PINNED_PATHS = {"/core.md", "/state.md", "/profile.md", "/preferences.md"}


        def normalize_text(text: str) -> str:
            return re.sub(r"[\s，。！？、；：:\"'“”‘’（）()\[\]【】\-—_]+", "", text.lower())


        def split_frontmatter(content: str) -> tuple[str, str]:
            if not content.startswith("---\n") and not content.startswith("---\r\n"):
                return "", content
            lines = content.splitlines(keepends=True)
            for idx in range(1, len(lines)):
                if lines[idx].strip() == "---":
                    return "".join(lines[: idx + 1]), "".join(lines[idx + 1 :])
            return "", content


        def split_paragraphs(body: str) -> list[str]:
            blocks = re.split(r"\n{2,}", body.strip())
            return [b.strip() for b in blocks if b.strip()]


        def is_heading_only(paragraph: str) -> bool:
            lines = [ln.strip() for ln in paragraph.splitlines() if ln.strip()]
            return bool(lines) and all(ln.startswith("#") for ln in lines)


        def analyze_memories(
            memories: list[dict[str, Any]],
            similarity: float,
            min_chars: int,
        ) -> tuple[list[dict[str, Any]], list[str], list[str], list[str]]:
            seen: list[tuple[str, str, str]] = []  # (path, norm, raw)
            dup_reports: list[str] = []
            short_reports: list[str] = []
            delete_paths: list[str] = []
            cleaned_memories: list[dict[str, Any]] = []

            for mem in sorted(memories, key=lambda m: (str(m.get("path", "")) not in PINNED_PATHS, str(m.get("path", "")))):
                path = str(mem.get("path", ""))
                content = str(mem.get("content", "") or "")
                fm, body = split_frontmatter(content)
                stripped = body.strip()

                if len(stripped) < min_chars:
                    if path in PINNED_PATHS:
                        short_reports.append(f"`{path}` 内容较短/为空（{len(stripped)} 字符），属核心固定文件，仅提醒不自动删除。")
                        cleaned_memories.append({"path": path, "content": content})
                    else:
                        short_reports.append(f"`{path}` 内容过短/为空（{len(stripped)} 字符），标记为可清理空文件。")
                        delete_paths.append(path)
                    continue

                paragraphs = split_paragraphs(body)
                kept: list[str] = []
                file_changed = False
                for para in paragraphs:
                    if is_heading_only(para):
                        kept.append(para)
                        continue
                    norm = normalize_text(para)
                    if len(norm) < max(12, min_chars):
                        kept.append(para)
                        continue

                    dup_of: tuple[str, float] | None = None
                    for prev_path, prev_norm, _ in seen:
                        if norm == prev_norm:
                            dup_of = (prev_path, 1.0)
                            break
                        if min(len(norm), len(prev_norm)) / max(len(norm), len(prev_norm)) >= similarity - 0.15:
                            ratio = difflib.SequenceMatcher(None, norm, prev_norm).ratio()
                            if ratio >= similarity:
                                dup_of = (prev_path, ratio)
                                break

                    if dup_of is not None:
                        preview = " ".join(para.split())[:60]
                        dup_reports.append(
                            f"`{path}` 与 `{dup_of[0]}` 高度重复（相似度 {dup_of[1]:.2f}）：{preview}"
                        )
                        file_changed = True
                        continue

                    seen.append((path, norm, para))
                    kept.append(para)

                new_body = "\n\n".join(kept).strip()
                if file_changed:
                    new_content = f"{fm}{new_body}\n" if fm else f"{new_body}\n"
                    cleaned_memories.append({"path": path, "content": new_content})
                else:
                    cleaned_memories.append({"path": path, "content": content})

            return cleaned_memories, dup_reports, short_reports, delete_paths


        def analyze_graph(graph: dict[str, Any]) -> tuple[dict[str, Any], list[str], list[str]]:
            nodes = list(graph.get("nodes", []) or [])
            edges = list(graph.get("edges", []) or [])

            # 1. 重复边去重（保留 updatedAt 最新或 excerpt 最长的一条）
            edge_groups: dict[tuple[str, str, str, bool], list[dict[str, Any]]] = {}
            for edge in edges:
                key = (
                    str(edge.get("fromId") or edge.get("from") or ""),
                    str(edge.get("toId") or edge.get("to") or ""),
                    normalize_text(str(edge.get("relation", ""))),
                    bool(edge.get("isCurrent", True)),
                )
                edge_groups.setdefault(key, []).append(edge)

            kept_edges: list[dict[str, Any]] = []
            dup_edge_reports: list[str] = []
            for _, group in edge_groups.items():
                if len(group) == 1:
                    kept_edges.append(group[0])
                    continue
                group_sorted = sorted(
                    group,
                    key=lambda e: (int(e.get("updatedAt", 0) or 0), len(str(e.get("excerpt", "") or ""))),
                    reverse=True,
                )
                winner = group_sorted[0]
                kept_edges.append(winner)
                for dropped in group_sorted[1:]:
                    dup_edge_reports.append(
                        f"重复边：{dropped.get('from', dropped.get('fromId'))} --[{dropped.get('relation')}]--> "
                        f"{dropped.get('to', dropped.get('toId'))} (isCurrent={dropped.get('isCurrent', True)})"
                    )

            # 2. 孤立节点检测（在去重后的边集合中入度+出度均为 0）
            connected_ids: set[str] = set()
            for edge in kept_edges:
                fid = str(edge.get("fromId", ""))
                tid = str(edge.get("toId", ""))
                if fid:
                    connected_ids.add(fid)
                if tid:
                    connected_ids.add(tid)

            kept_nodes: list[dict[str, Any]] = []
            orphan_reports: list[str] = []
            for node in nodes:
                nid = str(node.get("id", ""))
                if nid and nid in connected_ids:
                    kept_nodes.append(node)
                else:
                    orphan_reports.append(
                        f"孤立节点：`{node.get('name', nid)}` (type={node.get('type', '?')}, id={nid})"
                    )

            cleaned_graph = {
                "nodes": kept_nodes,
                "edges": kept_edges,
            }
            return cleaned_graph, dup_edge_reports, orphan_reports


        def main(argv: list[str] | None = None) -> int:
            parser = argparse.ArgumentParser(description="Kairos RP 记忆与关系图谱查重体检脚本")
            parser.add_argument("--character", "-c", help="角色名或 ID")
            parser.add_argument("--similarity", type=float, default=0.85, help="段落去重相似度阈值（默认 0.85）")
            parser.add_argument("--min-chars", type=int, default=8, help="空/过短文件阈值字符数（默认 8）")
            parser.add_argument("--apply", action="store_true", help="真正执行清理并写回真库（自动建快照）")
            args = parser.parse_args(argv)

            if not (0.5 <= args.similarity <= 1.0):
                print("[错误] --similarity 必须在 0.5 到 1.0 之间。", file=sys.stderr)
                return 1

            try:
                client = rp.KairosRpClient()
                char = client.find_character(args.character)
                cid = char["id"]
                cname = char.get("name", cid)
                bundle = client.get_bundle(cid)
                memories = list(bundle.get("memories", []) or [])
                graph = dict(bundle.get("graph", {}) or {})

                cleaned_mems, dup_mems, short_mems, delete_paths = analyze_memories(
                    memories, similarity=args.similarity, min_chars=args.min_chars
                )
                cleaned_graph, dup_edges, orphans = analyze_graph(graph)

                print(f"# 记忆与关系图谱体检报告：{cname}")
                print(f"- 模式：{'执行清理 (--apply)' if args.apply else '只读预览（加 --apply 后生效）'}")
                print(f"- 记忆文件数：{len(memories)} | 重复段落：{len(dup_mems)} | 空/过短提示：{len(short_mems)}")
                print(
                    f"- 图谱节点：{len(graph.get('nodes', []))} | 孤立节点：{len(orphans)} | "
                    f"图谱边：{len(graph.get('edges', []))} | 重复边：{len(dup_edges)}"
                )

                if dup_mems:
                    print("\n## 重复记忆段落")
                    for item in dup_mems:
                        print(f"- {item}")
                if short_mems:
                    print("\n## 空或过短记忆文件")
                    for item in short_mems:
                        print(f"- {item}")
                if dup_edges:
                    print("\n## 重复关系边")
                    for item in dup_edges:
                        print(f"- {item}")
                if orphans:
                    print("\n## 孤立图谱节点")
                    for item in orphans:
                        print(f"- {item}")

                has_changes = bool(dup_mems or delete_paths or dup_edges or orphans)
                if not has_changes:
                    print("\n结果非常干净，未发现需要清理的重复项或孤立节点。")
                    return 0

                if not args.apply:
                    print("\n提示：当前仅预览，未修改真库。确认无误后附加 `--apply` 即可自动建快照并安全清理。")
                    return 0

                payload: dict[str, Any] = {
                    "memories": cleaned_memories_for_api(cleaned_mems),
                    "replaceAllMemories": bool(delete_paths),
                    "graph": cleaned_graph,
                    "reason": "rp_memory_dedup_apply",
                }
                resp = client.put_bundle(cid, payload)
                snap_id = resp.get("snapshot_id", "")
                print(f"\n已完成安全清理并写回真库。snapshot_id={snap_id}")
                if snap_id:
                    print(f"如需回滚，可执行：python3 /workspace/scripts/kairos_rp.py snapshots --restore {snap_id}")
                return 0
            except rp.KairosRpError as e:
                print(f"[错误] {e}", file=sys.stderr)
                return 1


        def cleaned_memories_for_api(items: list[dict[str, Any]]) -> list[dict[str, Any]]:
            return [{"path": str(m["path"]), "content": str(m["content"])} for m in items]


        if __name__ == "__main__":
            raise SystemExit(main())
    """.trimIndent() + "\n"

    val DEFAULT_RP_IMPORT_LORE_PY: String = """
        #!/usr/bin/env python3
        '''
        Kairos RP 实战脚本：外部角色卡 / 世界书 / Markdown 设定清洗入库
        支持解析工作区内的 Markdown 分节文本或 SillyTavern/酒馆 JSON 角色卡与世界书，
        去重清洗并输出预览；加上 --apply 时通过 put_bundle 自动建快照并写入 Kairos 真库。
        用法：
          python3 /workspace/scripts/rp_import_lore.py --file lore.json --character <角色名或ID>
          python3 /workspace/scripts/rp_import_lore.py --file lore.md --character <角色名或ID> --target memory --apply
        '''
        from __future__ import annotations

        import argparse
        import hashlib
        import json
        import re
        import sys
        import uuid
        from pathlib import Path
        from typing import Any

        SCRIPT_DIR = Path(__file__).resolve().parent
        if str(SCRIPT_DIR) not in sys.path:
            sys.path.insert(0, str(SCRIPT_DIR))

        import kairos_rp as rp

        MAX_MEMORY_BYTES = 512 * 1024
        RX_KEY_LINE = re.compile(r"^\s*(?:关键词|触发词|keys?|keywords?)\s*[：:]\s*(.+)", re.IGNORECASE)
        RX_HEADING = re.compile(r"^(#{1,3})\s+(.+?)\s*\Z")


        def resolve_input_file(raw_path: str) -> Path:
            p = Path(raw_path)
            if p.is_absolute():
                return p
            ws_candidate = Path("/workspace") / p
            if ws_candidate.exists():
                return ws_candidate
            return p.resolve()


        def clean_content(text: str) -> str:
            text = text.replace("\r\n", "\n").replace("\r", "\n").strip()
            text = re.sub(r"\n{3,}", "\n\n", text)
            return text


        def normalize_key(text: str) -> str:
            return re.sub(r"\s+", "", text.lower())


        def split_keys(raw: Any) -> list[str]:
            if isinstance(raw, list):
                items = [str(x).strip() for x in raw]
            elif isinstance(raw, str):
                items = [x.strip() for x in re.split(r"[,，、;；|]", raw)]
            else:
                items = []
            out: list[str] = []
            seen: set[str] = set()
            for it in items:
                if not it:
                    continue
                k = it.lower()
                if k in seen:
                    continue
                seen.add(k)
                out.append(it)
            return out


        def slugify(text: str) -> str:
            cleaned = re.sub(r"[^a-zA-Z0-9\u4e00-\u9fff_-]+", "-", text.strip()).strip("-_")
            if not cleaned:
                cleaned = hashlib.sha1(text.encode("utf-8")).hexdigest()[:8]
            return cleaned[:48]


        def parse_markdown_sections(raw: str, default_name: str) -> tuple[str, list[dict[str, Any]]]:
            sections: list[dict[str, Any]] = []
            current_title = default_name
            current_lines: list[str] = []

            def flush() -> None:
                if not current_lines:
                    return
                keys: list[str] = []
                body_lines: list[str] = []
                for ln in current_lines:
                    m = RX_KEY_LINE.match(ln)
                    if m and not body_lines:
                        keys.extend(split_keys(m.group(1)))
                        continue
                    body_lines.append(ln)
                content = clean_content("\n".join(body_lines))
                if not content:
                    return
                if not keys and current_title:
                    keys = [current_title.strip()]
                sections.append({
                    "name": current_title.strip() or f"设定条目 {len(sections) + 1}",
                    "keywords": keys,
                    "secondaryKeys": [],
                    "content": content,
                    "constantActive": False,
                    "selective": False,
                    "enabled": True,
                })

            for line in raw.replace("\r\n", "\n").splitlines():
                m = RX_HEADING.match(line)
                if m:
                    flush()
                    current_title = m.group(2).strip()
                    current_lines = []
                else:
                    current_lines.append(line)
            flush()
            return default_name, sections


        def _convert_st_entry(entry: dict[str, Any], idx: int) -> dict[str, Any] | None:
            content = clean_content(str(entry.get("content") or ""))
            if not content:
                return None
            raw_keys = entry.get("keys") if "keys" in entry else entry.get("key", [])
            keys = split_keys(raw_keys)
            sec_keys = split_keys(entry.get("secondary_keys") if "secondary_keys" in entry else entry.get("keysecondary", []))
            name = str(entry.get("comment") or entry.get("name") or "").strip()
            if not name:
                name = keys[0] if keys else f"条目 {idx + 1}"
            enabled = not bool(entry.get("disable", False))
            if "enabled" in entry:
                enabled = bool(entry.get("enabled"))
            constant = bool(entry.get("constant", False))
            selective = bool(entry.get("selective", False)) and bool(sec_keys)
            return {
                "name": name,
                "keywords": keys if keys else ([name] if not constant else []),
                "secondaryKeys": sec_keys,
                "content": content,
                "constantActive": constant,
                "selective": selective,
                "enabled": enabled,
            }


        def parse_json_payload(data: Any, default_name: str) -> tuple[str, list[dict[str, Any]]]:
            entries_raw: list[Any] = []
            book_name = default_name

            if isinstance(data, list):
                entries_raw = data
            elif isinstance(data, dict):
                # SillyTavern Character Card V2 / V3
                card_data = data.get("data") if isinstance(data.get("data"), dict) else data
                char_book = card_data.get("character_book") if isinstance(card_data.get("character_book"), dict) else None
                if char_book is not None:
                    book_name = str(char_book.get("name") or card_data.get("name") or default_name).strip()
                    raw_e = char_book.get("entries", [])
                    entries_raw = list(raw_e.values()) if isinstance(raw_e, dict) else (raw_e if isinstance(raw_e, list) else [])
                elif "entries" in data:
                    book_name = str(data.get("name") or default_name).strip()
                    raw_e = data.get("entries", [])
                    entries_raw = list(raw_e.values()) if isinstance(raw_e, dict) else (raw_e if isinstance(raw_e, list) else [])
                else:
                    # 普通角色卡字段兜底转成设定条目
                    char_name = str(card_data.get("name") or default_name).strip()
                    book_name = char_name
                    for field, label in (
                        ("description", "基础设定"),
                        ("personality", "性格特征"),
                        ("scenario", "场景背景"),
                        ("creator_notes", "作者备注"),
                        ("system_prompt", "系统提示"),
                    ):
                        val = clean_content(str(card_data.get(field) or ""))
                        if val:
                            entries_raw.append({
                                "name": f"{char_name}-{label}",
                                "keys": [char_name],
                                "content": val,
                                "constant": field in ("description", "personality"),
                                "enabled": True,
                            })

            parsed: list[dict[str, Any]] = []
            for idx, raw_entry in enumerate(entries_raw):
                if isinstance(raw_entry, dict):
                    converted = _convert_st_entry(raw_entry, idx)
                    if converted is not None:
                        parsed.append(converted)
            return book_name, parsed


        def parse_input_file(path: Path) -> tuple[str, list[dict[str, Any]]]:
            if not path.exists():
                raise rp.KairosRpError(f"未找到输入文件：{path}")
            raw = path.read_text(encoding="utf-8", errors="replace")
            default_name = path.stem or "外部导入设定"
            if path.suffix.lower() == ".json":
                try:
                    data = json.loads(raw)
                except json.JSONDecodeError as e:
                    raise rp.KairosRpError(f"JSON 解析失败：{e}") from e
                return parse_json_payload(data, default_name)
            return parse_markdown_sections(raw, default_name)


        def dedup_items(
            items: list[dict[str, Any]],
            existing_signatures: set[str],
        ) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
            kept: list[dict[str, Any]] = []
            skipped: list[dict[str, Any]] = []
            seen = set(existing_signatures)
            for item in items:
                sig_name = normalize_key(item["name"])
                sig_body = hashlib.sha1(normalize_key(item["content"]).encode("utf-8")).hexdigest()[:16]
                sig = f"{sig_name}:{sig_body}"
                if sig in seen or sig_body in seen:
                    skipped.append(item)
                    continue
                seen.add(sig)
                seen.add(sig_body)
                kept.append(item)
            return kept, skipped


        def to_kairos_regex_entry(item: dict[str, Any]) -> dict[str, Any]:
            return {
                "id": str(uuid.uuid4()),
                "name": item["name"],
                "enabled": bool(item.get("enabled", True)),
                "priority": 0,
                "position": "after_system_prompt",
                "content": item["content"],
                "injectDepth": 4,
                "role": "user",
                "keywords": list(item.get("keywords", [])),
                "secondaryKeys": list(item.get("secondaryKeys", [])),
                "selective": bool(item.get("selective", False)),
                "selectiveLogic": "and_any",
                "useRegex": False,
                "caseSensitive": False,
                "matchWholeWords": False,
                "scanDepth": 4,
                "constantActive": bool(item.get("constantActive", False)),
                "probability": 100,
                "useProbability": False,
                "sticky": 0,
                "cooldown": 0,
                "delay": 0,
            }


        def main(argv: list[str] | None = None) -> int:
            parser = argparse.ArgumentParser(description="Kairos RP 外部角色卡/世界书清洗入库脚本")
            parser.add_argument("--file", "-f", required=True, help="工作区相对路径或绝对路径（支持 .md / .txt / .json）")
            parser.add_argument("--character", "-c", help="目标角色名或 ID")
            parser.add_argument("--target", choices=("lorebook", "memory"), default="lorebook", help="导入目标（默认 lorebook）")
            parser.add_argument("--book-name", help="可选：自定义世界书名称")
            parser.add_argument("--apply", action="store_true", help="真正写入 Kairos 真库（自动建快照）")
            args = parser.parse_args(argv)

            try:
                input_path = resolve_input_file(args.file)
                detected_name, parsed_items = parse_input_file(input_path)
                book_name = (args.book_name or detected_name).strip() or "外部导入设定"

                client = rp.KairosRpClient()
                char = client.find_character(args.character)
                cid = char["id"]
                cname = char.get("name", cid)
                bundle = client.get_bundle(cid)

                existing_sigs: set[str] = set()
                if args.target == "lorebook":
                    for lb in bundle.get("lorebooks", []) or []:
                        for entry in lb.get("entries", []) or []:
                            sig_name = normalize_key(str(entry.get("name", "")))
                            sig_body = hashlib.sha1(normalize_key(str(entry.get("content", ""))).encode("utf-8")).hexdigest()[:16]
                            existing_sigs.add(f"{sig_name}:{sig_body}")
                            existing_sigs.add(sig_body)
                else:
                    for mem in bundle.get("memories", []) or []:
                        body = normalize_key(str(mem.get("content", "")))
                        if body:
                            existing_sigs.add(hashlib.sha1(body.encode("utf-8")).hexdigest()[:16])

                to_add, skipped = dedup_items(parsed_items, existing_sigs)

                print(f"# 外部设定清洗预览：{input_path.name} -> {cname}")
                print(f"- 模式：{'写入真库 (--apply)' if args.apply else '只读预览（加 --apply 后生效）'}")
                print(f"- 目标：{args.target} | 名称：{book_name}")
                print(f"- 解析条目：{len(parsed_items)} | 拟导入：{len(to_add)} | 去重跳过：{len(skipped)}")

                if to_add:
                    print("\n## 拟导入条目")
                    for idx, item in enumerate(to_add[:40], 1):
                        keys = "、".join(item["keywords"]) if item["keywords"] else ("常驻" if item["constantActive"] else "无")
                        preview = " ".join(item["content"].split())[:60]
                        print(f"{idx}. **{item['name']}** [触发词: {keys}] ({len(item['content'])} 字) — {preview}")
                    if len(to_add) > 40:
                        print(f"... 其余 {len(to_add) - 40} 条已省略")

                if skipped:
                    print("\n## 已去重跳过")
                    for item in skipped[:20]:
                        print(f"- {item['name']}")

                if not to_add:
                    print("\n无可新增的条目，无需写入。")
                    return 0

                if not args.apply:
                    print("\n提示：当前仅预览，未修改真库。确认无误后附加 `--apply` 即可自动建快照并入库。")
                    return 0

                if args.target == "lorebook":
                    existing_books = list(bundle.get("lorebooks", []) or [])
                    target_book = next((b for b in existing_books if str(b.get("name", "")).strip() == book_name), None)
                    new_entries = [to_kairos_regex_entry(item) for item in to_add]
                    if target_book is not None:
                        updated_book = dict(target_book)
                        updated_book["entries"] = list(target_book.get("entries", []) or []) + new_entries
                    else:
                        updated_book = {
                            "id": str(uuid.uuid4()),
                            "name": book_name,
                            "description": f"由 rp_import_lore.py 从 {input_path.name} 清洗导入",
                            "enabled": True,
                            "entries": new_entries,
                        }
                    resp = client.put_bundle(cid, {
                        "lorebooks": [updated_book],
                        "reason": f"rp_import_lore:{book_name}",
                    })
                else:
                    mem_path = f"/topics/imported-{slugify(book_name)}.md"
                    md_lines = [f"# {book_name}", ""]
                    for item in to_add:
                        md_lines.append(f"## {item['name']}")
                        if item["keywords"]:
                            md_lines.append(f"关键词: {', '.join(item['keywords'])}")
                        md_lines.append("")
                        md_lines.append(item["content"])
                        md_lines.append("")
                    md_content = "\n".join(md_lines).strip() + "\n"
                    if len(md_content.encode("utf-8")) > MAX_MEMORY_BYTES:
                        raise rp.KairosRpError(
                            f"生成记忆文件 {mem_path} 超过 512KB 上限，请改用 --target lorebook 或拆分输入文件。"
                        )
                    resp = client.put_bundle(cid, {
                        "memories": [{"path": mem_path, "content": md_content}],
                        "replaceAllMemories": False,
                        "reason": f"rp_import_lore:{mem_path}",
                    })

                snap_id = resp.get("snapshot_id", "")
                print(f"\n已成功写入 Kairos 真库。snapshot_id={snap_id}")
                if snap_id:
                    print(f"如需回滚，可执行：python3 /workspace/scripts/kairos_rp.py snapshots --restore {snap_id}")
                return 0
            except rp.KairosRpError as e:
                print(f"[错误] {e}", file=sys.stderr)
                return 1


        if __name__ == "__main__":
            raise SystemExit(main())
    """.trimIndent() + "\n"

    val DEFAULT_SCRIPTS_README: String = """
        # /workspace/scripts — Kairos RP 直连脚本与自定义轮子工坊

        所有脚本默认通过环境变量 `KAIROS_RP_API` 与 `KAIROS_RP_TOKEN` 直连 Kairos 本机真库，零第三方依赖，无需手动同步镜像。

        ## 开箱预置脚本
        - `kairos_rp.py`：直连底座库与 CLI（`python3 /workspace/scripts/kairos_rp.py characters`）
        - `rp_timeline_audit.py`：全量对话时间线、约定与冲突审计（`--character <名或ID> [--output <路径>]`）
        - `rp_memory_dedup.py`：记忆与图谱去重/孤立项体检（`--character <名或ID> [--apply]`）
        - `rp_import_lore.py`：外部 Markdown/酒馆 JSON 角色卡与世界书清洗入库（`--file <路径> --character <名或ID> [--target lorebook|memory] [--apply]`）
    """.trimIndent() + "\n"

    val DEFAULT_SCRIPTS: Map<String, String> = linkedMapOf(
        "scripts/kairos_rp.py" to DEFAULT_KAIROS_RP_PY,
        "scripts/rp_timeline_audit.py" to DEFAULT_RP_TIMELINE_AUDIT_PY,
        "scripts/rp_memory_dedup.py" to DEFAULT_RP_MEMORY_DEDUP_PY,
        "scripts/rp_import_lore.py" to DEFAULT_RP_IMPORT_LORE_PY,
        "scripts/README.md" to DEFAULT_SCRIPTS_README,
    )
}
