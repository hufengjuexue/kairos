---
name: rp-story-compiler
description: Compile RP conversation transcripts into clean novel chapters or lore documents saved in /workspace/exports/, and clean/import external lorebooks or SillyTavern character cards straight into Kairos live DB.
---

# RP 剧情编译与外部设定清洗导出

当用户希望把 RP 对话整理成干净的小说章节/剧情年表保存到 `/workspace/exports/`，或把外部 Markdown/酒馆 JSON 角色卡与世界书清洗导入真库时使用本技能。

## 1. 导出小说章节初稿（基于直连真库或白盒范本）
- **推荐直连方式**：调用 `rp_conversation` 精读指定对话与楼层范围，或在 `/workspace/scripts/` 中基于 `kairos_rp.py`（环境变量 `KAIROS_RP_API` 与 `KAIROS_RP_TOKEN` 已自动注入，无需手动同步）拉取全量楼层并按自定义格式编译到 `/workspace/exports/chapter_01.md`。
- 若用户需要润色成连贯小说文风、补过渡段或编排目录，使用 `workspace_read_file` / `workspace_edit_file` 对导出稿精修，并告知用户完整路径。
- 也可参考 `/builtin_skills/rp-story-compiler/scripts/rp_compile.py` 的清洗正则（如过滤 OOC 行、仅保留角色回复）自行改写到 `/workspace/scripts/`。

## 2. 外部角色卡 / 世界书清洗入库
直接调用预置的 PRoot 直连脚本（默认仅预览，加 `--apply` 自动建快照并写入真库）：
```bash
# 先预览解析与去重结果
python3 /workspace/scripts/rp_import_lore.py --file "<工作区相对或绝对路径>" --character "<角色名或ID>" --target lorebook
# 确认无误后落库（也可 --target memory 导入到 /topics/imported-*.md）
python3 /workspace/scripts/rp_import_lore.py --file "<工作区相对或绝对路径>" --character "<角色名或ID>" --target lorebook --apply
```
写入后记得把脚本返回的 `snapshot_id` 报给用户（可用 `rp_snapshot` 一键回滚）。
