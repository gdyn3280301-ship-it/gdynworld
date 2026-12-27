# GdynWorld (`docs/`) 文档总索引与项目状态看板

> **核心封口跟踪**（工作区 `0.5.8`）见 [五批封口与验收](CORE-CLOSURE.md)。下方历史看板以 `0.5.3` 为基线，保留原始结论。脚本薄钩子是独立子项。
> **给所有参与开发的 AI（Claude / GPT / Gemini）**：开工前先扫一眼本页，明确**哪些正在做、哪些已经做完别返工、哪些已经否决严禁再做**。当前详细施工单永远以 **[GPT-HANDOFF.md](GPT-HANDOFF.md)** 为准。

---

## 一、正在处理 / 待做总表（Active & Pending）

| 优先级 | 归属层 | 事项 | 对应文档 / 关键文件 |
| :---: | :---: | :--- | :--- |
| **P0** | 核心 | **载具撞墙到处抽搐**（`World.java` `separateGround` 放错时机 + 地形 `IS=0` 去阻尼 + `budget` 过小；顺查 `Wheel` 阻尼） | [GPT-HANDOFF.md](GPT-HANDOFF.md) · `World.java` |
| **P0** | 核心 | **碰撞瞬间客户端帧数暴跌**（实测 125~225ms：`PieceMesh.build/upload` 同步重编、`PieceSync` 同步光照/碰撞体、`DecorWorld` 逐块 `renderSingleBlock`） | [GPT-HANDOFF.md](GPT-HANDOFF.md) · `ClientPieces`/`PieceMesh`/`DecorWorld` |
| **P1** | 核心 | **`BenchTest` 服务端每刻中位偏高**（`scene 2.77ms` / `bodies 2.22ms` vs `base 1.87/1.60ms`）& `CreationUiTest.files` 5x 核验 | [GPT-HANDOFF.md](GPT-HANDOFF.md) |
| **P1** | 核心 | **自定义 NPC 压测热点**：客户端 100 NPC 渲染纯 CPU 瓶颈（`NpcRenderer` 34.2% / `nglTexSubImage2D` 5.3%）；服务端 `TargetWatch.tick` 183ms 偶发尖峰 | [SABLE-AND-NPC-BENCH.md](SABLE-AND-NPC-BENCH.md) |
| **P1** | 核心/运维 | **`ChunkTest.flight` 噪声与调度余量**（`PerlinNoise` 24.5% / `Unsafe.park` 63.2%）& 正式启动器推荐 Java 21 **分代 ZGC**（消除测试 `SerialGC` 380ms 停顿） | [GPT-HANDOFF.md](GPT-HANDOFF.md) |
| **P2** | 核心 | **地形接触有限支持力上限 `0 ≤ j_n ≤ j_max`（雪/沙/树叶极易陷穿不甩尾、土墙平滑陷落、压塌玻璃桥）+ 树木倾倒（含蜂巢/柱子）+ 碾压耕地甘蔗 + 接触研磨 + 3 档 LOD** | [GPT-HANDOFF.md](GPT-HANDOFF.md) · `World`/`Crash`/`Terrain` |
| **P2** | 脚本+薄核心 | **车内撞击过载伤 + 通用「生物高速擦地摩擦」+ 部位牵动布娃娃瘫晕**（统一物理涌现，不写死跳车特判） | [GPT-HANDOFF.md](GPT-HANDOFF.md) · `BasicImpacts.java` |
| **P2** | 核心 | **物理刚体高速撞水「水击冲击」+「表面张力」可选项**（玩家/生物保留 MC 跳水无伤特色） | [GPT-HANDOFF.md](GPT-HANDOFF.md) |
| **P2** | 脚本+核心 | 天穹光影剩余项：极致档**亚体素（Sub-Voxel）方块光真阴影**、**甘蔗摇摆 + 车/实体压弯草木**、选择框透明、树叶粒子、核验 `Acoustics` 出水 | [CELESTIAL-ULTRA-AND-FIXES.md](CELESTIAL-ULTRA-AND-FIXES.md) |
| **P2** | 核心 | **协程框架 5 项实用升级**（`waitUntil` 超时、`awaitAny` 竞态、带返回值 `@Coroutine` 辅助方法、`launchChild` 结构化并发、活跃协程诊断） | [GPT-HANDOFF.md](GPT-HANDOFF.md) · `Co.java` / `internal/co/` |
| **P2** | 脚本公共层 | **真电流网络（节点电压法 MNA）+ 电磁耦合**（焦耳热、电磁铁、安培/洛伦兹力、涡流刹车） | [CIRCUIT-AND-EM.md](CIRCUIT-AND-EM.md) |
| **P2** | 核心/脚本 | **柱状导槽装填 + GPU 局部 `32³` 压力波定向爆炸 + 三层动态撞击音效（去塑料感）** | [GPT-HANDOFF.md](GPT-HANDOFF.md) |
| **P2** | 脚本层 | **工程综合检测仪**（手持多合一万用表：实时看空气/风速气室、热量温度、关节应力/承重、电能电压电流与磁场） | [GPT-HANDOFF.md](GPT-HANDOFF.md) |
| **P2** | 核心/脚本 | **类机械动力 1D 旋转传动网**（齿轮/传动轴/皮带/变速箱/离合器/飞轮，真实扭矩惯量耦合，2000 齿轮 `< 0.02 ms`） | [GPT-HANDOFF.md](GPT-HANDOFF.md) |
| **P2** | 待选池 | **服务器实用插件化功能（待用户拍板）**：防矿透（Anti-Xray）、轻量 CoreProtect 回滚、`/lagtop`、动态视距/模拟距离、死亡墓碑 | [GPT-HANDOFF.md](GPT-HANDOFF.md) |
| **P3** | 核心/测试 | 剩余低优先项：FerriteCore `StateHolder` 压缩、`PieceMesh` GPU 光照与休眠合批、刚体延迟补偿、四元数俯仰、`test/run.py` 600s 超时与 `WinError 32` 重试、5 处 `--view` 首帧纯天空 | [ENGINE-MIXIN-ROADMAP.md](ENGINE-MIXIN-ROADMAP.md) |

