# 三层架构与代码归属

[文档索引](INDEX.md) · 开始开发 · 规范

决定一项改动放在核心、内置规则还是附属。迁移清单保留当时的目录对照。

相关文档　[创造附属的材料、能源与动力标准](CREATION-ROADMAP.md)

> **制定日期**：2026-12-26  
> **适用范围**：主模组核心 Java（`src/main/java`）、主模组内置脚本（`src/main/resources/lordera_scripts/`）、创造附属（`creation-expansion`）、战斗附属（`combat-expansion`）、示例目录（`examples/`）。  
> **前置决策**：已彻底取消并删除 `vanilla-expansion`（原版扩展模组），其定位并入 `creation-expansion`；主模组 `internal/item/` 下的 4 根核心法杖（`BuildingWandItem`、`NpcCopyWandItem`、`NpcWandItem`、`ScriptWandItem`）**为有意保留，不动**。

## 1　三层职责

| 层级 | 目录位置 | 定位与准入标准 | 玩家使用方式 |
| :--- | :--- | :--- | :--- |
| **1. 核心层（Java）** | `src/main/java/com/gaodynasty/gdynworld/` | **必须由核心做的底层能力**：引擎/渲染/区块/内存优化、物理求解与场引擎（刚体/方块空间/热/磁/气动/声学）、网络同步、UI Kit、脚本运行时与钩子、4 根基础法杖。 | **可单独安装**——只想纯享性能与原版优化的玩家单开主模组即可，默认不塞花哨内容、零冗余开销。 |
| **2. 主模组内置脚本** | `src/main/resources/lordera_scripts/` | **必须的基础机制、但能写成脚本的规则底座**：基础热/电/撞击/爆炸/倒树规则、基础物理与战斗/自治公共规则、自动清理等。不放具体装备/演示载具/花哨道具。 | 随主模组自带，受服务端规则/配置开关控制；未启用时不干扰纯优化玩家。 |
| **3. 创造附属（及专题附属）** | `creation-expansion/`（常规与主模组同开）<br>`combat-expansion/`（战斗玩法） | **具体呈现、方块/物品、工具、演出与编辑器**：所有具体方块与物品（电路方块、机械方块、实验/场方块、调试工具、演示载具）、视听演出、工作台/AI/音效/特效编辑器。 | 日常游玩和主模组一起开；负责把底层能力变成玩家拿得到、拼得了的具体内容。 |

补充设计原则（已同步至 `AGENTS.md` / `COLLABORATION.md`）：
- **方块/方块实体优先**：座位、通用转子、翼片、推进器、陀螺仪、发动机、电路元件、检测器等功能件一律优先做成方块（`ScriptBlock`）拼进物理方块空间；只有少数需要专门外观演出的载具（如 `DemoCar`）才用非方块模型零件。
- **螺旋桨涌现原则**：不写特判螺旋桨，采用「通用转子方块 + 翼片方块（迎角 + `Wing.foil`）」自然涌现螺旋桨、旋翼、风车、刀盘。
- **核心尽快封版原则**：核心 Java 接下来的收尾工作收敛到「修完明确小 Bug + 补齐脚本钩子 + 内置脚本字节码落盘缓存」，此后新玩法与具体内容全部落脚本层或附属。

## 2　迁移前的归属问题

### A. 物理、冷热、电力与机械模块（当前重点）

