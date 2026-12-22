<div align="center">

<img src="docs/app-icon.png" width="96" alt="Kairos 图标"/>

# Kairos

> **Kairos（古希腊语：καιρός）**——与机械流逝的线性时钟 *Chronos* 相对，意为「恰逢其时的关键契机」。让真正相关的记忆在最需要它的那一轮自然浮现，让后台白盒 Agent 工坊为前台沉浸剧场持续施工。

### Chronos 沉浸剧场 × Kairos 白盒 Agent 工坊 · 安卓原生 AI 角色扮演客户端

**纯原生 Compose 手感 · 双弧相位切屏 · 内置共享 Ubuntu 底座**<br>
**Embedding 2 / Decision 2 尾召回 · 时序记忆图谱 · 全链路抗截断**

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

## 核心理念：Chronos × Kairos 双生架构

**Kairos v2.3** 彻底打通「前台纯粹演戏」与「后台全权 Agent 施工」：
* **Chronos（左弧暖金 · 沉浸剧场）**：专注极简流畅的原生 Compose 角色扮演体验，拒绝网页套壳、花哨挂件、玄学采样滑块与一切内置商业广告；前台保持轻提示词、强记忆、小说级阅读排版。
* **Kairos（右弧铂蓝 · 白盒 Agent 工坊）**：采用「**原生直连快车道 + PRoot 本机真库活通道**」双轨架构——常规读写走 **7 大高内聚原生直连工具**毫秒级修改真库（自动建快照、同步向量与图谱，零手动同步）；批量审计、清洗外部角色卡/世界书与现场自造 Python 新工具则经自动注入的本机真库通道直连内置 **Ubuntu 24.04 (ARM64) 底座**。
* **前缀缓存死保（Prompt Caching First）**：头部系统提示词、常驻核心档案（`/core.md`、`/state.md`，兼容 `/profile.md`、`/preferences.md`）与记忆目录保持字节级稳定；长篇档案、2-hop 关系图谱与溢出早年对话仅在最后一条 `USER` 消息前尾部近因注入。

---

## 核心能力

### 一、 Chronos ⇄ Kairos 双模式切换、7 大原生直连工具与 PRoot 真库活通道
* **1.38s AGSL 3D 双弧能量切屏**：Android 13+ 原生 GPU `RuntimeShader` 120Hz 渲染，严格对应左弧暖金 **Chronos** 与右弧铂蓝 **Kairos**，0.64s 纯黑幕静默换页零闪白（支持在「外观与主题」中自由开关瞬切）；抽屉内按「自动做梦记录」与「工坊对话」清晰分组，做梦线程默认续写并附带一键「新开做梦对话」按钮。
* **7 大高内聚原生直连 RP 工具（零手动同步 + 写前自动快照）**：将全库读写收敛为 `rp_character`、`rp_conversation`、`rp_memory`、`rp_graph`、`rp_lorebook`、`rp_persona`、`rp_snapshot` 7 把核心钥匙，毫秒级直连真库并自动触发向量/图谱刷新与写前自动快照回滚；彻底取消繁琐的“手动同步数据”步骤。
* **开箱即用的共享 Ubuntu 24.04 底座 + 本机真库活通道**：ARM64 安装包内置离线 Linux 运行环境（`python3` / `rg` / `jq` / `sqlite3` / `git`），执行命令时按需静默拉起 `127.0.0.1` 内部数据通道并自动注入 `KAIROS_RP_API` / `KAIROS_RP_TOKEN`（输出自动脱敏）；内置纯标准库直连底座 `scripts/kairos_rp.py` 与 3 个实战脚本（`rp_timeline_audit.py` 全量时间线与约定审计、`rp_memory_dedup.py` 记忆图谱体检去重、`rp_import_lore.py` 外部 Markdown / 酒馆卡清洗入库），无需重打包即可现场让 AI 造新脚本直写真库；同时支持 **SSH 远端工坊**。
* **分层工坊界面与 4 张开箱实战示例卡**：首屏只放人直接操作的「绑定角色（含快捷快照回滚）」「4 套白盒预设（记忆整理师 / 剧情导演 / 世界观工匠 / RP 工具工匠）」「4 张开箱实战示例卡（点击自动切预设拉起工坊开跑）」；AI 规则文件、PRoot 运行环境与完整快照管理收口至底部折叠透明白盒区，随时可看可改、不抢主视野。

### 二、 Embedding 2 × Decision 2 尾召回、自动做梦与时序关系图谱
* **三模型透明协作（`Chat × Embedding 2 × Decision 2`）**：
  * **原生非对称向量检索**：采用 `RETRIEVAL_QUERY` / `RETRIEVAL_DOCUMENT` 与文档 `title` 编码，本地 `VEC1` Float32 二进制缓存升级至 `v2_asym` 空间，无嵌入模型或冷却期自动词法兜底；
  * **解放 Decision 2 前向视野**：粗排候选扩容至 **48 条** + **6000 字**近期语境，内置 **记忆档案 / 关系图谱 / 早年对话分层保底配额** 与 **RP 专属 4 档校准 Rubric**；
  * **Roll 必重召回 + 同轮冻结**：重新生成（Roll）或编辑重发立即清空冻结态重新召回，同轮多步工具调用期间冻结召回 100% 保护前缀缓存；
  * 每条回复的 **用量 → 耗时拆解** 精确呈现 **向量检索 / 决策精排 / 主模型首字 / 流式生成** 四段耗时与占比。