---

## 二、已解决 / 已落地（Done — 无需重复施工）

### `0.5.1` 刚完成并验收通过
- ✅ **全部旧 P0 测试清零**：`IdleTest.stutter`（5/5）、`VanillaLoadTest.autosave`（5/5）、`ChunkTest.flight --bench`（1/1，生成 43~44 区块/秒）、`BatchTest.same`（4/4）、`CrashTest`（50/50，撞地最慢单刻 `21 → 6~8 ms`）、`SoakTest`（4/4，NPE 消除且 `Crew.help` 消失）。
- ✅ **大批引擎级 Mixin 落地**：无边框全屏（`WindowMixin` 保住杜比视界/HDR）、`BlockCollisions`/`QueryShapes` 零分配、`BakedQuadMixin` 去重、`Unseen` 扩展方块实体与 `OcclusionQueue` 异步、`NpcRenderer`/`NpcVertices` 瘦身、`HudSprites` 合批、`Aero` 原生旋转气动、`CraftingMenuMixin`、`EarlySpawnMixin`、`ExitWaitMixin`、`CompressionEncoderMixin`、`glGetUniformLocation` 缓存。
- ✅ **天穹光影升级（`CelestialTest` 13/13）**：新增 `3 极致 (Ultra)` 档、Beer-Lambert 深色写实水 + 48 步降噪 SSR 倒影、水下青绿阳光光柱与物理吸收雾、实时风向摆动、动态模糊独立开关。
- ✅ **自动清理机器人（`CleanupTest` 1/1）**：`AutoCleanup.java`（17 项可配置参数，清掉落物/无主残骸/箭矢与**地图方块裂纹**，保护命名/附魔/建筑/载具，视野内派发清洁无人机）。
- ✅ **双翼机飞控调稳（`AirTest` 18/18）**：`Biplane.java` 俯仰阻尼翻倍压平海豚跳。
- ✅ **横向压测完成**：Lord Era vs Sable 2.0.6（Rust Rapier）6 场景对比 + 自定义 NPC 50/100/200 寻路、60/120 混战、2400 刻耐力、100 NPC 客户端渲染，见 [SABLE-AND-NPC-BENCH.md](SABLE-AND-NPC-BENCH.md)。

### `0.5.0` 及更早版本已落地
- ✅ 自研物理引擎（SIMD `WideKernel`、刚体、关节、车轮、方块空间、断裂、软体、气动、热力、磁铁、外引力）、传送门、3D 声学与 32 声道、连接材质、动态环境（天空/音效/萤火虫）、拼音搜索与自动切输入法、后台无感换资源、自有 UI Kit、Spark 级内置 Profiler、脚本热重载与协程框架、自治转换图。

