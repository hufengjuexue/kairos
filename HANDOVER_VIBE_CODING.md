# Kairos 工程交接文档（v2.3.1 · `E:\kairos`）

写给接下来接手的开发者与 AI Agent。看这份即可掌握当前仓库形态、双轨分支纪律与核心架构，无需翻查早年“华灯 / 终极 RP”过渡记录。

---

## 一、 仓库、身份与发版现状

- **项目名称**：**Kairos**（Chronos 沉浸剧场 × Kairos 白盒 Agent 工坊，由原 `zhongji` / `huadeng` 演进独立）
- **GitHub 仓库**：`hufengjuexue/kairos`（`myfork` 指向该仓库；`upstream` 指向原版 `RikkaHub`）
- **本地工作目录**：`E:\kairos`
- **Android 包名**：`me.kairos.app`（与原版 RikkaHub 彻底隔离共存，使用独立自适应 Lain 图标）
- **当前版本基准**：`v2.3.1`（`versionCode = 230`；`update.json` 与 `UpdateChecker.kt` 均对齐 `hufengjuexue/kairos`，`build.yml` 自动将 `update.json` 更新日志写入 GitHub Release 描述；Room 数据库 **v37**，实现前台剧场与后台工坊对话物理隔离，并保持 RikkaHub 3.4.0 双向备份兼容）
- **编译与测试环境**：Windows 宿主机与 WSL2 无本地 JDK / Android SDK，统一由 `.github/workflows/build.yml` 在 GitHub Actions（Java 21 + `setup-android-native`）执行 **全模块 JVM 单元测试 + `assembleGithubRelease`** 并自动发布 GitHub Release（`arm64-v8a` / `universal` APK）。

---

## 二、 双轨分支纪律（防作者信息与历史污染）

| 分支名 | 定位 | 操作规则 |
| :--- | :--- | :--- |
| `upstream-sync` | 日常开发与追上游分支 | 完整保留 `RikkaHub 3.2.0+` 上游合并历史与日常增量提交；追上游时先在这里 `git merge upstream/master`（或 `upstream/main`）并解决冲突。 |
| `main` | 干净的单作者发版分支 | 只保留 `hufengjuexue` 单作者压缩提交；合入代码时切到 `main`，执行 `git merge --squash upstream-sync && git commit`，确保树与 `upstream-sync` 零 diff 且不引入上游数十位提交者签名污染，再推 `myfork main` 触发发版 CI。 |

---

## 二之二、 上游与核心参考项目追踪雷达（防遗忘 · 定期巡检清单）

> 无论是否绑成 Git remote，凡有高价值修复或惊艳交互一律「看亮点 → 吸收落地」，绝不盲搬臃肿私货。

### 1. 直接同步上游（已绑定 Git remote）
| 项目 | 仓库地址 | 本地绑定 | 重点盯什么 |
| :--- | :--- | :--- | :--- |
| **RikkaHub（主上游）** | `https://github.com/rikkahub/rikkahub` | remote `upstream` (`master`) | 底层协议栈、Provider 适配、Compose 性能与 Bug 修复、Room 迁移、Agent/Workspace 能力 |
| **华灯 (Huadeng)** | `https://github.com/MiaoWuNYA/rikkahub-sillytavern-android` | remote `origin` (`huadeng`) | RikkaHub 体系的 RP/酒馆特性与兼容修补（合入前务必剔除商业中转推广私货） |

### 2. 核心参考项目（未绑 remote · 跨架构偷师）
| 项目 | 仓库地址 | 本地路径 / 栈 | 重点盯什么 |
| :--- | :--- | :--- | :--- |
| **LastChat** | `https://github.com/Cocolalilal/LastChat` | `E:\lastchat`（Kotlin KMP） | RikkaHub 衍生系，伴侣/聊天增强、向量检索与端侧记忆实验思路 |
| **白守 2.0 (BaiShou)** | `https://github.com/foxletters-hq/BaiShou` | TS 全端 | 现役 2.0 主仓（原 `BaiShou-Together` 已归档）；时序关系图谱、实体对齐与合并、压缩前置记忆抽取、长期记忆金字塔 |
| **Operit** | `https://github.com/AAswordman/Operit` | Kotlin 原生 | 高密度交互细节（对话地图、悬浮工具、Agent 工作流；只取精华，拒臃肿） |
| **Zafiro** | `https://github.com/niki914/zafiro` | Kotlin M3 Expressive | 最新 Material 3 Expressive 视觉打磨与轻量 BYOK Agent 交互 |
| **RPClient** | `https://github.com/KafuuNeko/RPClient` | Kotlin 原生 | 同赛道纯原生本地优先 RP 客户端（角色卡、世界书、群聊、提示词审查） |
| **Kelivo / Cuplivo** | `https://github.com/Chevey339/kelivo` · `https://github.com/cuplivo/cuplivo` | Flutter (Dart) | 主题分享、多 Key 交互、多助手群聊、Ta 的来信（主动消息）、局域网同步思路 |

