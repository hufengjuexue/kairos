<div align="center">

<img src="docs/app-icon.png" width="96" alt="Kairos Icon"/>

# Kairos

> **Kairos (Ancient Greek: καιρός)** — Unlike *Chronos* (linear, mechanical clock time), *Kairos* stands for "the opportune, pivotal moment." The right memory surfaces at the exact turn it matters, while a white-box Agent workshop builds and maintains your roleplay world behind the scenes.

### Chronos Immersive Theater × Kairos White-Box Agent Workshop · Android-Native AI RP Client

**Pure Native Compose UI · AGSL Twin-Arc Phase Transition · Embedded Shared Ubuntu Rootfs**<br>
**Embedding 2 / Decision 2 Tail Recall · Temporal Relation Graph · Anti-Truncation Engine**

[**简体中文**](README.md) | [**English**](README_EN.md)

[![Release](https://img.shields.io/github/v/release/hufengjuexue/kairos?style=flat-square&label=Release&color=brightgreen)](https://github.com/hufengjuexue/kairos/releases)
[![Downloads](https://img.shields.io/github/downloads/hufengjuexue/kairos/total?style=flat-square&label=Downloads&color=blue)](https://github.com/hufengjuexue/kairos/releases)
[![Build](https://img.shields.io/github/actions/workflow/status/hufengjuexue/kairos/build.yml?style=flat-square&branch=main&label=Build)](https://github.com/hufengjuexue/kairos/actions/workflows/build.yml)
[![Last Commit](https://img.shields.io/github/last-commit/hufengjuexue/kairos/main?style=flat-square&label=Last%20Commit&color=blueviolet)](https://github.com/hufengjuexue/kairos/commits/main)
[![Stars](https://img.shields.io/github/stars/hufengjuexue/kairos?style=flat-square&label=Stars&color=yellow)](https://github.com/hufengjuexue/kairos/stargazers)<br>
[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/hufengjuexue/kairos/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.x-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-M3%20Expressive-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![Ubuntu](https://img.shields.io/badge/Ubuntu-24.04%20ARM64-E95420?style=flat-square&logo=ubuntu&logoColor=white)](https://ubuntu.com/)
[![License](https://img.shields.io/badge/License-AGPL--3.0-blue?style=flat-square)](LICENSE)

</div>

---

## Philosophy: The Chronos × Kairos Dual Architecture

**Kairos v2.3** unifies pure front-stage storytelling with a full-access back-stage Agent workshop:
* **Chronos (Warm Gold Left Arc · Immersive Theater)**: Pure Android Jetpack Compose typography and fluid interaction — zero WebView wrappers, zero sampler-slider mysticism, and zero built-in commercial relay ads.
* **Kairos (Platinum Blue Right Arc · White-Box Agent Workshop)**: Combines **7 consolidated native direct-DB RP tools** (fast, zero manual sync, automatic pre-write snapshots) with an embedded **Ubuntu 24.04 (ARM64) PRoot runtime** wired directly to Kairos's live loopback RP API for batch audits, external card/lore imports, and on-the-fly custom Python tools.
* **Prompt Cache First**: Everything at the prefix (system prompt, permanent `/core.md` & `/state.md` anchors, memory index) stays byte-stable across turns. Deep `topics/*.md` archives, 2-hop temporal graph subgraphs, and overflowed early dialogue chunks are recalled on demand and injected strictly before the final `USER` message.

---

## Core Capabilities

### 1. Chronos ⇄ Kairos Phase Transition, 7 Core RP Tools & Live PRoot Bridge
* **1.38s AGSL 3D Twin-Arc Energy Transition**: Android 13+ native GPU `RuntimeShader` at 120Hz mapping warm-gold **Chronos** (left arc) and platinum-blue **Kairos** (right arc), committing page switches silently at the 0.64s obsidian blackout peak (with an instant-switch toggle in Appearance settings). Workshop drawer cleanly separates **Auto-Dream Threads** (continuous per character with a quick **New Dream Thread** button) from general **Workshop Chats**.
* **7 Consolidated Native RP Tools (Zero Manual Sync + Auto Snapshots)**: Full read/write access consolidated into `rp_character`, `rp_conversation`, `rp_memory`, `rp_graph`, `rp_lorebook`, `rp_persona`, and `rp_snapshot` — directly updating Room/Settings with automatic pre-write snapshots and instant vector/graph refresh.
* **Shared Ubuntu 24.04 Rootfs + Live Loopback RP API**: Bundled offline ARM64 Linux runtime (`python3`, `rg`, `jq`, `sqlite3`, `git`) automatically injects a loopback-only `KAIROS_RP_API` & one-time `KAIROS_RP_TOKEN` (redacted from outputs) on shell execution. Includes a zero-dependency `scripts/kairos_rp.py` client and 3 ready-to-run scripts (`rp_timeline_audit.py`, `rp_memory_dedup.py`, `rp_import_lore.py`), plus **SSH remote workspace** support.
* **Layered Workshop UI & 4 Quick-Start Examples**: Front screen focuses purely on human controls — **Bound Characters (with quick snapshot rollback)**, **4 White-Box Agent Presets**, and **4 One-Tap Practical Example Cards** that switch presets and launch a live workshop run; AI workspace files, PRoot runtime controls, and full snapshot history live cleanly in a collapsible white-box section below.

### 2. Embedding 2 × Decision 2 Recall, Auto Dream & Temporal Relation Graph
* **Upgraded 3-Model Pipeline (`Chat × Embedding 2 × Decision 2`)**:
  * **Asymmetric Vector Retrieval**: Native `RETRIEVAL_QUERY` / `RETRIEVAL_DOCUMENT` task types with document `title` support and `v2_asym` compact binary Float32 disk cache (`VEC1`), falling back cleanly to lexical matching when unconfigured;
  * **Expanded Decision 2 Reranking**: 48 coarse candidates + 6,000-char recent context window with stratified quotas across Memory Archives, Relation Graph, and Early Dialogue, guided by an RP-calibrated 0–3 rubric;
  * **Roll-Safe Recall & Per-Turn Freezing**: Regenerating/editing immediately clears frozen recall so every roll re-evaluates memory, while multi-step tool turns stay frozen to protect Prompt Cache;
  * 4-stage **Timing Breakdown** (**Vector Recall / Decision Rerank / Model TTFT / Stream Generation**) on every message.
* **Temporal Relation Graph**: SQLite entity-relation graph tracking `valid_from` / `valid_to` / `is_current` lifecycles, active-vs-past separation, and unresolved vows (`VOW`), complete with a collision-free interactive canvas, manual summary locks, duplicate entity merging, and undoable sync.
* **Fast Frozen-Snapshot Auto Dream & One-Tap Undo**: Freezes pending turns at trigger time so foreground RP chatting is never blocked or mixed into an active batch; automatically captures a pre-dream snapshot with a one-tap **Undo Last Dream** button on the Character Memory page, plus global thresholds and `VEC1` cache controls in **Memory & World Evolution**.

### 3. Immersive RP Experience, Resilience & Unified Settings Hub
* **Lightweight Narrative Rules**: Clean, toggleable global RP guardrails (perspective, pacing, anti-user-impersonation, natural prose) without bloated prompts or slider mysticism, plus global **Silent Inline Timeline** controls (100% cache-safe).
* **End-to-End Anti-Truncation & Empty-Response Auto-Retry**:
  * Automatically retries 0-char / thought-only empty replies (configurable `0–3` retries with cross-key failover) and surfaces a clear red error banner with upstream `finishReason` and one-tap retry if still empty;
  * In-place continuation (`▶`) and trim-and-continue without creating extra user bubbles or breaking Prompt Cache.
* **Novel-Grade Reading & Customization**: Quote highlighting, custom font import, **line height & paragraph spacing** sliders with live multi-paragraph RP preview, and full **12-action Message Bar customization**.
* **Redesigned Chronos × Kairos Settings Hub**: Top live **System Overview Card** (active model, 3-engine readiness, Google key pool health, Ubuntu rootfs status, and one-tap **Usage Stats**) above 5 orthogonal sections with live status summaries and zero icon duplication.

### 4. SillyTavern Compatibility, Cross-Key Pool & Modern Voice
* **V2 / V3 Character Card Import**: Direct PNG/JSON import with automatic `character_book` Lorebook unpacking and `extensions.regex_scripts` conversion.
* **Zero-Ad Direct Providers & Cross-Key Pool (`KeyRoulette`)**: Direct native support for Google, Anthropic, OpenAI, DeepSeek, Grok, Xiaomi MiMo, and compatible endpoints; Google cross-key sequential rotation with strong-model-first tiering (`Helium → Hydrogen → 3.8 → 3.6`, `3.5 Flash Lite` fallback on primary keys), 10s first-packet failover, 30s mid-stream watchdog, and optional force-HTTP/1.1 toggle.
* **Modern VoiceDesign TTS & Per-Character Voice**: Focused on **Gemini 3.8 TTS** and **MiMo V2.5 TTS** with per-character voice binding and quoted-only / outside-brackets reading modes.
* **Isolated Package, LAN Plaintext RP API & Backup Compatibility**: Independent package `me.kairos.app` (coexists with RikkaHub), built-in LAN Web Server with a tokenized **plaintext RP REST API** for fast desktop editing and snapshot rollback without exporting 100MB backup zips, plus RikkaHub 3.4.0 backup compatibility.

---

## Quick Start & Downloads

1. **Install**:
   * Download directly from [**GitHub Releases**](https://github.com/hufengjuexue/kairos/releases/latest) or search **`Kairos`** in [**Komi Store**](https://komistore.app/).
   * **Which APK should I pick?**
     * `kairos-*-arm64-v8a.apk` (~60 MB, includes embedded offline shared Ubuntu 24.04 Agent rootfs) — **Recommended** for almost all modern Android phones (ARM64).
     * `kairos-*-universal.apk` (~63 MB) — Universal build (ARM64 + x86_64) for emulators or unknown CPU architectures.
2. **Configure the Trio**: Open **Settings → Engine & Multimodal → AI Providers & Key Pool / Default Models** to set your **Chat Model**, **Embedding 2**, and **Decision 2** models.
3. **Import & Switch Worlds**: Import any V2/V3 PNG or JSON character card to start in **Chronos**, and tap the twin-arc medallion in the drawer anytime to jump into the **Kairos Agent Workshop**.

---

## Heritage & License

Built with respect on top of open-source foundations and fellow explorers:
* **[RikkaHub](https://github.com/rikkahub/rikkahub)** for the Android Jetpack Compose UI and AI provider infrastructure.
* **[Huadeng](https://github.com/MiaoWuNYA/rikkahub-sillytavern-android)**, **[LastChat](https://github.com/Cocolalilal/LastChat)**, **[BaiShou](https://github.com/foxletters-hq/BaiShou)** & **[RPClient](https://github.com/KafuuNeko/RPClient)** for pioneering SillyTavern compatibility, streaming resilience, tail memory design, and UI polish.

Licensed under the [AGPL-3.0 License](LICENSE).
