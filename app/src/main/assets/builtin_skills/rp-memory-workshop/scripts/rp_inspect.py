#!/usr/bin/env python3
"""
Kairos RP 工坊白盒示范脚本：检查角色数据镜像、未整理新增剧情与精确楼层切片。
你可以直接运行它，也可以复制并改写到 /workspace/scripts/ 中自造专属轮子！
"""
import argparse
import json
import os
import sys
from pathlib import Path

RP_ROOT = Path("/workspace/.kairos/rp")


def load_manifest():
    manifest_path = RP_ROOT / "manifest.json"
    if not manifest_path.exists():
        print(f"[错误] 未找到镜像清单 {manifest_path}，请优先使用直连数据库的 rp_* 原生工具，或稍后重试。", file=sys.stderr)
        sys.exit(1)
    return json.loads(manifest_path.read_text(encoding="utf-8"))


def find_character(manifest, query):
    chars = manifest.get("characters", [])
    if not query:
        if len(chars) == 1:
            return chars[0]
        print("[提示] 当前有多个角色，请使用 --character 指定名称或 slug：", file=sys.stderr)
        for c in chars:
            print(f"  - {c['name']} (slug={c['slug']}, id={c['assistant_id']})", file=sys.stderr)
        sys.exit(1)

    q = query.strip().lower()
    for c in chars:
        if q in (c["name"].lower(), c["slug"].lower(), c["assistant_id"].lower(), c["memory_id"].lower()):
            return c
    for c in chars:
        if q in c["name"].lower() or q in c["slug"].lower():
            return c
    print(f"[错误] 未找到匹配角色 '{query}'", file=sys.stderr)
    sys.exit(1)


def cmd_list(manifest):
    print(f"同步时间: {manifest.get('synced_at_iso')} | 范围: {manifest.get('scope_mode')}")
    print("-" * 72)
    for c in manifest.get("characters", []):
        print(
            f"- {c['name']} (slug={c['slug']})\n"
            f"  对话: {c['conversation_count']} | 记忆文件: {c['memory_file_count']} | "
            f"图谱节点: {c['graph_node_count']} / 边: {c['graph_edge_count']}\n"
            f"  目录: {c['dir']}"
        )


def cmd_pending(char_entry):
    idx_path = Path(char_entry["dir"]) / "conversations" / "index.json"
    if not idx_path.exists():
        print("暂无对话记录。")
        return
    idx = json.loads(idx_path.read_text(encoding="utf-8"))
    convs = idx.get("conversations", [])
    pending = [c for c in convs if c.get("has_unconsolidated_updates")]
    print(f"角色: {char_entry['name']} | 总对话: {len(convs)} | 存在未整理更新: {len(pending)}")
    print("-" * 72)
    target = pending if pending else convs[:10]
    if not pending:
        print("（所有对话均已标记整理，以下展示最近 10 条供参考）")
    for c in target:
        flag = "[待整理]" if c.get("has_unconsolidated_updates") else "[已整理]"
        print(
            f"{flag} {c['title']} ({c['id']})\n"
            f"  楼层: {c['message_count']} | 总字数: {c['total_chars']} | 更新: {c['updated_at_iso']}"
        )


def cmd_slice(char_entry, conv_id, start_pos, limit, max_chars):
    jsonl_path = Path(char_entry["dir"]) / "conversations" / f"{conv_id}.jsonl"
    if not jsonl_path.exists():
        print(f"[错误] 未找到对话文件: {jsonl_path}", file=sys.stderr)
        sys.exit(1)
    lines = jsonl_path.read_text(encoding="utf-8").splitlines()
    total = len(lines)
    end_pos = min(total, start_pos + limit)
    print(f"对话 {conv_id} | 总楼层: {total} | 展示: #{start_pos} ~ #{max(start_pos, end_pos - 1)}")
    print("=" * 72)
    for raw in lines[start_pos:end_pos]:
        item = json.loads(raw)
        text = item.get("text", "")
        if max_chars > 0 and len(text) > max_chars:
            text = text[:max_chars] + f"\n... [已截断，原长 {len(item.get('text', ''))} 字]"
        print(f"\n### #{item['position']} [{item['role']}] {item.get('created_at', '')}\n{text}")


def main():
    parser = argparse.ArgumentParser(description="Kairos RP 数据镜像检查与切片工具")
    parser.add_argument("--list", action="store_true", help="列出所有可访问角色及其数据统计")
    parser.add_argument("--character", "-c", help="目标角色名、slug 或 assistant_id")
    parser.add_argument("--pending", action="store_true", help="查看该角色存在未整理更新的对话列表")
    parser.add_argument("--conv", help="指定要切片阅读的 conversation_id")
    parser.add_argument("--from", dest="start_pos", type=int, default=0, help="起始楼层号（默认 0）")
    parser.add_argument("--limit", type=int, default=30, help="读取楼层数（默认 30）")
    parser.add_argument("--max-chars", type=int, default=2000, help="单条消息最大输出字数（0 为不截断，默认 2000）")
    args = parser.parse_args()

    manifest = load_manifest()
    if args.list:
        cmd_list(manifest)
        return

    char_entry = find_character(manifest, args.character)
    if args.conv:
        cmd_slice(char_entry, args.conv, max(0, args.start_pos), max(1, args.limit), args.max_chars)
    else:
        cmd_pending(char_entry)


if __name__ == "__main__":
    main()
