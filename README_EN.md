<div align="center">

<img src="docs/app-icon.png" width="96" alt="Kairos Icon"/>

# Kairos

> **Kairos (Ancient Greek: καιρός)** — Unlike *Chronos* (linear, mechanical clock time), *Kairos* stands for "the opportune, pivotal moment." The right memory surfaces at the exact turn it matters, rather than drowning the prompt in static bloat.

### Android-Native Immersive AI Roleplay Client

**Pure Native Compose UI · Prompt Cache Protection · Transparent 3-Model Recall · Temporal Relation Graph · Anti-Truncation Engine**

[**简体中文**](README.md) | [**English**](README_EN.md)

[![Release](https://img.shields.io/github/v/release/hufengjuexue/kairos?label=Release&color=brightgreen)](https://github.com/hufengjuexue/kairos/releases)
[![Downloads](https://img.shields.io/github/downloads/hufengjuexue/kairos/total?label=Downloads&color=blue)](https://github.com/hufengjuexue/kairos/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://github.com/hufengjuexue/kairos/releases)
[![License](https://img.shields.io/badge/License-AGPL--3.0-blue)](LICENSE)

</div>

---

## Philosophy

**Kairos** separates the UI surface from the roleplay brain:
* **Pure Native Compose Frontend**: Synced with RikkaHub 3.4.0's clean Android-native typography, IM mode option, and tactile interaction — zero WebView wrapper, zero sampler-slider mysticism, and zero built-in commercial relay ads.
* **Prompt Cache First**: Everything at the prefix (system prompt, permanent `/core.md` & `/state.md` anchors, non-volatile memory listing) stays byte-stable across turns to maximize Anthropic/Google/OpenAI Prompt Cache hits.
* **Tail Recency Recall (`MemoryVectorTailTransformer`)**: Long-term `topics/*.md` archives, 2-hop temporal relation graph subgraphs, and overflowed early conversation chunks are recalled on demand and injected strictly before the final `USER` turn.

---

## Core Capabilities

### 1. Memory, Auto Dream & Temporal Relation Graph
* **Unshackled Memory Prompts**: Removes productivity-assistant prohibitions against emotional continuity and persona immersion while keeping basic real-world privacy boundaries.
* **Transparent 3-Model Collaboration (`Chat × Embedding × Decision`)**:
  * Live waiting indicator clearly transitions through `Recalling vectors… → Reranking memories… → Waiting for model…`;
  * Every reply stores its exact `embeddingTimeMs` and `decisionTimeMs`, upgrading **Usage → Timing Breakdown** into a 4-stage bar (**Vector Recall / Decision Rerank / Model TTFT / Stream Generation**) so you immediately see where latency comes from.
* **Compact Binary Vector Cache (`VEC1`) + Lexical Fallback**: Normalized Float32 disk cache with automatic lexical fallback and per-turn recall freezing across multi-step tool loops.
* **Controllable Auto Dream & Explicit Memory Skill**: Unifies Auto Dream with the toggleable `current-conversation-memory` skill to maintain both Markdown memories and the relation graph; supports single- or multi-select **Turn / Character thresholds** (default 50 turns / 30,000 chars, free numeric input) with foreground Toast alerts on start and completion.
* **Temporal Relation Graph**: Built-in SQLite entity-relation graph with `valid_from` / `valid_to` / `is_current` lifecycle tracking, active-vs-past separation, and unresolved vow (`VOW`) prioritization. The interactive canvas features collision-free text placement, manual summary locking, one-tap duplicate node merging, pronoun anti-pollution guards, and independent graph sync with undo.

### 2. Long-Form RP Experience & Practical Toolbox
* **End-to-End Anti-Truncation & Seamless Continuation**: Surfaces `finishReason` truncation banners, supports in-place continuation (`▶`) without creating extra user bubbles or breaking Prompt Cache, deduplicates boundary overlap, and auto-continues on `MAX_TOKENS` or mid-stream drops.
* **Customizable Message Quick Bar & Overflow Menu**: Open any message's `⋮` menu → **Customize Actions & Menu** to freely move and reorder all 12 actions across **Quick Bar ↔ More Menu ↔ Hidden** with live preview, one-tap reset, and delete confirmation when exposed.
* **Bottom-Left Sparkle Toolbox**:
  * **Context Breakdown**: Visualizes System Prompt, Memory & Graph, Dialogue History, and Tools & Media proportions plus turn-over-turn **Prompt Cache Prefix Stability**;
  * **Clean Story Script Reader & Exporter**: Strips reasoning chains, tool calls, and system notices into a clean novel/script view with toggles for speaker names and user turns, plus one-tap copy and share;
  * **Prompt Inspector**: Inspects the exact outgoing payload and prefix diff.
* **Polish & Reliability**: Full Usage Dashboard (with whole-conversation cumulative tokens), distinct icons for `XHigh` / `Max` reasoning levels, collapsible long user message bubbles, permanent **archived model names** (deleting a provider/model never turns history or stats into "Unknown Model"), and rock-solid undo for Favorites swipe-to-delete.

### 3. SillyTavern Ecosystem, Frontier Providers & Voice
* **V2 / V3 Card Import**: Direct PNG/JSON import with automatic `character_book` Lorebook unpacking and `extensions.regex_scripts` conversion.
* **Zero-Ad Direct Connections & Cross-Key Pool (`KeyRoulette`)**: Clean built-in providers for Anthropic, Google, OpenAI, DeepSeek, Grok, Xiaomi MiMo, and OpenAI-compatible endpoints (including multi-alias streaming reasoning fallback); Google cross-key rotation with strong-model-first tiering (`Hydrogen → 3.8 → 3.6`, `3.5 Flash Lite` fallback on primary keys), 10s first-packet failover, and 30s mid-stream watchdog.
* **Modern VoiceDesign TTS & Per-Character Voice**: Focused on **Gemini 3.8 TTS** and **MiMo V2.5 TTS**, with per-assistant voice binding and paragraph-isolated bracket filtering.
* **Isolated Identity & Lightweight Agent Base**: Independent package `me.kairos.app` (coexists with RikkaHub, Material You monochrome adaptive icon), RikkaHub 3.4.0 backup compatibility, plus MCP, Agent Skills, PRoot Ubuntu / SSH workspaces, and web search.

---

## Quick Start & Downloads

1. **Install**:
   * Download from [**GitHub Releases**](https://github.com/hufengjuexue/kairos/releases/latest) or search **`Kairos`** in [**Komi Store**](https://komistore.app/) for one-click installation and updates.
   * **Which APK should I pick?**
     * `kairos-*-arm64-v8a.apk` (~16.9 MB) — **Recommended** for almost all modern Android phones (ARM64).
     * `kairos-*-universal.apk` (~19.6 MB) — Universal build (ARM64 + x86_64) for emulators or unknown CPU architectures.
2. **Configure the Trio**: Open **Settings → Model Settings** to set your **Chat Model**, plus optional **Embedding Model** and **Decision / Rerank Model**; if enabling Auto Dream, choose a strong tool-calling model as the **Memory Consolidation Model**.
3. **Import Character**: Import any V2/V3 PNG or JSON character card and start talking.

---

## Heritage & License

Built with respect on top of open-source foundations and fellow explorers:
* **[RikkaHub](https://github.com/rikkahub/rikkahub)** for the Android Jetpack Compose UI and AI provider infrastructure.
* **[Huadeng](https://github.com/MiaoWuNYA/rikkahub-sillytavern-android)**, **[LastChat](https://github.com/Cocolalilal/LastChat)**, **[BaiShou](https://github.com/foxletters-hq/BaiShou)** & **[RPClient](https://github.com/KafuuNeko/RPClient)** for pioneering SillyTavern compatibility, streaming resilience, tail memory design, and UI polish.

Licensed under the [AGPL-3.0 License](LICENSE).
