#!/usr/bin/env python3
"""
Kairos RP 工坊白盒示范脚本：跨角色/跨会话全量正则检索伏笔、道具与时间线证据。
欢迎复制修改到 /workspace/scripts/ 中定制你自己的世界观审计脚本！
"""
import argparse
import json
import re
import sys
from pathlib import Path

RP_ROOT = Path("/workspace/.kairos/rp")


def load_characters(char_filter):
    manifest_path = RP_ROOT / "manifest.json"
    if not manifest_path.exists():
        print(f"[错误] 未找到 {manifest_path}，请优先使用直连数据库的 rp_conversation(action='search'/'read') 或 scripts/kairos_rp.py。", file=sys.stderr)
        sys.exit(1)
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    chars = manifest.get("characters", [])
    if not char_filter:
        return chars
    q = char_filter.strip().lower()
    matched = [c for c in chars if q in c["name"].lower() or q in c["slug"].lower() or q == c["assistant_id"].lower()]
    if not matched:
        print(f"[错误] 未找到匹配角色: {char_filter}", file=sys.stderr)
        sys.exit(1)
    return matched


def snippet(text, start, end, radius):
    left = max(0, start - radius)
    right = min(len(text), end + radius)
    prefix = "..." if left > 0 else ""
    suffix = "..." if right < len(text) else ""
    body = text[left:right].replace("\n", " ")
    return f"{prefix}{body}{suffix}"


def main():
    parser = argparse.ArgumentParser(description="Kairos RP 几十万字长文伏笔与时间线检索")
    parser.add_argument("--query", "-q", required=True, help="正则表达式或关键词（支持 | 多词匹配）")
    parser.add_argument("--character", "-c", help="可选：只检索指定角色")
    parser.add_argument("--context", type=int, default=100, help="命中点前后展示字符数（默认 100）")
    parser.add_argument("--max-hits", type=int, default=50, help="最多输出命中条数（默认 50）")
    parser.add_argument("--case-sensitive", action="store_true", help="区分大小写（默认忽略）")
    args = parser.parse_args()

    flags = 0 if args.case_sensitive else re.IGNORECASE
    try:
        pattern = re.compile(args.query, flags)
    except re.error as e:
        print(f"[错误] 正则表达式非法: {e}", file=sys.stderr)
        sys.exit(1)

    chars = load_characters(args.character)
    hits = []
    graph_hits = []
    mem_hits = []

    for c in chars:
        cdir = Path(c["dir"])
        # 1. 检索历史对话原文
        idx_path = cdir / "conversations" / "index.json"
        if idx_path.exists():
            idx = json.loads(idx_path.read_text(encoding="utf-8"))
            for conv in idx.get("conversations", []):
                jsonl_path = cdir / "conversations" / f"{conv['id']}.jsonl"
                if not jsonl_path.exists():
                    continue
                for line in jsonl_path.read_text(encoding="utf-8").splitlines():
                    msg = json.loads(line)
                    text = msg.get("text", "")
                    m = pattern.search(text)
                    if m:
                        hits.append({
                            "created_at": msg.get("created_at", ""),
                            "character": c["name"],
                            "title": conv.get("title", "Untitled"),
                            "conv_id": conv["id"],
                            "position": msg.get("position", 0),
                            "role": msg.get("role", ""),
                            "snippet": snippet(text, m.start(), m.end(), args.context),
                        })

        # 2. 检索记忆文件
        mem_dir = cdir / "memories"
        if mem_dir.exists():
            for mf in sorted(mem_dir.rglob("*.md")):
                text = mf.read_text(encoding="utf-8")
                m = pattern.search(text)
                if m:
                    rel = "/" + mf.relative_to(mem_dir).as_posix()
                    mem_hits.append((c["name"], rel, snippet(text, m.start(), m.end(), args.context)))

        # 3. 检索关系图谱
        graph_path = cdir / "graph.json"
        if graph_path.exists():
            graph = json.loads(graph_path.read_text(encoding="utf-8"))
            for e in graph.get("edges", []):
                blob = f"{e.get('from', '')} {e.get('relation', '')} {e.get('to', '')} {e.get('excerpt', '')}"
                if pattern.search(blob):
                    status = "当前" if e.get("is_current") else "历史"
                    graph_hits.append((c["name"], status, e["from"], e["relation"], e["to"], e.get("excerpt", "")))

    # 按时间线正序排列对话命中，方便追踪伏笔演变
    hits.sort(key=lambda x: (x["created_at"], x["conv_id"], x["position"]))

    print(f"检索式: {args.query}")
    print(f"对话命中: {len(hits)} 条（展示前 {min(len(hits), args.max_hits)} 条） | 记忆命中: {len(mem_hits)} | 图谱命中: {len(graph_hits)}")
    print("=" * 72)

    if mem_hits:
        print("\n[记忆库命中]")
        for char_name, path, snip in mem_hits[:20]:
            print(f"- ({char_name}) {path}: {snip}")

    if graph_hits:
        print("\n[关系图谱命中]")
        for char_name, status, src, rel, dst, exc in graph_hits[:20]:
            extra = f" | 摘录: {exc}" if exc else ""
            print(f"- ({char_name}) [{status}] {src} --[{rel}]--> {dst}{extra}")

    print("\n[对话原文时间线命中]")
    for h in hits[: args.max_hits]:
        print(
            f"- {h['created_at']} | {h['character']} / {h['title']} #{h['position']} [{h['role']}]\n"
            f"  {h['snippet']}"
        )


if __name__ == "__main__":
    main()