---

## 三、 核心元判断与架构取舍（奥卡姆剃刀）

- **该省的极致省**：坚决不静态内嵌百兆级 Chaquopy / 离线结巴词典 / MLKit 本地玩具模型或 300MB 端侧向量 C++ 引擎；脚本化世界施工统一走共享离线 **Ubuntu 24.04 (ARM64) PRoot 底座** 或 **SSH 远端工坊**。
- **不该省的用最好**：死保云端非对称 **Embedding 2** + 尾部近因注入（保云端 Prefix Cache 不分叉）+ **Decision 2** 48 候选 / 6000 字分层精排 + **Room v37** 时序记忆图谱与双模式物理隔离。
- **不代替人工加无用私货**：UI 保持原生 Material 3 Expressive 简洁风格，拒绝花哨气泡贴图、酒馆滑块玄学与多层套娃空壳页。

---

## 四、 Kairos v2.0.0+ 核心能力矩阵

### 1. Chronos × Kairos 双模式与内置 Ubuntu 24.04 Agent 工坊
- **双生相位切换与 AGSL 3D 切屏**：`KairosPhaseTransitionHost` 在 Android 13+ 使用原生 GPU `RuntimeShader` 120Hz 渲染 1.38s 双弧能量过场（左弧暖金 **Chronos 沉浸剧场** ⇄ 右弧铂蓝 **Kairos Agent 工坊**，0.64s 纯黑幕静默换页零闪白，Android 12 及以下优雅降级，并支持在「外观与主题」中关闭动效实现瞬切）。抽屉内双弧徽章记忆两边最近会话。
- **离线共享 Ubuntu 24.04 底座**：ARM64 APK 内置共享 Linux Rootfs（`python3` / `rg` / `jq` / `sqlite3` / `git`），由 `WorkspaceRepository` 首次启动静默初始化并通过 `sharedRootfsReady: StateFlow<Boolean>` 实时广播状态；所有本地项目共享同一底座零重复空间，并支持 **SSH 远端工坊**。
- **Room v37 物理隔离 + Chronos 数据桥接**：后台工坊对话按 `workspaceId` 与前台剧场彻底隔离；`WorkspaceRpDataExporter` 增量镜像角色卡、记忆 `.md`、时序图谱 `graph.json`、世界书 `lorebooks.json`、人设 `personas.json` 与全量历史对话至 `/workspace/.kairos/rp/`（附 `manifest.json` 持久化最近同步状态与白盒 `scripts/kairos_rp.py`），内置 3 套白盒 RP 施工技能（`rp-continuity-audit` / `rp-memory-workshop` / `rp-story-compiler`）；SSH 远程工作区直接通过 `rp_*` 工具读写数据库，无需本地镜像。

### 2. Embedding 2 非对称向量 × Decision 2 分层精排与时序关系图谱
- **头部常驻 + 尾部近因注入**：`/core.md` 与 `/state.md`（双向兼容 `/profile.md`、`/preferences.md`）常驻顶部系统上下文；冷层 `/topics/*.md`、2-hop 关系图谱与溢出早年对话切片仅在最后一条 `USER` 消息前尾部注入，100% 死保头部前缀缓存。
- **Stage 1（Embedding 2 非对称向量）**：原生区分 `RETRIEVAL_QUERY` / `RETRIEVAL_DOCUMENT` 与文档 `title`，本地 `VEC1` Float32 二进制缓存升级至 `v2_asym` 空间；无嵌入模型或冷却期自动走本地中英文词法兜底（并在 UI 中明确区分词法兜底，不虚报为向量引擎就绪）。
- **Stage 2（Decision 2 分层精排）**：粗排候选扩容至 **48 条** + **6000 字**近期语境窗口，内置 **记忆档案 / 关系图谱 / 早年对话分层保底配额** 与 **RP 专属 4 档校准 Rubric**；`ModelType.DECISION`（Google `gemini-decision-2`）或用户显式指定的轻量 `CHAT` 模型裁决过滤误召回，保留精排结果按 `(path, order)` 注入。
- **Roll 必重召回 + 同轮冻结 + 冷却自愈**：重新生成（Roll）或编辑重发立即清空冻结态重新召回，同轮多步工具调用期间冻结召回保前缀缓存；Embedding / Decision 故障带冷却窗口并支持在清理 VEC1 缓存时通过 `MemoryVectorTailTransformer.resetFailureCooldowns()` 立即清零冷却。
- **时序记忆关系图谱（Room v34 → v37）与可控 Auto-Dream**：`valid_from` / `valid_to` / `is_current` 严格隔离现行与历史关系并保活 `VOW` 约定；`SettingMemoryPage` 统一承载向量开关/模型/阈值/扫描深度、上下文压缩、跨角色 Auto-Dream 批量控制（仅作用于已开启记忆的角色）与 VEC1 缓存管理。
- **白盒做梦铁律（禁止后台黑盒批处理 / 伪直播）**：手动与自动做梦统一走 `WorkshopDreamCoordinator` → `ChatService.runWorkshopDreamTurn` **真正的 Kairos Agent 工坊自然对话链路**（依托 7 大原生直连 DB 的 `rp_*` 工具，零 PRoot/Python 翻楼层开销），用户在对话框内实时看到每一步思考与工具调用，随时可停止打断、中途插话引导与完成后继续返工。**严禁改回 `MemoryConsolidator` 后台黑盒批处理再把日志镜像进聊天框的伪直播路径**。