* **时序记忆关系图谱（Temporal Relation Graph）**：SQLite 实体关系图数据库以 `valid_from` / `valid_to` / `is_current` 记录羁绊、阵营、物品归属与未解约定（`VOW`），强隔离「现行生效 / 历史已撤销」防精分；交互式画布内置文字防重叠、手动编辑锁定保护、重复实体一键合并与独立图谱同步/撤回。
* **极速冻结快照自动做梦（Auto Dream）与一键撤销**：触发做梦瞬间冻结待整理批次直连真库整理，前台继续聊天零阻塞、不报忙、不串台；每次做梦前强制自动留存快照，角色记忆页支持「一键撤销上次做梦」，并在「记忆与世界演进」总控页统一管理跨角色阈值与本地 `VEC1` 缓存。

### 三、 现代沉浸 RP 体验、全链路容错与全新设置中心
* **轻量演绎与叙事规范**：摒弃酒馆滑块玄学与万字破限，提供干净可控的轻量全局叙事基调（视角/节奏/禁代写用户台词/抑制翻译腔）、**行内静默时间线时间戳**全局策略（零破坏前缀缓存）与空回复重试次数配置。
* **全链路抗截断 + 空回复静默重拉与明牌报错**：
  * 0 字空回复（含只吐思考链无正文）自动换 Key 静默重拉（支持 `0~3` 次配置）；连试仍空则展示带上游 `finishReason` 的醒目红色报错条与一键重试；
  * 支持最后一条 AI 回复一键原地「续写（▶）」及编辑删尾重续，内置重叠去重拼接与 `MAX_TOKENS`/断流自动接力。
* **小说级沉浸阅读与自由定制**：支持对话引号高亮、字体与自定义导入字体、字号 / **正文行高 / 段落间距** 实时多段 RP 排版预览，以及 **12 项消息操作栏自定义**（底栏直显 ↔ 更多菜单 ↔ 已隐藏）。
* **全新 Chronos × Kairos 五大设置中心**：顶部内置 **Kairos 运行态总览卡**（主模型、3 引擎管线就绪度、Google 号池健康度、Ubuntu 底座状态与 `AI 用量统计` 直达）；五大正交分组全页动态状态回显，彻底消除多层套娃与重复图标。
* **实用工具箱**：上下文构成透视（核算 Prefix Cache 稳定度）、纯剧本阅读与导出、提示词前缀 Diff 诊断、完整用量仪表盘与永久模型名快照归档。

### 四、 酒馆角色卡生态、前沿直连号池与现代语音
* **V2 / V3 角色卡一键直导**：完整导入 PNG/JSON 角色卡头像、系统设定、开场白、`mes_example`、`post_history_instructions`，自动解包内嵌世界书（`character_book`）与正则脚本。
* **纯净直连 + Google 跨 Key 智能号池（`KeyRoulette`）**：原生直连 Google、Anthropic、OpenAI、DeepSeek、Grok、小米 MiMo 与各类兼容端点；Google 多 Key 跨 Key 逐次轮询与强模型优先梯队调度（`Helium → Hydrogen → 3.8 → 3.6`，全池不可用再降级前排 Key 的 `3.5 Flash Lite`），内置 10 秒首包超时、30 秒流中防卡死看门狗与网络设置强制 HTTP/1.1 开关。
* **现代 VoiceDesign 语音 & 角色专属音色**：聚焦 **Gemini 3.8 TTS** 与 **小米 MiMo V2.5 TTS**，支持角色独立绑定音色、仅朗读引号对话 / 跳过括号动作及语速调节。
* **独立包名、局域网纯文本 RP API 与双向备份兼容**：独立包名 `me.kairos.app`（与 RikkaHub 双开共存，Material You 单色自适应图标）；内置局域网 Web 服务器支持电脑大屏编辑，并开放带一次性令牌的 **纯文本 RP 直连 API**（无需导出百兆整包即可由外部工具直接读写与快照回滚），同时兼容 RikkaHub 3.4.0 备份互导。

---

## 快速上手与下载

1. **下载安装**：
   * 前往 [**GitHub Releases**](https://github.com/hufengjuexue/kairos/releases/latest) 直接下载 `.apk`，或在 [**Komi Store**](https://komistore.app/) 搜索 **`Kairos`** 一键安装与跟进更新。
   * **APK 怎么选？**
     * `kairos-*-arm64-v8a.apk`（约 60 MB，内置离线共享 Ubuntu 24.04 Agent 底座）—— **绝大多数现代安卓手机首选**。
     * `kairos-*-universal.apk`（约 63 MB）—— 全架构通用包（ARM64 + x86_64，适合模拟器或不确定手机架构时使用）。
2. **配齐三引擎**：进入「设置 → 引擎与多模态 → AI 提供商与号池 / 默认模型与提示词」，配置 **主对话模型**、**Embedding 2 嵌入模型** 与 **Decision 2 决策重排模型**。
3. **导入角色开聊，随时双弧切工坊**：直接导入 V2/V3 规格 PNG/JSON 角色卡在 **Chronos** 开演，点抽屉内双弧徽章即可瞬移至 **Kairos 工坊** 用脚本与技能持续打磨世界观。

---

## 致谢与协议

向以下开源基石与同路探索者致敬：
* **[RikkaHub](https://github.com/rikkahub/rikkahub)**：提供现代优雅的 Android Jetpack Compose 原生前端与底层通信框架；
* **[华灯 (Huadeng)](https://github.com/MiaoWuNYA/rikkahub-sillytavern-android)**、**[LastChat](https://github.com/Cocolalilal/LastChat)**、**[白守 (BaiShou)](https://github.com/foxletters-hq/BaiShou)** 与 **[RPClient](https://github.com/KafuuNeko/RPClient)**：在移动端酒馆兼容、流式容错、端侧记忆召回与前沿交互打磨上的宝贵灵感。

本项目遵循 [AGPL-3.0 License](LICENSE) 开源协议。
