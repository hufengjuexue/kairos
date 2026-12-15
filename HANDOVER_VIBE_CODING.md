# Kairos 工程交接文档（v1.7.0 · `E:\kairos`）

写给接下来接手的开发者与 AI Agent。看这份即可掌握当前仓库形态、双轨分支纪律与核心架构，无需翻查早年“华灯 / 终极 RP”过渡记录。

---

## 一、 仓库、身份与发版现状

- **项目名称**：**Kairos**（由原 `zhongji` / `huadeng` 演进独立）
- **GitHub 仓库**：`hufengjuexue/kairos`（`myfork` 指向该仓库；`upstream` 指向原版 `RikkaHub`）
- **本地工作目录**：`E:\kairos`
- **Android 包名**：`me.kairos.app`（与原版 RikkaHub 彻底隔离共存，使用独立自适应 Lain 图标）
- **当前版本**：`v1.7.0`（`versionCode = 223`，紧接 `v1.6.2` / `222`；`update.json` 与 `UpdateChecker.kt` 均已对齐 `hufengjuexue/kairos`，`build.yml` 自动将 `update.json` 更新日志写入 GitHub Release 描述，Room 数据库 v36 并保持 RikkaHub 3.4.0 / Room v35 双向备份兼容）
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

- **该省的极致省**：坚决不静态内嵌百兆级 Python (Chaquopy)、离线结巴词典、MLKit 本地模型或 300MB 端侧向量 C++ 引擎；Agent 执行代码按需走 `Workspace`（PRoot Ubuntu / SSH）按需拉取。
- **不该省的用最好**：死保云端高质量 Embedding + 尾部近因注入（保云端 Prefix Cache 不分叉）+ 决策模型二阶段精排 + Room v34 时序记忆图谱。
- **不代替人工加无用私货**：UI 保持原生 Material 3 Expressive 简洁风格，拒绝花哨气泡贴图与冗余空壳页面。

---

## 四、 Kairos 核心能力矩阵（基于 RikkaHub 3.2.0+）

1. **尾部向量召回与决策精排（`MemoryVectorTailTransformer`）**
   - **头部常驻**：`/core.md` 与 `/state.md`（双向兼容旧版 `/profile.md`、`/preferences.md`，Room 打开数据库时也会自动幂等迁名）常驻顶部系统上下文，不参与分片漂移。
   - **一阶段粗召回（Stage 1）**：`/topics/*.md` 等深层档案与超出 `limitContext` 的早先原始对话按完整逻辑段切块（不再 `take(420)` 暴力截断），优先走云端 Embedding 余弦相似度（`VEC1` 二进制 Float32 本地持久化缓存 `VectorStoreCache`）；无嵌入模型或接口异常时自动走本地中英文词法相关性兜底。
   - **二阶段决策精排（Stage 2）**：`ModelType.DECISION`（Google `gemini-decision-1`，走 `POST /v1beta/decisions` 单前向批量评估；留空时若已启用提供商含 Decision 模型则自动激活）或用户显式选择的轻量 `CHAT` 模型（超短 Listwise 索引重排，强制关闭 Thinking 防消耗），对粗召回并集候选池（上限 24 条）做上下文裁决，过滤误召回后保留 Top-6 并按 `(path, order)` 排序注入最后一条 User 消息之前；同轮多步工具调用期间冻结召回结果（`frozenTurnRecall`），死保前缀缓存。
   - **压缩前打捞与新手指引**：`extractBeforeCompression` 全量打捞待压缩轮次（`maxTurns = Int.MAX_VALUE`、`ASSISTANT_MESSAGE_LENGTH = 8000`）；`OnboardingGuideOverlay`（6 页 PPT 引导）已收口完整三阶 RP 教程并挂载至设置主页顶栏。
   - **故障无感降级**：Embedding 或 Decision 接口异常均带 60 秒冷却窗口（TTL），自动回退一阶段 / 词法兜底，绝不阻塞主对话。

2. **时序记忆关系图谱（Room v33 → v34 → v36）与可控整理技能**
   - **实体与迁移**：`MemoryGraphEntity.kt`、`Migration_33_34.kt`、`Migration_34_35.kt`、`Migration_35_36.kt`、`MemoryGraphRepository.kt`，使用 `valid_from` / `valid_to` / `is_current` 记录实体关系演变，旧关系转入历史时间线而不覆盖丢失。
   - **2-hop 尾注召回与显式 Skill 解绑**：`MemoryVectorTailTransformer` 自动按实体/别名命中图谱节点、拉出 2-hop 活跃关联链并优先保活 `VOW` 约定，输出严格区分 `[现行生效]` 与 `[历史已变更/已撤销]`；内置默认开启且可自由开关的 `current-conversation-memory` 技能同步维护冷热 Markdown 与 `graph_upsert_relations`，新助手 `autoConsolidateMemory` 默认关闭。
   - **可视化与联动**：助手详情记忆页新增「关系图谱」Tab（`MemoryGraphTab.kt`，Canvas 交互拓扑 + 筛选 + 当前/历史时间线与手工增改）；聊天消息中的图谱工具调用胶囊可直达对应助手图谱。

3. **全链路抗截断引擎与角色专属 TTS**
   - **抗截断闭环**：`UIMessage.finishReason` 透传截断原因；`Truncation.kt` 提供后缀-前缀防重字拼接与 `mergeContinuation`；`AgentLoop` 支持流中断 ≥40 字检查点保底与撞上限/静默断流自动无感接力（最多 2 次）；`GoogleProvider` 新增 30s 流中停滞看门狗；支持一键原地「续写」及编辑删尾重续。
   - **角色专属音色**：`Assistant.ttsProviderId` 支持按角色独立绑定 TTS 音色（留空跟随全局默认），`MarkdownUtils.stripMarkdown` 同步剥离残留强调符号与分割线。

3. **Provider 兼容性与 RP 体验护栏**
   - **首轮 Assistant 先手兼容**：`ChatCompletionsAPI` 自动为无前置 user 的首条 Assistant 消息补轻量合成 user 占位。
   - **中部 SYSTEM 角色透传与合并**：`GoogleProvider` / `ClaudeProvider` / `InteractionsAPI` 将中部 `SYSTEM` 消息（尾注记忆/世界书）原地转为 user 轮并自动合并连续 user 轮（`@JvmOverloads` 兼容原有反射单测）。
   - **RP 提示词工程**：`PersonaInjectionTransformer`、`PromptInjectionTransformer`（全球/模式注入/世界书）、`PlaceholderTransformer`（宏与日期）、`PromptDebugCache`（侧边栏「查看提示词」前缀分叉诊断）、`enableAntiEmptyResponse`（`systemPromptInChat`）。

4. **全模块单测覆盖**
   - 涵盖 `:ai`（含 `GoogleDecisionApiTest`、各 Provider 协议与流回放）、`:app`（含 `SettingsFieldsTest`、`MemoryGraphTest`、`MemoryVectorTailTransformerTest`、`CharaCardImportTest`、`MemoryPromptTest` 等）、`:search`、`:ui`、`:workspace`。
