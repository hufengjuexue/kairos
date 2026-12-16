---
name: rp-continuity-audit
description: Audit long RP transcripts (tens or hundreds of thousands of words) across one or multiple characters to check foreshadowing, timeline contradictions, item/injury tracking, and canon consistency using rg and Python.
---

# RP 长文伏笔与时间线一致性审计

当用户想检查几十万字历史 RP 记录中的伏笔是否回收、人物称呼/时间线/道具/伤势/地点是否前后矛盾、或跨角色核对共同世界观事实时使用本技能。

## 推荐审计步骤

1. **用白盒检索脚本全量扫描（严禁凭记忆瞎猜）**：
   ```bash
   python3 /builtin_skills/rp-continuity-audit/scripts/rp_search.py --query "关键词1|关键词2" --context 120
   ```
   也可以按角色过滤：
   ```bash
   python3 /builtin_skills/rp-continuity-audit/scripts/rp_search.py --character "<角色名>" --query "<正则或关键词>" --max-hits 60
   ```
   或者直接用超快的 `rg` 扫描原始 Markdown：
   ```bash
   rg -n -C 2 "关键词" /workspace/.kairos/rp/characters/
   ```

2. **交叉核对记忆与关系图谱**：
   - 脚本会同时输出匹配到的角色记忆片段与图谱历史边（含 `is_current=false` 的演变记录）。
   - 将对话原文证据（标注精确对话标题与 `#楼层号`）与当前记忆/图谱对比，找出：
     - 已埋下但尚未回收的伏笔；
     - 前后时间、地点、物品归属、称呼或伤势的冲突；
     - 记忆库中已过时或漏记的事实。

3. **交付结构化审计报告**：
   - 每条结论必须附带具体证据来源（角色名 + 对话名 + `#楼层号` + 原文短摘录）。
   - 若发现记忆或图谱需要修正，征得确认后用 `rp_memory_*` / `rp_graph_*` 安全修复；也可以应用户要求把报告保存到 `/workspace/exports/`。

## 鼓励自造轮子
若用户想为某个长篇世界观长期维护「伏笔清单」「道具/资金账本」或「好感度/伤势状态表」，请参考 `scripts/rp_search.py` 在 `/workspace/scripts/` 编写专属审计脚本并登记进 `/workspace/AGENTS.md`。
