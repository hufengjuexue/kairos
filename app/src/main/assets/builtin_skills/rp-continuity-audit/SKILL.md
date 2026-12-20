---
name: rp-continuity-audit
description: Audit long RP transcripts across one or multiple characters for foreshadowing, timeline contradictions, promises, and location jumps using native rp_conversation/rp_memory/rp_graph tools and the live PRoot script rp_timeline_audit.py.
---

# RP 长文伏笔与时间线一致性审计

当用户想检查历史 RP 记录中的伏笔是否回收、时间线/约定/地点切换/人物关系是否前后矛盾，或跨角色核对共同世界观事实时使用本技能。

## 推荐审计步骤

1. **大批量全量扫描（优先用 PRoot 直连脚本）**：
   环境变量 `KAIROS_RP_API` 与 `KAIROS_RP_TOKEN` 已自动注入，无需手动同步镜像：
   ```bash
   python3 /workspace/scripts/rp_timeline_audit.py --character "<角色名或ID>"
   # 可选：同时落盘 Markdown 报告
   python3 /workspace/scripts/rp_timeline_audit.py --character "<角色名或ID>" --output /workspace/exports/timeline_audit.md
   ```
   定向核对某个关键词/道具/伏笔时，直接用原生 `rp_conversation` 按关键词或正则检索具体楼层。
2. **交叉核对记忆与关系图谱**：
   - 用 `rp_memory` 和 `rp_graph` 对比对话原文证据（精确对话标题 + `#楼层号`），重点排查：
     - 已埋下但尚未回收的伏笔；
     - 天数回退、时段跳变、约定未兑现、地点或伤势前后矛盾；
     - 记忆档案中已过时或漏记的事实。
3. **交付结构化审计报告**：
   - 每条结论附带角色名、对话标题、`#楼层号` 与原文短摘录。
   - 如需修复记忆或图谱，经确认后通过 `rp_memory` / `rp_graph` 写入并附上 `snapshot_id`（可随时用 `rp_snapshot` 回滚）。

## 沉淀专属审计工具
若用户希望长期维护「伏笔账本」「好感度/资金/伤势表」等自定义检查逻辑，直接基于 `/workspace/scripts/kairos_rp.py` 在 `/workspace/scripts/` 新建可复用脚本并登记到 `/workspace/AGENTS.md`。