| 现状位置 | 问题（违背哪条原则） | 目标调整方案 | 优先级 |
| :--- | :--- | :--- | :---: |
| ✅ `src/main/resources/lordera_scripts/electric/CircuitSolver.java`<br>`src/main/resources/lordera_scripts/electric/ElectricGrid.java` | **已完成上移与依赖反转**：MNA 求解器与电力底座已移至主模组内置脚本（`core.electric`），零依赖创造附属；创造附属的 `ElectricBlocks` 通过 `ElectricGrid.bind(...)` 注册具体方块。 | 已完成 | **高** |
| `examples/physics/server_scripts/demo/lab/LabBlocks.java`<br>`examples/physics/server_scripts/demo/lab/FieldBlocks.java`<br>`examples/physics/server_scripts/demo/ClearWand.java`<br>`examples/physics/server_scripts/demo/PhysicsWand.java`<br>`examples/physics/server_scripts/demo/machines/MachineKit.java` | **实用具体呈现藏在示例包里**：感温块、舱压表、弹性尺、气囊、永磁铁、电磁铁、引力核心、重力板、清扫法杖、物理法杖、机械箱都是玩家日常要用的具体物品/方块，目前只在 `examples/` 里，常规开「主模组 + 创造附属」拿不到。 | **收编进 `creation-expansion`** 的内置物理脚本目录，并直接挂入 `lordera_creation:physics_builtin` 创造栏；`examples/` 只保留纯教学样例和自动化测试。 | **高** |
| `src/main/java/.../internal/physics/backend/Materials.java` | **具体方块数值硬编码在核心 Java**：目前不断往 `Materials.bearing()` 塞具体原版方块参数（树叶/雪/沙/农田/栅栏/原木等）。 | 核心只保留通用默认推导与已有 `Materials.bearing(owner, block, force, drag)` 脚本覆盖口；**核心封版后，后续新方块/模组方块参数调优一律走内置脚本配置，不再改核心 Java**。 | 中 |
| `src/main/resources/lordera_scripts/FallingTrees.java` | 属于物理世界规则底座，放主模组内置脚本方向正确。 | 核对默认开关状态，确保单开主模组纯享优化时不会被意外开启拖慢性能。 | 低 |

### B. 环境、光影与具体视听呈现（早期遗留重点）

| 现状位置 | 问题（违背哪条原则） | 目标调整方案 | 优先级 |
| :--- | :--- | :--- | :---: |
| ✅ `combat-expansion/src/main/resources/lordera_scripts/CrystalRegalia.java` | **已完成移出**：已从主模组内置脚本移至 `combat-expansion`。 | 已完成 | **高** |
| `src/main/resources/lordera_scripts/ambient/`（`AmbientScene`, `AmbientSky`, `AmbientSounds`）<br>`src/main/resources/lordera_scripts/shaders/CelestialShaders.java`<br>`src/main/resources/lordera_scripts/BasicGlow.java` | **具体视听演出留在主模组（且 `AmbientSky` 等标了 `defaultOn = true`）**：流星/极光、萤火虫、环境音效、天穹光影、发光演出都属于具体呈现，单开主模组只想纯享优化的玩家不该被塞进这些呈现脚本。 | **迁入 `creation-expansion`**（主模组核心只留渲染/声学/着色器钩子，单开主模组 100% 原版外观与零开销）；若个别确需留主模组，必须改为 `defaultOn = false` 且关闭时零挂点开销。 | **高** |
| `src/main/resources/assets/gdynworld/shaders/`（**170 个**着色器文件）<br>`src/main/resources/assets/gdynworld/lordera_sounds/`（**47 个**音效定义）+ `sounds/`（**24 个**音频文件）<br>`src/main/resources/assets/gdynworld/joined/`（3 个连接材质规则）+ `lordera_models/`（1 个模型） | **大量具体视听资产打包进了核心主模组**：核心 jar 体积与加载负担膨胀，具体光影着色器、战斗/环境音效、连接材质规则全混在主模组资产里。 | 主模组仅保留通用管线着色器、公共 `#include` 与基础物理/UI 必需音效；天穹光影着色器、环境/演出音效、连接材质规则与具体模型随对应脚本迁入 `creation-expansion` / `combat-expansion`。 | **高** |
| `src/main/resources/data/gdynworld/lordera_vfx/`（**24 个具体 VFX 预设 JSON**：`aura`, `beam`, `blood`, `charge`, `energy_trail`, `fireball`, `heal`, `lightning`, `magic`, `magic_circle`, `poison`, `shield`, `slash`, `teleport` 等） | **具体 RPG/技能特效预设直接塞在核心数据包**：这些明显是战斗/魔法/演出呈现，不是纯优化底座。 | 仅保留物理底座必需的极少数通用粒子（如 `dust`/`smoke`/`sparks`/`explosion`/`heat`/`snow`/`leaves`），其余 15+ 个魔法/战斗/技能特效 JSON 迁入 `combat-expansion` 或 `creation-expansion`。 | **高** |
| `src/main/resources/lordera_scripts/AutoCleanup.java` | 服务端自动清扫机器人（含视野内清洁无人机实体演出），本质是服务端工具/呈现而非物理底座。 | 视定位决定：纯无演出清扫规则可留主模组内置脚本（默认可控），无人机演出外观与高级管理放 `creation-expansion`。 | 中 |

