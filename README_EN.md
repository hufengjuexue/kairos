<div align="center">

<img src="docs/app-icon.png" width="96" alt="Kairos Icon"/>

# Kairos

> **Kairos (Ancient Greek: καιρός)** — Unlike *Chronos* (linear, mechanical clock time), *Kairos* stands for "the opportune, pivotal moment." The right memory surfaces at the exact turn it matters, while a white-box Agent workshop builds and maintains your roleplay world behind the scenes.

### Chronos Immersive Theater × Kairos White-Box Agent Workshop · Android-Native AI RP Client

**Pure Native Compose UI · AGSL Twin-Arc Phase Transition · Embedded Shared Ubuntu Rootfs · Embedding 2 / Decision 2 Tail Recall · Temporal Relation Graph · Anti-Truncation Engine**

[**简体中文**](README.md) | [**English**](README_EN.md)

[![Release](https://img.shields.io/github/v/release/hufengjuexue/kairos?label=Release&color=brightgreen)](https://github.com/hufengjuexue/kairos/releases)
[![Downloads](https://img.shields.io/github/downloads/hufengjuexue/kairos/total?label=Downloads&color=blue)](https://github.com/hufengjuexue/kairos/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://github.com/hufengjuexue/kairos/releases)
[![License](https://img.shields.io/badge/License-AGPL--3.0-blue)](LICENSE)

</div>

---

## Philosophy: The Chronos × Kairos Dual Architecture

**Kairos v2.0** unifies pure front-stage storytelling with programmable back-stage world engineering:
* **Chronos (Warm Gold Left Arc · Immersive Theater)**: Pure Android Jetpack Compose typography and fluid interaction — zero WebView wrappers, zero sampler-slider mysticism, and zero built-in commercial relay ads.
* **Kairos (Platinum Blue Right Arc · Agent Workshop)**: Ships with an offline shared **Ubuntu 24.04 (ARM64) Linux runtime** (`python3`, `rg`, `jq`, `sqlite3`, `git`) and white-box RP skills. Workshop chats are physically isolated via Room v37 yet continuously bridged to your roleplay archives, relation graphs, and transcripts for scriptable continuity audits and memory maintenance.
* **Prompt Cache First**: Everything at the prefix (system prompt, permanent `/core.md` & `/state.md` anchors, memory index) stays byte-stable across turns. Deep `topics/*.md` archives, 2-hop temporal graph subgraphs, and overflowed early dialogue chunks are recalled on demand and injected strictly before the final `USER` message.

---

## Core Capabilities

### 1. Chronos ⇄ Kairos Phase Transition & Embedded Linux Agent Workshop
* **1.38s AGSL 3D Twin-Arc Energy Transition**: Android 13+ native GPU `RuntimeShader` at 120Hz mapping warm-gold **Chronos** (left arc) and platinum-blue **Kairos** (right arc), committing page switches silently at the 0.64s obsidian blackout peak (with an instant-switch toggle in Appearance settings). Dedicated dual-mode drawers remember each side's latest conversation seamlessly.
* **Out-of-the-Box Shared Ubuntu 24.04 Rootfs**: Bundled offline Linux runtime in the ARM64 APK initializes silently on first launch and is shared across all local projects with zero duplicated footprint, plus one-tap health check/reinstall and **SSH remote workspace** support.
* **Chronos Data Bridge & Built-In RP Skills**: Incrementally mirrors character cards, Markdown memories, `graph.json` temporal graphs, and full dialogue histories to `/workspace/.kairos/rp/` alongside `kairos_rp.py` and 3 built-in skills (`rp-continuity-audit`, `rp-memory-workshop`, `rp-story-compiler`).

### 2. Embedding 2 × Decision 2 Recall, Auto Dream & Temporal Relation Graph
* **Upgraded 3-Model Pipeline (`Chat × Embedding 2 × Decision 2`)**:
  * **Asymmetric Vector Retrieval**: Native `RETRIEVAL_QUERY` / `RETRIEVAL_DOCUMENT` task types with document `title` support and `v2_asym` compact binary Float32 disk cache (`VEC1`), falling back cleanly to lexical matching when unconfigured;
  * **Expanded Decision 2 Reranking**: 48 coarse candidates + 6,000-char recent context window with stratified quotas across Memory Archives, Relation Graph, and Early Dialogue, guided by an RP-calibrated 0–3 rubric;
  * **Roll-Safe Recall & Per-Turn Freezing**: Regenerating/editing immediately clears frozen recall so every roll re-evaluates memory, while multi-step tool turns stay frozen to protect Prompt Cache;
  * 4-stage **Timing Breakdown** (**Vector Recall / Decision Rerank / Model TTFT / Stream Generation**) on every message.
* **Temporal Relation Graph**: SQLite entity-relation graph tracking `valid_from` / `valid_to` / `is_current` lifecycles, active-vs-past separation, and unresolved vows (`VOW`), complete with a collision-free interactive canvas, manual summary locks, duplicate entity merging, and undoable sync.
* **Global Auto Dream & Cache Control**: Manage Auto Dream policies across all characters, inspect local `VEC1` cache size, and clear/rebuild vector indexes from the dedicated **Memory & World Evolution** settings page.

### 3. Immersive RP Experience, Resilience & Unified Settings Hub
* **Lightweight Narrative Rules**: Clean, toggleable global RP guardrails (perspective, pacing, anti-user-impersonation, natural prose) without bloated prompts or slider mysticism, plus global **Silent Inline Timeline** controls (100% cache-safe).
* **End-to-End Anti-Truncation & Empty-Response Auto-Retry**:
  * Automatically retries 0-char / thought-only empty replies (configurable `0–3` retries with cross-key failover) and surfaces a clear red error banner with upstream `finishReason` and one-tap retry if still empty;
  * In-place continuation (`▶`) and trim-and-continue without creating extra user bubbles or breaking Prompt Cache.
* **Novel-Grade Reading & Customization**: Quote highlighting, custom font import, **line height & paragraph spacing** sliders with live multi-paragraph RP preview, and full **12-action Message Bar customization**.
* **Redesigned Chronos × Kairos Settings Hub**: Top live **System Overview Card** (active model, 3-engine readiness, Google key pool health, Ubuntu rootfs status, and one-tap **Usage Stats**) above 5 orthogonal sections with live status summaries and zero icon duplication.

### 4. SillyTavern Compatibility, Cross-Key Pool & Modern Voice
* **V2 / V3 Character Card Import**: Direct PNG/JSON import with automatic `character_book` Lorebook unpacking and `extensions.regex_scripts` conversion.
* **Zero-Ad Direct Providers & Cross-Key Pool (`KeyRoulette`)**: Direct native support for Google, Anthropic, OpenAI, DeepSeek, Grok, Xiaomi MiMo, and compatible endpoints; Google cross-key sequential rotation with strong-model-first tiering (`Hydrogen → 3.8 → 3.6`, `3.5 Flash Lite` fallback on primary keys), 10s first-packet failover, and 30s mid-stream watchdog.
* **Modern VoiceDesign TTS & Per-Character Voice**: Focused on **Gemini 3.8 TTS** and **MiMo V2.5 TTS** with per-character voice binding and quoted-only / outside-brackets reading modes.
* **Isolated Package, Desktop Web Access & Backup Compatibility**: Independent package `me.kairos.app` (coexists with RikkaHub), built-in LAN Web Server for desktop-screen editing of long lorebooks and scripts, and RikkaHub 3.4.0 backup compatibility.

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
