#!/usr/bin/env python3
"""
Kairos RP 工坊白盒示范脚本：将 RP 对话按楼层范围清洗编译成干净的 Markdown 章节稿。
你可以复制到 /workspace/scripts/ 自由增改正则与排版规则！
"""
import argparse
import json
import re
import sys
from pathlib import Path

RP_ROOT = Path("/workspace/.kairos/rp")
OOC_LINE_PATTERN = re.compile(
    r"^\s*(?:\(\(.*?\)\)|（\s*(?:ooc|场外).*?）|\[\s*(?:ooc|场外).*?\]|【\s*(?:ooc|场外).*?】)\s*$",
    re.IGNORECASE,
)


def find_character(query):
    manifest = json.loads((RP_ROOT / "manifest.json").read_text(encoding="utf-8"))
    chars = manifest.get("characters", [])
    if not query:
        if len(chars) == 1:
            return chars[0]
        print("[错误] 存在多个角色，请使用 --character 指定。", file=sys.stderr)
        sys.exit(1)
    q = query.strip().lower()
    for c in chars:
        if q in (c["name"].lower(), c["slug"].lower(), c["assistant_id"].lower()):
            return c
    for c in chars:
        if q in c["name"].lower() or q in c["slug"].lower():
            return c
    print(f"[错误] 未找到角色: {query}", file=sys.stderr)
    sys.exit(1)


def clean_text(text, strip_ooc):
    if not strip_ooc:
        return text.strip()
    kept = [line for line in text.splitlines() if not OOC_LINE_PATTERN.match(line)]
    return "\n".join(kept).strip()


def main():
    parser = argparse.ArgumentParser(description="Kairos RP 对话编译为干净章节 Markdown")
    parser.add_argument("--character", "-c", help="角色名或 slug")
    parser.add_argument("--conv", required=True, help="conversation_id")
    parser.add_argument("--from", dest="start_pos", type=int, default=0, help="起始楼层（含）")
    parser.add_argument("--to", dest="end_pos", type=int, default=-1, help="结束楼层（含，-1 表示到末尾）")
    parser.add_argument("--title", help="自定义章节标题")
    parser.add_argument("--strip-ooc", action="store_true", help="过滤常见 OOC/场外行")
    parser.add_argument("--assistant-only", action="store_true", help="仅保留角色回复")
    parser.add_argument("--output", "-o", required=True, help="输出 Markdown 绝对路径，如 /workspace/exports/ch01.md")
    args = parser.parse_args()

    char_entry = find_character(args.character)
    jsonl_path = Path(char_entry["dir"]) / "conversations" / f"{args.conv}.jsonl"
    if not jsonl_path.exists():
        print(f"[错误] 未找到对话文件: {jsonl_path}", file=sys.stderr)
        sys.exit(1)

    rows = [json.loads(line) for line in jsonl_path.read_text(encoding="utf-8").splitlines() if line.strip()]
    start = max(0, args.start_pos)
    end = len(rows) - 1 if args.end_pos < 0 else min(len(rows) - 1, args.end_pos)

    default_title = f"{char_entry['name']} 剧情整理"
    out_lines = [f"# {args.title or default_title}", ""]
    exported = 0
    for row in rows[start : end + 1]:
        if args.assistant_only and row.get("role") != "ASSISTANT":
            continue
        body = clean_text(row.get("text", ""), args.strip_ooc)
        if not body:
            continue
        if not args.assistant_only:
            speaker = char_entry["name"] if row.get("role") == "ASSISTANT" else "我"
            out_lines.append(f"**{speaker}**（#{row['position']}）：")
            out_lines.append("")
        out_lines.append(body)
        out_lines.append("")
        out_lines.append("---")
        out_lines.append("")
        exported += 1

    out_path = Path(args.output)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text("\n".join(out_lines), encoding="utf-8")
    print(f"已编译导出 {exported} 段内容至: {out_path}")


if __name__ == "__main__":
    main()
