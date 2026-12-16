---
name: rp-memory-workshop
description: Inspect RP conversation history with Python/rg, update character memories and temporal relationship graphs safely via rp_memory_* / rp_graph_* tools, and report a transparent summary for user review and revision.
---

# RP 记忆与关系图谱工坊整理

当用户在工作区要求整理、总结、复盘某个角色（或多个联动角色）的记忆与关系图谱，或从记忆页「手动做梦」跳入时使用本技能。

## 核心工作流（白盒可审计）

1. **刷新数据并摸清增量**：
   - 如需要最新记录，先调用 `rp_sync_data`。
   - 运行开箱即用的白盒脚本查看角色统计与未整理更新：
     ```bash
     python3 /builtin_skills/rp-memory-workshop/scripts/rp_inspect.py --list
     python3 /builtin_skills/rp-memory-workshop/scripts/rp_inspect.py --character "<角色名>" --pending
     ```
   - 如需精读具体某条长对话的某一段楼层，使用：
     ```bash
     python3 /builtin_skills/rp-memory-workshop/scripts/rp_inspect.py --character "<角色名>" --conv "<conversation_id>" --from 0 --limit 40
     ```

2. **对照现有记忆与图谱**：
   - 调用 `rp_memory_list` + `rp_memory_read` 读取当前 `/core.md`、`/state.md` 及相关专题记忆，拿到最新 `version`。
   - 读取 `/workspace/.kairos/rp/characters/<slug>/graph.json` 或调用 `rp_graph_recall` 检查已有实体与当前关系边，避免重复建点或遗漏需要更替（supersede）的旧关系。

3. **精准落库（绝不直接改 `.kairos/rp/` 镜像）**：
   - 长期核心身份/重大设定放 `/core.md`，当前阶段状态/短期关系与未了事项放 `/state.md`，大型专题按 `/topics/<topic>.md` 分类。
   - 统一通过 `rp_memory_write` / `rp_memory_str_replace` / `rp_memory_append` / `rp_memory_delete` 写库。
   - 关系演变（例如敌对 -> 同盟、物品易手、位置转移、誓约兑现/破裂）使用 `rp_graph_upsert` 并正确传递 `supersede_edge_ids` 或 `replace_relation_types`，保留历史时间线。
   - 若剧情中诞生了值得长期触发的新地点、势力、设定或术语，可用 `rp_lorebook_upsert_entry` 整理进世界书并绑定对应角色。
   - 若涉及多角色同世界观联动（例如 A 角色线发生了影响全局的大事件），先核对 A 角色对话原文，再同步用 `rp_memory_*` / `rp_graph_*` / 共享世界书更新 A 与 B 多个角色。
   - 若老对话已超过十几万字且用户希望“换幕/开新章续演”，可调用 `rp_create_continuation_chat` 带着前情提要与无缝开场白在前台直接建好下一幕对话。
   - 整理完成后，询问或直接调用 `rp_mark_dream_done` 推进对应角色的整理游标，防止重复扫描。

4. **透明汇报，方便当面返工**：
   - 明确列出：本次检查了哪几条对话（含楼层范围）、新增/修改/删除了哪些记忆条目、新增/更替了哪些关系图谱边。
   - 如果用户不满意任何细节，直接按反馈二次修订。

## 鼓励自造轮子
`scripts/rp_inspect.py` 是完全白盒的示范脚本。若用户需要按特定规则筛选剧情（例如只提取好感度变化、物品清单或特定阵营事件），请直接参考它并在 `/workspace/scripts/` 下编写专属 Python 脚本，并记录到 `/workspace/AGENTS.md`。
