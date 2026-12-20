---
name: rp-memory-workshop
description: Organize RP memories, temporal relationship graphs, lorebooks, and conversation cursors directly via the 7 native rp_* tools, or batch-clean via PRoot scripts (/workspace/scripts/kairos_rp.py) with automatic rollback snapshots.
---

# RP 记忆与关系图谱工坊整理

当用户在工作区要求整理、总结、复盘或体检某个角色（或多个联动角色）的记忆与关系图谱，或从记忆页「手动做梦」跳入时使用本技能。

## 双轨工作流（零手动同步）

- **高频常规读写（原生快车道）**：直接调用 7 个精简原生工具 `rp_character`、`rp_conversation`、`rp_memory`、`rp_graph`、`rp_lorebook`、`rp_persona`、`rp_snapshot`。
- **大批量扫描 / 去重体检 / 自造工具（PRoot 脚本直连）**：通过 `workspace_shell` 调用 `/workspace/scripts/kairos_rp.py`（环境变量 `KAIROS_RP_API` 与 `KAIROS_RP_TOKEN` 已自动注入，直接读写本机真库，无需手动同步）。

## 推荐步骤

1. **摸清增量与原文**：
   - 用 `rp_conversation` 列出待整理对话并精读具体楼层，或按关键词/正则跨对话检索伏笔与台词。
2. **对照现有记忆与图谱**：
   - 用 `rp_memory` 读取全部记忆文件（`/core.md`、`/state.md` 及 `/topics/*.md`），用 `rp_graph` 导出完整节点与边，避免重复建点或遗漏需要更替（supersede）的旧关系。
   - 若记忆文件较多需要批量查重与孤立节点体检，可直接跑开箱脚本：
     ```bash
     python3 /workspace/scripts/rp_memory_dedup.py --character "<角色名或ID>"
     # 预览确认无误后再加 --apply（自动建快照写回）
     python3 /workspace/scripts/rp_memory_dedup.py --character "<角色名或ID>" --apply
     ```
3. **精准落库（自动留快照，可随时回滚）**：
   - 长期核心身份/重大设定放 `/core.md`，当前阶段状态/未了事项放 `/state.md`，大型专题放 `/topics/<topic>.md`。
   - 关系演变用 `rp_graph` 更替旧边保留历史时间线；脏节点/重复节点安全合并或清理。
   - 地点、势力与术语用 `rp_lorebook` 整理并绑定角色；角色卡改动用 `rp_character`；需要换幕续演时用 `rp_conversation` 创建续写对话；整理完推进整理游标。
4. **透明汇报，附带 `snapshot_id`**：
   - 列出检查过的对话与楼层范围、修改/清理的记忆与图谱条目、以及工具或脚本返回的 `snapshot_id`（可随时用 `rp_snapshot` 一键回滚）。