---

## 三、已否决 / 明确不做（Rejected — 严禁再提或返工）

| 否决项 | 否决原因 |
| :--- | :--- |
| **区块无锁只读裸数组镜像**（`ENGINE-MIXIN-ROADMAP #1`） | 火焰图实测读取 `BlockState` 仅占几个百分点，投入产出比太低 |
| **OIT 无序透明 & 纹理流式降采样**（`ENGINE-MIXIN-ROADMAP #9`） | 现阶段复杂度过高、与原版/光影管线冲突风险大，暂不做 |
| **ThreatenGL / Nvidium / StarLight / GPUBooster RBO** | 分别因破坏线程安全、闭源 N 卡专用、1.21.1 原版已内置、与光影 FBO 冲突而排除 |
| **Photon 桥接 & LDLib2 依赖** | 均已彻底移除，改用自研 UI Kit 与特效编辑器 |
| **Valkyrien Skies（瓦尔基里）接入** | 已全面转向自研物理引擎，仅保留历史调研文档 |
| **“跳车惩罚”单独写死特判** | 违反涌现原则，改用统一的「生物高速擦地摩擦 $\mu \times v_t$」规则 |
| **玩家/生物高速落水摔伤** | 保留 Minecraft 经典的跳水无伤特色；水击冲击仅作用于物理刚体 |
| **额外再做一个环境音效主界面开关** | 已有脚本参数入口且用户已找到，明确撤回 |
| **兼容层代码** | 遵循 `AGENTS.md`，不做无意义兼容层 |

---

## 四、全部 49 份 `docs/*.md` 状态总表

> 状态图例：`🔥 活跃待办` · `📘 现行参考` · `📊 基准数据` · `✅ 已完成归档` · `❌ 已否决/废弃`

### 1. 活跃施工单与未完设计（仅剩 3 份核心/附属封口文档）
| 文档 | 状态 | 说明 |
| :--- | :---: | :--- |
| [CORE-CLOSURE.md](CORE-CLOSURE.md) | 🔥 活跃待办 | **核心封口五批跟踪与验收单**（协程、物理接触/查询、TargetWatch/RestMeshes、RenderHooks、MCP 诊断，待编译与跑测验收） |
| [CORE-HOOKS-QUICKSTART.md](CORE-HOOKS-QUICKSTART.md) | 🔥 活跃待办 | **五批核心薄钩子验收说明**（VanillaEvents、伪装/斜坡/1/16雕刻、容器/Capabilities、世界生成/主菜单 UI、体态/手部/ScriptEntity，待编译与跑测验收） |
| [CREATION-ROADMAP.md](CREATION-ROADMAP.md) | 🔥 活跃待办 | **创造附属标准体系与能源动力总规划**（Stage 1~3 已落地，剩 Stage 4 全链路生存配方闭环与 Stage 5 扩展标准） |
| [CORE-HOOKS-ROADMAP.md](CORE-HOOKS-ROADMAP.md) | 📘 现行参考 | 薄钩子原始对照表（前 5 批已入码；新增「物理结构变建筑」与「刚体间有限屈服 `j_max` 可选项」两个待选尾项） |
| [VFX-EDITOR-PLAN.md](VFX-EDITOR-PLAN.md) | 📘 远期规划 | 简单特效编辑器方案（替代已移除的 Photon） |
| [mc-agent.md](mc-agent.md) | 📘 远期规划 | 游戏内 Agent 设计草案（远期规划） |

### 1.5 本轮已完工归档的 6 份原活跃文档（无需再返工）
| 文档 | 状态 | 说明 |
| :--- | :---: | :--- |
| [LAYERING-REFACTOR.md](LAYERING-REFACTOR.md) | ✅ 已完成归档 | 三层架构拆分已完成（已删 `vanilla-expansion`，`creation-expansion` 动态槽已清空） |
| [CIRCUIT-AND-EM.md](CIRCUIT-AND-EM.md) | ✅ 已完成归档 | `core.electric` MNA 求解器 + 电网底座 + 创造附属 Stage 3 9 个正牌电气真方块全落地 |
| [GPT-HANDOFF.md](GPT-HANDOFF.md) | ✅ 已完成归档 | 主体 P0/P1/P2 已落地，剩余核验项已并入 [CORE-CLOSURE.md](CORE-CLOSURE.md) |
| [ENGINE-MIXIN-ROADMAP.md](ENGINE-MIXIN-ROADMAP.md) | ✅ 已完成归档 | ~90% 引擎 Mixin 优化已落地，核心优化满足封板标准 |
| [CELESTIAL-ULTRA-AND-FIXES.md](CELESTIAL-ULTRA-AND-FIXES.md) | ✅ 已完成归档 | 极致档、深色水、SSR、水下光柱、风向摆动、动态模糊已落地 |
| [PHYSICS-RENDER-OPT.md](PHYSICS-RENDER-OPT.md) | ✅ 已完成归档 | `DepthHierarchy` / `LocalMesh` / `RestMeshes` 等核心优化已合入 |