### B2. 核心 Java 客户端里残留的「演示视图 & 编辑器界面」（严重越界！）

| 现状位置 | 问题（违背哪条原则） | 目标调整方案 | 优先级 |
| :--- | :--- | :--- | :---: |
| `src/main/java/.../internal/client/uikit/`：<br>`BehaviorTreeGraphDemoView.java`<br>`NpcParamEditorDemoView.java`<br>`UiGalleryView.java`<br>`UiInspectorOverlay.java`<br>`VisualUiEditorView.java`<br>`WidgetGalleryView.java` | **6 个 UI 演示画廊与可视化编辑器硬编码在核心 Java**：核心 `uikit/` 只应保留 UI Kit 渲染引擎与控件底座，画廊、调试检视器、可视化 UI 编辑器、行为树图演示全都属于「创造附属」工具！ | **整体迁入 `creation-expansion`**，主模组 `internal/client/uikit/` 只留纯控件/布局/渲染引擎。 | **高** |
| `src/main/java/.../internal/client/script/`：<br>`ScriptEditorScreen.java`<br>`ClientScriptsScreen.java` | **脚本编辑器界面仍留在核心 Java**：而 `creation-expansion` 已经建了 `CreationWorkbench` / `CreationPages` 工作台。 | 核对是否已由 `creation-expansion` 接管；若只服务创造编辑，迁入 `creation-expansion`，主模组仅留脚本加载与最小管理指令。 | 中 |

### C. 早期领主 / NPC / 建筑 / 经济 / 战斗模块（历史设计审查）

| 现状位置 | 历史遗留情况 | 调整与封版策略（避免大拆大改） | 优先级 |
| :--- | :--- | :--- | :---: |
| `src/main/resources/lordera_scripts/` 中的战斗/RPG/领主呈现脚本：<br>`BasicLifesteal.java`（**文件注释亲口写着「之后随领主纪元-战斗分发」**，却仍 `defaultOn = true`！）<br>`BasicCombat.java`、`BasicBattle.java`、`BasicTelegraph.java`（技能预警红圈+屏幕泛红）<br>`BasicMoveRules.java`、`BasicCommands.java`、`BasicDispatch.java`、`BuildingBasics.java`<br>`BasicHud.java`、`PlayerHud.java`（右下角技能槽界面）、`BasicViews.java`、`NpcAnimations.java` | **12 个早期领主/RPG/战斗玩法与 HUD 排版脚本全堆在主模组内置脚本里，且大多 `defaultOn = true`**！单开主模组只想纯享优化的玩家会被自动加载一整套 RPG 战斗、吸血、技能预警和技能槽 HUD 逻辑。 | **清晰切分**：<br>1. **战斗专属**（`BasicLifesteal`、`BasicCombat`、`BasicBattle`、`BasicTelegraph`、`PlayerHud`）→ **迁入 `combat-expansion`**；<br>2. **领主/NPC/建筑基础规则**（`BasicDispatch`、`BuildingBasics`、`BasicMoveRules`、`BasicCommands`、`BasicHud`、`BasicViews`、`NpcAnimations`）→ 若暂留主模组，必须保证**在无 NPC/无建筑世界里懒加载、零常驻 tick 开销**，或在战斗/领主附属独立后一并迁出。 | **高** |
| `src/main/java/.../internal/building/`<br>`internal/economy/`<br>`internal/faction/`<br>`internal/territory/`<br>`internal/npc/`<br>`internal/client/control/`（36 个 RTS 框选/指挥界面类） | 早期按领主 RTS 玩法写进核心 Java。**用户已拍板：指挥界面类及早期模块不再折腾、保持现状不动**。 | **保持现状并冻结新增**：不拆迁、不乱动现有代码，今后新玩法只走脚本或附属。 | 保留 |
| `src/main/java/.../internal/registry/GdynAttributes.java` | 注册了 `BACKPACK_SLOTS`（NPC 背包槽）、`WEAR_MULTIPLIER`（装备磨损倍率）、`MASS`（物理质量）。 | `MASS` 属物理核心底座合理；`BACKPACK_SLOTS` / `WEAR_MULTIPLIER` 属早期 RPG/NPC 遗留，已有存档引用故保留注册，但不再在核心新增具体玩法属性（新属性一律走脚本 `AttributeScript` / `NpcData`）。 | 低 |
| `src/main/java/.../internal/item/`（4 根法杖） | `BuildingWandItem`、`NpcCopyWandItem`、`NpcWandItem`、`ScriptWandItem`。 | **用户明确指示：有意保留在主模组核心，不做迁移。** | 保留 |

