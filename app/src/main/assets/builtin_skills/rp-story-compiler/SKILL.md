---
name: rp-story-compiler
description: Compile RP conversation transcripts into clean novel chapters, story chronicles, or lore documents saved in /workspace/exports/, and teach how to build custom RP scripts in /workspace/scripts/.
---

# RP 剧情编译与设定集导出

当用户希望把某段 RP 对话整理成干净的小说章节、剧情年表、人物设定集并保存到 `/workspace/exports/` 供阅读或分享时使用本技能。

## 使用白盒脚本快速导出初稿

```bash
python3 /builtin_skills/rp-story-compiler/scripts/rp_compile.py \
  --character "<角色名>" \
  --conv "<conversation_id>" \
  --from 0 \
  --to 60 \
  --output "/workspace/exports/chapter_01.md"
```

可选参数：
- `--strip-ooc`：自动过滤常见 `((...))`、`（OOC...）`、`[OOC...]` 等场外说明行；
- `--assistant-only`：仅导出角色正文回复（适合纯视角整理）。

导出初稿后，若用户需要润色成连贯小说文风、补过渡段或编排章节目录，再用 `workspace_read_file` / `workspace_edit_file` 对导出文件精修，并在回复里告知用户完整路径（用户可在工作区 `[文件]` 标签页直接阅读、编辑和一键分享）。

## 鼓励自造轮子
`scripts/rp_compile.py` 故意保持简明易读。如果用户有特定排版格式（例如双视角剧本格式、自定义去状态栏正则、自动拆章），直接基于它复制改写一份放进 `/workspace/scripts/` 并在 `/workspace/AGENTS.md` 中登记。