### 2. 基准测试、性能数据与工具手册（排查性能必查）
| 文档 | 状态 | 说明 |
| :--- | :---: | :--- |
| [SABLE-AND-NPC-BENCH.md](SABLE-AND-NPC-BENCH.md) | 📊 基准数据 | **最新**：Lord Era vs Sable 2.0.6 对比 & 自定义 NPC 长时压测与火焰图 |
| [TEST-RESULTS.md](TEST-RESULTS.md) | 📊 基准数据 | 第一轮全量测试（A1–A8、B1–B3、C/D/E）与火焰图基线 |
| [AI-TESTING.md](AI-TESTING.md) | 📘 现行参考 | AI 自动化测试命令、槽位与 `--bench`/`--profile`/`--view` 用法手册 |
| [RELEASE-AND-BUILD-GUIDE.md](RELEASE-AND-BUILD-GUIDE.md) | 📘 现行参考 | 本地打包、干净 checkout 验收、代理推送与 GitHub Release 发版标准教程 |
| [TEST-HANDOFF.md](TEST-HANDOFF.md) | 📘 现行参考 | 测试执行规范与多 Agent 并发注意事项 |
| [PERF-AUDIT-PLAN.md](PERF-AUDIT-PLAN.md) | 📘 现行参考 | 6 大压测场景与多核 CPU / GPU / C++ 加速决策矩阵 |
| [NATIVE-SOLVER-BENCH-PLAN.md](NATIVE-SOLVER-BENCH-PLAN.md) | 📘 现行参考 | C++ / Rust (FFM) 求解核纯性能对照测试方案（按需启动） |

### 3. 现行系统架构参考（已落地，改相关模块时查阅）
| 文档 | 状态 | 说明 |
| :--- | :---: | :--- |
| [BLOCK-SPACE-DESIGN.md](BLOCK-SPACE-DESIGN.md) | 📘 现行参考 | 物体、零件与方块空间核心架构 |
| [PHYSICS-DESIGN.md](PHYSICS-DESIGN.md) | 📘 现行参考 | 数学与物理模拟框架规范 |
| [PHYSICS-ENGINE-PLAN.md](PHYSICS-ENGINE-PLAN.md) | 📘 现行参考 | 内置物理引擎与可选后端架构 |
| [PHYSICS-RESEARCH.md](PHYSICS-RESEARCH.md) | 📘 现行参考 | 自研物理引擎算法调研（Box2D Soft-Step / SIMD） |
| [AIR-DESIGN.md](AIR-DESIGN.md) | 📘 现行参考 | 气室、浮力、空气动力与脚下摩擦 |
| [PORTAL-DESIGN.md](PORTAL-DESIGN.md) | 📘 现行参考 | 传送门架构与脚本写法 |
| [AUDIO-DESIGN.md](AUDIO-DESIGN.md) | 📘 现行参考 | 3D 空间声音系统（回声/遮挡/多普勒/声道） |
| [RENDER-PLAN.md](RENDER-PLAN.md) | 📘 现行参考 | 客户端渲染、物理物体与自有光影管线 |
| [CLAUDE-RENDER-HOOKS.md](CLAUDE-RENDER-HOOKS.md) | 📘 现行参考 | 光影核心挂点接口清单 |
| [UI-KIT-PLAN.md](UI-KIT-PLAN.md) | 📘 现行参考 | 自有界面库（UI Kit）架构与控件规范 |
| [COROUTINE-DESIGN.md](COROUTINE-DESIGN.md) | 📘 现行参考 | 脚本协程与响应式框架设计 |
| [SCRIPT-PACKS.md](SCRIPT-PACKS.md) | 📘 现行参考 | 脚本包规范与微开发环境 |
| [AUTONOMY-DESIGN.md](AUTONOMY-DESIGN.md) | 📘 现行参考 | NPC 自治：转换图、意愿打分、自动职业与认领 |
| [PROFILER-DESIGN.md](PROFILER-DESIGN.md) | 📘 现行参考 | 内置 Spark 级性能剖析器设计 |
| [CHUNK-LOADING.md](CHUNK-LOADING.md) | 📘 现行参考 | 区块并行加载与生成设计 |
| [RESOURCE-RELOAD-OPT.md](RESOURCE-RELOAD-OPT.md) | 📘 现行参考 | 后台无感资源重载与四层优化 |
| [model-pipeline.md](model-pipeline.md) | 📘 现行参考 | 专业 GLB 模型与特效接入路线 |
| [client-script-delivery.md](client-script-delivery.md) | 📘 现行参考 | 外置客户端脚本分发与断线恢复 |