### 3. 全链路抗截断、空回复自动重试与 Google 号池
- **空回复自动重试与明牌报错**：0 字空回复（含仅吐思考链无正文）自动换 Key 静默重拉（`chronosSetting.emptyResponseMaxRetries` 支持 `0~3` 次配置，并通过 `chat_generation_empty_response_retrying` 展示状态）；连试仍空时展示带上游 `finishReason` 的醒目红色报错条与一键重试。
- **抗截断闭环**：`Truncation.kt` 重叠去重拼接、`AgentLoop` 流中断检查点保底与自动接力续写、`GoogleProvider` 30s 流中停滞看门狗、原地「续写（▶）」及编辑删尾重续。
- **Google 跨 Key 号池（`KeyRoulette` / `KeyPoolMonitor`）**：全池跨 Key 逐次轮询 + 强模型优先梯队（`Hydrogen → 3.8 → 3.6`，全池不可用再降级前 2 把 Key 的 `3.5 Flash Lite`；`3.5fl / Embedding / Decision` 锁定前 2 把 Key），10s 首包超时秒切；设置页号池健康计数按 Key 去重、以主聊天桶可服务性判定健康，并按最近冷却截止时间自动倒计时刷新。
- **现代 VoiceDesign TTS**：聚焦 **Gemini 3.8 TTS** 与 **小米 MiMo V2.5 TTS**，支持角色独立绑定音色（`Assistant.ttsProviderId`）、仅引号/跳过括号朗读与语速控制。

### 4. 新版 5 大分组设置架构与沉浸阅读
- **顶部运行态总览卡（`KairosControlOverviewCard`）**：一眼总览主模型、`3 引擎管线`（与 `SettingModelPage` 统一 `findEnabledModelById` + `vectorStorageEnabled` 严口径）、`Google 号池`、`Linux 底座`（订阅 `sharedRootfsReady` + `LifecycleResumeEffect` 自动刷新）与 `用量统计`，三个状态药丸各自可独立点击直达对应配置页。
- **五大正交分组（消灭套娃与孤儿页）**：
  1. **Chronos · 沉浸剧场**：角色、玩家人设、世界书与模式注入、记忆与世界演进（单一真相源）、演绎与叙事规范（轻基调 + 行内时间线 + 空回重试）、沉浸阅读与排版（实时零滞后多段预览 + 12 项消息操作栏定制）、主动消息；
  2. **Kairos · Agent 工坊**：工坊与运行环境、技能 (Skills)、MCP 工具协议、搜索服务（旧版独立的 `SettingChronosBridgePage` 废页已删除，后台仍由 `WorkspaceRpDataExporter` 按需自动刷新）；
  3. **引擎与多模态**：AI 提供商与号池、默认模型与提示词（专职主/辅助模型与提示词，记忆向量直达 `SettingMemoryPage`）、语音服务、媒体生成与素材；
  4. **外观与交互**：外观与主题（内嵌预设色盘 + 自定义主题管理不因动态取色锁死）、交互与快捷短语、通知与后台保活；
  5. **连接、数据与系统**：网络与代理、Web 服务器、数据与存储（返回自动刷新附件与 VEC1 统计）、请求日志、关于 Kairos。
- **新手指引（`OnboardingGuideOverlay`）**：7 页 PPT 式渐进指南（支持系统返回键关闭、对齐 v2.0.0 设置路径与双路线直达）+ 2.42s AGSL 冷启动开屏。

### 5. 全模块单测覆盖
- 涵盖 `:ai`（含 `GoogleDecisionApiTest`、`KeyRoulette` 调度与各 Provider 流回放）、`:app`（含 `SettingsFieldsTest`、`MemoryGraphTest`、`MemoryVectorTailTransformerTest`、`CharaCardImportTest`、`MemoryPromptTest` 等）、`:search`、`:ui`、`:workspace`。
