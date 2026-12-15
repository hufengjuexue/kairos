<div align="center">

<img src="docs/app-icon.png" width="96" alt="Kairos 图标"/>

# Kairos

> **Kairos（古希腊语：καιρός）**——与机械流逝的线性时钟 *Chronos* 相对，意为「恰逢其时的关键契机」。让真正相关的记忆在最需要它的那一轮自然浮现，而不是把静态设定一股脑塞进上下文。

### 极简纯净的安卓原生 AI 角色扮演客户端

**纯原生 Compose 手感 · 前缀缓存深度保护 · 三模型透明召回 · 时序记忆图谱 · 全链路抗截断**

[**简体中文**](README.md) | [**English**](README_EN.md)

[![Release](https://img.shields.io/github/v/release/hufengjuexue/kairos?label=Release&color=brightgreen)](https://github.com/hufengjuexue/kairos/releases)
[![Downloads](https://img.shields.io/github/downloads/hufengjuexue/kairos/total?label=Downloads&color=blue)](https://github.com/hufengjuexue/kairos/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://github.com/hufengjuexue/kairos/releases)
[![License](https://img.shields.io/badge/License-AGPL--3.0-blue)](LICENSE)

</div>

---

## 核心设计

**Kairos** 坚持「前端克制留白、大脑完全自主」的设计原则：
* **原汁原味 Compose 交互**：同步 RikkaHub 3.4.0 干净流畅的原生界面、IM 模式切换与排版手感，剔除网页套壳、花哨悬浮挂件、远古采样器滑块玄学与一切内置商业推广中转站广告。
* **前缀缓存死保（Prompt Caching First）**：头部系统提示词、常驻核心档案（`/core.md`、`/state.md`，兼容 `/profile.md`、`/preferences.md`）与记忆目录保持字节级稳定，消除跨天或更新文档导致的缓存击穿。
* **尾部近因召回（`MemoryVectorTailTransformer`）**：长篇 `topics/*.md` 档案、时序关系图谱 2-hop 关联与滑出上下文窗口的早期历史对话，按语义在请求发出前就近召回，仅在最后一条 `USER` 消息前动态注入。

---

## 核心能力

### 一、 记忆、自动做梦与时序关系图谱
* **解除“办公助手”反 RP 约束**：移除上游提示词中禁止扮演固定伴侣、禁止记录情感体验的条款，仅保留真实隐私红线。
* **三模型透明协作（`Chat × Embedding × Decision`）**：
  * 实时等待期清晰展示 `向量召回中… → 决策精排中… → 等待主模型响应…`；
  * 每条消息的 **用量 → 耗时拆解** 精确呈现 **向量检索 / 决策精排 / 主模型首字 / 流式生成** 四段耗时与占比，彻底告别黑盒等待。
* **紧凑二进制向量缓存（`VEC1`）+ 词法兜底**：Float32 二进制落盘缓存并支持未配置模型或冷却期自动降级词法召回；同轮多步工具调用冻结当轮召回结果，100% 保护前缀缓存。
* **可控自动做梦（Auto Dream）+ 显式整理技能**：内置可自由开关的 `current-conversation-memory` 技能与自动做梦共享同一套 RP 整理准则，同步维护冷热 Markdown 与关系图谱；支持按 **累计轮数 / 累计字数** 单选或复选触发（默认 50 轮 / 30,000 字，自由输入），启动与完成均带前台 Toast 提醒。
* **时序记忆关系图谱（Temporal Relation Graph）**：内置实体关系图数据库，以 `valid_from` / `valid_to` / `is_current` 记录羁绊、阵营、物品归属与未解约定（`VOW`），强隔离「现行生效 / 历史已撤销」防精分；交互式画布内置文字防重叠排布、手动编辑摘要锁定保护、重复实体一键合并与独立图谱同步/一键撤回。

### 二、 长线 RP 专属交互与实用工具箱
* **全链路抗截断与无感续写**：透传底层 `finishReason` 并展示截断/断流/策略拦截状态条；支持最后一条 AI 回复一键原地「续写（▶）」及编辑删尾后重续（不产生多余用户气泡、不破缓存），内置重叠去重拼接与 `MAX_TOKENS`/断流自动接力续写。
* **消息操作栏与「三个点」菜单自由定制**：点开任意消息「三个点」即可自由分配全部 12 项操作在「外露快捷栏 ↔ 三个点菜单 ↔ 已隐藏」的位置与排序，实时预览并一键恢复默认，删除按钮外露自动弹二次确认。
* **左下角双星实用小工具箱**：
  * **上下文构成透视**：一键拆解系统设定 / 记忆与图谱 / 历史对话 / 工具与附件四块占比，并核算 Prompt Cache 前缀稳定度；
  * **纯剧本阅读与导出**：一键剥离思考链、工具调用与系统通知，按小说/剧本排版沉浸阅读、复制或系统分享；
  * **查看发送的提示词**：完整还原最近一次发出的真实请求结构与前缀 Diff。
* **精细细节打磨**：完整用量仪表盘（含本会话累计 Token）、思考深度全档位独立矢量图标（含极高 / 最大）、长用户消息气泡自动折叠渐隐、删除模型/提供商后历史消息与统计页永久保留原模型名、收藏左滑删除安全可撤销。

### 三、 酒馆角色卡生态、前沿接口与语音
* **V2 / V3 角色卡一键直导**：完整导入 PNG/JSON 角色卡头像、系统设定、开场白、`mes_example`、`post_history_instructions`，自动解包内嵌世界书（`character_book`）与正则脚本（`extensions.regex_scripts`）。
* **纯净无广直连 + Google 跨 Key 智能号池（`KeyRoulette`）**：原生直连 Anthropic、Google、OpenAI、DeepSeek、Grok、小米 MiMo 与各类兼容端点；Google 多 Key 自动逐次轮询与强模型优先梯队调度（`Hydrogen → 3.8 → 3.6`，全池不可用再降级前排 Key 的 `3.5 Flash Lite`），内置 10 秒首包超时与 30 秒流中防卡死看门狗。
* **现代 VoiceDesign 语音 & 角色专属音色**：聚焦 **Gemini 3.8 TTS** 与 **小米 MiMo V2.5 TTS**，支持为每个角色独立绑定专属音色（切角色自动切声线），朗读自动净化残留符号与按段隔离括号动作。
* **独立包名 & 双向备份兼容**：采用独立包名 `me.kairos.app`（与 RikkaHub 双开共存，带 Material You 单色自适应图标），并兼容 RikkaHub 3.4.0 备份互导。
* **克制保留的轻量 Agent 基座**：支持 MCP 工具协议、Agent Skills、PRoot Ubuntu / SSH 工作区与联网搜索，零沉重本地运行时捆绑。

---

## 快速上手与下载

1. **下载安装**：
   * 前往 [**GitHub Releases**](https://github.com/hufengjuexue/kairos/releases/latest) 下载，或在 [**Komi Store**](https://komistore.app/) 搜索 **`Kairos`** 一键安装与跟进更新。
   * **APK 怎么选？**
     * `kairos-*-arm64-v8a.apk`（约 16.9 MB）—— **绝大多数现代安卓手机首选**（ARM64 架构，体积更小）。
     * `kairos-*-universal.apk`（约 19.6 MB）—— 全架构通用包（含 ARM64 + x86_64，适合模拟器或不确定手机架构时使用）。
2. **配齐三模型**：进入「设置 → 模型设置」，配置 **主对话模型**；按需指定 **向量嵌入模型**（一阶段粗召回）与 **决策重排模型**（二阶段精选，留空可自动降级）；若启用自动做梦，建议给 **记忆整理模型** 选择强工具调用模型。
3. **导入角色**：直接导入 V2/V3 规格 PNG 或 JSON 角色卡即可开聊。

---

## 致谢与协议

向以下开源基石与同路探索者致敬：
* **[RikkaHub](https://github.com/rikkahub/rikkahub)**：提供现代优雅的 Android Jetpack Compose 原生前端与底层通信框架；
* **[华灯 (Huadeng)](https://github.com/MiaoWuNYA/rikkahub-sillytavern-android)**、**[LastChat](https://github.com/Cocolalilal/LastChat)**、**[白守 (BaiShou)](https://github.com/foxletters-hq/BaiShou)** 与 **[RPClient](https://github.com/KafuuNeko/RPClient)**：在移动端酒馆兼容、流式容错、端侧记忆召回与前沿交互打磨上的宝贵灵感。

本项目遵循 [AGPL-3.0 License](LICENSE) 开源协议。