### 4. 已完成归档 / 历史交接（无需再动）
| 文档 | 状态 | 说明 |
| :--- | :---: | :--- |
| [AUTO-CLEANUP-BOT.md](AUTO-CLEANUP-BOT.md) | ✅ 已完成归档 | 0.5.1 已实现 `AutoCleanup.java` 并通过 `CleanupTest` |
| [PHYSICS-EMERGENCE-PLAN.md](PHYSICS-EMERGENCE-PLAN.md) | ✅ 已完成归档 | 物理涌现规划（主体已落地，新需求已合入 `GPT-HANDOFF.md`） |
| [PHYSICS-EMERGENCE-WORK.md](PHYSICS-EMERGENCE-WORK.md) | ✅ 已完成归档 | 2026-12-24 物理涌现施工单（已完成） |
| [RENDER-OPTIMIZATION-ALL-IN-ONE.md](RENDER-OPTIMIZATION-ALL-IN-ONE.md) | ✅ 已完成归档 | 一体式客户端优化调研（已合入 `ENGINE-MIXIN-ROADMAP.md`） |
| [RENDER-RESEARCH.md](RENDER-RESEARCH.md) | ✅ 已完成归档 | 早期渲染优化调研 |
| [GRAVITY-HOOKS.md](GRAVITY-HOOKS.md) | ✅ 已完成归档 | 重力、重量与流体挂点清单（已落地） |
| [CLAUDE-HANDOFF.md](CLAUDE-HANDOFF.md) | ✅ 已完成归档 | 2026-12-11 早期核心交接记录 |
| [P0-design.md](P0-design.md) | ✅ 已完成归档 | 2026-12-02 P0 底层重构设计稿（已完成） |
| [GLB-SKIN-AUDIT.md](GLB-SKIN-AUDIT.md) | ✅ 已完成归档 | 0.3.2 GLB 蒙皮核对记录 |
| [SABLE-API-AUDIT.md](SABLE-API-AUDIT.md) | ✅ 已完成归档 | Sable 2.0.6 接口调研（已完成对接与对比） |
| [SCENE-ASSEMBLY.md](SCENE-ASSEMBLY.md) | ✅ 已完成归档 | 场景物品拼装与结构破坏早期草案 |
| [SCENE-INTERACTION.md](SCENE-INTERACTION.md) | ✅ 已完成归档 | 3D 交互概念设计 |
| [COMPONENT-PICKUP.md](COMPONENT-PICKUP.md) | ✅ 已完成归档 | 组件与手持物品转换草案 |
| [VISUAL-VEHICLE-PLAN.md](VISUAL-VEHICLE-PLAN.md) | ✅ 已完成归档 | 早期视效与飞行载体分工 |
| [same-camera-view.md](same-camera-view.md) | ✅ 已完成归档 | 同机位第二视图最小验证方案（已用于传送门） |

### 5. 已否决 / 独立远期（不参与当前迭代）
| 文档 | 状态 | 说明 |
| :--- | :---: | :--- |
| [MOVING-SPACES.md](MOVING-SPACES.md) | ❌ 已否决/废弃 | 瓦尔基里（Valkyrien Skies）接入调研，已放弃改自研 |
| [PORTING-TERRARIA.md](PORTING-TERRARIA.md) | ❌ 已否决/废弃 | 迁移到泰拉瑞亚（tModLoader）远期构想，当前不执行 |