### D. 内置脚本启动性能与核心封版最后钩子

| 事项 | 归属层 | 说明 | 优先级 |
| :--- | :---: | :--- | :---: |
| **内置脚本 `.class` 字节码磁盘缓存** | 核心 Java（`ScriptLibrary`） | 按「源码内容哈希 + 模组版本」落盘缓存编译产物，把重启游戏时的脚本预编译耗时从 `7~8 秒` 压到 `< 0.2 秒`，同时完全保留热重载。 | **高** |
| **植被/地形着色器动态实体 UBO 钩子** | 核心 Java（渲染钩子） | 每帧传镜头附近活跃刚体/生物位置与半径进着色器，让外部着色器/脚本自由实现车过压弯草木、甘蔗摇摆，不把具体效果写死在 Java。 | **高** |
| **生物高速擦地摩擦事件钩子** | 核心 Java（物理钩子） | 暴露生物触地切向滑速与材质摩擦系数，让脚本层 `BasicImpacts` 统一涌现擦伤、冰面滑行、布娃娃瘫晕。 | 中 |
| **协程框架 5 项实用补齐（GPT 进行中）** | 核心 Java（`Co.java`） | `waitUntil` 超时、`awaitAny`、带返回值 `@Coroutine` 辅助方法、`launchChild`、活跃协程诊断。 | 进行中 |
| **物理 60Hz 与逻辑 20Hz 时钟解耦** | 核心 Java（物理架构） | 独立固定步长物理时钟 + 双缓冲边界 + `pendingBroken` 跨步掩码 + 客户端 60Hz 姿态直推（`TestMode` 保留确定性锁步）。作为核心独立大项择期实施。 | 独立规划 |

## 3　迁移顺序与检查项

1. **第 1 步（等 GPT 完成协程提交后）**：
   - 把 `CircuitSolver.java` + `ElectricGrid.java` 上移到 `src/main/resources/lordera_scripts/electric/`，创造附属里的 `ElectricBlocks`/`ElectricTools`/`BuiltinParts` 改为引用主模组公共电力 API；
   - 把 `CrystalRegalia.java` 移出主模组内置脚本（迁入 `combat-expansion` 或 `creation-expansion`）；
   - 把 `examples/physics/server_scripts/demo/` 中的 `LabBlocks`、`FieldBlocks`、`ClearWand`、`PhysicsWand`、`MachineKit` 正式收编进 `creation-expansion` 并接好创造栏。
2. **第 2 步（按用户拍板）**：
   - 决定 `ambient/` + `CelestialShaders` 是整体迁入 `creation-expansion` 还是留在主模组默认关闭。
3. **第 3 步（核心收尾封版）**：
   - 补齐 `ScriptLibrary` 字节码磁盘缓存 + 最后 2 个脚本钩子（着色器实体 UBO、生物擦地钩子）+ `CLAUDE-HANDOFF` 3 个核心小修补；
   - 跑全套回归测试，**正式冻结核心 Java 玩法开发**，后续全部转向脚本与附属内容创作。
