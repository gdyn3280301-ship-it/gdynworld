# 领主纪元协作约定

> **开工必看（实时状态入口）**：  
> - 全部 `docs/` 文档状态看板（正在处理 / 已解决 / 已否决）：**[docs/INDEX.md](docs/INDEX.md)**  
> - **三层架构归属规范与核心封版前代码调整清单**：**[docs/LAYERING-REFACTOR.md](docs/LAYERING-REFACTOR.md)**  
> - 当前唯一主施工单（含 P0~P3 精确根因与修法）：**[docs/GPT-HANDOFF.md](docs/GPT-HANDOFF.md)**  
> - **核心设计原则（方块优先 & 三层分层）**：已取消 `vanilla-expansion`。核心 Java 只放底座与优化（单开可纯享优化）；主模组内置脚本只放必须的基础机制底座（冷热/电/物理规则）；具体呈现、方块/物品与工具放 `creation-expansion`。功能件尽量以**方块 / 方块实体**为主（螺旋桨由「通用转子 + 翼片」涌现），仅少数演出载具（如 `DemoCar`）用非方块模型零件。

这个文件使用 Markdown。扩展名 `.md` 表示它是纯文本说明，`#` 写标题，`-` 写列表，反引号标记文件名和命令。GitHub 和 IntelliJ IDEA 可以预览排版。

本模组由 **DeepSeek、Claude、Gemini、GPT（含 Codex）** 合作开发，多个 agent 可以并行推进同一项目的不同模块。并行时，各自在独立的 Git 分支和工作树开发。开始前把负责人、预计修改的路径和功能写到这里，或发给其他合作方。合并时由其中一方统一检查和集成。

| 负责人 | 负责范围 |
|---|---|
| Claude | 模组核心，包括 Java 注册与初始化、网络、实体与 AI、建筑系统、脚本运行时和脚本 API。 |
| GPT（Codex）/ Gemini | 使用现有 API 编写独立脚本、着色器、像素素材、Boss/玩法演出和独立内容，并提出性能与架构优化建议。自定义维度可以先做数据包原型，放在独立目录测试。 |
| DeepSeek | 主要负责边缘事项（辅助文案、外围小工具、简单配置与文档整理等）。 |
| 需要协调 | 发布资源目录、共用语言文件、注册表、构建配置或新 API。出现跨范围需求时，先写明需要改的文件和接口，由负责该模块的一方处理。 |

同一时段内每个文件只安排一位作者。发现对方的未提交改动时，先核对归属，再决定交接或开独立工作树。每次交接写明功能、文件和验证结果。

## Claude 当前执行清单

**开发顺序是先「领主纪元-创造」，再推进「领主纪元-战斗」的新玩法和暂存玩法迁移。** Codex 负责创造附属，Claude 负责核心接口和正确性。核心资源修复可以与创造同步推进。新增请求在本节登记负责人、状态和验收入口，完成后补代码与验收结果。

| 顺序 | 状态 | 负责人 | 事项 |
|---|---|---|---|
| 1 | 附属工程已建立 | Codex | [创造开发清单](creation-expansion/README.md)。首个闭环是脚本诊断、编辑和效果预览。 |
| 2 | 已修，待游戏内验证 | Claude | [执行器正确性](docs/CLAUDE-HANDOFF.md#本轮审查待办)。取消等待、嵌套预约死锁、阶段资源仲裁、重复收尾。 |
| 3 | 待核对 | Claude 核心 / Codex 创造 | [创造接口请求](creation-expansion/README.md#核心接口请求)。先对齐现有脚本诊断和 OP 权限、只读树快照、客户端界面提供入口。 |
| 4 | 大部分已做，剩唤醒和上层效用节点 | Claude | [行为树执行语义](docs/CLAUDE-HANDOFF.md#本轮审查待办)。持续守卫、黑板作用域、深层改树、变化唤醒、建筑执行器、上层效用节点及移动动作。 |
| 5 | 机制已搭，闭环待接 | Claude 核心 / Codex 内容 | 建筑建造与修复、常驻进食到食堂、上下层派单和卸载恢复。攻城示例及战斗玩法排在创造之后。 |
| 6 | 已核对 | Claude | 下方[请求状态总表](#请求状态总表2026-12-10-按代码逐条核对)：已做的和还没做的分开列。 |
| 7 | 第一至四阶段已编译，待游戏内验证 | Claude 核心 / Codex 自治附属 | [自治设计](docs/AUTONOMY-DESIGN.md)：needs + provides 合成「转换」并建转换图（生产只在自己的建筑工位，不走原版工作台）、任务类型、统一打分修改点、经验与自动职业、私人财产与 `Holdings.transfer`、可抢的认领、个人决策点。忠诚、性格、投机、抗命归「领主纪元-自治」。 |
| 8 | 已定自研，阶段 0、1、2 完成（刚体、连接、车轮、物理组件、小轿车，待实机），下一步是[物体、零件和方块空间](docs/BLOCK-SPACE-DESIGN.md)（A 到 D 已做，旧场景物品已删；剩 Sable 适配、红石和零件互相控制）（[方案](docs/PHYSICS-ENGINE-PLAN.md)、[调研](docs/PHYSICS-RESEARCH.md)） | Claude 核心 / 外部脚本协作 | [自研物理引擎](#自研物理引擎)。先建立 Sable 对照基线和物理车门样板，性能与可扩展性分别验收。 |
| 9 | 已进游戏验收，剩 `ui/` 目录同步和服务端界面会话 | Claude | [自有界面库](docs/UI-KIT-PLAN.md)：已代替 LDLib2，创造附属去掉了这个依赖。 |
| 10 | 方案已定，待 Gemini 开工 | Gemini | [简单特效编辑器](docs/VFX-EDITOR-PLAN.md)：代替已移除的 Photon，接在现有组合特效 JSON 上。排在界面库第 3 批之后。 |
| 已退役 | 已编译 | Claude | [退役旧技能自动施放](docs/CLAUDE-HANDOFF.md#退役旧技能自动施放)。已移除核心的逐 NPC 技能评分扫描及对应技能接口。 |

### 请求状态总表（2026-12-10 按代码逐条核对）

下文各处「给 Claude」请求、Gemini 反馈和审查待办的当前状态以本表为准；原文保留作设计记录。「已做」均已编译，游戏内待验证。

2026-12-15 清理：P0 增量漏编已随 0.2.1 修复（哈希相同时仍核对文本，并补了碰撞回归）；外置客户端脚本分发、选择树限次循环的确认时机已完成，三条移到「已做」。

**已做**

| 请求 | 落在哪一批 / 入口 |
|---|---|
| Gemini 反馈：`lightning.fsh` 分叉遮罩乘在距离上画出实心长方形 | 第四十五批，遮罩改乘在亮度上 |
| Gemini 反馈：头顶血条跟随、3–4 倍 GUI 缩放跳动 | 第四十五批：`ViewProjector` 改用渲染实际的模型视图矩阵（晃动、歪头本来就在投影矩阵里）；`HudDraw.bar` / `segment` 按小数平移。插值刻和世界渲染本来一致 |
| Gemini 反馈：玩家读条技能冷却就绪时连按会排队连放、HUD 假就绪 | 第四十五批：技能在途计数（`SkillEntry.inFlight`），在途时拒绝并显示「正在施放」；扣冷却和放出后马上推送技能栏 |
| 玩家技能栏：不占屏幕中间、更多槽、分页、排版在客户端脚本、键位、软锁 | 第四十二批排版进 `core:PlayerHud`；第四十五批右下角、2 页 × 6 槽、Alt + 1～6、反引号切页、准星 ±13° 软锁（`ClientPlayerSkills.softTarget`） |
| 通知式索敌警报（替代 `AggroWatcher` 轮询） | 第四十五批 `Targeting.onTargetChanged`（挂在原版 `setTarget` 的 NeoForge 事件上，NPC 和原版生物都有） |
| 统一吸血接口 | 第四十五批 `Lifesteal.of` + 修改点 `lordera:combat/lifesteal`（倍率、禁疗、溢出转吸收） |
| Gemini 性能：`ShaderFx` 每帧新建集合和装箱排序、`UpdateScheduler` 到点前拼字符串、`RESIDENT_SCRIPTS` 不清 | 第四十五批；`renderScreen` 的光影跳过保护原来就有 |
| 退役旧技能自动施放、本体窥视镜退役 | 第二十三批 |
| 行为树快照展开 `Groups.Joining` / `CastTask` / `UtilitySelector` / `MoveTree.Drive` | 第三十九批 |
| 命名牌改名、替换材质保留装备、自主战斗统一走寻敌策略 | 第二十二批 |
| 脚本动态切换模型、外观（皮肤、披风、外置资源按哈希补取）、飞行移动方式 | 第二十七、二十八、三十批（`NpcLook`、`MoveModes.FLY`） |
| 世界规则前置回调统一走钩子（`prepareCommand`、`onPath`） | 第二十二、二十四批（改树修改点 `lordera:tree/edit`、移动子树 `lordera:move/rules`） |
| 单实例启停与限时挂载、临时修饰、技能属性与射程、语义标签、冷却规则 | 第十四、十八批 |
| 2026-12-02 代码审查待修（512 上限、选择树复核、逐人资格、部位预测、`CastTask` 阶段、参数保留、阵营筛选、`Step.mark`） | 第十四批 |
| 动画关键帧按需同步 | 第十五批 |
| 脚本挂载编辑的未保存提示 | 第十四批 |
| 住户换职位、I 键虚选、近看空心（改镂空渲染）、建筑三角缩小、技能落点标记 `ReleaseMarkers` | 第三十九批 |
| 外置蓝图热更新、玩家行为树 | 第四十二批 |
| 敌我统一 `Sides`、脚本按原版继承分层 | 第四十三批 |
| 原版生物执行器、通用移动 `Go`、`Orders`、控制模式指挥原版生物（即「显式注册可选的非 NPC 实体」） | 第四十四批 |
| P0 · `ScriptLibrary` 增量漏编（等长且 `String.hashCode` 相同的改值） | 0.2.1（`bf292f2`）：哈希相同仍核对 `text.equals(e.text)`；碰撞回归见 `test/client-sync` 的 `ClientSyncCheck`（`"Aa"` → `"BB"`） |
| 外置客户端脚本分发（可信服务器、版本化清单、增量与确认、断线重发） | 见[客户端脚本发布与恢复](docs/client-script-delivery.md)；游戏内待验证 |
| 选择树限次循环的确认时机（达到 `min` 可提前确认，达到 `max` 自动结束） | `Select` 的 `min` / `max` 与 `SelectionSession` |

**还没做**

| 请求 | 说明 |
|---|---|
| P1 · 缩小脚本重载范围（已做：第六十六、七十一、一百零九批，原文留作记录） | 缓存源文件解析与符号反向依赖，保留增删改的传递依赖，区分钩子目标字符串与类型引用。实测只在注释提到 Widget 也会重编。已有同点第二个 @Before 只重编新脚本，保留此行为。语言变化独立同步。ScriptRuntime、ClientScripts 按受影响的类加载器依赖组替换，保留无关挂载与监听，避免跨代类混用，失败整组回滚。 |
| I 详情统一方形布局、按需同步需求和预约进度 | P1 |
| 法阵这类地图共享设施按实例 ID 预约 | P0 剩余 |
| 边走边射：射击动作的导航控制和朝向写入拆开 | P0 剩余 |
| 选择树混选、命中优先级（只要方块时穿过 NPC） | P0 剩余 |
| 调度用 `Production.producers` 反查生产方；预约 / 在途 / 待派分开计数和失败退避 | P0 剩余（现在只有搬运有一部分） |
| 状态资源与履约扩展（人手、人口、储物、电力、服务） | P2 |
| 参数编辑里的复杂值选择树 | P2 |
| 更大规模选区（选区版本、分片同步，超过 512） | 超级混战 |
| 没人改的 `Step.mark` 展开成原表达式 | 开销可以忽略，低优先 |
| 手脚和共享资源的等待项按变化唤醒、通用上层效用节点 | 见 [CLAUDE-HANDOFF](docs/CLAUDE-HANDOFF.md#本轮审查待办) |
| 几何体模型的披风、替身的攻击挥手 | 外观收尾 |
| 动画、模型接口按实体类型适配；`UtilitySelector` 给原版生物用；原版生物的命令格和任务栏 | 第四十四批没做的部分 |
| 控制模式掉帧采样（按渲染、界面、同步拆开） | 待性能采样 |
| 长期方向：自研客户端优化（2026-12-23 用户提出，只记录） | 把 Sodium 这类优化模组的功能做进我们自己的模组，复杂功能尽量内聚，脚本能力做强，设计重心以后转到这里。工作量大，先不动。在那之前保持和 Sodium、Iris 光影兼容，有朋友在用。 |
| `NpcOnlyTargeting` 等暂存区脚本迁回 | Codex 按新接口迁移 |
| 创造附属：`creation-expansion` 的脚本一键编译任务、`.gitignore` 白名单（Photon 已于 2026-12-23 移除，桥接不做了） | 归创造附属（Codex） |

### 旧批次索引

下文保留原有接口讨论与实现记录。共享 `Task`、`NpcTask` 和 `AreaTask` 等旧名称按迁移历史阅读。本轮状态以本节和 [Claude 核心交接](docs/CLAUDE-HANDOFF.md) 为准。

| 顺序 | 状态 | Claude 负责的工作 | 当前代码 |
|---|---|---|---|
| 1 | 已实现，游戏内待验证 | [任务目标双向索引](#任务目标双向索引) | `TargetIndex`（任务 ↔ 目标、NPC 实际锁定 ↔ 目标），脚本入口 `Targets`。普通攻击建好时登记目标；`AttackTask`、`AttackMoveTask` 每刻报锁定、停下撤掉；任务结束、目标离开世界时清理。`BasicCommands.Attack` 改用它找现成战斗。 |
| 2 | 已实现，游戏内待验证 | [自动索敌脚本化](#自动索敌脚本化) | 寻敌策略 `Targeting.Policy`（`range` / `candidate` / `visible` / `score` / `keep`，按优先级登记）。空闲主动寻敌迁到默认启用的内置规则脚本 `core:BasicCombat`（经 `Reactions.onIdle` 登记，摘掉即停）。攻击移动和自动攻击的保留规则都读策略。删掉了 `Fight.nearestEnemy`。 |
| 3 | 已实现，游戏内待验证 | [技能属性和冷却差项](#技能属性和冷却差项) | `SkillAttributes` 改为每个属性一列的 SoA，技能摘掉时放回槽位。冷却规则可重写 `onKill(被击杀者)` 按目标推进，配合 `cooled()` / `cooldownProgress()` / `addCooldownProgress`。 |
| 4 | 设计约定，后续接入 | [持续与跨区块索敌](#持续与跨区块索敌) | 使用 `Coordinator`（原 `AreaTask`）和现有分组关系组织搜索，找到具体敌人后通过目标索引创建或复用攻击子任务。 |

### 任务目标双向索引

- 保留成员关系 `任务 ↔ 参与者`，增加目标关系 `任务 ↔ 被选目标`。任务登记自己有哪些目标。同一维度按实体 UUID 等稳定 ID 反查正在以它为目标的任务，返回可再解析的任务句柄。目标侧拿到句柄可查任务类型、阶段和实际参与者，例如让 NPC 知道谁正在瞄准自己。
- 任务创建、明确选定或切换目标、取消、结束，以及目标死亡、卸载或维度变更时，由任务管理器统一更新正反向记录。只有被选择树预览或扫描到的候选不登记。同一个任务指向多个目标时各自登记。涉及排队和主动瞄准时，查询应能区别已登记的任务与实际开始追击、瞄准的参与者。
- 先接普通共享攻击，再接攻击移动、空闲寻敌等运行中可以更换目标的行为。共享攻击任务可直接从任务参与表取攻击者；同批成员可能各打不同目标时，按实际锁定人记录，某个参与者换目标时只撤掉自己的关系。脚本可用目标索引查现有战斗，是否加入仍在 `cast` 决定。
- 按变化增量维护。NPC 查询只读目标自己的索引桶，避免遍历全部任务或每刻重新建立索引。验收覆盖两批人攻击同一目标、多目标、同批成员各自换目标、部分退出、任务取消和目标失效后查询无残留。

### 自动索敌脚本化

- 核心保留反射触发、候选空间查询、距离与视线工具、任务执行和目标索引。把 `Reflexes` 写死的空闲主动寻敌迁到默认启用的战斗脚本，玩法归「领主纪元-战斗」。首版保持行为：空闲触发时读取有效 `FOLLOW_RANGE`，选最近且可见的敌对目标。
- 公开可复用的寻敌策略或行为树节点。脚本能指定候选资格、优先规则、何时保留或丢失旧目标；空闲寻敌和攻击移动可复用策略，攻击移动原有频率由节点或任务控制。保留已有 `A` 点地优先加入战斗的脚本逻辑。使用现有脚本绑定和优先级，装卸规则只更新对应绑定。
- 战斗树已有的 `UtilitySelector` 继续在取得目标后决定使用哪个动作。自定义筛选和续追规则分别验收，例如敌人进烟后无法成为新目标，而已经锁定的目标按脚本策略处理。另验收停用默认脚本会停止空闲主动寻敌，手动指定攻击仍可执行。

### 持续与跨区块索敌

- 持续搜寻或跨区块搜敌由父任务管理。父任务记搜索区域、已查区块和候选目标，多个参与者共用结果。按区块预算分批查询，复用 `ChunkCensus` 和现有寻敌策略。
- 父任务决定何时搜索、换区、分配人员或结束搜寻。找到具体敌人时，通过 `Targets` 查询该目标的有效攻击任务，按规则复用或创建子任务。子任务负责靠近、攻击和更新实际锁定，结束结果回给父任务，由父任务决定后面是否继续搜寻。
- 验收覆盖多人跨区块时共享扫描，同目标只建立一份适用的攻击任务，目标消失后父任务可继续搜索。结束父任务时沿用现有父子关系清理规则。

### 技能属性和冷却差项

- 技能的冷却上限与射程支持按来源修饰，有效值已有缓存。当前属性仍是每个技能实例的映射，按属性分列的 SoA 待做。
- 基础计时和自定义进度已有实现。待确认并补齐可声明的击杀筛选和自定义事件规则，例如仅 Boss 推进 100、门槛 300；现有 `killsThisRound()` 只统计个人击杀总数。沿用实际 `cooled()` 和挂载实例冷却状态，统一接入同一套进度。旧「冷却规则接口」中的 `cooldownRule()` 是当时的拟名。
- 选择树已接管技能可用性，旧 `Skill.usable(owner)` 已移除。冷却状态由选择树根节点读取。

## 自研物理引擎

**用户目标是自研后端在项目实际负载下同时超过 Sable 的性能和可扩展性。** Claude 负责通用核心、求解器与对照基准。外部脚本负责车辆、飞船、机械和破坏样板。本节是新增任务，尚未实测。先读[物理框架](docs/PHYSICS-DESIGN.md)、[场景拼装](docs/SCENE-ASSEMBLY.md)和 [Sable 接口审计](docs/SABLE-API-AUDIT.md)。

### 实施边界

- 从 `api/physics/RigidBodies.java`、`Colliders.java` 和 `internal/physics/` 入手。先复用已有盒体、冲量、固定连接、铰链限位和伺服接口做对照样板。现有脚本用 `moveTo` 指定目标、相撞限位和虚拟刚体表面，只能作为运动学对照，不能代替双向动力学验收。
- 上层只用项目 API。无 Sable 时自研后端能独立运行。装有 Sable、Create 和航空学时保留原有子空间、真方块、红石及容器逻辑。明确每个刚体和约束组由谁求解，每步只有一个位姿写入者。跨后端接触必须明确冲量回传或单向边界，不能重复碰撞、重复携带或把单向阻挡计为双向互撞。
- **禁止自动物理化已有建筑和蓝图**，禁止为了测试搬移地图方块。只处理显式创建的对象。对齐网格的普通静态物继续走原版方块或方块实体。测试使用隔离世界。
- 核心提供质量、质心、惯性张量、线速度与角速度、力与力矩、偏心冲量、组合碰撞体、接触查询、材质、约束和生命周期。明确格、秒、质量单位、角度与角速度单位、世界与局部坐标转换、线程和回调时序。脚本通过可撤销的注册句柄组合力场、驱动器、接触规则和约束。力学计算可按物理子步批处理，脚本不得在求解线程直接访问世界或修改求解中的集合。
- 外部脚本决定轮胎、悬挂、发动机、气动力、锁扣、损伤、变形与表现。核心只暴露接触点、法线、相对速度、冲量、对应子件和约束受力等通用数据。按需订阅接触开始、持续、结束及约束断裂事件。允许新增物理算法模块，不为某种车或飞船增加核心分支。

### 分阶段交付

1. **基线和物理车门**。先录制可重放输入与初始状态。车身与门各有质量和惯量，局部铰链带限位、阻尼、可选驱动和独立锁扣。解锁后关闭主动驱动，用急刹、侧翻、斜停、撞墙验证自由摆动。平地竖直铰链不应凭空产生重力开门力矩。撞断铰链时保留门的世界位姿、角速度和质心处线速度。
2. **自研刚体闭环**。实现固定时间步、有限子步、空间粗筛、组合盒和凸体窄相、持续接触、摩擦、恢复、关节求解以及高速连续碰撞。先做可复现的单线程参考实现，再按测量结果并行处理独立约束组。用不同质量的车正碰、偏心撞击、侧翻、堆叠、连续追尾和高速薄墙验收。核对动量、角动量和能量误差，记录穿透深度、关节漂移及漏碰次数。
3. **局部静态与拆装**。整车或整船共享根刚体和局部碰撞索引。焊死部件可合并，活动关节保持独立，休眠时停止无效更新。开门、断翼或重装只重算受影响的质量分布、索引和约束。断离时携带子树，按质心速度加角速度叉乘偏移继承运动，避免凭空增加动量或留下空气墙。
4. **多人和生命周期**。服务端权威，客户端按带序号的快照平滑插值。玩家视角、船体、门和站立支撑共享时间基准。按视野和变化同步，休眠停发，晚加入补全。覆盖长按 W、网络抖动、驾驶切换、旋转甲板行走、区块卸载、重登、重启及脚本热重载。只撤销所属实例的资源，不能影响其他车辆。

### 超过 Sable 的验收条件

**性能和扩展性两项都要通过。** 以下数值为建议首轮目标，属于项目验收建议，尚无跑分。Claude 在首轮基线时记录并冻结测试配置与门槛，后续调整写明依据。

| 维度 | 对照方法与通过条件 |
|---|---|
| 公平性 | 以项目现用 Sable 2.0.6 + Rapier 为基线。固定机器、JVM、世界、随机种子、输入轨迹、物理时间步、碰撞几何、质量、可见范围和误差上限。每组预热后至少跑 5 次，保存原始数据与中位结果。分开测求解器和完整服务器。无法等价的能力单独列出，不记作性能胜出。 |
| 负载 | 覆盖空世界、远处大量休眠车辆、密集活动车门、车辆连撞、高速飞船、旋转甲板载人和大规模断离。分档增加活动刚体、接触对和约束数，记录达到服务器 20 TPS 持续预算时的最大稳定规模。 |
| 性能 | 建议在密集关节、车辆连撞和大型拼装体三组等精度负载中，每组物理步 P95 耗时至少降低 20%，相同预算的最大稳定活动规模至少提高 25%。同时报告 P50/P99、整服 MSPT、客户端帧时间、堆内及原生内存、每刻分配、GC 暂停、网络字节和唤醒数。空载、休眠和尾延迟不得明显回退。 |
| 正确性 | 同时报告误差和性能。不能靠降低物理频率、删碰撞件、跳过接触、关闭必要的连续碰撞或放宽误差换成绩。出现可复现的穿透、持续增能、回弹拉回、重复携带或卸载残留时，该场景不通过。 |
| 可扩展性 | 用相同需求对照两端实际需要修改的模块、核心改动、重编译和重启要求。至少演示外部脚本新增一种力场、一种接触材质规则、一种关节控制器和一种断裂策略，再通过独立模块新增一种约束求解规则。要求无需改核心分发逻辑、无后端类型泄漏、可独立撤销。记录相对 Sable 具体减少了哪些改动，不能只比较接口数量。 |

交付可重复运行的基准入口、场景脚本、原始结果、对照表、未达标清单和回退方法。在两项验收通过前保留 Sable 路径，不宣称已全面超越。完整软体车身与视觉变形留给后续专项。

## 领主纪元的模组拆分

**Codex · 战斗附属联调。** 已建独立的 `combat-expansion/`，依赖核心 `gdynworld` 与原版扩展 `lordera_vanilla`。首个内置脚本 `CombatForestry` 提供 Ctrl+T「一键伐木」，使用 `@Effect(button = false)` 隐藏技能栏按钮。选中 NPC 后按下快捷键，就扫描首个选中单位周围半径 20 格的树林。多人共用任务并分头认领树木，站在树脚从上到下采集原木，复用原版挖掘速度、掉落和工具耐久处理。

这次按用户授权补了通用入口。Ctrl+T 是 Ctrl 下的键盘分支，由战斗附属通过 `ClientInputs.bindKey` 提交无目标的伐木命令，启动 `ForestOrder`。Ctrl+右键是另外的鼠标分支，沿用 `BasicCommands.Move`，通过 `lordera:clear` 修饰移动节点的寻路。`ClientInputs.bindBlockKey` 和 `Select.block` 则供需要直接点方块的技能使用。核心、附属及联调启动配置已构建，战斗附属 JAR 已放入 `vanilla-expansion/run/combined/mods`。

**Codex · 战斗属性列。** 默认规则脚本 `CombatStats` 用 `NpcData` 注册 `lordera_combat:hunger`（满饱食度 20）、`lordera_combat:morale`（初始 70、显示上限 100）和 `lordera_combat:level`（初始 1、显示刻度 100）。三列使用核心已有的 SoA、存档和数值面板。暂时只注册数值，消耗、士气事件和经验规则留待玩法脚本定义。

**Codex · 伐木工地与联调启动。** `ForestOrder` 登记为挖掘类工地，复用客户端红框和右键加入。Ctrl+左键单点已有工地同样按原任务 ID 加入，拖框遇到重叠时跳过已登记的方块。项目根目录的 `run-combat-dev.bat` 打包核心、部署战斗附属并运行原版扩展的联调客户端。

**Codex · 精力、经验和住宅。** 战斗附属新增 `lordera_combat:energy` 和 `lordera_combat:xp` 两列。室外按活动每秒扣精力，原版判定可降雪的位置消耗乘 1.7。精力不高于 35 时声明一个上门休息名额，房屋按空位提供服务，复用现有预约与入住。用途为 `housing` 的运作中建筑恢复住户精力，自动来休息的 NPC 回满后离开，手动住户继续留在房屋。下界不提供休息服务。舒适度用房屋各自的持久 `Param.Int`，默认 25，范围 0–100，建筑面板显示并影响恢复速度。首座泥土屋蓝图为 5×5×5，95 块原版泥土，住户容量 2。经验首版由成功伐木和击杀敌对 NPC 提供，每 100 经验升一级，等级上限 100。

泥土屋的舒适度单独默认 10，默认每秒恢复 1.52 精力。雪地消耗以 NPC 当前方块位置调用原版生物群系降雪判断，当前没有按整个区块保存雪地标记。

**Claude 交接 · 主模组更名**。主模组显示名统一为「领主纪元」，英文本地化用「Lord Era」。后续新增界面及文档使用新名称。代码与存档继续使用技术 ID `gdynworld`。独立的 `lordera_vanilla` 对应「领主纪元-原版扩展」。

| 模组显示名 | 直接依赖 | 负责范围 |
|---|---|---|
| 领主纪元 | 无系列内依赖 | 通用引擎，提供 NPC 和建筑的基础能力、脚本加载、行为树、任务调度及公共接口。NPC 玩法属性自带生命值及其上限。本体负责 NPC 死亡后保留记录和从记录复活的通用机制。 |
| 领主纪元-原版扩展 | Curios API，无系列内依赖 | 独立的物品、方块和配饰内容。安装 Curios 后可脱离领主纪元引擎运行。 |
| 领主纪元-战斗 | 领主纪元、领主纪元-原版扩展 | 基础战斗玩法及默认脚本，例如基础攻击、远程攻击、武器策略、训练营。负责 NPC 等级系统（经验和升级规则）、NPC 天赋树、阵营科技点与科技树、区块地理评分。饱食度、士气、法力等额外玩法属性由本模组声明并提供。 |
| 领主纪元-自治 | 领主纪元 | 扩展 NPC 的自主决策和自主行动。可使用核心的通用状态、基础调度和效用评估接口。 |
| 领主纪元-高科技 | 领主纪元-战斗 | 在战斗模组基础上增加高科技内容与规则。 |
| 领主纪元-创造 | 领主纪元 | 开发者工具。负责多语言脚本编译、AI 文本与脚本创作。界面用自有界面库，提供内联标记、富文本、效果库和编辑调试工具。 |
| 领主纪元-战争 | 领主纪元、领主纪元-原版扩展、领主纪元-战斗、领主纪元-自治、领主纪元-高科技、领主纪元-创造 | 系列最上层，整合各模块实现完整战争玩法。 |

依赖从玩法扩展指向底座。内置默认攻击脚本随战斗模组分发，底座提供运行它的机制。领主纪元底座由 Claude 负责，系列扩展原则上由 Codex 负责。当前 GdynWorld 整体作为功能测试工程，暂缓拆分和核心迁移。Codex 可先在 `vanilla-expansion/` 独立实现无系列内依赖的原版扩展。兼容模组可以按目标模组分别发布，由各自声明适用的依赖，引擎和原版扩展无需为具体兼容集成增加依赖。显示名按上表调整，现有模组的技术 `modId`、资源命名空间与存档处理另外确定。

领主纪元主体保留默认界面实现，公共接口只暴露界面数据和操作入口。附属可以按界面 ID 换上自己的实现（`ClientUi.replaceScreen`）。

脚本列表按来源分组。内置脚本按提供它的模组分组，外置脚本按服务器脚本目录下的文件夹分组。是否支持脚本自定义分组、如何展示子文件夹，由 Claude 定。分组仅用于组织列表，脚本仍各自声明默认启用状态。

首版仅允许随模组发布的内置脚本在同一个 Java 源文件里同时声明客户端脚本和服务端脚本。内置脚本即使共用源码文件，也按各自运行端注册和执行。外置客户端脚本和外置服务端脚本按端分别存放、分别加载。外置客户端脚本如何分发，单独决定。

多语言脚本编译由「领主纪元-创造」提供，Codex 负责各语言的编译适配。按源文件类型选择编译器，编译结果走「领主纪元」统一的脚本加载和回调规则。编译器依赖留在「领主纪元-创造」。具体支持哪些语言、先接入哪一种，待确定。

## 核心代码约束（所有参与的 agent 必须遵守）

**界面约定。** 控制界面等本体核心界面沿用现有架构。附属和脚本的新界面用自有界面库（`api/ui`，见手册「自己写界面」），编辑器优先复用 `Dock`、属性检查器和树形控件。不用 LDLib2。

用户的规定：**最核心的代码由 Claude 写**。其他 agent（Codex 等）可以参与较核心的部分（比如给 NPC 加「精力」这类新属性），但要按下面的规矩来。

### 1. 核心文件只有 Claude 改

下面这些路径是核心。其他 agent **不直接改**，需要改的时候写到下面「接口请求」表里，由 Claude 实现：

| 路径（`src/main/java/com/gaodynasty/gdynworld/` 下） | 是什么 |
|---|---|
| `GdynWorld.java`、`internal/registry/` | 注册、初始化 |
| `api/script/` | 脚本 API（对外的接口，改了所有脚本都受影响） |
| `internal/script/` | 脚本运行时：编译、挂载、技能、参数、同步 |
| `internal/npc/`（含 `ai/`、`task/`） | NPC 实体、属性、行为树、任务、指令和队列 |
| `internal/building/` | 建筑、蓝图、入住、交互、占领 / 袭扰 |
| `internal/economy/` | 需求 / 供给调度（Market）、库存（Stock） |
| `internal/faction/`、`internal/territory/` | 阵营、阵营关系、领地 |
| `internal/network/`、各处的 `*Payload.java` | 网络包 |
| `internal/client/control/`、`internal/client/ui/` | 控制界面、单位面板、UI 基础 |
| `build.gradle`、`settings.gradle` | 构建配置 |

### 2. 其他 agent 可以直接做的

- 脚本：`run/gdynworld/server_scripts/` 和内置副本 `src/main/resources/gdynworld_scripts/custom/`（用 `api/script/` 里的公开接口）。
- 独立内容：`content/` 下的新类（只调用公开接口，不改核心类）、蓝图 `data/gdynworld/structure/`、贴图和像素素材。
- 语言文件：**只追加**自己的新键，不改、不删别人的键。所有显示文字都必须进语言文件。

### 3. 加新属性 / 新系统（比如「精力」）怎么做

先看能不能**不改核心**就做出来：

- 存数据：**上限或可被装备/药水/Buff 修饰的数值**（如精力上限、法力上限、暴击率等）一律注册为原版 `Attribute`（`AttributeScript` / `ScriptAttribute`，与 `Attributes.MAX_HEALTH` 保持一致）；**当前实时消耗值**（当前精力、士气、经验等）存 `NpcData`（`NpcTable` SoA 列），建筑的自定义库存用 `Res.custom`。
- 消耗和恢复：`@Update` 定时逻辑、技能的 `when` 判断。
- 「缺了要去补」：在 `processes` 里声明转换（`out.add(id).in(...).out(...)`）：NPC 声明只有输入的（累了要休息），宿舍声明只有产出的（提供休息，上门）。**不要自己写一套「去某处补充」的寻路 / 任务系统**，调度会派人。
- 显示：建筑用 `Bar`（条只是视图）；NPC 需要显示在单位面板上的，走接口请求。

做不到的（要同步到客户端、显示在单位面板、行为树要用、要存在实体上）写接口请求：属性名、范围、怎么涨怎么掉、谁读谁写、界面怎么显示、语言键。Claude 实现核心部分后，其他 agent 再做内容。

### 4. 写代码的规矩（核心和脚本都一样）

- **不做兼容**：改就全部改，旧的不兼容的脚本 / 代码直接删或改掉，不留旧代码的兼容层。
- **先复用原版**：能用原版逻辑和回调的就用，看得见的地方要触发原版的回调，如果用了自己的逻辑要做原版的适配器模式。
- **不做硬性职业隔离**：基础行为（战斗、挖掘、搬运、建造与修复等）默认人人都会，不靠写死的“职业脚本开关”限制谁能干活；职业分化应通过熟练度/经验、装备、专属技能和调度意愿打分（`Consider`）自然形成。
- **脚本回调统一约定**：挂接原版/事件/Mixin 的回调一律用 `@Before` / `@After` / `@Around` / `@Replace`（含挂接原版物品与方块，允许多脚本按优先级叠加）；自定义新物品/新方块自身的行为直接 `@Override` 重写方法；后续实体/物品匿名函数直挂统一进现有脚本钩子池（默认 `before`），不单独另建事件池。
- **建筑阵营配色**：蓝图用原版可换色方块留出显眼的阵营色位置。早期建筑优先用羊毛和染色玻璃，中后期可以用混凝土做饰带或墙面。配色位置优先放窗带、山墙和门楣，保留工作方块、入口和住户空间。
- **先确认再写**：大的设计先和用户确认。
- **所有显示文字进语言文件**（中英两份）；快捷键避开 E 和 R。
- **内联标记**：由「领主纪元-创造」提供，格式沿用方括号，例如 `[item:wheat]`。主体客户端脚本以原版 `Component`、本地化参数和基础界面入口为主。
- **性能**：不要每刻扫全部实体 / 全部建筑；定时的用 `@Update(interval)`；按资源建索引而不是两两配对。时间复杂度不能爆炸。
- **性能验收**：用同一存档、镜头和单位规模对照比较。客户端记录帧耗时、模型提交和动画采样次数，服务端分开记录 tick 耗时及寻路、任务和调度的调用量。先测当前热点，再确定下一项优化。
- **任务**：NPC 做的事都是 `NpcTask`，玩家的命令一律走 `NpcCommands.order`（这样都能排队）。
- **自主决策**：NPC 自己要做的事一律走 `Autonomy`（`npc.runAutonomous` / `Autonomy.propose`，或调度、被动技能返回的任务），按同一条优先级比；不要直接 `setTask` 抢任务，也不要另起一套自主任务系统。听令（H）的 NPC 不做任何自主的事。
- **阵营和权限**：判断「谁能用」一律用 `Relation` / `Use`（`Factions.relation(...)`），不要自己比较归属键字符串。无阵营（无主）≠ 中立阵营。
- 只在用户要求时提交；提交前 `./gradlew.bat compileJava compileGameScriptsJava` 要通过。

### 接口请求

- Codex · [万人战服务端实测](docs/LARGE-BATTLE-PATHING.md)。已完成平地支撑、索敌分组登记和注销、染色阵营键与装备槽数组复用。用户另授权修改 `Targeting` 和 `ChunkCensus` 的内部扫描，已对默认策略跳过全同阵营区块。自定义策略仍逐个判断。新增归属变更入口时须使阵营缓存失效。

- Codex · [领主纪元：高性能](docs/NATIVE-PERFORMANCE.md) 独立附属与 `internal/physics/solver/World.java` 可选接触求解入口。仅供核心，默认关闭。独立对照用 `performance-expansion/bench.ps1`，与原 FFM 实验分开。

**2026-12-24 新增专项设计文档索引（供 Claude 统筹排期）**
- **【当前接力单 · 给 GPT】Claude 5h 限额后未完项、5 个失败测试、E4 跑分回退核查与后续优先级**：[GPT-HANDOFF.md](docs/GPT-HANDOFF.md)
- **【优先】内置 Spark 级性能剖析器（JFR 火焰图 / 尖峰抓取 / 区块与业务排行 / `lordera_profile` MCP 工具）**：[PROFILER-DESIGN.md](docs/PROFILER-DESIGN.md)（用户建议先做，方便后续所有优化做量化性能测试）
- **【压测总表】全系统高频计算排查、6 场景整体压测与多核/GPU/C++ 路线矩阵**：[PERF-AUDIT-PLAN.md](docs/PERF-AUDIT-PLAN.md)（先跑 6 场景火焰图摸底，按真实占比决定哪些上多核 CPU、GPU 或 C++/Rust）
- **物理求解核接入 C++ / Rust（FFM）纯性能对照测试**：[NATIVE-SOLVER-BENCH-PLAN.md](docs/NATIVE-SOLVER-BENCH-PLAN.md)（仅测 Windows x64 端到端提速，不考虑跨平台、不进正式包）
- 渲染优化与自有光影差距总表（含硬件算力分工、前沿技术雷达、热浪/爆炸/GPU 烟雾、区块加载优化）：[RENDER-OPTIMIZATION-ALL-IN-ONE.md](docs/RENDER-OPTIMIZATION-ALL-IN-ONE.md)
- **【实机视觉反馈】天穹光影 8 项缺陷修复 + 4 项氛围特性 + `极致（Ultra）` 档位（5080 4K 专属，对标 Rethinking Voxels 亚体素孔洞投影 & IterationRP 水面）**：[CELESTIAL-ULTRA-AND-FIXES.md](docs/CELESTIAL-ULTRA-AND-FIXES.md)
- 资源重载画面去卡顿与 Mixin 优化方案（后台去红屏 / `SlotAssets` 零重载热更 / 懒烘焙与性能开销评估）：[RESOURCE-RELOAD-OPT.md](docs/RESOURCE-RELOAD-OPT.md)
- 物理化场景与方块片（BlockPiece）全链路优化与 6 条逻辑 LOD 方案（GPU 光照去 `byte[]` 副本 / 休眠合批 / 活跃片 MDI / 微碎片快路径 / 逻辑 LOD 联动 `ServerLoad`）：[PHYSICS-RENDER-OPT.md](docs/PHYSICS-RENDER-OPT.md)
- 自主引擎级 Mixin 大改路线图（区块无锁镜像 / 状态压缩与零分配 / 遮挡与批处理 / 持久环形缓冲与 OIT / 锥形发区块与原生压缩 / 延迟补偿 / 自由俯仰与独立无敌帧等 14 项）：[ENGINE-MIXIN-ROADMAP.md](docs/ENGINE-MIXIN-ROADMAP.md)
- 3D 空间声音系统与创造者工作流：[AUDIO-DESIGN.md](docs/AUDIO-DESIGN.md)
- 物理涌现、常见材料短板取舍与实验特征方块（全默认关）：[PHYSICS-EMERGENCE-PLAN.md](docs/PHYSICS-EMERGENCE-PLAN.md)

**用户实测反馈 · 物理载具手感 / 统一共享方块损伤 / 史莱姆弹飞穿地（2026-12-24，待 Claude / 后续处理）**
1. **载具骑行卡顿与回弹**：局域网/联机驾驶时体感明显一顿一顿并往回弹。定位在 `internal/client/physics/ClientBodies.java`：
   - L521 坐进 `SeatEntity` 后将插值缓冲强制设为 `0`（平时 `DELAY = 2`），只要发包稍有抖动 `clock` 就会冲过最新包 `time[b]`；
   - L189–194 冲过最新包后的外推逻辑 `k = late <= 1 ? late : 2 - late` 在晚到 1～2 刻时会往回收缩，造成字面意义上的「先往前冲 → 往回弹 → 新包到了猛跳」，`SeatEntity.follow` 又把这份抖动同步给玩家与镜头。
   - **建议**：坐车时改用动态抖动缓冲（如 1.0～1.5 刻），`late > 1` 时平滑减速停住而不是倒退回缩；中长期给驾驶员补客户端本地预测。
2. **统一「方块损伤表（Block Damage）」共享进度（取代单一折断，打通挖掘 / 子弹 / 撞击 / 爆炸 / 压弯）**：
   - **现状痛点**：① 物理体撞到世界方块撞不碎；② `Stress` 只算树状桥截面，闭环框架/船壳永远压不断，且只能拦腰劈成两半、不能局部破损打洞；③ `Strain` 整船共用一个 `spent` 损伤槽，左翼攒的疲劳会算到右翼上，且松手乘 `0.8` 半秒自动满血复活。
   - **建议方案**：为世界方块（按区块稀疏 `Long2FloatOpenHashMap`）与物理 `BlockPiece` 共用一套 `damage ∈ [0.0, 1.0]` 损伤表（未受损零占用），直接映射到原版 0～9 级裂纹（含船上已有的 `crumblingBufferSource`）：
     - **挖掘**：从已有 `damage` 接着挖，停挖写回表不归零（保留挖掘进度）；
     - **子弹 / 炮弹 / 爆炸 / 物理撞击**：按局部冲量或穿甲伤害 ÷ 方块硬度累加 `damage`，满 `1.0` 局部碎裂打洞（顺带打破闭环），并带建筑/领地保护与服主开关防拆家；
     - **结构过载压弯（`Stress`）**：过载量写入该截面最吃紧那几格的 `damage`（不再整船共用 `spent`、不自动满血自愈），且受损格在 `Stress` 中按 `(1 - damage * 0.7)` 折减强度；被压裂的承重块可被镐子/子弹补刀击碎引发真实坍塌，也能被修理工 NPC 或工具修回 `0`。
   - **统一碰撞破坏模型（零 `if (子弹)` 硬编码）**：任何接触按「局部表面屈服（结合接触面积 $A$ 与动能密度 $E_k/A$，其中 $A$ 由接触流形多边形或几何迎风截面自动算）→ 局部吸能/打穿写 `BlockDamage` → 余力传进骨架 `Stress`」串联计算，自然覆盖静压、撞车、炮弹、子弹全连续谱。
3. **弹跳史莱姆方块 / 软体把玩家弹飞或压进地底**：
   - 用户实测被弹来弹去的史莱姆方块撞到时，偶发将玩家高速弹飞甚至直接压穿地面掉进地底。
   - 排查线索：`internal/physics/movement/Movement.java` L474–493（`n.y <= -Solid.WALK` 时 `push / n.y` 与 `depth / n.y` 在向下挤压时放大垂直位移，以及受夹时 `WEDGED` 分支和软体/高弹性冲量未对玩家单刻推挤速度与地形嵌入做安全上限钳制）。
4. **画面扭转（「拧麻花」）与推进动量闭环**：
   - `internal/physics/solver/Stress.java` L483–484 目前只给 `turn[p * 3 + u/v]` 赋了弯曲转角，`turn[p * 3 + axis]`（绕轴向扭转）未赋值永远为 0；`Bender` 已支持 3 轴旋转，补 1 行即可看到细长轴/机翼的真实扭转变形（可选为软材料补轴向拉压）。
   - 后续可补深空火箭动量推进（扣减燃料质量 + 喷口反向冲量 + 锥形尾流风场）及 `PropellerPart` 螺旋桨后方洗流风场（Propwash）。
5. **真实物理全部做成服务端可选项，且结构受力（拉、弯、剪、扭）默认关闭（用户 2026-12-24 定）**：
   - 原则：硬核拟真物理按玩家口味和服务器性能自由开关（可在服务端设置页提供「休闲 / 标准 / 拟真」预设 + 逐项细调开关）。
   - **拉、弯、剪、扭（`Stress` 结构受力与折断）默认关闭**，避免休闲建造/载具动不动断掉或增加不必要开销；需要工程拟真体验时由服主手动开启。
   - 后续低成本拟真扩展（抗拉≠抗压、压杆屈曲、弹性颤振与共振、热软化、脆性爆碎 vs 韧性撕裂、统一 `BlockDamage` 撞碎/穿孔、进阶空气力学）均作为独立服务端可选项接入。
6. **自定义爆炸、持续战损烟火与脚下摩擦共速（用户 2026-12-24 反馈）**：
   - **自定义爆炸 API + GPU 射线遮挡与气流烟雾**：给脚本开放可组合爆炸（替代单一原版圆球），用 GPU 射线检测做地形与物理方块船遮挡/走廊喷火，统一挂接音速延迟镜头抖动与音效；支持真 HDR 超亮爆心 + `WorldExposure` 自动曝光瞬间闪瞎致盲；烟雾用 GPU 粒子跟随 `Aero.wind` / 尾流与 `SpatialData` 绕墙。
   - **持续性战损起火 / 冒烟（客户端可选项）**：中弹、高速摩擦或坠机后，在受损部位持续冒烟/着火（如 10～30 秒或直到修好/进水，拖黑烟尾迹），而不只是撞击那一帧闪一下；做成客户端可开关项。
   - **移动载具脚下摩擦力偏小、共速太慢**：排查在 `internal/physics/movement/Movement.java` L382–385：
     1. `e.level().getBlockState(e.getOnPos())` 查的是真世界脚下方块（站在飞机/船上往往查到空气或下方地形），应优先查脚下物理载具/方块片材质；
     2. 打滑后每刻只追 `most * SLIDING`（基准受 `e.getGravity() = 0.08` 限制），共速过程比原版地面停步（每刻乘 `0.546` 几刻即停）慢很多，感觉像踩在冰上。建议提高默认 `footGrip` 并将动摩擦追平速度对齐原版地面脚感。
7. **物理涌现扩展（服务端可选项，均默认关闭，用户 2026-12-24 定；完整清单与实验特征方块见 [PHYSICS-EMERGENCE-PLAN.md](docs/PHYSICS-EMERGENCE-PLAN.md)）**：
   - **教科书级静/动摩擦 + 摩擦生热起火**：严格区分 $\mu_s$ / $\mu_k$ 与成对材质表，按 $Q = \mu_k N v_t \Delta t$ 实时记账摩擦生热（可用于物理实验/出题，热功率超燃点自动冒烟起火）。
   - **跳弹与打水漂（Ricochet）**：接在统一碰撞破坏模型上，按掠射角 $\alpha$、垂直咬合极限与口径碾压法则判定擦边反弹（保留速度与二次伤害 + 火星弧 + 浅刮痕 + 跳弹音效；水面法线天然支持打水漂）。
   - **稀疏冷热温度场与热胀冷缩**：环境基温 + 稀疏温差表（低频传导/对流/回归，零残留），接入 `Bender` 自由胀缩、`Stress` 受约束热应力（热拱起/双金属片温控弯曲）与 `BlockDamage` 热冲击炸裂（烧红浇水炸石/碎玻璃）。
   - **真实涌现燃烧与烧毁痕迹**：按三要素（燃点/氧气/可燃物）触发；密封 `AirRoom` 缺氧闷灭、突然开门触发回燃爆燃；顺风蔓延；木头经历「烘烤冒烟 → 表面变黑碳化 + 裂纹透出暗红余烬 → 强度暴跌烧塌 → 原地留下薄灰烬与焦黑碎渣」，金属/石头高温烧红发光与熏黑，不再凭空一秒消失。
   - **气室理想气体（$P = \rho R T$）与高温消磁（居里点）**：按房间粒度为 `AirRoom` 维护温度与摩尔数（热气球温差浮力、密封锅炉超压炸膛、压缩空气喷射），磁铁/电磁部件超居里温度自动消磁失效。

**Claude · 协程与响应式已实现，待游戏内验证（2026-12-17）**　见 [协程设计](docs/COROUTINE-DESIGN.md#实现记录2026-12-17) 和脚本手册「协程」「事件与状态」两节，示例 `packs/local/server_scripts/demo/coroutine/CoroutineDemo.java`。
- 新增 `CoTransform`（ASM 改写，接在 `ScriptCompiler.compile` 后）、`CoSaves`（主世界 `lordera_coroutines`）、`LaterJob`、`Coroutines` 各拥有者入口、`ClientCoroutines`，当前帧和启动上下文改为 `ThreadLocal`，两端各一张任务表。
- `Gdyn.later` 返回 `Job`。监听入口改为 `Signal` 字段，旧的按 ID 登记入口已删（`Skills.onUsed`、`Damage.onDealt`、`Holdings.onTransfer`、`Professions.onChanged`、`Properties.onChanged / onOwnerDied`、`Targeting.onTargetChanged`、`ScriptEvents.onClient`、`WorkDone.on`）。`BasicLifesteal`、创造附属 `AggroWatcher`（及 op_sync 镜像）已迁；暂存区迁回时照改。
- 重载：服务端撤被换掉的类的订阅、延时任务，静态协程按形状搬到新类，其余取消，摘挂载时关掉 `own` 的东西；客户端同理，并在客户端刻推进。`ScriptRewriter` 不许 `Co.*` 作锚点，整方法改写时 `@Coroutine` 随方法体搬走。
- 验证：`compileJava`、`compileGameScriptsJava`、新增的 `coroutineCheck`（11 项，真实源码经 ECJ + 改写 + 装类逐刻推进）、`inheritCheck`、`clientSyncCheck`、`CoDriverCheck` 通过，示例和两份迁移脚本经脚本编译器零错误。游戏内待验：存读档接续、实体卸载与回来、热重载搬迁、客户端协程、专服。

**Claude · A、B 批已编译（第八十二、八十三批），C、D 和 B 的客户端预测待做**　[分层数学与物理模拟框架](docs/PHYSICS-DESIGN.md)。先做共享风场、独立受力与原版移动交接的最小闭环。核心提供通用调度、合成、同步和必要挂点。具体力、场、控制器与轨迹策略由外部脚本提供。与下方重力清单共用接入点，按批验证性能和撤销。

**Claude · 待评估**　[重力、重量、流体及生物移动挂点清单](docs/GRAVITY-HOOKS.md)。优先复用生物属性、NeoForge 流体扩展和 NPC 钩子，按需补通用重力及特殊浮沉入口。仅列候选改动，未改核心。液体方块扩散和任意方向重力单独评估。

**Claude / Codex · 待评估**　[脚本包规范与微开发环境设计](docs/SCRIPT-PACKS.md)。将外置脚本升级为带版本、依赖与命名空间隔离的 `gdynworld/packs/<packId>/` 微模组包，覆盖 `pack.json`、跨包 GLSL `#include`、公共库包、字节码依赖感知分代热重载及微 IDE / MCP 语义索引。仅提案，未改核心。

**长期渲染约束（用户确认）**　[分层设计与 Vulkan 迁移边界](docs/CLAUDE-RENDER-HOOKS.md#render-layers)。原版与 Sodium 的地形接入、OpenGL 与未来 Vulkan 的 GPU 执行、Iris 的世界光影控制权分开处理。脚本依赖通用渲染语义。本轮只记录，不启动 Vulkan 移植。

**Claude · P0 进行中（第七十八批做了探测和能力判定）**　[原版与 Sodium 双地形后端](docs/CLAUDE-RENDER-HOOKS.md#iris-sodium)。用户要求无 Sodium、仅 Sodium、Sodium + Iris 关包三种环境完整运行同一套自有光影，不要求卸载。优先验证 Sodium 0.6.13 和 Iris 1.8.12 的程序选择与独立视图，开包让出，关包自动恢复。尚未实机验收。

| 请求方 | 负责人 | 状态 | 范围与验收 |
|---|---|---|---|
| Antigravity | Claude | 已修 | `ShaderFx.afterHand()`（`PostStage = 11` 手持物后处理阶段）漏设 `TargetSize` uniform（`scriptedPass` L1433 已设，`afterHand` L1286-1291 未设），导致 `examples/water-surface/shaders/hand_rim.fsh` 中 `gl_FragCoord.xy / TargetSize` 全部钳到右上角单像素（整屏纯色、世界与手持物消失）。已在 `afterHand()` 绑定 `TargetSize = (main.width, main.height)`。 |
| 用户 / Codex | Claude | 第一至三批已做（第七十三至七十七批），待实机。Iris / Sodium 以后做兼容附属 | [完整光影所需原版挂点与验收清单](docs/CLAUDE-RENDER-HOOKS.md)。先做地形绘制、材质来源、多附件输出和不透明场景边界。随后补流体、实体、光照与空间数据。具体光影算法留给外部脚本。每批在清单勾选并记录实机结果。 |

**Antigravity · 光影设置迁出与内置脚本光影包（2026-12-17，供 Claude 同步）**
- 设置界面：在 `GdynSettingsScreen` 新增独立「光影与视觉」页签（`SHADERS_PAGE`），迁出旧的 `contactAO / screenReflections / sunShadows / worldHdr / autoExposure` 核心设置开关，并自动归类光影脚本参数；
- 渲染核心清理与修复：在 `ShaderFx` / `GdynClientConfig` 清理硬编码的旧 `SURFACE`（旧 SSAO / 太阳阴影）与 `contactAO / screenReflections / sunShadows` 配置项（同步清理 `zh_cn.json` / `en_us.json` 中零引用的 6 个孤立语言键），并修复 `ShaderFx.afterHand()` 漏设 `TargetSize`；
- 内置脚本光影包：在 `creation-expansion/src/main/resources/lordera_scripts/shaders/CelestialShaders.java` 落地内置现代脚本光影包（默认关闭，三档预设 + 阴影 / 水体 / 植被风动 / AO / 可选 SSR / 大气神光 / Bloom+ACES / HDR 联动）。

**Codex · 渲染第三阶段（2026-12-16，用户授权渲染核心）** api/render、internal/client/fx、已有 LevelRendererMixin 世界投影挂点、examples/surface-passes、examples/temporal、test/model 和双手册。核心保存相机历史并开放投影偏移，外置脚本定义时域重投影、运动、遮挡拒绝、层级深度和合成。默认不启用，不打包。Gradle 双编译、inheritCheck、clientSyncCheck、SurfaceScriptCheck、AdaptiveBudgetCheck 和 Iris Xe 离屏 SceneCheck（56 项 PASS）、FeedbackCheck、RenderTimersCheck、GlbGpuCheck 通过。待实机检查世界偏移恢复、动态物体拖影、低画质和帧耗。全屏速度图仅估算静态世界，已知挂点可选 MotionTrack，详见 examples/temporal/README.md。

**Codex · 渲染第二阶段（2026-12-16，用户授权渲染核心）** internal/client/fx 的 ShaderFx、RenderFrame、WorldPass、WorldExposure、TerrainViews、PostTargets 和阶段调度，examples/surface-passes、外部场景示例、双手册、test/model。复用现有场景、阴影和副视图，阶段间传图，默认不启用新效果。本轮不打包。新增 api/render/SceneFrame、独立定向深度图及其性能面板计时和中英键。Gradle 双编译、inheritCheck、clientSyncCheck、SurfaceScriptCheck、AdaptiveBudgetCheck 及 Iris Xe 离屏 SceneCheck、FeedbackCheck、RenderTimersCheck、GlbGpuCheck 通过。实机待验事件顺序、跨模组目标、热重载与帧耗，见 examples/scene-inputs/README.md。

| 负责人 | 范围 | 验收 |
|---|---|---|
| Codex · 2026-12-16 用户授权本阶段小范围修改渲染核心 | internal/client/fx 的 PostTargets、ShaderFx、RenderTimers、RenderProfile，只读 api/render/RenderMetrics，性能面板新增语言键，examples/surface-passes、examples/adaptive-glow、双手册与 test/model。按需尺寸、格式、缓冲复用及通道计时。具体组合留在外部脚本。 | Gradle 双编译、inheritCheck、clientSyncCheck、SurfaceScriptCheck、Iris Xe SceneCheck 和 RenderTimersCheck 通过。临时目标按末次读取复用，保留历史。已独立打包到 build/phase1-dist，待实机验收重载、帧耗和多模组。未部署。 |

**Codex · 创造附属双向 MCP。** 新增 `McpConfig`、`McpSettingsPage`、`LocalMcpServer`、`McpTools`、`McpFiles`、`McpGame`、`McpBridge`、`McpText`、`McpClientManager`，本体未改。工具为 `lordera_status`、`lordera_list_scripts`、`lordera_read_script`、`lordera_import_files`、`lordera_list_slots`、`lordera_recent_logs`、`lordera_run_command`。已离线验证鉴权、路径限制和 JSON/SSE 调用。待实机验证开关启停及端口释放、错误 Token 返回 401、`tools/list`、`lordera_status`、`lordera_recent_logs`、`lordera_import_files` 原子导入与诊断、联机 OP 校验、空位与命令反馈、外部客户端刷新和调用。

**Codex · 外置脚本目录与同步清理（用户授权核心修改）。** 服务端目录已改为 `gdynworld/server_scripts/`，语言文件放在其 `lang/` 下。核心只保留 `/lordera scripts list` 和 `reload`，已删除旧 `get/put/delete` 及专用网络包。创造附属通过 `/lordera_creation sync` 管理外置文件，沿用核心原子导入。核心、游戏脚本和创造附属编译通过，已离线验证命令注册和同步目录扫描。游戏内待验证 `/lordera scripts reload`、语言加载及创造附属 `sync init/pull/push`。

**给 Codex · 机械活：照效果池再做五种空位池，并各写一份示例脚本（2026-12-11，用户授权改 `internal/slot/`）。**

照抄 `internal/slot/effect/` 的结构（池子、绑定、同步、命令），加新种类的步骤见 `internal/slot/package-info.java`。每种一个子包，`REGISTER` 在 `GdynWorld` 里登记，显示文字进中英语言文件，`/lordera slots` 自动列出。共同规则：

- 空位类只是挂名，内容按绑定的 ID 去脚本里找；ID 由脚本作者起，带命名空间（`lordera_combat:crit_chance`）。
- 脚本里用静态句柄声明（同 `Param` 的写法），加载脚本时扫描静态字段、按 ID 占位（`SlotAssignments.assign`，存档记住），占不到按 `EffectSlots.reportFull` 的做法红字提示 OP。重载脚本后重新绑定并发给客户端。
- 不写兼容层；`compileJava compileGameScriptsJava` 要过；做完在本文件写一条交接，写清哪些游戏内没验证。

| 顺序 | 子包 | 空位类 | 脚本写法（设计用名，签名可调） | 要点 |
|---|---|---|---|---|
| 1 | `slot/attribute/` | 继承 `RangedAttribute`，范围放宽到正负十亿，重写 `sanitizeValue` 按绑定的范围夹、重写 `getDefaultValue` 返回绑定的默认值，`setSyncable(true)` | `static final ScriptAttribute CRIT = ScriptAttribute.define("lordera_combat:crit_chance", 0).range(0, 1);` 然后 `CRIT.holder()`（交给原版 `AttributeModifier`、装备、药水）、`CRIT.value(实体)`、`CRIT.base(实体, 值)` | 一个池子，默认 64。`EntityAttributeModificationEvent` 把全部空位加到所有活体类型上（玩家、原版和模组生物、NPC）。名字走脚本语言表。示例：暴击率，近战命中按它翻倍伤害（挂 `@Before("hurt")` 或修改点）。 |
| 2 | `slot/potion/` | 继承 `Potion`，重写 `getEffects` 返回绑定的效果 | `ScriptPotion.define("lordera_combat:bleed").effect("server:combat/Bleed", 600, 0).brew(Potions.AWKWARD, Items.REDSTONE)` | 效果是效果脚本 ID（经 `EffectSlots.find/claim` 换成空位效果）。酿造台配方在 `RegisterBrewingRecipesEvent` 里按绑定登记；查清它在重载数据包时会不会重新触发，不会就写进交接。示例：流血药水（配一份 `EffectScript` 流血）。 |
| 3 | `slot/tab/` | `CreativeModeTab`，没绑定时不放物品（原版不显示空分页） | `ScriptTabs.define("lordera_combat:gods").icon(Items.NETHER_STAR).title("tab.lordera_combat.gods").items(...)` | 默认 8 个。客户端收到绑定后重建创造栏内容。示例：把本模组的几样东西放进一个分页。 |
| 4 | `slot/stat/` | 原版 `Stats.CUSTOM` 的条目 | `ScriptStats.define("lordera_combat:light_god_kills")`，`award(玩家, 次数)` | 默认 32。显示在 Esc → 统计信息，能进记分板。示例：击杀某种 Boss 计数。 |
| 5 | `slot/sound/` | `SoundEvent` | `ScriptSounds.define("lordera_combat:roar", "server:sounds/roar").subtitle("subtitles.lordera_combat.roar")` | 默认 64，最后做。客户端播放复用现有 `Sounds` 的外置流式播放；`/playsound` 要能补全和出字幕。做不顺就在交接里写明卡在哪，不要硬改核心播放。 |

示例脚本放 `run/gdynworld/server_scripts/demo/slots/`，每种一份，能直接挂上看到效果；两份 README 各补一节（保持一致，用 `cmp` 检查）。配方、标签、战利品是改数据，由 Claude 做（第五十六批已做）。流体暂缓。


**给 Codex · 机械活第二批：专用物品空位池（2026-12-11，用户授权改 `internal/slot/content/`）。** 原版有些行为写死在物品类里，普通脚本物品（`SlotItem`）做不了。照 `ContentSlots` 的物品池加以下几池，每池一个继承原版对应类的空位类，绑定时按 `ScriptItem` 句柄读外观和性质，外观照 `SlotAssets` 生成（盔甲另生成穿戴贴图）。

| 池 | 空位类 | 脚本写法（设计用名） | 要点 |
|---|---|---|---|
| 盔甲材质 `armor_material_N`（32） | 原版 `ArmorMaterial`（注册表 `ARMOR_MATERIAL`） | `ScriptArmor.material("mypack:ruby").defense(3, 8, 6, 3).toughness(2).layers("server:armor/ruby")` | 穿在身上的贴图挂在材质的 `layers`，外置贴图按 `SlotAssets` 的办法进内存资源包（`textures/models/armor/`）。 |
| 盔甲 `armor_head/chest/legs/feet_N`（各 32） | `ArmorItem` | `ScriptItem.define(...).armor(材质, 部位)` 或 `ScriptArmor.set("mypack:ruby", ...)` 一次四件 | 防御、韧性、击退抗性走材质和原版属性修饰。 |
| 弓 `bow_N`（16）、弩 `crossbow_N`（16）、盾 `shield_N`（16） | `BowItem` / `CrossbowItem` / `ShieldItem` | `.bow(拉满刻数, 箭速倍率)`、`.crossbow(...)`、`.shield()`；回调 `onShoot(射出的箭)` | 拉弓动画用原版物品属性 `pull` / `pulling`，模型按原版弓的写法生成多帧；盾牌用原版盾的格挡。 |
| 刷怪蛋 `spawn_egg_N`（32） | `SpawnEggItem` 的子类 | `.spawnEgg("minecraft:zombie" 或 NPC 复制库记录, 颜色1, 颜色2)` | NPC 记录走 `NpcSpawn`。 |

共同要求：`Givables.register` 接进 `/lordera give`（物品池已接，照抄）；进创造栏「脚本物品和方块」；每池一份示例放 `run/gdynworld/server_scripts/demo/slots/`；两份 README 补一节（`cmp` 一致）；`compileJava compileGameScriptsJava` 要过；做完写交接，写清游戏内没验证的。上一批的药水池也请接 `Givables`（给药水瓶）。

**Codex 交接 · 两批空位池已接入（2026-12-11）。** 属性、药水、创造栏、统计、音效和盔甲材质由 `AdditionalSlots` 收集并同步，专用盔甲、弓、弩、盾和刷怪蛋共用 `ContentSlots` 的物品授予和创造栏。药水也已接 `Givables`，酿造适配器在原版创建酿造表时登记一次，之后从当前脚本绑定读取配方。示例见 `run/gdynworld/server_scripts/demo/slots/`，两份脚本 README 同步。音效示例使用仓库里的单声道合成 Ogg。游戏内待验收首次注册、联机同步、酿造、音效字幕和补全、弓弩拉弦、盾牌格挡以及两类刷怪蛋。复制库蛋走玩家右键方块。已穿戴的盔甲热改防御后可先重新穿戴验证。

**Codex 交接 · 自定义流体空位（2026-12-11）。** `ScriptFluid` 和 `internal/slot/fluid/` 新增 16 组原版流体、流体方块与桶，复用 `AdditionalSlots`、`SlotAssignments`、`Givables` 和脚本创造栏。客户端扩展处理透光液面、图集贴图、水下雾、桶染色与语言别名。动态回调走原版定时方块刻，已排行为在下一次流体刻读取热改规则。外置示例 `demo/slots/OilFluidDemo.java` 提供 `lordera:oil`。待游戏内验收：静止与流动渲染、倒桶与盛桶、水下雾、联机绑定、加载旧流体和热重载改色／改流速，当量为 8 的第一个水平面及石油平地四格亦需核查。


**Codex 交接 · 服务端设置后端（2026-12-11）。** 新增 `ServerSettings` 页面注册 API、`ServerSettingsManager` 单字段版本与整批校验、四种 `ServerSettingsNetwork` 载荷。核心 TOML 设置全部注册。热重载自动收集当前已挂载的外置规则／维度脚本的 `Param` 句柄，继续使用原有世界持久化数据。独立客户端事件类安装 `ServerSettingsBridge` 后端，断线清缓存。Gemini 的 UI 和客户端入口文件保持现状。
- 附属可在加载时用自己的 modId 和 `order >= 10` 注册页面。字段键全服唯一；getter／setter 接收当前服务器；setter 可逆，持续存储用 `page.saveWith(...)`。内置脚本也可在初始化或挂载时注册。
- 待游戏内验收：OP 查看／修改核心配置并重启验证落盘，两名 OP 提交同一旧版本触发冲突、强制覆盖，非 OP 可读且提交被拦截，外置参数随重载增删及按维度分组。
- Gemini 待处理：界面目前在点击应用时从最新快照构造 `expectedValue` 和 `expectedRev`。草稿期间若先收到了另一名 OP 的广播，同一旧草稿可能携带新版本并覆盖对方。服务端对收到的基线严格校验，界面需要在首次编辑字段时保留该字段的原始基线，直至应用成功、清除草稿或明确选择覆盖。

**Codex 交接 · 原版施加效果与白名单导入（2026-12-11）。** `EffectScript.holder/of/get` 统一构造和查询入口。移除了 `Mounts.enableFor/effect`，内置命令和示例已迁移。仲裁放在 `LivingEntityMixin` 的原版免疫检查之后，挂载生命周期沿用 `ScriptEffects`。
- `api/script/ScriptImport.java`、`internal/script/ScriptImports.java` 和 `GdynNetwork` 提供白名单批处理、试编回滚与二级 OP 上传。原有单文件上传／删除复用同一入口。远程客户端脚本需要本机明确配置可信服务器，源码随连接清理。
- 两份脚本 README 同步。待游戏内验收药水五种来源、刷新／到期／牛奶／驱散、抵消与免疫，以及 OP／普通用户导入权限、失败整批回滚、客户端脚本和着色器联机同步。

**Codex 交接 · 创造附属 OP 镜像同步（2026-12-11）。** `creation-expansion/.../creation/sync/` 新增 `OpSyncFiles`、`OpSyncState`、`OpSyncClient`、`OpSyncCommands`、`OpSyncNetwork`、`OpSyncHistory`。游戏内用 `/lordera_creation sync init|status|pull|push|log|rollback`。拉取和推送支持路径前缀，推送按每文件基线哈希校验。服务端写入和历史回滚共用核心公开的 `ScriptImport`，快照保留十份。创造附属 README 记录完整命令。 内置脚本只能随所属模组发布，镜像清单、文件收发和历史回滚都限制在外置目录，OP 与强制操作也遵守这个边界。
- 待游戏内验收：`init` 复制路径、稀疏增量 `pull`、`push` 跳过未改动文件、无关文件更新后仍能推送、同一文件的并发冲突与 `.remote`、`pull force` 备份、`push force` 和显式 `delete`、`log`、`rollback`、非 OP 拦截。
- **2026-12-11 导入加固。** 核心 `ScriptImports` 预检 PNG 魔数、IHDR、尺寸和 OGG 标头，语言路径使用小写资源命名规则。创造的清单缓存未改文件的 SHA-256，锁校验仍读实际文件。推送协议升级到 2，按 900 KiB 分片，最多 128 项／16 MiB，收齐后只导入一次，残片 30 秒清理。联机客户端和服务端须同时更新创造附属。

**接口请求 · 给 Claude（2026-12-11，用户确认）：NPC 通用使用 `ScriptItem` 与脚本列表清理。**
1. **统一 `ScriptItem.onUse` 使用者与冷却**：
   - 将 `ScriptItem.Use` 的第二个参数从 `Player` 放宽为 `LivingEntity`（不做兼容层，直接统一签名），使玩家和 NPC 共用同一份物品脚本。
   - 在 `ScriptItem` 上提供统一冷却工具 `cooldown(LivingEntity user, ItemStack stack, int ticks)` 与 `onCooldown(LivingEntity user, ItemStack stack)`：玩家走原版 `getCooldowns()`，其他 `LivingEntity` 走服务端轻量内存表（重载/关服清空）。
2. **`ItemUse` 原生直连 `ScriptItem` + 增加手部重载**：
   - `ItemUse` 在 `vanilla(...)` 之前识别带 `onUse` 的 `SlotItem`：冷却就绪时直接以真实 `npc` 调用 `onUse(level, npc, hand, using)`，跳过 `FakePlayer`（避免瞬闪/回血/时停等作用于假玩家），且无需为每个脚本神器手写 `ItemUse.register`。
   - 新增 `ItemUse.useHand(GdynNpc npc, InteractionHand hand, Target target, boolean allowProxy)`，支持直接使用主手/副手装备的武器/物品（不仅限于 `backpack()` 槽位）。
3. **`GdynNpc` 驱动手持脚本物品的 `onTick`**：
   - 在 `GdynNpc.tick()` 中对主手、副手及护甲槽位里的 `SlotItem` 调用 `inventoryTick`（或直接驱动 `ScriptItem.onTick`），使被动记录类/光环类脚本物品对 NPC 同样生效。
4. **脚本挂载列表清理**：
   - `ScriptNet.openEditor` 和 `openPlayerEditor` 过滤掉 `EffectScript`（`type.effect != null`），自定义效果统一走原版 `addEffect` / `/lordera effect`，不再堆在 NPC/玩家脚本挂载界面。
   - `@Script` 新增 `boolean hidden() default false`（或在规则编辑器里隐藏纯定义 `ScriptItem`/`ScriptBlock`、无规则钩子的内容脚本），避免物品注册脚本占着世界规则脚本列表。
5. **独立 `BlockScript`（及对称的 `ItemScript`）**（已实现，已有方块的事件范围见改动记录）：
   - 提供独立的 `BlockScript`（和 `ItemScript`）脚本基类，与静态句柄 `ScriptBlock.define(...)` / `ScriptItem.define(...)` 并行，写独立方块/物品时不再需要硬套 `RuleScript`。
   - 类内显式声明自己的带命名空间 ID/名称（如 `String id()`，同时对应语言键 `block.<ns>.<name>` / `item.<ns>.<name>`），外观/性质与 `onPlace` / `onTick` / `onInside` / `onUse` / `onBreak` 等回调直接作为类方法重写；天然不进入 NPC 或世界规则脚本挂载列表。
   - **同时支持原版/他模组已有物品与方块**：若声明的 ID 已存在于原版或他模组注册表（如 `"minecraft:diamond_sword"`、`"minecraft:obsidian"`），则不占用新空位，而是将其回调（`onUse` / `onHit` / `onTick` / `onInside` / `tooltip` 等）直接挂接到该原版物品/方块上，与实体脚本挂接原版生物的设计保持一致。
   - **按名称反查原始注册对象**：提供统一的按逻辑名查询入口（如 `BlockScript.blockOf(id)` / `ItemScript.itemOf(id)` 及对应的 `Holder` / 实际注册表 `ResourceLocation`），方便其他脚本、配方、标签、战利品或原版 API 直接拿到该名字底层绑定的真实原版注册实例。
6. **客户端 `MemoryPack` 快照缓存（优化进图体验）**：
   - 将上次生效的 `SlotAssets` 内存资源包内容缓存到本地磁盘，游戏启动加载资源时预载；下次进入同一存档/服务器且模型未变动时 `sameContent` 直接命中，避免每次进存档都弹一次资源重载界面。
7. **自定义爆炸构建器 `api/script/Explosions`**：
   - 提供组合式爆炸 API：支持球/椭球/锥形/空心环多种形状、大半径按圈分帧扩散（防单 tick 卡服）、可调 `dropChance` 与真实抛飞碎石演出、坑面/地表方块转化回调（如铺冰/焦土/黄火）、接入 `Sides.relation` 控友伤与领地保护、伤害与击退解耦（支持负击退黑洞内爆）、命中附加 `EffectScript` 回调、与 TNT / `ScriptFluid`（如石油）连锁引爆，并兼容原版 `damageSources().explosion` 与 NeoForge `ExplosionEvent.Detonate`。
8. **废弃槽位显式释放命令 `/lordera slots free <pool> <id>`**：
   - 仅允许二级 OP 释放**当前已卸载（未绑定）**的历史槽位 ID，方便开发测试期清理废弃条目；仍绑定中的 ID 拒绝释放以防串档。
9. **野外自动刷怪与建筑自动生成（方向已定，具体细节待用户进一步确认）**：
   - 野外精英怪优先借原版自然刷怪钩子按群系/距离/进度转化或生成；Boss 绑定遗迹/祭坛或触发事件。
   - 野外建筑优先采用「原版 `worldgen` 结构生成放方块（自动地基垫平 + 网格分布 + `/locate`） + 核心标记接管注册为活体 `BuildingInstance` 并延迟激活驻守 NPC」的方案，必要时辅以脚本网格触发接口。
10. **`ScriptItem` 原生按住蓄力与松手回调（`useDuration` / `onRelease`）**：
   - 在 `ScriptItem` / `SlotItem` 补齐 `useDuration(int ticks)` 与 `onRelease((stack, level, user, usedTicks) -> ...)`（与现有 `onFinish` 对称），使非弓类自定义武器也能原生支持“按住右键不放蓄力、松手瞬间发射”。
11. **Bug 修复（实机闪退）：`DataEdits.reapply`（L188）热重载发 `TagsUpdatedEvent` 导致 NeoForge `DataMapLoader.apply` NPE**：
   - 复现：热重载脚本新增带 `.tool("pickaxe")` 的 `ScriptBlock`（触发 `editTags` 返回 `true`）时，`DataEdits.java:188` 发出 `TagsUpdatedEvent(access, false, false)`（`SERVER_DATA_LOAD`），触发 `NeoForgeEventHandler.tagsUpdated -> DataMapLoader.apply`，因非完整数据包重载期间 `DataMapLoader.results == null` 直接服务端崩溃。建议改为避免在热重载时用 `SERVER_DATA_LOAD` 触发 `DataMapLoader`，或安全隔离发事件。
12. **补全实体脚本顶层：`EntityScript<E extends Entity>`**：
   - 将现有实体脚本继承链往上扩一层：`EntityScript<E>` → `LivingScript<E>` → `MobScript<E>` → `NpcScript`（及 `PlayerScript`），使非活体原版实体（闪电 `LightningBolt`、掉落物 `ItemEntity`、TNT、矿车、船、经验球、弹射物等）也能挂载脚本、使用 `@Update` 与 `Entity` 层原版钩子。
13. **`ScriptBlock` 自定义 `BlockState` 属性支持**（第七十批已做：`stage` 属性 0～15、每状态外观 / 亮度 / 形状 / 信号、`onNeighbor`）：
   - 为 `ScriptBlock` 增加可切换状态与红石能力（建议通过紧凑专用状态空位池，如 `state (0..15)` + `facing` + `active` + 可选红石输出 `getSignal`，避免原版状态组合爆炸；客户端支持按 `state` 切换模型/贴图），原生支持多阶段作物、红石开关/传感器、多形态机关方块等。
14. **原版物理算法覆写钩子（核心 Mixin 预留）**：
   - 在关键原版物理方法上预留脚本可介入的钩子/修改点（如 `FlowingFluid` 扩散与重力方向、`AbstractArrow` 碰撞弹跳/穿透、`Entity` 重力与流体浮力等），让脚本无需继承原版类即可直接通过原版物理引擎实现“向上流的流体”等非常规物理机制。
15. **极薄 AI 服务与分散自描述上下文 SPI（`api/script/AiService` + `api/script/AiContext`）**：
   - **定位**：本体不写任何 HTTP/大模型逻辑，只提供极薄的注册门面，让「战斗 / 自治 / 战争 / 第三方附属的附属」无需硬依赖 `creation-expansion` 就能复用 AI 能力，且在未安装创造附属或未配置 Key 时无感降级到本地兜底台词。
   - **`AiService`**：提供 `available()`、`register(Provider)`（由 `creation-expansion` 或其他 AI 附属注册）及带自动兜底的异步接口 `generate(Request, Consumer<String> onSuccess, Runnable onFallback)`。
   - **`AiContext`（分散式自描述收集）**：解决“不能把所有提示词文本硬编码在发送点”的耦合问题——谁定义、谁声明文本，调用时由引擎自动按实体当前状态聚合：
     - 角色自身：`NpcData`/复制库记录可附带 `bio`（背景）与 `persona`（性格/口吻）；
     - 技能与效果：自动收集实体当前挂载脚本的 `script.*.desc`、已学会技能的 `effect.*.*.desc` 与生效中 `EffectScript` 说明；
     - 扩展属性/机制（如士气、精力、理智值等）：通过 `AiContext.describeNpc(id, (npc, out) -> ...)`（及通用 `describeEntity`）在各自模块原地注册结构化事实文本，供 AI 提示词与创造窥视镜 UI 共同复用。
16. **存档级脚本与素材层（`world:` 来源）**：
   - 在现有「模组内置 → 全局 `gdynworld/`」之上增加第三层「当前存档 `<存档目录>/gdynworld/`（`server_scripts/`、`client_scripts/`、`shaders/`、`assets/`）」，类似原版 `datapacks/` 三层优先级叠加；切换存档时增量库自动移除旧存档 `world:` 条目、只编译新存档专属脚本，实现地图专属玩法与素材随存档打包带走。
   - 顺手完善 `ScriptLibrary.reload`：当仅有独立脚本被删除且无其他引用者时，也让客户端增量重载能同步移除该脚本实例。
17. **客户端脚本能力边界补齐（实测 FPS 狙击镜暴露出的 5 处缺口）**（第七十一批已全做：`fovScale`、`onScroll`、`ClientHud.hide`、强制姿势改为通用的 `Actions`）：
   - **持久视野缩放 `ClientCamera.fovScale(double multiplier)`**：目前只有衰减脉冲 `fovPulse`，无法实现平滑无抽搐的持续开镜/疾跑低 FOV。
   - **原生滚轮拦截 `ClientInputs.onScroll(DoublePredicate)`**：支持开镜调倍/切技能模式等滚轮交互并自动拦截快捷栏切换，且随客户端脚本重载自动清理（无需手挂 NeoForge `MouseScrollingEvent`）。
   - **双向通用事件 `ScriptEvents` C2S（客户端 → 服务端）**：目前 `ScriptEvents` 仅支持 S2C，客户端按键/滚轮状态无法直接通知服务端更新逻辑或着色器 `Params`。
   - **原版 HUD 要素隐藏入口（如 `HudDraw.hideCrosshair()` / 隐藏第一人称手模）**：避免每个客户端脚本手写 `RenderGuiLayerEvent.Pre` 拦截 `VanillaGuiLayers.CROSSHAIR`。
   - **外置 `client_scripts/` 热重载命令**：~~目前 `/lordera reload` 仅重载服务端脚本~~ → 已在 `ScriptRuntime.reload` 补上 `ClientScriptSync.broadcast(server)`，`/lordera scripts reload` 现可同步触发客户端增量热重载。
   - **双端同步强制姿态（如趴下 `Pose.SWIMMING`）**：提供服务端一键设置并同步到该玩家客户端的 `setForcedPose(ServerPlayer, @Nullable Pose)`，配合 `ClientKeys` + C2S 事件即可原生实现按热键趴下、战术翻滚等动作。
18. **物品语义与 AI 描述接口**（2026-12-16 用户决定不做：物品的语义由组件 ID 表达，`Parts.has / of(物品堆)` 两端可查，AI 上下文按组件 ID 和它的语言键收集）：
   - 让 `ScriptItem`（以及原版物品扩展注册表）支持声明语义文本（例如 `ScriptItem.describe(...)` / `AiContext.describeItem(ItemStack)`），描述物品的外貌、材质、来历、强度特征与用途；
   - `AiContext` 自动收集 NPC 手持/穿戴或玩家展示的物品语义喂给 AI，让 AI 能自然识别并评价、赞美或吐槽具体装备与神兵。
   - 后续官网示范脚本池计划收录 `ShadowSniperItem` + `SniperScopeClient` + `sniper_scope.fsh` 作为高阶 FPS 脚本范例。
19. **通用枪械组合模块规划（纯脚本层架构，暂缓施工，按组合优于继承）**：
   - 将枪械拆分为 `GunSpec`（配置数据）+ `AmmoModule`（`ItemStack` `CUSTOM_DATA` 存弹匣余弹、按实际缺弹量扣背包对应口径子弹、空仓自动换弹与三段换弹音效）+ `BallisticsModule`（射线/爆头/火光/抛壳）+ 统一 `GunCore`（单 `@Update` 驱动全部注册枪械）+ `GunClientCore` + 可插拔 `OpticView`（光学镜/全息镜/3D 机瞄）；
   - 后续重构时同步将四把基础枪械伤害拉回原版合理区间，并为各口径补充独立子弹物品与主动换弹热键（避开 E/R，待 `ScriptEvents` C2S 补齐后直接绑定）。



**Gemini 已完成 · 光明之神（`LightGod`）与重制版创造之神（`CreationGod`）各 8 招。** 在 `creation-expansion/run/client/gdynworld/` 下完成：
- `LightGod.java` + 19 份 `shaders/light_god_*`（光学折射/棱镜/炽阳圣枪/白昼穹顶/幻光双子/炽天使六翼/折射光轮/极光折射炮/日蚀光暗反转 + 远程风筝普攻）。
- 移除旧测试版 `CreationGod` 并从零重写 `CreationGod.java` + 11 份 `shaders/creation_god_*`（星穹蓝图/浮空星辉炮台/空间折叠裂隙/逻辑覆写故障滤镜/十节星龙弱点/引力透镜奇点/六边形星盾/维度晶壁囚笼/神域蓝图大阵 + 远程风筝普攻）。
- 新增 `DarkGod.java`（完整 8 招 + 二阶段血月永夜觉醒 + 永夜终焉黑洞亡语 + 远程风筝普攻）+ 2 份独立飞行小弟脚本 `DarkBatMinion.java` / `DarkPhantomMinion.java`（经 `Mounts.enableFor` 挂载，各带独立技能与亡语）+ 11 份 `shaders/dark_god_*`（含真正序列化 `discard()` 去实例化潜入黑暗、血月领域与 `SceneSampler` 虚空黑洞扭曲）。
- 新增 `WeaponGod.java`（完整 10 招 + 附魔金苹果续命 + 铁壁盾反被动 + 全武器命中打击感反馈 + 远程风筝普攻）+ 3 份锻造/空间斩着色器 `shaders/weapon_god_*`（零雪球纯 3D `Display.ItemDisplay` 剑雨/6.5倍巨剑横扫/六剑环绕/重锤/铁砧 + 原版 3D `Arrow`/`SpectralArrow`/`ThrownTrident` 螺旋升空狂射 + `SceneSampler` 居合空间断斩）。
- 新增 `FrostfireGod.java`（完整 8 招均衡冷却 + 防连放单招轮换 + 行走交替生成 3D 蓝冰刺/地面烈焰足迹 + 冰火湮灭元素反应 + 冰灵/火魔双飞行小弟 + 远程双射线风筝；已按测试反馈回调血量与伤害平衡）+ 9 份双极冰火着色器 `shaders/frostfire_god_*`。
- 新增 `ExplosionGod.java`（活泼跳脱、爱火箭跳的超模 9 招爆破狂欢 Boss，含爆裂三连大跳与死亡真实超级核爆）+ 6 份爆裂狂欢着色器 `shaders/explosion_god_*`（已修复 `SceneSampler` 使用 `gl_FragCoord.xy / ScreenSize` 避免颠倒）。
- 新增 `ShapeshiftGod.java`（四阶段实时变身原版生物模型 Boss：100% 疾影狼相 → 75% 铁壁傀儡相 → 50% 飞行苍穹烈焰相 → 25% 深渊监守相；8 招分阶段专属技能 + 终极大招 3 秒闪切四相连击 + 自适应形态风筝）+ 4 份万相幻彩着色器 `shaders/shapeshift_god_*`（已统一使用 `in vec4 vertexColor` 正确着色）。
- 新增精英怪 `PlagueSource.java`（4 技能剧毒传染型精英：瘟疫孢子齐射、腐化瘴气沼泽、瘟疫爆发传染共振、疫虫蜂群；带 3.6 格同伴间自动毒雾连线传染机制）+ 2 份瘟疫着色器 `shaders/plague_source_*`。
- 新增精英怪 `StormWeaver.java`（4 技能感电连锁雷电精英：连锁闪电、天雷引落、3D 特斯拉电塔、雷闪瞬移）与 `VampireLord.java`（4 技能血族吸血鬼精英：猩红汲血链、真变身 `minecraft:bat` + `MoveModes.FLY` 化蝠飞遁回血 + 低血紧急飞逃、血月三连斩、血雾瞬步）+ 4 份专属着色器 `shaders/storm_weaver_*` / `shaders/vampire_*`。
- **给 Claude 的核心 Bug 反馈（内置着色器 `assets/gdynworld/shaders/core/lightning.fsh` L39）**：`float branch = abs(...) * step(0.35, uv.x) * step(uv.x, 0.8);` 把范围遮罩乘在了距离上，导致 `uv.x < 0.35` 和 `uv.x > 0.8` 处 `branch == 0.0`，进而 `(1.0 - smoothstep(0.0, 0.02, 0.0)) * 0.6 = 0.6` 画出大片实心长方形。建议改为把 `step(0.35, uv.x) * step(uv.x, 0.8)` 乘在 `(1.0 - smoothstep(0.0, 0.02, branch))` 贡献值上。脚本侧已先改用自研 `server:storm_weaver_arc` 规避。
- 新增 12 份通用外置特效库 `creation-expansion/run/client/gdynworld/shaders/vfx_*.fsh`（含圆形/扇形/矩形预警、十字星芒、锁链连线、地面裂纹、空间裂隙、沸腾液体池、螺旋通天光柱、RGB 色散冲击波、边缘状态滤镜、径向速度线）及索引 `VFX_LIBRARY.md`。
- **记录核心逻辑变更（脚本适配备忘）**：
  - `CustomProj` 已全面升级：`launch` 改为 `(level, owner, origin, velocity, appearance, renderScale, target)` 并返回 `Proj`（空 `ItemStack` 不再画雪球）；回调升级为 `onTick(level, Proj)` / `onHitEntity(level, Proj, EntityHitResult)` / `onHitBlock(level, Proj, BlockHitResult)` / `onExpire(level, Proj)`；原生支持 `gravity()`、`lifetime()`、`pierce()`、`hitInterval()`、`bounces()`、`Motion`（`homing`/`wave`/`accelerate`/`orbit`/`boomerang` 可 `.then()` 叠加）与 `arrow(...)` 原版箭。
  - `UtilitySelector` 新增原生防连放 `.withRepeatPenalty(strength, ticks)` 与 `Choice.key(...)`，默认力度 `0.5`、窗口 `100` 刻，脚本无需手写防重。
  - 新增 `LivingEntityMixin` / `MobMixin` / `VanillaHooks` 与 `MobExec` / `PlayerExec`（原版 `Mob` 与玩家共用 `Executor`）；注意原版重写 `doHurtTarget` 且不调 `super` 的生物（如铁傀儡/监守者）需在受击方 `hurt` 钩子兜底。
  - 已将 `LightGod`、`CreationGod`、`DarkGod`、`DarkBatMinion`、`DarkPhantomMinion` 全面适配新版 `CustomProj` + `Motion` + `UtilitySelector.withRepeatPenalty`，并丰富了弹道（零雪球、追踪/波浪/弹跳/穿透）与防连放表现。
- **给 Claude 的核心 Bug 反馈（头顶血条未每帧紧贴实体）**：
  1. `ViewProjector.capture`（`ControlModeClientEvents.java:88`）未采集 `event.getModelViewMatrix()`，导致走路视角晃动（View Bobbing）、受击歪头和震屏时，`ViewProjector.toScreen` 算出的血条坐标不跟着实体动；建议 `capture` 存下 `modelViewMatrix` 并在 `toScreen` 直接 `mul(modelView).mul(projection)`。
  2. `HudDraw.bar` / `segment` 使用了 `Math.round(x/y)` 整数取整，在 3x/4x GUI 缩放下会出现 3–4px 跳动，建议改用 `g.pose().translate(x, y, 0)` 亚像素绘制。
  3. `ClientScripts.onRenderGui` 传入 `getGameTimeDeltaPartialTick(false)`，建议与世界渲染插值保持一致避免顿帧错拍（或考虑将头顶血条/气泡迁入 `renderWorld` 用 3D billboard 画，顺带解决穿墙遮挡）。
- 新增玩家技能脚本 `creation-expansion/run/client/gdynworld/server_scripts/player/LordCommanderSkills.java`（4 招统帅战技 + 残血自动不屈护盾：破空剑气、领主战吼·圣盾集结、闪跃瞬步·霸体残影斩、天罚裁决·集火标记，集成新版 `CustomProj`、`Behavior<ServerPlayer>` 读条、`Hud` 顿帧/视野/飘字/点名与 `server:vfx_*` 特效库）。
- **给 Claude 的玩家技能栏 UI 改进需求（用户提出）**：
  1. 技能槽位**不要放在屏幕正中间（快捷栏正上方）占视野**，改放到**屏幕侧边/角落**，参考主流动作/RPG 游戏的技能栏布局；
  2. 解除当前固定只能展示 4 个槽位的限制，支持**更多技能槽位**以及**切换技能页/模式**；
  3. 技能栏的排版与展示逻辑**不要写死在核心 Java 里**，完全放在**客户端脚本**里自由定制（核心 `ClientPlayerSkills` 只负责提供技能列表、冷却/进度数据和键位/切页绑定，不限定 4 格布局）；
  4. **键位去反人类化**：废弃与 `W A S D` 严重打架的默认 `Z X C V`（同时避开 `E`/`R`），改为更顺手的动作 RPG 方案（如 `Alt + 1~6` 直按 / `Alt + 滚轮` 选招 + `G` 施放 + `` ` `` 切技能页/模式）；
  5. **目标选取支持锥形软锁（Soft-Lock）**：玩家释放 `TargetType.UNIT` 技能时，不要强制要求准星像素级精准指在实体碰撞箱上，未直接命中时自动吸附准星视线 ±12°~15° 内最靠近准星的敌对目标（并可在客户端给软锁目标画一个轻提示框）；
  6. **事件通知式索敌警报（替代轮询）**：目前外置 `AggroWatcher` 只能每 8 刻轮询周围 `Mob.getTarget()`；建议在核心 `GdynNpc.setTarget` 与 `MobMixin.setTarget` 处做**通知式事件**（仅当 `newTarget != oldTarget && newTarget instanceof ServerPlayer` 时触发服务端全局钩子或直接发 `ScriptEvents` 频道），实现零轮询开销的被索敌通知；
  7. **【Bug】玩家读条技能在冷却就绪时连按可排队连放多次**：`internal/script/PlayerSkills.java`（L143–177、L264）中，返回 `Behavior<ServerPlayer>` 的玩家技能直到 `task.tick() == Status.SUCCESS` 才调用 `ScriptRuntime.commit(host, entry)` 进入冷却，且 `PlayerCasters.together` 以 `Command.Enqueue.APPEND` 入队。导致读条期间 `entry.skill.isReady()` 仍为 `true`，玩家在冷却转好瞬间连按技能键会把同一个技能连续追加多次进 `PlayerExec` 队列并依次连放；同时 `onTick` 每 10 刻才同步一次 `SkillsPayload`（commit 后未立即推送），客户端 HUD 也会有长达 0.5 秒的假就绪窗口。建议：(a) `PlayerSkills.cast` 检查该技能是否已在 `PlayerExec` 运行/排队中（在途时拒绝重复入队），或读条开始时置在途锁；(b) `ScriptRuntime.commit` 玩家技能后立即向该玩家推送一次 `SkillsPayload`；
  8. **提供统一的吸血专用函数（供战斗脚本与增益/减疗机制复用）**：建议在核心开放专门的吸血接口（如 `Combat.lifesteal(LivingEntity attacker, LivingEntity victim, float amount)` 或按实际伤害比例的重载），统一结算吸血回复量，并预留倍率属性（如 `gdynworld:lifesteal_multiplier`）或可拦截钩子（`@Before` / `@Around`），使装备、技能 Buff 或 Boss 机制可以直接实现「吸血翻倍」「重伤禁疗/减疗」「过量吸血转护盾」等通用效果，避免各脚本各自手写 `heal()` 无法联动。（注：第 6、7、8 项核心已分别由 `Targeting.onTargetChanged`、`Committing.inFlight`、`Lifesteal.of` 落地，外置脚本已完成全面适配。）
  9. **【架构方向】`ItemScript` 类式挂载与轻量函数池并行**：在保留 `ScriptItem.define(...).onHit(...)` 这种轻量“往函数池放函数”写法的同时，补充可复用的 `ItemScript`（既可挂到 `ScriptItem` / 原版 `Item` 类型，也可挂到单个 `ItemStack` 实例组件上），并可推广到方块/生物的轻量函数直挂——让「函数池直挂（快速定义、临时修改、适配未来多语言）」与「`XxxScript` 类式挂载（有状态、可热拔插、`@Param`）」共用同一底层钩子链并行共存。
  10. **【本轮代码审查小修建议】**：(a) `Committing.java`（L19–62）建议将 `release()` 挂到 `Branch` 终态清理回调并在 `tick/stop` 加 `try/finally`，避免排队未启动即被撤或抛异常时 `inFlight` 永久泄漏锁死技能；玩家技能 `commit/release` 后补一次 `PlayerSkills.sync(player)`；(b) `Lifesteal.Heal` 建议补 `source/tags` 字段方便区分普攻/法术吸血，并将满血溢出判定 `getHealth() >= getMaxHealth()` 改为 `>= getMaxHealth() - 0.01F` 规避浮点误差；(c) `TargetChanges` 建议同时覆盖 `TargetIndex.lock` 软锁变更；(d) `Consider.scale` 建议用轻量 `Factor(why, factor)` 延迟格式化替代热路径 `String.format`；(e) `EffectScript` 建议补充 `boolean curable() { return true; }`（覆写 `fillEffectCures`）以支持不可被牛奶解除的特殊 Boss 诅咒。
  11. **【统一要求】自定义效果施加一律走原版 `addEffect`（由效果驱动脚本，而非先开脚本再挂效果）**：取消“通过 `Mounts.enableFor` 先开启脚本再顺带给效果”的反向用法，统一改为**全部经由原版 `entity.addEffect(new MobEffectInstance(...))`（含 `/effect give`、药水瓶、药箭、效果云）施加**；脚本侧只需提供按 ID 取对应原版 `Holder<MobEffect>` 的入口（如 `EffectScript.of("server:combat/Bleed")`），之后直接调原版 `addEffect`，由 `LivingEntityMixin` 在效果生效时自动开启对应脚本、移除/到期/喝牛奶时自动关闭脚本，彻底统一成单向原版管道。
  12. **【新接口需求】受控目录文件导入 API（服务游戏内 AI 创作 + 远程 OP 上传）**：在核心提供一个轻量导入入口，允许外部调用方或带 OP 权限的远程客户端向**指定白名单目录**（仅限 `gdynworld/server_scripts/`、`gdynworld/client_scripts/`、`gdynworld/shaders/`、`gdynworld/assets/`、`gdynworld/server_scripts/lang/`，严格校验禁止 `..` 路径穿越与越界写入）原子导入/更新/删除文件；支持先试编校验、失败自动回滚并返回精确诊断报错、通过后自动触发热重载与资源同步。这样同时满足“远程 OP 在线给服务端加新脚本/素材”和“游戏内一句话让 AI 生成内容并自动导入修错”两个场景。
以上脚本与中英语言键均已通过 `scripts.iml` 完整类路径的 `javac` 编译及 JSON 校验，待游戏内验收。

**Gemini 建议 · 核心性能与工程体验优化（供 Claude / 创造附属参考）。**
- **客户端 `ShaderFx` 渲染热路径（给 Claude，核心）**：`internal/client/fx/ShaderFx.java` 的 `onRenderLevel` 每帧为活跃特效新建 `ArrayList`、`Integer[]`、`double[]`、`HashSet` 并装箱排序，且每个实例每帧查 3 次 `safeGetUniform(...)`；建议复用帧内缓冲、按 `ShaderInstance` 缓存 `Time`/`Progress`/`Params` Uniform 句柄，并按 `frameTimeNs` 合并 `onRenderLevel` 与 `renderScreen` 对 `now()` 的重复过期清理。另：`renderScreen`（约 L527）缺少 `RenderMode.shaderPack() && NEEDS_SCENE.contains(i.shader)` 光影跳过保护，建议与 `onRenderLevel`（L408）保持一致，避免光影模式下全屏扭曲采样异常帧缓冲。
- **服务端 `UpdateScheduler` 调度热路径（给 Claude，核心）**：`internal/script/UpdateScheduler.java`（L78–L115）每刻遍历全部带 `@Update` 的宿主时，在判断 `dueAt` 到点之前就先拼接 `System.identityHashCode(a) + "/" + def.id()` 字符串并查 `BROKEN`。建议把 `due`/`dueAt` 判断提到字符串拼接之前（或改用轻量结构键/时间轮按周期分桶），减少大军团场景每刻的短命字符串 GC；同时在 NPC 离屋或死亡时主动清理 `RESIDENT_SCRIPTS`（L34）中的旧住户脚本实例。
- **`creation-expansion` 工程与脚本工作流（给创造附属 / 协调）**：在 `creation-expansion/build.gradle` 增加一键编译 `run/client/gdynworld/server_scripts/**/*.java` 的 Gradle 任务，便于离线秒级校验外置脚本；在 `creation-expansion/` 下补充 `.gitignore` 白名单（目前根 `.gitignore` 的 `run/` 会忽略 `creation-expansion/run/` 下的脚本和着色器）；根目录构建日志 `run-build*.log` 建议统一归档到 `logs/`。
- **创造附属与 Photon FX 桥接（给创造附属）**：创造已引入 Photon 2.2.9，建议后续开放一个轻量的脚本播放入口（如按 ID 在坐标/实体上触发 Photon FX），让 Boss 技能能将核心原生 GLSL（屏幕折射、动态模型材质、实体光束）与 Photon 可视化粒子/Mesh 特效组合使用。

**Codex 已完成 · 移除本体仓储箱。** 用户授权清理这一内容的注册。内置仓库的 6 个仓储箱和基础能源站的 1 个仓储箱都换成了原版箱子。已清理 `gdynworld:storage_crate` 的方块、方块实体、物品、创造栏条目和相关资源。解压检查的 10 份结构文件均未引用该 ID。核心和脚本编译通过，旧存档未迁移，新建筑存取待游戏内验证。

**给 Claude · 退役旧技能自动施放。** 删除 `ScriptRuntime.autoCast` 的周期调用和实现，连同仅被该入口使用的登记与清理逻辑一起删掉。删除 `Skill.utility(O)`、`Skill.autoTarget(O)` 和 `@Effect.auto()`，同步更新两份脚本说明。后续的自动选择写在明确的行为树节点里，见[删除范围和验收](docs/CLAUDE-HANDOFF.md#退役旧技能自动施放)。

**给 Claude · 补齐行为树快照的执行入口。** 创造附属已用 `TreeView.of(npc)` 展示多层子节点。实际命令经过 `Groups.Joining` 时，成员子树保存在 `inner`，当前没有通过 `children()` 暴露，移动、攻击等组命令只显示到加入分组。请通过只读遍历继续公开已创建的成员节点，以及 `CastTask` 的走位／技能节点、`UtilitySelector` 的活动节点、`MoveTree.Drive` 的步骤选择器。没有实例时报告未展开。访问时只读现有实例，避免调用成员工厂或推进树。验收用普通右键移动、攻击切换追击以及主动技能从走位切到动作。

**给 Claude · 本体窥视镜退役。** 创造附属已注册 `lordera_creation:npc_spyglass`，负责状态观察与创造自有的 LDLib2 开发台入口。本体 `gdynworld:npc_spyglass` 牵涉 `GdynItems`、`GdynCreativeTabs`、`NpcPeek`、控制模式的交互拦截及现有物品 ID，暂保留。之后由核心负责人处理旧入口退役和存档中的旧物品。创造复用现有的 NPC 数值行渲染 `NpcStatDraw.rows`；核心后续如重构它，请提供等价的客户端只读状态入口或共享绘制接口。

**给 Claude · 命名牌右键直接改 NPC 名字。** 复用 `GdynNpc.mobInteract` 的手持物交互入口。拿普通命名牌右键有改名权限的 NPC 时，打开名字输入框并带入它的当前自定义名，可以直接输入后确认。已经命名的命名牌沿用原版直接应用名称的交互。服务端确认时复核 NPC、距离、权限和当前手里的命名牌，再调用原版自定义名称流程。生存模式成功时消耗一张，取消或校验失败保留物品。验收时检查改名立即同步到头顶、选择面板和存档，以及主副手和权限限制。

**给 Claude · 脚本动态切换 NPC 模型。** 现有 `NpcRenderer` 固定使用 `NpcModel/PlayerModel`，`ModelFx` 可换材质、做顶点效果。请先做一个最小模型切换接口，让脚本给已有 NPC 设可同步的模型 ID，客户端能按 ID 切换预注册的模型、材质和动画，恢复默认时回到人形。同一 NPC 的 UUID、阵营、任务和生命继续沿用，跟踪加入及模型切回可正确同步。鲜血之神第二招作为验收场景，主动支付最大生命值的 25% 召出十只吸血蝙蝠，它们吸到的血飞回施法者并治疗。蝙蝠另需支持飞行及匹配外观的碰撞尺寸，请区分服务端参数和客户端模型。

**给 Claude · 补充 NPC 外观接口。** 模型、皮肤和披风均应允许脚本在游戏运行期间按 NPC 单独设置、换掉或恢复默认，并即时同步给已跟踪和随后开始跟踪的客户端。目标是能按稳定 ID 选用任一原版实体的模型及相关模型层。对需要读取特定原版实体状态的模型，设计只读渲染上下文或对应适配器，以复用模型动画。皮肤、披风按独立层渲染，切换模型时由模型适配器声明它能呈现哪些层。鲜血之神的蝙蝠和同一人形 NPC 运行中更换皮肤、披风是验收用例。

外观资源也应支持运行时新增。原版资源直接按 ID 引用，新加的自定义贴图和模型资源由客户端按资源 ID 与版本缓存，缺失当前版本时再补取，避免为每个 NPC 重发资源。

**给 Claude · 为飞行生物保留扩展位置。** 模型、移动能力和行为脚本分别考虑。当前鲜血仆从用人形模型和现有地面导航，血量转移与回收逻辑可供以后替换移动方式使用。请先评估如何接入三维移动、寻路、碰撞尺寸和飞行姿态，具体规则等用户补充后再定。

**给 Claude · 世界规则的前置回调统一走 `@Before`。** 请求评估把 `RuleScript` 里执行前改参数或否决操作的入口接入现有注解钩子，优先试 `prepareCommand` 和 `onPath`。现状是原版 NPC 回调已经把规则、维度和 NPC 挂载装进同一条钩子链，这两个世界规则入口仍由 `ScriptRuntime` 逐个调用虚方法。统一后由稳定的回调 ID 和明确的参数签名定位，规则脚本在 `@Before` 里改 `Args` 或提前返回。保留规则 → 维度 → NPC 的作用域顺序及原入口适用范围，编译或挂载时绑定命中的方法，空回调走直接路径。需要读取执行结果或包装原逻辑的场景继续用 `@After`、`@Around`。生命周期、死亡存档的投票和建造资格的汇总先核对语义再决定迁移。验收场景用 Shift 入队修饰及移动寻路修饰，复核多规则叠加和无人订阅。

**给 Claude · 自主战斗统一走寻敌策略。** 外置规则 `NpcOnlyTargeting` 已通过 `Targeting.Policy` 限制空闲、攻击移动和自主追击的目标。内置 `BasicBattle.Battle.decide` 直接用 `Fight.isEnemy` 枚举候选，`Reflexes` 也会在 `Targeting.keep` 校验前给受击者提交反击任务。请让这两条自主入口在派单前使用当前策略的候选规则，反击保持按受击事件触发。手动明确指定目标沿用既有规则。验收时让敌对 NPC 与原版敌怪同时靠近，检查区块集火和反击都不会把 NPC 引向敌怪。

**给 Claude · 替换模型材质时保留装备。** 炫动者的常驻虹彩和施法效果使用 `ModelFx.Mode.REPLACE`，但 `NpcRenderer.LodLayer` 会因此跳过整套装备层。请把「替换皮肤」和「隐藏装备」拆开，让炫动者在近、中档照常显示实际穿戴的盔甲和手持物品，死亡溶解仍可主动隐藏装备，远档沿用 LOD。验收时检查常驻、施法和死亡三个阶段。

炫彩之神也是验收对象。它通过 `REPLACE` 移动史蒂夫模型顶点，正面保留五官和虹彩。需要保持装备可见，同时避免开启原本的未变形皮肤。

**Codex 已修 · 残血撤退。** 用户授权移除 `BasicBattle` 的残血撤退及其五秒派活屏蔽。战斗附属尚未独立建模块，规则源码放在 `run/gdynworld/server_scripts/combat/LowHealthRetreat.java`，当前可在规则脚本管理中单独启用，后续随「领主纪元-战斗」打包。受伤后按下一刻的落地状态、附近敌人、脚下踏面和可达路径决定是否提交撤退。撤退失败可照常重新接自动战斗指令。待游戏内复核落地残血、背靠墙和坡边。

**Codex 已修 · 终段寻路和隔障碍对峙。** 用户授权修改 `Moves.GoTo` 和 `Moves.approach`。直走前校验高差与碰撞，上台阶的高度变化计入进度；近距离目标被地形挡住视线时，可在目标两侧找有净空、视线和完整路径的踏面。待游戏内复核一格台阶、半砖、楼梯与一格障碍两侧的近战。

**本轮交接**。Codex 已将运行目录、主模组脚本资源和水晶测试模组资源中的 50 份 Java 脚本按原路径移到 `test/script-staging/`。此目录不参与当前脚本编译或游戏加载，原有脚本玩法在迁回前会暂时缺失。Claude 可直接按 P0 改核心。接口确定后由 Codex 从暂存目录迁移需要的脚本。内核中的 `Basics` 和 `Builder` 由 Claude 按核心计划处理。

优先级按对当前玩法的影响和架构依赖划分。P0 是后续功能的共同前置，按表内依赖推进。P1 是应尽快交付的修复和基础能力，独立修复可并行。P2 是依赖基础接口的扩展。P3 是待评估方案。P0 至 P2 记录待办，实施时先核对仓库已有部分。难度是实现工作量的相对估计，架构影响按涉及的模块和接口范围判断。同一档先做能解锁后续工作的项，条件相近时先做较容易验证的项。代码接口名称是设计用名，具体签名由负责人确定。

#### P0 · 核心架构

**Codex 交接 · 技能可用性。** 已移除 `Skill.usable(owner)`。单个拥有者的规则迁到 `SelectionSpec.root().ownerCheck(...)`。按钮预览、提交、需要消耗的施法复核和自动施放共用此规则。方法式技能原有的 `when` 声明在建树时转为根节点条件。按目标填写参数的子节点仍随玩家提交运行。计时之外的冷却规则接口待实现。

**给 Claude · NPC 单实例启停与限时挂载。** 请提供脚本内调用的启用、关闭和限时启用入口。按挂载实例 ID 仅增删该实例的方法绑定，只更新命中的回调链和索引。保留同一 NPC 的脚本宿主、其他脚本对象、冷却及进行中的任务。启用只调用该实例的开启回调，关闭只调用该实例的关闭回调；同类多开实例互不影响。

闪电麻痹作为验收场景：命中后启用 `LightningParalysis`，使该实例的 `travel`、`move` 回调生效。按脚本设定的持续时间自动按实例 ID 解绑，当前玩法值为 15 游戏刻。再次命中刷新同一实例的截止刻，较早的到期事件不得提前解绑。用新入口替换脚本当前的 `rebuildHost`，确认全程没有重新编译或重建目标 NPC 的宿主。

| 请求 | 难度 | 架构影响 | 依赖与分工 |
|---|---|---|---|
| 技能独立声明冷却规则。默认计时，可选择击杀或自定义进度事件；提供独立的规则函数和事件推进回调。冷却门槛采用技能属性，按钮和服务端共用进度。详见下文「冷却规则接口」。 | 中 | 中 | Claude 实现核心与进度同步，Codex 验证计时、击杀和自定义规则脚本。 |
| 脚本加载和挂载。把可替换玩法迁到内外置脚本，支持世界脚本、默认开关及持久的挂载实例 ID。默认单开，显式允许时才多开。多开实例以持久 ID 区分技能与命令。脚本类型共享代码和元数据，各实例独立存参数、技能冷却和指定状态。热重载缓存成功的编译产物，按源码依赖和注入关系只重编变更及受影响的脚本。已知插入点在生成目标方法时就接好。脚本挂载、启停和卸载只更新对应绑定，无需编译；仅修改注入方法体时重新编译该脚本并重绑，插入点或生成顺序变化时再重编目标。语言文件独立刷新。装卸时仅增删相关绑定，重载失败继续使用上一份有效版本。 | 高 | 高 | Claude 负责核心。Codex 验证独立脚本变更、改方法体与新增插入点的编译范围。 |
| 脚本修改优先级。内置默认、附属内置和外置脚本可通过稳定脚本 ID 定位纳入编译管理的目标方法。统一用编译期改写，`@Replace` 是其中一项操作。同一位置有多个补丁时，外置高于内置；同来源比较注解优先级，同分沿用稳定挂载顺序。核心默认移动等基础脚本使用最低的内置优先级，附属脚本可声明更高值。 | 高 | 高 | 依赖脚本加载与编译期改写。Claude 做顺序解析，Codex 用移动与建筑交互验证。 |
| 多参与者任务。新任务默认采用多 NPC 模型，单 NPC 技能也可用同一模型执行。一次框选提交的全部 NPC 默认作为同一批发动者参与任务。技能的 `cast` 可显式选择一人、分配不同任务或分组加入不同的共享任务。任务容量与参与资格继续在加入时校验。内核分别提供显式查询、创建和按任务 ID 加入的入口。移除按任务键隐式查找或创建的派发规则。攻击、施工、搬运等是否复用同目标的任务由调用方决定，技能由 `cast` 决定，自动调度由调度规则显式决定。加入入口原子检查任务仍有效、发动者资格、容量和重复加入。任务按稳定 ID 保存共享状态，可协调施工格位和搬运数量；每个 NPC 独立推进自己的行为树、路径与执行进度。单个参与者退出只清理自身分配，整个任务按共享目标和生命周期结束。 | 高 | 高 | Claude 定如何选择与加入已有任务，以及整批发动者传入 `cast` 的接口。验证一次框选十人作为一批、多批 NPC 加入同目标，以及部分退出后其余参与者继续。 |
| NPC 身体资源与任务并发。统一任务管理器可按命令和技能声明排队，或直接将任务加入 NPC 的活跃执行项。仅主任务结束时推进原队列。内置资源为手与腿，扩展可用命名空间 ID 注册 NPC 自身的动作资源。加载时将 ID 解析为运行时位索引，常规占用判断走位掩码。动作节点自带声明，组树时直接复用。内核按 NPC 和动作执行实例记录占用，所需资源全部取得才调用动作的 `start()`，结束、失败、取消和异常时统一清理。共享任务的全局逻辑由任务管理器只推进一次。地图上的法阵等共享设施按实例 ID 走预约。边走边射需拆开射击动作的导航控制与公共朝向写入；客户端按骨骼混合实际动作。 | 高 | 高 | Claude 定节点接口、资源注册、冲突仲裁与唤醒机制。Codex 写并发示例。 |
| 统一技能。NPC、建筑、世界脚本共用 `@Effect`，选择确认后，服务端将经选择树根节点筛选及权限复核后的发动者与被选参数一次交给技能的 `cast`。移除 `CastMode` 及其注解、配置和同步字段。默认 `cast` 为整批发动者创建一个共享任务。覆写 `cast` 决定派一人还是多人、如何分组、是否查找并加入已有任务，或为不同发动者创建不同任务。任务管理器向实际加入的 NPC 分发行为树。原瞬发技能使用零身体资源的并发任务，可以一次结算，也可持续驻留活动任务中并按行为树计时、产生效果，直到完成条件满足或被取消，例如基础法阵。持续时间和身体资源占用独立，权限、消耗和冷却仍统一处理。世界技能按适用发动者和阵营查询。迁移后移除 `@Interaction` 和独立执行入口。技能判断、失败原因、执行和消耗可通过编译期改写调整。 | 高 | 高 | 依赖脚本挂载、多人任务和并发执行。Claude 负责核心，Codex 迁移内容。 |
| 参数选择树。每棵树只有一个根节点，目标等被选参数从子节点开始。框选得到的完整 NPC 名单先交给根节点。默认根节点按当前技能滤掉没有该技能的 NPC。技能可替换根节点，例如要求至少一人拥有该技能，再保留其余已选且有权参与的 NPC；三人中一人会技能时，可将三人一起传给 `cast`。客户端可以发送含有无技能 NPC 的完整选区。服务端按最新状态执行根节点并独立复核权限；技能定义须独立于候选名单解析。默认根节点筛完为空时，`cast` 收到空的发动者列表并直接返回，不创建任务、不扣费、不触发冷却。自定义根节点声明的条件不成立时可以拒绝该请求。子节点可分支、把同组参数并排展示、混选和循环。按可触发、选择结束、解析、选择四步处理，结束状态支持继续、结束、现在可确认也可继续。节点表述类型、数量、命中优先级和规则；例如只允许方块时可穿过 NPC 命中方块，两者皆可选时优先 NPC。显式目标注解优先，默认 NONE 让位于自定义树。移除旧 `checkTarget`。确认时携带同一批发动者与独立的被选参数，一次提交给 `cast`。类式技能可调用 `super.cast` 复用整批创建同一个任务的默认行为。 | 高 | 高 | 依赖统一技能及任务入口。Claude 定协议，权威规则与提交校验归服务端。 |
| 多步选择与客户端入口。交互技能用 `@Effect(interact = true)` 声明。服务端同步技能标记、参数和可用状态，客户端根据选区及交互对象生成菜单。按钮和快捷键共用选择入口并预填参数。普通树逐步校验，无需重跑已通过的纯选择规则。可能中途失效的树用显式标记开启重查，默认关闭。相关状态改变后重验受影响的已选节点及其依赖，保留仍有效的选择。提交时所有树都做最低限度的权威校验，例如权限与目标仍存在。选择会话以 ID 和步序识别过期结果。 | 高 | 高 | Claude 定动态重查标记与失效策略。 |
| 命令参数与任务 Hook。提交时带发令来源、一次性修饰参数和入队方式。`REPLACE`、`APPEND`、`FRONT` 共用服务端入队入口，Shift 追加可由世界脚本定义。任务准备和入队通过统一 Hook 系统按命令类型、参数等条件索引。行为树构建后可按稳定节点 ID 插入或包装节点，选择树也可扩展节点判定。 | 高 | 高 | 依赖挂载、多人任务和选择树。Claude 做通用入口，Codex 验证脚本绑定、寻路修饰与烟雾遮挡。 |
| 行为树供需分析。提供携带只读元数据的供需节点，可直接表达 `needs` 和 `provides`，字段包含方向、类型化资源、数量、重要度及履约渠道。行为树负责执行。独立供需分析器读取节点声明及当前任务分支，结合实际库存和执行结果发布需求与供给状态。分支、库存或执行状态变化时更新，预计产出在实际可交付后转成供给。 | 高 | 高 | Claude 定节点元数据和分析接口，Codex 用铁匠铺的多配方分支验证。 |
| 状态与自动调度。NPC、建筑、世界脚本或供需分析器均可发布统一的供需状态。调度器按资源索引读取状态，区分实际缺口、已预约或在途量和待派量，使用共享任务入口派单。预约主要服务自动规划，玩家命令可优先，终止或失效时释放。上门服务由供给方筛资格、到场复核，失败后按结果退避或重配；预约单位与实际恢复量分别计。 | 高 | 高 | 依赖任务管理和统一状态接口。Claude 做通用机制，Codex 在战斗世界脚本迁移饥饿和食物需求。 |
| NPC 数据与 SoA。以 UUID 和稳定字段 ID 跨场上、入住及存档定位数据。坐标按维度列存，实体位置提交后同步。原版 Attribute 按属性存同一 `AttributeInstance` 的引用，由原版结算；行未建立时走原版。室内生命值及自定义数值按列存，效果按到期刻处理，明确药效、上限与装备修饰在出入屋时的交接。世界脚本可注册数据列、订阅变化。战斗附属用当前饱食度数值列和自定义上限／消耗倍率 Attribute。 | 高 | 高 | Claude 负责身份与数据接入。Codex 定战斗附属属性。 |
| NPC 死亡与复活。本体在确认死亡后、清理记录前提供脚本保留决策，沿用原版死亡和任务清理。保留记录含原 UUID、死亡维度和精确坐标；从记录复活时防止同 UUID 的重复实体。 | 中 | 高 | 依赖 NPC 数据生命周期。Claude 负责通用机制。 |
| 统一 Hook 与脚本编译期改写。外部统一通过静态 `Hooks` 调用。原版 NPC 回调保留 `@NPCHook` 和 `orig` 环绕语义，经同一套静态入口派发，未绑定时直接执行原版实现。由脚本编译器管理的源码支持 `@Before`、`@After`、`@Replace`、`@Around`、`@Remove` 改写整个方法或内部可定位的语句和表达式，首批支持按目标方法签名定位调用点。插入步骤可声明稳定 ID，供其他脚本继续在该步骤前后或周围插入。编译前解析所有锚点和嵌套关系，校验签名、作用域和循环引用，按脚本优先级生成临时源码，按各操作语义保留原参数求值顺序，避免重复求值。每个被改写的方法编译后保留一个 Java 方法入口，外部 Hook 直接绑定该入口。运行时通过普通方法调用执行，生成的插入点读取当前宿主的预绑定方法，有绑定才调用。不保留 Function Pipeline 结构。锚点失效、歧义或编译失败时返回诊断并保留上一版。允许脚本声明新 Hook，嵌套 `NpcScript` 随外层挂载及卸载。 | 高 | 高 | Claude 定源码改写与热重载机制，Codex 用移动参数和嵌套插入编写验证示例。 |

**Claude 核心交接 · 双向索引**。对两个方向都频繁查询的关系，按稳定 ID 维护双向索引，并复用已有成员表和挂载表。

- **任务与 NPC。** 任务 ID 查参与者，NPC UUID 查它参加的任务。用于按 NPC 查任务、取消以及卸载后的成员清理。加入、退出和任务结束通过同一入口更新两边。被选目标的通用反查见上方[任务目标双向索引](#任务目标双向索引)。
- **技能与发动者。** 发动者 ID 查可用技能，技能 ID 查当前拥有者。默认选择树根节点用当前选区和技能索引求交集，保留框选顺序。自定义根节点仍可读取完整选区。多开、装卸和热重载时按实际挂载更新索引，移除一个实例后仍能查到其他有效实例提供的同一技能。
- **一致性与成本。** 一个关系由同一套入口增删，两边共用 ID 和记录。失效时清理反查项和空集合，失败时保留原来的关系。按变化增量维护，优先覆盖能消除频繁全表扫描的查询。验收覆盖重复加入、任务取消、脚本卸载和重载。

**并发任务的无死锁约束**。动作一次取得全部所需身体资源，申请失败时持有零项资源。切换阶段先释放上一阶段的占用，再申请新资源。子树沿用父节点已有授权，需要更多时必须先结束该占用再统一申请。持有者不得等待依赖同一资源的其他动作。等待挂起在调度器中，服务端 tick 继续推进。完成、失败、取消、异常或 NPC 卸载时清理占用和等待登记，并唤醒相关动作。验收覆盖手脚竞争、组合申请失败、取消和异常之后资源仍可获得。

**Claude 核心交接 · 身体资源与并发任务**

- **统一仲裁。** 当前 `tickConcurrent()` 边遍历边累计占用，早入列的等待项能抢到晚入列但已启动的任务的资源。先记录所有运行中的占用，再处理等待和抢占。主任务切换也必须先获授权，再调用 `start()`。
- **统一生命周期。** 启动到一半、执行或停止发生异常时也要清理共享任务成员、导航和资源。回调中提交或取消的命令在遍历安全点接收。暂停主任务时明确移交导航，恢复时让原动作恢复或重算路径。
- **动作节点声明。** 接通节点级资源申请后，普通行走和接近占腿，挖障碍或垫方块按实际动作申请手，施法接近和释放分别声明。组合节点与技能包装层沿用实际执行阶段的需求。验收覆盖行走加进食、步行切换到清路时的手部竞争，以及零资源持续任务的计时。
- **等待与唤醒。** 由 Claude 定任务优先级、等待取消和防饥饿规则。运行项按刻推进，等待项在资源释放、阶段变化或收到新命令时重试。验收覆盖持续占用、取消但仍有其他并发项、启动异常和回调内提交任务。

**Codex 已接入纯步行任务**。脚本调用 `Tasks.walkTo(Vec3)` 复用现有移动树，沿现有地形寻路，任务掩码只占腿。默认移动允许垫方块，清路移动也可挖掘，两者在节点级仲裁接通前仍保留手和腿的占用。

**Claude 交接 · 显式任务、整批技能与身体资源仲裁**。按本轮 P0 修订实现，`compileJava` 和 `compileGameScriptsJava` 通过，游戏内行为待验证。

- **显式任务。** `TaskManager` 只提供 `create`、`find` / `query` / `byId` 和 `join(taskId, npc)`，移除了按任务键隐式查找或创建的 `spec`、`shared`、`findOrCreate`。`join` 原子检查任务有效、资格、容量和重复加入。下令排队的人先登记为待加入，轮到时加入；被清出队列时撤销。任务与 NPC 双向索引（`tasksOf(uuid)`）由加入、退出、结束同一入口维护。移动和攻击命令复用同目标任务，攻击移动和巡逻每批新建；交互复用同一建筑的同一交互；调度的搬运和上门在 `Jobs.haul` / `Jobs.visit` 里按调度规则复用。
- **整批技能。** 移除 `CastMode`（枚举、注解字段、技能字段、同步字段）。服务端经 `SkillBatch` 调用：用技能到拥有者的索引从完整选区筛出会技能、有权、能放的人，再交给选择树根节点（已改为每个节点的 `check` / `apply`，见第四批），独立复核权限，然后调用一次 `Skill.cast(SkillTarget)`。Codex 将整批参与者迁入 `SkillTarget`。脚本用 `target.participants(GdynNpc.class)` 读取并派发，使用 `super.cast(target)` 复用默认整批建一个共享任务的行为；`Casters` 还提供分组、`findTask`、`newTask`、`join`。根节点筛完为空时 `cast` 直接返回，不建任务、不扣费、不进冷却。`SelectionSpec.root().anyHasSkill()` 表示只要有一人会技能，就保留全部有权参与者；不会技能的人借用领头者的技能执行，不扣费。原瞬发技能改为零资源并发任务。
- **身体资源。** 主任务与并发项统一为执行项。每刻先登记运行中的占用，阶段变化时先释放旧占用；等待项按优先级、等待加成（防饥饿，自主任务的加成不越过玩家命令档）和先后顺序一次取全资源。抢占条件是优先级更高，或同为玩家命令且更新。被抢占者暂停、交出导航，恢复时调用 `NpcTask.resumed`。主任务取得授权后才调用 `start()`。启动、执行、停止的异常统一清理，回调中提交或取消的并发项在安全点接收。节点级声明使用 `Node.body()`：`goTo` 和 `approach` 占腿，`goTo` 清路时加手，组合节点上报当前子节点，`Nodes.uses(mask, node)` 覆盖子树。`MoveTask` 不再固定占全身，`Tasks.walkTo` 由节点声明只占腿。
- **待办。** 入住的整批 Effect、交互技能的 `cast` 化随 P1 入住一起做，当前交互仍走 `InteractPayload`。客户端按钮的「能放 / 选中」计数暂按会技能的人计算。

**Claude 交接 · 全脚本化第一批（P1/P2）**。`build` 和 `compileGameScriptsJava` 通过，客户端启动后内置服务端脚本 3 个、客户端脚本 2 个均已加载，游戏内行为待验证。

- **基础命令。** 移动、攻击、巡逻、挖掘和快速建造改为内置脚本 `core:BasicCommands` 的 `@Effect(button = false)` 技能，客户端预填参数后提交。复用规则写在各技能的 `cast` 里，见脚本说明「基础命令也是技能」。删除 `DigOrderPayload`、`BuildOrderPayload` 和挖矿脉的双击操作。`DigOrder`、`BuildOrder` 改为继承 `Task`，经同一入口加入。
- **命令修饰。** 小键盘 0 为攻击移动、1 为清路、2 为游泳：短按作用于下一个命令，长按期间持续生效，可以组合，也可改键。
- **客户端脚本。** 内置脚本的静态内部类 `extends ClientScript` 只在客户端编译运行，服务端编译时自动去掉。开放了 `WorldDraw` 和 `ClientView`。挖掘红框改由 `BasicCommands.Client` 绘制，建筑虚影改由 `BuildingBasics.Client` 绘制。
- **职位。** 建筑脚本通过 `roles()` 返回 `Role` 列表并取并集。住户存档记录职位 ID。入住用 `@Effect(interact = true, perRole = true)`，菜单按职位分别列出。
- **其他。** 技能消耗新增物品和建筑库存两种来源（`@Cost(item / stock)`），先整组校验再统一扣除。新增服务端设置、逻辑 LOD（`Lod`、`@Update(lod)`、`int deltaTime`）、`Diplomacy` 外交积分（默认 -50，-30 及以下敌对，30 及以上同盟）、`Tasks.health` 和 TNT 威力（默认 3.0）。删除核心 AI 台词及模型设置，保留 `Gdyn.say(npc, Component)`。
- **修复。** 脚本编译结果原先按文件名回对脚本，内置脚本对不上，导致一个都没加载。现改为按编译单元回对。
- **待办。** P1 还剩：物资交付、占领染色、非整方块导航、装备耐久、物品使用接口、左栏滚轮、渲染 LOD、分段距离、蓝图热更新、OP 脚本文件管理、控制键标记的其余部分（A 选敌、Ctrl 右键拆除、清路三角标记）、住户命令与详情、自动技能评分。P2 还剩：参数编辑、状态资源、临时修饰、建筑升级、完整度 SoA、科技资格、建造分类、动画同步、详情组件、状态图标。多语言编译、自定义注册、地图结构和 AI 创作按用户要求暂缓。

**Claude 交接 · 全脚本化第二批（P1/P2）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内行为待验证。

- **输入。**
  - Shift 和多步模式排到队尾，优先级最高。插队首改为单按 F：只对下一个命令生效，可改键。
  - 入队规则、修饰槽和修饰的黄色数字显示都由 `BasicCommands.Client` 注册，核心不写死。修饰键按下立刻显示。
  - 按住 Q 再按 L，打开世界（规则）脚本的挂载编辑。
- **界面。**
  - 建筑交互名和职位名改走 `ScriptText`。
  - 控制模式左上角显示 FPS，可在设置里关。
  - 左栏改用实测内容高度算滚动。
  - 建筑完整度低于 50% 标红；非友方建筑写出实际阵营。
  - 缩小视角后，NPC 留阵营色圆点，建筑留阵营色三角。
- **寻路。** 详见脚本说明「寻路事件和命令修饰」。
  - 移动节点保存命令修饰快照，每次开始寻路发布 `PathRequest`，由规则脚本和维度脚本在 `onPath` 中修改。
  - 清路和游泳迁到内置规则脚本 `core:BasicPathRules`。攻击移动的移动分支继续携带其余修饰。
  - 增加 `NpcOpenDoorGoal`。规划和执行两阶段都会检查门所属建筑的权限。
- **动画。** 新增 `ClientAnimations`（客户端注册、默认姿势、按骨骼和优先级混合）和 `NpcAnimation.play/stop`（只同步 ID、起始刻、实例）。
  - 内置 `core:NpcAnimations` 注册 Codex 的 `BasicNpcAnimations`，并设置空闲和走路的默认姿势。
  - 进食、挖掘等动作等任务调用 `NpcAnimation.play` 后才会播放，Codex 可以接入。
- **玩法接口。**
  - `ItemUse` 与 `Tasks.useItem`：依次尝试适配器、原版实体接口，最后才用受控的 FakePlayer。
  - `Distance` 分段距离，默认索敌已接入。
  - 自动施放：`@Effect(auto, tags)` 配合 `Skill.utility` 和 `autoTarget`。
  - 装备磨损：盔甲、盾牌、近战、弓、工具都走原版磨损路径，倍率属性为 `gdynworld:wear_multiplier`。
  - 代运交到需求 NPC 手上，交付前按对方背包复核容量。
- **建筑与住户。**
  - `Blueprints.reload` 支持蓝图热更新，并标记相关建筑尽快复核完整度。
  - 容量缩小时不再赶出已有住户。
  - 进屋时暂存队列，出屋后恢复（只存在内存中）。
- **其他。**
  - 客户端脚本的 `@Param` 参数在 Esc 设置页修改，值存在本机。
  - OP 通过创造附属 `/lordera_creation sync` 管理外置脚本。
  - 渲染 LOD 分三档，带滞回，阈值在客户端设置中配置。
- **补充。** 建筑标签上方的阵营三角改为每帧跟随，正常视角和缩小视角都显示；没加入阵营的玩家的建筑用灰色。住户离屋改为可改写的脚本技能 `core:BuildingBasics.Leave`，单人离屋、O 键和「全部出来」都调用它；`BuildingActionPayload` 删掉了 EVICT 和 EVICT_ALL。
- **待办。**
  - P1：
    - 占领与染色、非整方块导航。
    - 住户：换位、选区保持和详情。
    - 帧耗时采样、清路挖脚下一格。
  - P2：参数编辑、状态资源、临时修饰、建筑升级、完整度 SoA、科技资格、建造分类、客户端按钮和界面替换、详情组件、状态图标。

**Claude 交接 · 全脚本化第三批（P1/P2）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内行为待验证。

- **动画全脚本化。** 模型层只留中立姿势。原版摆臂、攻击挥手是内置 `core:NpcAnimations` 注册的程序动画 `npc/vanilla_motion`，作为最低优先级的底层；持械待命是 `npc/guard_hold`。按状态选默认姿势，层从低到高套用。近战命中先 `swing`，攻击节点占手。
- **渲染 LOD。** 盔甲和手持物品画到最远档，中档边界默认改为 48。已有的 `config/gdynworld-client.toml` 仍保存旧值 32，需要手改或删掉后重新生成。
- **建筑。**
  - `Ownership.transfer` 集中处理归属变更：请出住户、取消工地、只换色可换色方块、刷新领地并同步。何时触发占领由战斗脚本决定。
  - 升级用 `BuildingScript.upgrades` / `upgradeShape` 和 `Upgrades.start`：纯玩法升级立刻生效，结构升级只把差量做成工地。修复按已完成的升级合成结构。
  - 完整度格位得分由 `BuildingScript.matches` 决定。建筑类型有用途分类，建造界面可筛选。`RuleScript.buildable` / `unlocked` 控制建造资格，提交时复核。
- **导航。** `Footing` 按实际碰撞面复核落点。移动、编队格位和鼠标落点用同一规则。
- **NPC。** `Modifiers` 提供临时属性、临时阵营、临时不听令。进出屋时按 UUID 保持选中。
- **界面与客户端脚本。**
  - `Alerts` 位置告警，视野边缘画箭头，重复的合并计数。
  - 区块视图改用实际阵营色，公共边只画一次，交界处渐变。
  - `NpcBadges` / `Badges` 在阵营标记上方画短时事件、下方画持续状态。内置的有拾取闪烁和残血红心。
  - `ClientUi` 提供按钮条、按 ID 替换界面（`settings`、`script_editor`、`choices`）和技能按钮动效。
  - `Choices` 是选项界面和只读物品视图，回调在服务端执行。`Selection` 用来设置或追加选区。
  - 参数面板可以把字段固定到左栏，点标题可在「已固定」和「全部」之间切换。
- **性能采样。** profiler 分段：`lordera:building_tags`、`lordera:unit_tags`、`lordera:tasks`、`lordera:dispatch`、`lordera:script_updates`，以及每个客户端脚本各一段。
- **待办。**
  - P1：住户换位、清路时挖脚下一格。内置建筑预留阵营色材料属于蓝图内容，由 Codex 做。
  - P2：
    - 状态资源与履约扩展（人手、人口、储物、电力、服务）。
    - 显式注册可选的非 NPC 实体。
    - 参数编辑里的复杂值选择树。
  - 多语言编译、自定义注册、地图结构、AI 创作按用户要求暂缓。

**Claude 交接 · 第四批（选择树节点逻辑、直接调用、并行）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。选择树每个节点在服务端有 `check`（返回 `Usable`）和 `apply`（可改参数），根节点默认放行有人能放的请求并剔掉放不了的人，`Skill.actors` 已删除。`Effects.task` / `Effects.cast` 供调度器、任务和世界脚本直接调用效果，不走选择树和权限。新增 `Nodes.parallel(ALL|ANY, ...)`。待做：生产写成效果加行为树（宿主通用化）、行为树静态供需分析。

**Claude 交接 · 第五批（函数池、注解生成选择树、修改点、审查修复）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **改写点改成函数池。** 每个改写点（调用点、命名步骤、整个方法、行为树节点）在改写时拿编号（`Patches.slot`），编号直接写进生成的代码。宿主在挂载、启停、卸载、重载时按编号预绑定有序链（`ScriptHost.bindSites`），每环绑自己的脚本实例，多开就是多环。脚本对象直接记着宿主（`ScriptBase.engineHost`），运行时按编号取链，空链走原逻辑，不再按字符串查表、不查脚本开没开。没人声明要改的点照旧不改写。
- **注解生成选择树。** `Skill.tree()` = `selection()` 加注解生成的部分：`use` 进根节点（`SelectionSpec.use`），`target` + `where` 在树为空时生成隐式目标节点（客户端照常单目标瞄准，服务端按节点复核）。内核读 `SkillEntry.spec`，不再直接读 `use` / `where`。方法形式的交互仍读注解的 `when` / `use`，等交互并入技能时一起改。
- **删除 `perRole`。** 新增通用选项节点 `Select.option(id).from(owner -> 选项)`，交互菜单按它展开，执行前服务端按最新选项复核。内置入住改为类形式 `BuildingBasics.Enter`，交互 ID 从 `BuildingBasics.enter` 改为 `BuildingBasics.Enter`。方法形式的交互只接受 `(GdynNpc, BuildingInstance)`。
- **推荐的修改点。** `HookPoints.declare(id, 说明键)` 登记修改钩子，核心登记了 `lordera:combat/utility` 和 `lordera:move/path`。机制仍是 `Nodes.id` 和 `Step.mark`。
- **审查修复。** 顺序节点换步时先让仲裁按下一步的部位申请，拿到后下一刻才 `start()`。导航挖障碍、垫方块要等移动节点拿到手才动手（`NpcNavigation.allowHands`）。升级复核遇到未加载格位延后，形状回调出错保留待处理并记日志，开始时返回 `fail.gdynworld.upgrade_shape`。并行节点检测子节点部位重叠，判失败。寻路事件在每次重算路径时按间隔重发，基础走法取开始时的值，不叠加上次的修改。
- **待办。** 生产用效用 AI 写成效果加行为树（宿主通用化）、行为树静态供需分析、NPC 近距离模型空心、建筑阵营三角缩小、交互并入技能。

**Claude 交接 · 第六批（增量编译、交互解耦、生产、工具栏）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **增量编译。** 目标只在需要还没生成过的改写点时重编；已经生成过的点复用函数池，改写方增删、改方法体都不重编目标。内置脚本因此默认不重编。
- **交互解耦。** 方法形式的交互也包成技能对象（`ScriptHost.MethodInteraction`），内核只读 `usable` 和 `tree()`。右键建筑的默认动作改为脚本交互菜单的第一项（顺序由 `isDefault` / `order` 定），删除了核心的入住捷径 `BuildingActionPayload.ENTER`，用不了时右键说原因。
- **生产。** `Recipe` 声明原料、产物、时长、职位和评分；`Production` 是建筑宿主的效用 AI 树（选配方 → 备料并声明需求 → 计时并声明预计产出 → 交付）；`ProductionSkill` 把它挂成被动效果。修改点 `lordera:production`。静态查询 `Production.producers(level, res)`。调度暂未用它反查生产方。
- **客户端。** 本机外置客户端脚本放在 `gdynworld/client_scripts/`。工具栏按钮由客户端脚本登记（`ClientUi.toolbar`，左右两边、顺序、内置像素图标或物品），引擎只登记界面动作；内置按钮在 `BasicCommands.Client`。
- **待办。** U、I 子界面和右侧说明书脚本化（服务端按视图 ID 提供数据、客户端脚本排版）待确认设计；Codex 可按 `ProductionSkill` 迁回铁匠铺、提炼厂等生产建筑。

**Claude 交接 · 第七批（界面视图脚本化）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **机制。** 服务端规则脚本重写 `RuleScript.view(viewId, player, target, out)` 填 `ViewData`；客户端 `ClientUi.panel(viewId, needsData, (data, out) -> ...)` 用 `Layout` 排版。面板显示期间每半秒请求一次数据（`ClientViews`、`ViewNet`），服务端先查距离再问规则脚本。
- **迁移。** 单位面板的数值行（`lordera:unit_stats`）、I 详情模型右边的信息（`lordera:npc_detail`）、说明书内容（`lordera:manual`）改由内置脚本 `core:BasicViews` 提供数据和排版。核心只留窗口框、物品格和滚动。
- **待办。** 建筑详情窗口的信息区、悬停提示（`UnitTooltip`）和 NPC 状态小窗还用核心的 `NpcStatDraw`，可按同一方式迁移。

**Claude 交接 · 第八批（后台编译、子界面、OP 键、提交方式指示）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **后台预编译。** `FMLCommonSetupEvent` 时服务端（`ScriptRuntime.prewarm`）和客户端（`ClientScripts.prewarm`）都在后台线程编译，不卡启动；进世界时服务端增量编，客户端编好后在主线程 `init`。
- **子界面。** 控制界面可以在自己里面开子界面（`ControlModeScreen.openOverlay`），脚本挂载编辑（Q+L 世界脚本、Q+J 选中对象）作为子界面打开，关了回到控制界面。
- **OP 键 Q+J。** 选中 NPC（优先）或建筑时打开它的脚本挂载编辑。
- **提交方式指示。** Shift 小球（排到队尾时闪红）、插队首 F 和命令修饰槽号由 `BasicCommands.Client` 画成工具栏左上方的一排；核心不再画多步指示灯。
- **金心。** `core:BasicViews` 把 `getAbsorptionAmount` 放进视图数据（原版不给非玩家生物同步），单位面板和 I 详情多一条金色。悬停提示和状态小窗还没有。

**Claude 交接 · 第九批（命令格、建筑详情、悬停提示）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **命令格。** 单位面板的命令格按钮（移动、停止、攻击、听令、挖掘、建造、建筑列表、详情；选建筑时的详情、请出、拆除、弃置）不再写死在 `CommandPanel` 里，改由客户端脚本 `ClientUi.command` 登记，引擎只登记界面动作。内置按钮在 `BasicCommands.Client`。按钮可以不指向技能，只执行界面动作。
- **建筑详情。** 头部（状态、完整度、在做的配方和进度）是脚本面板 `lordera:building_detail`，数据由 `core:BasicViews` 提供。住户头像和仓储格子还是核心的交互界面。
- **悬停提示。** 指着 NPC 时的数值行改用 `lordera:unit_stats` 面板（含金心）。望远镜看 NPC 的状态小窗（`NpcStatusPanel`）还用核心的 `NpcStatDraw`。

**Claude 交接 · 第十批（脚本编辑界面、客户端脚本管理）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **脚本挂载编辑。** 左栏先分「内置」「外置」两个按钮，下面一排分组：内置按提供它的模组，外置按服务器脚本目录下的文件夹（根目录单独一组）。内置脚本也列出来，可以关掉或重新挂上。`CatalogEntry` 加了 `builtin` 和 `group`。
- **客户端脚本管理。** `ClientScriptsScreen`：同样按内置 / 本机外置和分组列出，每个脚本可开关（本机记住，只重新 init），参数点一下改值。入口：控制界面工具栏右边的按钮（动作 `lordera:client_scripts`，作为子界面打开），以及 Esc → 领主纪元设置。

**Claude 交接 · 第十一批（卡顿、滚轮、挖掘动画、落点、F 开关）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **控制界面卡顿。** 抓渲染线程堆栈发现时间花在 `GuiGraphics.fill → flushIfUnmanaged → glBufferData`：原版非托管模式下每个 fill 单独提交一次。新增 `UiDraw.batch`（`drawManaged`，防嵌套），像素图标、斜面按钮、圆角条、数值行、单位和建筑头顶标记、路线编号各自批量画，元素之间的先后不变。
- **建筑栏（B）滚轮。** 原来没实现滚动，补上按行滚动和细滚动条。
- **挖掘动画。** `NpcAnimation.keep` 持续动作每刻续期同一个实例（不从头放、快到期才同步）；挖掘（工地和清路）放 `gdynworld:npc/mine_right`。
- **走路动画。** 走路 / 空闲状态加滞回（摆幅 0.08 进、0.02 出），拐弯减速时空闲动画不再一会儿盖手臂一会儿放开。
- **落点。** 目标标记和路线编号画在实际踏面上（土径、半砖不再画在格子底）；点方块侧面一律落到面前那一列；编队阵位旁边没地方站（高台边）时去中心点，不落在半空。
- **F 插队首改为开关。** 按一下开、再按一下关，开着时每个命令都插队首；F 优先于 Shift（内置入队规则）。

**Claude 交接 · 第十二批（F 和 Shift 一致、走路回头、原地技能不排队）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **F。** 和 Shift 一样：单按切换开关，按住时一直生效直到松手，按住期间发过命令松手就不切换。
- **走路回头。** 移动节点原来每 20 刻无条件重算路径，新路径从脚下那格中心开始，已经走过中心就会回头一下。现在只在这一段走完或者一整个间隔没进展时重算；追目标时目标没怎么动也不重算。
- **原地技能不排队。** 不用走过去的技能（吃金苹果这种）不管替换、Shift 排队尾还是插队首，都作为并发任务马上开始，按身体部位仲裁（边走边吃）；部位真被占着就等它空出来。

**Claude 交接 · 第十三批（Shift 按身体部位排队、金心图标、条对齐）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **Shift 排队按身体部位。** `NpcCommands.order` 的排队尾走 `GdynNpc.queueByBody`：新命令预计要的部位（`NpcTask.plannedBody`，加入任务的按 `Task.plannedBody` 预测）和正在做的、排在前面的都不冲突，就作为并发项马上开始；冲突或不知道就照常排队。连续两个移动照样排队（都要腿），走路时吃东西马上吃。
- **数值条。** 金心用金色心形图标（`lordera:gold_heart`），面板里的数值条右边的数字固定留宽，几行的条对齐。

**给 Claude · 代码审查待修（2026-12-02）**

| 优先级 | 位置 | 问题与验收 |
|---|---|---|
| P1 | `SelectionSession` / `ScriptNet.SubmitPayload` | 实际断线日志：`gdynworld:skill_submit` 提交 89 项时超出 `MAX_WATCH = 64`，客户端编码异常并断开。常规 NPC 命令的上限是 512。技能预选与提交应使用一致、明确的参与者上限，和界面订阅限额分开。在客户端发送前处理超限，服务端也按同一限制校验。保持整批提交给根节点和一次 `cast`。验收覆盖 64、65、89 个参与者及边界超限，检查预览与提交不掉人、不掉线。 |
| P1 | `ScriptNet.onCast` / `SelectionRules.checkImplied` | 单目标提交只复核隐式树。两条提交入口应统一校验技能声明的选择树，确保显式距离、目标类型和数量规则都生效。 |
| P1 | `ScriptNet.onSubmit` / `firstOwner` | 依赖发动者的规则用首位候选的状态校验整批。结构统一校验，距离或资格逐人检查。验收时翻转选区顺序，符合资格的成员仍应能释放。 |
| P1 | `JoinTask.body` / `GdynNpc.grant` | 加入共享任务前默认申请全身，仅需手的技能可能抢走移动的腿。验收用边走边吃，加入期间导航也应继续。 |
| P1 | `CastTask.tick` | 接近目标时只占腿，到了射程内会立刻执行技能。到达后先切换阶段，获得技能声明的身体部位再出手。 |
| P2 | `SkillBatch.NpcCasters.targetFor` / `BuildingCasters.together` | 逐个准备无目标施法时可能丢失根节点产出的 `args`，包括发令玩家。按施法者调整位置时应保留最终参数。 |
| P2 | `SelectionSpec.filterCasters` / `Use` | 默认根节点的阵营筛选和 `Use.ALLIES`、`Use.ANYONE`、无主目标的权限语义冲突。需要统一规则，保证技能预览与执行一致，并保留 OP 跨阵营权限。 |
| P2 | `ScriptRewriter.siteEdit` | 对独立语句 `Step.mark(...)` 生成的 `siteVoid` 含非法的数组取值语句。应保留参数一次求值并生成合法语句，或给出明确的锚点诊断。 |

**给 Claude · 超级混战的框选与指挥。** 修复技能提交断线时，先按现有普通命令的 512 单位规模验收框选、技能计数、指定目标和整批释放。界面状态细节可限量同步，技能汇总必须覆盖实际选区。更大规模沿用整批语义：选区变更时同步成员并登记选区版本，后续命令引用版本；如果成员数据分片传输，服务端收齐并校验后才把完整选区提交给根节点，整批只调用一次 `cast`。多人战斗继续复用共享任务。

**未实现清单（2026-12-02 按本文档逐条核对代码）**

- **P0 剩余。**
  - 法阵这类地图共享设施按实例 ID 预约，没做。
  - 边走边射：射击动作的导航控制和朝向写入没拆开。
  - 选择树：混选（一个节点同时可选单位和方块）、命中优先级（只要方块时穿过 NPC）、限次循环的确认时机，没做。
  - 调度没用上 `Production.producers` 反查生产方；预约 / 在途 / 待派分开计数和失败退避只在搬运里有一部分。
  - 没人改的 `Step.mark` 没展开成原表达式（静态方法直接返回值，开销可以忽略）。
- **P1 剩余。**
  - 住户换位（离屋后把返回同建筑的命令插队首）。
  - I 优先打开虚选的 NPC / 住户、回退正式单选；详情统一方形布局、按需同步需求和预约进度。
  - NPC 近距离侧后方模型空心（要复现）；建筑上方阵营三角缩小、减轻描边。
  - 内置建筑预留阵营色材料（蓝图内容，Codex）。
- **P2 剩余。**
  - 状态资源与履约扩展（人手、可迁入人口、储物空间、电力、服务分别定义）。
  - 显式注册可选的非 NPC 实体；参数编辑里的复杂值选择树。
  - 技能落点的专用封装（固定 / 跟随 / 平均位置、客户端逐帧插值，`ReleaseMarkers`）。
  - 望远镜看 NPC 的状态小窗还没改用脚本面板。
  - 外置客户端脚本的分发（现在只在本机）。
  - 暂缓：多语言编译、自定义注册内容（Codex 已先做 `CustomProj`）、地图结构建筑化、AI 台词和 AI 创作、内联文本和着色器。

**Claude 交接 · 第十四批（审查修复、技能权限、单实例启停、临时修饰、技能属性与冷却）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **审查 P1。**
  - 技能预览、选择、提交的参与者上限统一为 512（`ScriptNet.MAX_PARTICIPANTS`，和普通命令一样），发包前截好，不会再超限掉线。界面订阅仍是 64，技能汇总按整个选区算，逐个单位的细节只发前 64 个。
  - 显式写了选择树的技能不接受单目标提交（`fail.gdynworld.select.needs_tree`）。
  - 提交时选择树只查结构（`resolveStructure`），距离和 `where` 按每个发动者在根节点的 admit 里查（`checkActor`），翻转选区顺序结果一样。
  - 仲裁按 `plannedBody` 申请：加入任务前按预计的部位申请（`JoinTask` 预测一次就记住），不默认全身。
  - `CastTask` 走到射程里先换阶段，下一刻拿到技能的部位才出手；目标走远了回到走过去的阶段。
  - 脚本挂载编辑页有未保存提示：改回原样时保存置灰；有改动时取消、×、Esc 都先问「继续编辑 / 放弃更改」。
- **审查 P2。** 每人在自己脚下放的目标只换位置、保留根节点的参数（`SkillTarget.atPos`）；单独成句的 `Step.mark` 生成合法语句。
- **技能权限。** 删掉了 `@Effect(use)` 和技能的 `Use`。谁能放全由选择树和 `cast` 决定：默认根节点按 `viewers(...)`（默认自己这一方和无主的，OP 算自己人）筛，内核在树外不另外筛。交互菜单的可见关系也读根节点的 `viewers`。建筑「谁能住」（`BuildingScript.residents`）不是技能，还用 `Use`。
- **单实例启停。** `Mounts.enable / disable / enableFor`：按挂载实例只增删这一份的对象、技能和回调绑定（`ScriptRuntime.attachOne`、`rebind`），只调这一份的 `onAttach` / `onDetach`，不重建宿主、不重编。限时挂载的截止刻存在挂载实例里，再次施加只刷新截止刻，到期按实例关掉并摘掉。`LightningParalysis` 已改用 `Mounts.enableFor`。
- **临时修饰。** `Modifiers` 改成基础值加独立记录：按 NPC、种类、来源登记，续期只更新这条记录，到期按记录的当前截止刻判断；临时阵营最后施加的生效，主人和存档的阵营不动（`GdynNpc.setTemporaryFaction`），不听令有一条就生效。临时值不存档。
- **技能属性。** `SkillAttributes`：每个技能实例按属性存基础值和来源独立的修饰（原版算法），有效值变了才重算。内置 `lordera:cooldown`（冷却上限）和 `lordera:range`（射程），注解只填基础值。`Skills.of / withTag` 按语义标签找技能改属性。选择节点没写 `.within` 时，不走过去的技能（`@Effect(walkTo = false)`）默认按射程筛。
- **冷却。** 上限是属性，一轮开始时取有效值；进度默认由内核时间轮（`TimeWheel`，256 格哈希时间轮）计时，不重写 `Skill.cooled()` 就不调用它。自定义冷却可用 `elapsedTicks`、`killsThisRound`（只算发动者自己的击杀）、`addCooldownProgress`。按钮计时冷却写剩余秒数，自定义写进度。冷却状态按挂载实例存（`saveCooldown` / `loadCooldown`）。删掉了 `readyAt` / `restoreReadyAt`。
- **待办。** 动画关键帧按需同步；更大规模选区（选区版本、分片同步）。

**Claude 交接 · 第十五批（编辑器按实例增删、动画关键帧按需同步）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **编辑器保存不重建 NPC 宿主。** `ScriptRuntime.applyScripts`：去掉的脚本按实例关掉并摘掉，新加的按实例挂上，留着的脚本对象、冷却、任务都不动，顺序变了只按新顺序重绑回调链。世界（规则）脚本的编辑还是整体重载（它在所有 NPC 和建筑的改写范围里）。
- **动画关键帧按需同步。** `AnimationDefs.define(id, KeyframeAnim)` 运行中声明或热改，内容变了版本 +1。`NpcAnimation.Playing` 带版本，客户端按「这次连接 + 动画 ID + 版本」缓存，缺了同一版本只要一次（`AnimationDefs.Request` / `Reply`），校验后组装成原版 `AnimationDefinition`，按原开始刻接着放；结束或取消的跳过；正在放的继续用旧版本。断开连接清缓存。客户端本地注册的动画版本为 0，直接放。

**Claude 交接 · 第十六批（交互即技能、增量编译引用、暂停、往下挖、目标点样式、阵营符号、NPC 复制库）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **交互和技能完全统一。** `@Effect(interact = true)` 只是表现上「先选 NPC、再点提供者」：选中的 NPC 是发动者，被点的建筑或 NPC 是提供技能的一方和目标。写法和 NPC 技能一样：方法 `(GdynNpc, SkillTarget)`，类 `Skill<GdynNpc>` 重写 `task` / `cast`；`when` / `ownerCheck` 判断提供者。删掉了 `InteractPayload`、`InteractTask`、`InteractionDef`、`MethodInteraction`、`Skill.act`、`Interactions.taskFor`。提交走 `SubmitPayload`（建筑在 `buildings`，NPC 提供者在参数 `lordera:provider`，菜单选项在 `lordera:option`，服务端放进选项节点的参数并按最新选项复核），由 `SkillBatch.interaction` 跑根节点和树、整批调一次 `cast`。默认 `cast` 按「提供者 + 交互 + 选项」加入或新建任务；排队的轮到时 `CastTask` 再查提供者。NPC 脚本也能写交互：长按 NPC 时客户端问服务端（`InteractionsRequest`）再弹菜单。「走到入口」改成 `BuildingActionPayload.APPROACH`。内置 `BuildingBasics` 的入住、存放、取出已改写法，入住职位读 `target.args().string("role")`。
- **增量编译。** 删掉的脚本，引用它的脚本会重编（报出错误）；引用关系按类名一层层往外传，直到没有新的。
- **OP 暂停 NPC 时间（Q+P）。** `NpcClock`：暂停时 NPC 实体刻、任务、调度、工地、脚本定时回调都停，技能冷却按 NPC 时钟走。不存档。限时挂载和临时修饰仍按游戏刻。
- **清路往下挖。** 寻路多了 `DIG_DOWN` 一步：脚下那格可挖、旁边没液体、再下面是实地时才走。
- **目标点样式。** `ClientInputs.marker(修饰, 形状, 颜色)`；服务端按命令记下每一步带的修饰并同步（`GdynNpc.markTask` / `taskMarks` / `QueueStep.marks`）。内置：清路绿色空心三角、攻击移动红色菱形、游泳蓝色圆圈。
- **阵营符号。** 不在控制模式时，有阵营的 NPC 头顶也画阵营色菱形（`FactionMarkLayer`），远处缩成圆点。
- **NPC 复制库。** Q+U、工具栏按钮、`npc_copy_wand` 法杖。记录背包、装备、脚本和参数、属性，存在 `存档/lordera/npc_library/<分类>/<名字>.nbt`；窗口里分类、拖拽移动、改名、放出（控制模式点地面，Shift 连放）。放出的 NPC 归放的 OP。全部操作要 OP。
- **脚本保存界面。** Codex 指出的未保存提示在第十四批已做。
- **技能只认一个 `SkillTarget`。** 参与者（`participants`）、被选参数（`args`，主目标的 `entity` / `building`）和每个人执行时的执行者（`actor(...)`）都在里面。删掉了 `Skill.cast(owner)`、`cast(owner, target)`、`task(owner, target)`：整批是 `cast(SkillTarget)`，每个执行者是 `task(SkillTarget)`（马上生效的直接做、返回 null）。方法形式只收 `(SkillTarget)`，`when` 收技能所在的对象。`ProductionSkill`、`BuildingBasics` 和运行目录里用旧签名的 8 个脚本已改；`test/script-staging/` 里的脚本迁回时按新签名改。自动施放的 `utility` / `autoTarget` 还按拥有者评估。
- **根节点只有一个函数。** `SelectionSpec.filter` 是默认：先筛不同阵营（OP 不算）、没这个技能的（分母），再筛冷却、消耗、`ownerCheck` 不过的（分子）；分母 0 不显示、分子 0 变灰、其余能用。筛掉的只从参数里去掉。自定义用 `SelectionSpec.root(s -> Usable)`，可以先调 `filter`。删掉了根节点的 `check` / `apply`、`root((ready, owners) -> …)`、`anyHasSkill()`、`defaultCheck` / `defaultApply`、`Selecting.firstRefusal` / `anyAdmitted`。子节点的 `check` / `apply` 不变。
- **交互是提供者的技能。** 类形式泛型写拥有者（建筑交互 `Skill<BuildingInstance>`，NPC 提供的 `Skill<GdynNpc>`），选中的 NPC 是参与者，任务树分发给参与者。
- **参数改成 SoA 句柄。** 删掉字段注解 `@Param`，改成脚本类里的静态常量 `Param.integer / decimal / bool / choice(id, 默认值)`，链式写 `range` `step` `label` `order` `when((脚本, 所属者) -> Usable)`。一个句柄就是一列，同一个脚本类的参数共用一张槽位表（`Param.Slots`，挂载时分槽、摘掉时放回）；`get(this)` 一次数组读，`forEach` / `setAll` 批量改整列，`set` 写回挂载实例的存档。客户端脚本用同一套。`@Button` 不变。暂存区里 14 处 `@Param` 迁回时要改。

**Claude 交接 · 第十七批（脚本着色器）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **写。** 服务端 `gdynworld/shaders/名字.fsh`，ID `server:名字`；顶点着色器默认内置 `gdynworld:fx_quad`，json 由客户端按源码声明的 uniform 生成（也可放 `.vsh` / `.json`）。
- **分发和热编译。** `ShaderSync`：进服发全部源码，每秒查文件只发变化的；客户端 `ShaderFx` 在渲染线程编译，程序名带版本号，新版编好才放掉旧版，失败保留旧版并提示 OP。资源包核心着色器照样按资源 ID 用，资源重载时重载。
- **放。** `Shaders.at / on / screen / stop`（服务端）、`ClientShaders`（客户端脚本），形状 `ground` / `billboard` / `screen`，带时长、颜色、高度和 4 个参数；uniform `Time`、`Progress`、`Params`。按 96 格和视锥裁剪，每帧最多 64 个。内置 `gdynworld:shockwave` / `glow` / `vignette`，示例 `run/gdynworld/shaders/ripple.fsh`。OP 命令 `/lordera shader play|list`。

**Claude 交接 · 第十八批（目标索引、寻敌脚本化、技能属性 SoA、冷却规则）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。见上方执行清单 1～3。另：脚本着色器跟着实体时，实体 1 秒内还没同步到客户端也不删（弹幕刚发射的情况）。

**Claude 交接 · 第十九批（区块脚本、分层任务、区块战斗、运算复用、着色器扭曲）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **区块脚本 `ChunkScript`。** 新的脚本种类（`ScriptType.Kind.CHUNK`），宿主按区块建：写了 `onLoad` / `onUnload` / `@Update(ChunkArea)` 的区块一加载就挂，只写 `onWake` 的第一次被叫醒才挂；区块卸载时摘掉。叫醒（`Chunks.wake`）来自 NPC 受伤、锁定新目标，同一区块每秒最多处理一次。每区块的挂载列表目前只在内存里（默认启用的脚本），按区块单独挂、存档还没做。
- **分层任务。** `Task.parents()`：一个任务可以有多个父任务（`TaskManager.createChild` / `adopt` / `disown` / `children`），所有父任务结束才取消。上层任务基类 `AreaTask` 管一组区块（区块到上层任务的索引、加减、`absorb` 合并、`parentOf` 再往上叠），每秒决策，全在远处不决策。
- **内置 `core:BasicBattle`。** 区块脚本叫醒时开 / 并入 / 合并战斗；战斗扩张区块、残血撤退、按血量集火并限制围攻人数、平静 3 秒结束。玩家命令的攻击任务只加入不收养。
- **运算复用。** `ChunkCensus` 区块活体缓存半秒，`Targeting.find` 改用它；默认视线改走 `Sensing`。
- **着色器扭曲。** 声明 `SceneSampler` 的着色器画前拷一份当前画面（每帧最多一次），内置 `heat_haze` / `shock_distort` / `screen_warp`，示例 `server:lens`；服务端着色器生成 json 时也按源码收 `sampler2D`。

**Claude 交接 · 第二十批（OP 清场、特效库、区块脚本编辑、玩家脚本和技能）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **OP 清场。** Q+M 清掉渲染范围内（镜头为中心、渲染距离）的 NPC，Q+I 清掉落物，直接移除、不能撤回。
- **特效库。** `Shaders` 加光束形状（`Shape.BEAM`，两头可以是点或实体）；新内置着色器 `magic_circle` `shield` `energy_beam` `lightning` `vortex` `fireball` `slash`；组合特效 `Vfx`（蓄力、砸地、爆炸、闪电、激光、斩击、传送、法阵、震屏、护盾、光环、热浪、火球）；`/lordera vfx <名字>` 试。
- **区块脚本编辑。** 区块视图里 Q+J 打开选中区块的区块脚本编辑（`ScriptNet.openChunkEditor`，目标 `@chunk:`），单独编辑过的区块挂载存在 `ScriptState`。顺带修了编辑器按「是不是建筑脚本」过滤导致世界脚本列表为空的问题。
- **玩家脚本和技能。** 新脚本种类 `PlayerScript`（`Kind.PLAYER`），挂载存在玩家持久数据，进服、重生、换维度、重载时重建；控制模式选中玩家 Q+J 编辑。玩家技能（`PlayerSkills`、`PlayerSkillBar`）：Z X C V 放、准星取目标、快捷栏上方显示冷却；玩家不执行要做一会儿的任务。示例 `run/gdynworld/server_scripts/player/HeroSkills.java`。
- **待做。** 模型着色器（冻结、闪白、溶解、描边，作用在 NPC 模型本身）、按骨骼挂特效；战斗区块显示和红圈收缩（用户说先不做）。

**Claude 交接 · 第二十一批（NPC 渲染合批、模型效果、规则脚本 onAttach 修复）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **渲染合批。** `NpcBatch`：画世界实体期间（`AFTER_CUTOUT_BLOCKS` 到 `AFTER_ENTITIES`）NPC 渲染换用自己的缓冲，每种 `RenderType` 一块，`AFTER_ENTITIES` 时一起提交。界面里画的 NPC（背包预览、住户头像）照旧。近处细节名额：每 5 刻算第 64 近的 NPC 距离，更远的不进 0 档。
- **模型效果 `ModelFx`。** 服务端 `apply / remove` 和 `flash / frozen / dissolve / outline / stone / ghost / tint`；一直挂着的记在服务端，玩家开始追踪时补发。客户端 `ModelFxClient`：叠加、替换（`getRenderType` 返回 null 跳过皮肤，盔甲和手持物品也不画）、描边（放大、只画背面）。进度和参数写进顶点 UV1，同一种效果一次提交；远处不画叠加和描边。内置着色器 `model_fx.vsh` 和 `model_*`；`ShaderFx.modelShader` 加载资源包或热编译服务端源码（实体顶点格式）。`/lordera modelfx <名字>` 试。
- **修复。** 规则脚本、维度脚本解析时没登记 `onAttach` / `onDetach`，引擎从来不调用它们；`core:BasicCombat` 因此没登记空闲寻敌，NPC 之间不主动打。

**Claude 交接 · 第二十二批（统一执行器 P0.1–P0.4、移动子树、对象池、原版适配）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。实现按 [CLAUDE-HANDOFF](docs/CLAUDE-HANDOFF.md)。

- **删掉的。** `Task`、`NpcTask`、`TaskManager`、`JoinTask`、`TreeTask`、`AreaTask`、`Autonomy.Dispatch`、`Skill.autoDispatch`、`RuleScript.prepareCommand`、`RuleScript/DimensionScript.onPath`、`core:BasicPathRules`、`Groups.attackMove`。
- **执行器。** 每个 NPC 和上层调度者一个 `Executor`：命令区（玩家命令、技能、`Tasks.order/queue`，第一层分支就是客户端任务栏）和常驻区（`Tasks.resident`）。分支带来源命令、修饰、回执和版本。所有结构修改走 `Arbiter`：内置规则 → `RuleScript.arbitrate(Edit)` → `DimensionScript.arbitrate(Edit)`。优先级 CRITICAL 20 > ORDER 15 > HIGH 10 > NORMAL 5 > LOW 1。
- **H（听令）。** 打开时中止自主和派单分支（回执 `ABORTED`），常驻区暂停，仲裁拒绝自主和调度的新分支（`fail.gdynworld.obeying`）。
- **节点。** 原来的任务类都改成 `Node`（`Wrap` 是装饰器基类）：`MoveTask`、`AttackTask`、`AttackMoveTask`、`DigTask`、`BuildTask`、`PatrolTask`、`EnterBuildingTask`、`CastTask`、`HaulTask`、`VisitTask`。`Nodes` 改为委托通用的 `Behaviors`，新增 `fallback`、`retry`、`timeout`、`every`、`parallelStrict`、`reserve`、`withParams`、`subtree`。
- **分组。** `Group` / `Groups` 取代共享任务：显式查询、新建、按 ID 加入；只做归类和共享状态，不管调度和进度。`Casters` 改为 `findGroup` / `newGroup` / `join` / `group` / `groups` / `create` / `add`；`Targets.tasks` → `Targets.groups`。工地 `DigOrder`、`BuildOrder`，调度的 `Jobs.Planned` 继承 `Group`。
- **上层调度。** `Coordinator`（执行器 + 派单 `dispatch` / `assign` / `revoke`、回执、授权 `authorize`、区块、合并）。`MainDispatcher` 是每个维度的主调度器，每 40 刻跑 `Market.dispatch`，只派没被授权的 NPC；`Reports.NEED` 上报变成需求。`core:BasicBattle` 的战斗改成 `Coordinator`。
- **需求闭环。** `Tasks.eat`、`Tasks.hasFood`、`Tasks.need(想要, 能自己解决, 节点, 上报)`：能自己吃就吃，不能就上报，主调度器派食堂上门或搬运。
- **移动子树。** `MoveTree`：`Moves.goTo` 返回懒展开的子树（`Nodes.subtree`），开始走才从对象池（`Pool`，上限 256）拿树，走完放回。节点 ID `lordera:move/path|plan|rules|find|follow|clear|arrive`，`Movement.current()` 给改写方读目的地、修饰和这一次的 `PathRequest`。原版适配：`PathDriver`（默认 `VanillaPathDriver` 走原版 `PathNavigation` / `MoveControl`，`GdynNpc.setPathDriver` 可换，给飞行留位置）、`PathCosts`（原版 malus 套用和恢复）、`GoalNode`（原版 `Goal` 包成节点）。
- **小键盘 0 / 1 / 2。** 内置规则脚本 `core:BasicMoveRules` 改移动子树：0 在 `lordera:move/path` 外套 `AttackMoveTask.wrap`（见敌就打，否则接着走），1、2 在 `lordera:move/rules` 前加一步改走法。`BasicCommands.Move` 只传修饰。
- **三个小请求。** 命名牌：空白命名牌右键有权限的 NPC 打开改名框（`NpcRename`、`NpcRenameScreen`），服务端复核 NPC、距离、权限和手里那张命名牌，走原版命名做法，生存模式消耗一张；写了名字的命名牌照原版。`ModelFx`：替换皮肤和隐藏装备拆开，`Effect.hideGear` 只有死亡溶解默认开，`REPLACE` 照画盔甲和手持物品。寻敌策略：`BasicBattle` 和被打还手（`lordera:retaliate`）都按 `Targeting.policy().candidate` 判断。
- **暂存区脚本迁回时。** `NpcTask` → `Node`；`Task` / `TaskManager` → `Group` / `Groups`；`AreaTask` → `Coordinator`；`onPath` → `@Around("tree:lordera:move/rules")` 加 `Movement.current()`；`prepareCommand` → `arbitrate(Edit)`；`casters.findTask/newTask` → `findGroup/newGroup`；`Targets.tasks` → `Targets.groups`。
- **未做。** 模型切换、外观接口、飞行（按用户要求延后）；P1 的移动热点测量。

**Claude 交接 · 第二十三批（清理旧入口、执行器 P0、行为树选择节点）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **删掉的。** 旧技能自动施放：`ScriptRuntime.autoCast`、`SkillEntry.auto` / `automaticTask`、`CastTask.dropped`、`Skill.utility` / `autoTarget`、`@Effect.auto()`。自动出招写在战斗树 `lordera:combat/utility`、常驻分支 `Tasks.resident` 或调度直接调 `Effects.task`。本体窥视镜：`gdynworld:npc_spyglass` 物品及模型、`NpcSpyglassItem`、`NpcPeek`、`NpcStatusPanel`、`NpcTargeting` 和对应语言键；存档里的旧物品按原版规则变成未知物品消失。创造附属的 `lordera_creation:npc_spyglass` 照用 `NpcStatDraw.rows`。
- **执行器 P0。** `Executor.end` 只收尾一次，并在该分支的执行上下文里停（取消、卸载也能撤掉共享资源的等待项）。`SharedResources` 的等待按申请的节点实例登记；分支已经拿着租约时内层预约只试一次，拿不到判失败 `fail.gdynworld.busy`，不拿着等，A→B / B→A 不会互等。`reserve` 拿到租约后先按子节点的部位申请，下一刻拿到手脚再开始子节点。组合节点（顺序、回退、条件分支、并行、所有装饰器）的子节点统一包一层 `Live`：开始过才停、只停一次，池子对象和租约只还一次。
- **选择节点。** `Tasks.ask` 让行为树抛出选择请求，等玩家回答（不占身体部位，答案写黑板 `Tasks.CHOICE`，分支被撤时撤回）。服务端 `Choices.request` / `withdraw` 按种类发请求，客户端由客户端脚本 `ClientChoices.renderer(kind, ...)` 渲染，未登记的种类用默认弹窗。`Choices.OpenPayload` 改名 `Choices.Request`，新增 `Withdraw` 包。

**Claude 交接 · 第二十四批（移动统一、参数表、守卫、只读快照、仲裁改钩子、选目标节点）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **攻击和技能接近用普通移动。** `MoveTree` 加跟随模式（`MoveTree.follow`）：每刻取目标位置，目标挪远才重新找路，走到了不结束，卡住重找不放弃，近处隔墙时绕到目标侧面。`Moves.approach`（攻击、送货）、新增的 `Moves.approachPos` 和 `CastTask` 的走过去阶段都用它，带下令时的修饰，小键盘 0/1/2 对它们同样生效。施工（含让路）、挖掘、进屋改用 `Moves.Walker`（任务里边干活边走：要走时每刻 `toward`，不走 `stop`，暂停恢复转给它），跟随模式带「够得着的距离」，目标可以是实心方块。核心里除了原版适配器 `VanillaPathDriver` 已经没有直接调原版导航找路的地方。
- **参数表。** 每个节点都可以有自己的一张（`withParams`）：`Exec.board()` 拿最近的一张，读不到往外层找，写只写自己这张。
- **守卫。** `guard` 每刻判断：开始时不成立 SKIPPED，中途不成立停下子节点、判 FAILURE（`fail.gdynworld.condition_lost`）。
- **只读快照。** `TreeView.of(npc)` / `of(executor)`：分支（区、键、优先级、状态、阶段、资源申请、拿着的部位、参数表）和每个节点（路径、稳定 ID、种类、阶段、状态、部位、参数表、有没有展开）。不展开懒子树、不调回调，最多 1024 个节点。节点接口加了 `children` / `kind` / `nodeId` / `expanded` / `params`。创造附属可直接在 `RuleScript.view` 里取（OP 用）。
- **仲裁改成钩子。** 删掉 `RuleScript.arbitrate` / `DimensionScript.arbitrate`。改树函数（`submit` / `remove` / `reorder` / `stop`）是修改点 `tree:lordera:tree/edit`，脚本用 `@Before` / `@Around` 拿 `Edit`；最里面的原逻辑是内置的听令规则，`@Around` 不调 `orig` 可以跳过。
- **选目标节点。** `Tasks.pickTarget` / `Choices.requestTarget`：请玩家在控制模式里点单位、建筑或地点，结果写参数表 `Tasks.TARGET`。单个 NPC 选目标写在树里；技能的选择树只为框选多人整批提交。

**Claude 交接 · 第二十五批（技能声明解耦）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **技能只有类这一种写法。** 方法上标 `@Effect` 加载时报错；删掉了 `ScriptHost.MethodSkill`。内置 `BuildingBasics` 的存放、取出改成类 `Deposit` / `Withdraw`（技能 ID 和语言键随之改为大写开头）。
- **注解即默认函数。** `@Effect` 的每一项对应 `Skill` 里一个可重写的同名方法（`cooldown()`、`range()`、`target()`、`costs()`、`tags()`、`interact()`、`order()`……）。注解里写了的项（和默认值不同）用注解的值、不调用方法，没写的调用方法。挂载时 `Skill.resolve(Effect)` 解析一次，内核只读 `skill.spec()`，不再读注解。删掉了构造器里用的 `cooldown(int)`、`cost(...)`、`body(...)` 等设置方法和 `applyDefaults`。
- **删掉条件字符串。** `@Effect(when / where)`、`@Button(when)`、`@Update(when)` 都删了。能不能点写在根节点 `ownerCheck`；目标条件用 `Select.where((所属者, 候选) -> Usable)`（原来是方法名字符串）；按钮和定时回调在方法里自己判断。
- **身体部位归节点。** 删掉 `@Effect(body)` 和 `Skill.body`。`CastTask` 走过去时占腿，到了以后按技能返回节点自己的 `body()` 仲裁；马上生效的不占。
- **删掉 `@Effect(urgency)`。** 被动技能返回的任务一律按 `NORMAL` 参与自主比较；要别的急迫程度，在 `task` 里调 `Autonomy.propose(npc, 急迫程度, 节点)` 并返回 null。
- **暂存区脚本迁回时。** 方法形式 `@Effect` → 内部类 `Skill`；`urgency = ...` → 删掉或改用 `Autonomy.propose`；`when = "方法"` → `ownerCheck`；`where = "方法"` / `.where("方法")` → `.where(lambda)`；`body = ...` → 删掉，返回的节点用 `Nodes.uses`；构造器里的 `cooldown(...)` 等 → 写注解或重写同名方法。

**Claude 交接 · 第二十六批（自动调度脚本化）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **删掉的。** `MainDispatcher`、`Market`（核心里写死的撮合）。
- **核心只留机制。** 公开 `SupplyDemand`：`collect` 收集一轮（`Snapshot`）、`wanted` / `remaining` 余量、`accepts` 渠道是否成立、`available` / `canFetchForSite` / `backingOff` / `nearby` 查人、`transfer` / `repair` / `visit` / `haul` 执行（按传入的 `Coordinator` 派单、带回执）。实现在 `internal/economy/Logistics`。供给方已分出去的量改为 `Jobs.Planned.plan / unplan` 增量记账，不再每个候选遍历全部分组；挑搬运工只查范围内的 NPC。
- **策略在脚本。** 内置规则脚本 `core:BasicDispatch`（默认开）每个维度开一个主调度器（`Coordinator`，`main() = true`，种类 `lordera:main`），参数：间隔、修理人数、找供给距离。关掉它自动调度就停。
- **修改点 `tree:lordera:dispatch/policy`。** 每一轮的 `DispatchPolicy` 交给规则脚本和维度脚本改：`withDemandFilter`、`withOverride`、`withSupplyFilter`、`withSupplyScore`、`withHaulerScore`、渠道顺序、排序和数值，累加不覆盖（同战斗选招的效用选择器）。新增通用入口 `HookPoints.wrap(level, id, 值)` 跑维度范围的修改点。
- **顺带修的。** NPC 自己的需求被自己搬时原来会进工地取料信箱（只有施工任务会取），现在直接派给他自己；交到别人手上的搬运改为经调度器派单（原来绕过回执）。
- **待做。** ~~收集仍每轮扫全部建筑和 NPC~~，第二十七批已改为通知式。

**Claude 交接 · 第二十七批（通知式调度、移动方式适配器、外观模型）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **通知式调度。** `Logistics` 每个维度一本账（来源 → 需求和供给），来源状态变化时标脏：`Stock` 存取、搬运存取、完整度、建筑 `onChange`（住户、归属、拆除）、建筑移除、工地加入 / 离开、建造者开始 / 停止等料、`NpcTable` 数据列变化和进世界、执行器命令分支结束、`SupplyDemandBoard` 声明变化（加了版本号）、需求上报（用已有版本号）、在途量变化。`collect` 只重算脏来源，没变用缓存快照。`SupplyDemand.version / touch / refreshAll` 公开。`core:BasicDispatch` 每 20 刻比一次版本，没变不撮合；保底心跳参数 `heartbeat` 默认 400 刻。闲着的 NPC 的劳动供给不再按忙闲重算，撮合时 `available` 判断。
- **移动方式适配器。** 删掉 `PathDriver` / `VanillaPathDriver` / `GdynNpc.setPathDriver`。公开 `MoveMode`（找路、停、直接挪、剩多远、到没到、能否直接挪、分段、动手、部位、`enter` / `exit`、`apply`）和 `MoveModes`（登记、`set`、存档）。内置 `GroundMode`（原版地面导航，原来 `MoveTree` 里的地面判断都搬进来了）和 `FlyMode`（原版 `FlyingPathNavigation` + `FlyingMoveControl`、无重力；NPC 属性加了 `FLYING_SPEED`）。`GdynNpc.useMotion` 换原版导航和移动控制。
- **移动子树细化。** `lordera:move/plan` = `rules` + 新的 `apply`；`lordera:move/find` = 新的 `leg`（这一段去哪）+ `route`（找路）。中途换移动方式会重新定走法。`Movement.mode()` 给改写方读。
- **外观模型。** `NpcLook.model / size / reset`：同步的模型 ID 和碰撞箱（原版 `getDefaultDimensions`），跟着存档。客户端 `ClientModels`：脚本登记的适配器优先，否则原版实体类型 ID 借客户端替身用原版渲染器画（抄位置、朝向、走路摆动、受伤），否则人形。鲜血之神的蝙蝠可以 `NpcLook.model(npc, "minecraft:bat")` + `size` + `MoveModes.set(npc, MoveModes.FLY)`。
- **没做。** 皮肤、披风的独立层；自定义模型资源的按版本补取；替身的攻击挥手等动作状态没抄（只抄了移动和受伤）。

**Claude 交接 · 第二十八批（挂载仲裁、脚本标签和抵消、内置 / 外置皮肤和模型）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **挂载仲裁。** `Mounts.enable / disable / remove / enableFor` 都多了「谁挂的」参数，先过修改点 `tree:lordera:script/mount`（参数 `MountEdit`：拒绝、改时长），最里面是内置抵消规则。OP 编辑器和自然到期不经过。`enableFor` 被拒绝或抵消返回 null。暂存区 `LightningParalysis` 迁回时补第四个参数。
- **脚本标签。** `@Script(tags, cancels)`；`Mounts.withTag`、`Mounts.tags`。抵消：新来的声明抵消已挂着的标签，或反过来，已挂着的被摘掉，这次挂载不生效（`fail.gdynworld.cancelled_out`）。
- **皮肤。** `NpcLook.skin(npc, id)`（同步、存档）；人形渲染器和没带贴图的几何体模型用它。
- **内置 / 外置资源。** 内置（原版、模组、资源包）按 ID 直接读：贴图 `命名空间:路径`、几何体 `assets/命名空间/lordera_models/x.geo.json`、实体类型 ID。外置放服务端 `gdynworld/assets/skins|models/`，`AssetSync` 进服只发清单（路径 → SHA-1），每秒看文件只发变化；客户端 `ClientAssets` 第一次要画时才请求，按哈希存在本机 `gdynworld/asset_cache/`，单文件 512 KB 上限。
- **几何体模型。** `GeoModel`：Blockbench 导出的 Bedrock `.geo.json`（盒子 UV）转原版 `ModelPart`；`head`、`left_arm` 等骨骼按人形看向和走路摆动。
- **没做。** 披风层；几何体模型的每面 UV 和自带动画文件（`.animation.json`）；外置客户端脚本的分发仍未做。

**Claude 交接 · 第二十九批（询问节点：行为树直接用选择树的节点）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **一套节点。** `Tasks.ask(询问ID, 问谁, 选择树)` 接收和技能一样的 `Select` 节点，`.kind` `.timeout` `.then`；答案是 `SelectedArgs`，写黑板 `Tasks.ANSWER`。
- **服务端只复核。** `Choices.select` 发树结构（选项节点按问话的 NPC 展开），`Choices.Answer` 收答案后经 `SelectionRules`（现在所属者是普通对象、技能可空）复核；不过提示并重发。`where` 选中途的判定走 `ScriptNet.PickPayload`，键 `ask:<请求 ID>`（`Asks`）。
- **客户端决定怎么选。** 渲染器按种类登记，`ClientChoices.answer` + `ClientChoices.args()` 交答案；默认 `ClientChoices.select` 复用 `SelectionSession`（询问模式：语言键 `ask.<ID>.*`、选项节点弹窗、取消即回 -1）。`core:BasicViews` 的 `Choices.NPC` 渲染器改为加标题后走默认流程。
- **删掉的。** `Tasks.pickTarget`、旧的选项列表 `Tasks.ask`、`Tasks.CHOICE` / `Tasks.TARGET`、`Choices.requestTarget` / `TARGET` / `Picked` / `PickTarget`、`ClientChoices.aim` / `replyTarget`、控制模式的 `CHOICE` 瞄准。`Choices.Request` 多了 `ask` 和 `selection` 两个字段。

**Claude 交接 · 第三十批（披风、指令统一为 /lordera、皮肤下载）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **披风。** `NpcLook.cape(npc, id)`（同步、存档，`reset` 一起清）。`NpcCapeLayer` 照原版 `CapeLayer` 画人形自带的披风块，飘动用这一刻的位移代替原版玩家的披风滞后字段；穿鞘翅、隐身不画，跟装备层一样按 LOD 裁。外置放 `gdynworld/assets/capes/`。
- **指令。** `/gdyn faction`、`/gdyn scripts` 改为 `/lordera faction`、`/lordera scripts`，不再有 `/gdyn`。
- **下载。** `AssetCommands`：`/lordera asset skin <名字> <正版玩家名>`（`SkullBlockEntity.fetchGameProfile` + 会话服务拆皮肤、披风地址）、`/lordera asset url <skin|cape|model|model_texture> <名字> <网址>`、`list`、`delete`；`/lordera look <NPC> skin|cape|model <ID>|reset`。后台 `HttpClient` 下载，512 KB 上限，PNG 查文件头、模型查几何体 JSON，先写 `.part` 再改名。
- **没做。** 细手臂（Alex）皮肤的人形模型；几何体模型的披风。

**Claude 交接 · 第三十一批（多体节）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **机制。** 复用 NeoForge `PartEntity`：`GdynNpc.isMultipartEntity()` / `getParts()`，部件 `NpcPart`（照 `EnderDragonPart`，只有碰撞箱、打它转给本体、不存档）。体节同步的是 `{种类, 参数, 起始 ID}`（`DATA_BODY`），两端按同一排法每刻各算一次；起始 ID 从 `Entity.ENTITY_COUNTER` 预留连号。运行中换节数时自己登记 / 撤掉世界部件表（访问转换器开放 `ServerLevel.dragonParts`、`ClientLevel.partEntities`）。存档只存种类和参数，读档重新预留 ID。
- **适配器。** `BodyLayout`（`segments`、`place`、`trailLength`）+ `NpcBody.register(种类, 工厂)`；内置 `ChainLayout`（按弧长沿 `BodyTrail` 排）、`FixedLayout`（按身体朝向偏移）。客户端没登记的种类按链排。
- **受伤。** 节的倍率 → 修改点 `tree:lordera:body/hurt`（`PartHit`）→ 本体 `hurt`。
- **客户端。** 控制模式按 `getParts()` 把点中的节换成本体（末影龙同样适用）；`getBoundingBoxForCulling` 含所有节；`GeoModel` 画 `segment_N` / `segment` 骨骼。测试命令 `/lordera look <NPC> chain <节数>`。
- **之后。** 尾巴的复杂运动（用户说多体节做完再谈）：写新的 `BodyLayout` 就能接上。借原版末影龙模型时替身没有位置历史，脖子不会弯。

**Claude 交接 · 第三十二批（线程池、后台寻路）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证（mixin 只在启动时检查）。

- **`internal/concurrent/Workers`。** 整个进程一份、守护线程。计算线程（`ForkJoinPool`，默认核数 - 2，`-Dlordera.workers=N`）：`async`、`parallelFor`。后台线程（2 个，低优先级）：`io`，文件、联网、编译。`onServer` / `deliver(future, Ticket, apply)` 把结果交回服务端主线程，每刻最多花 2 毫秒应用；`Ticket` 过期就丢掉。`onWorker()` 判断当前是不是池子线程。规矩：池子里不碰世界、不跑脚本。
- **后台寻路。** `GroundMode.pathTo` → `NpcNavigation.moveToAsync`：主线程下单时拍好 `PathJob`（区块段拷贝 `SnapshotRegion`、寻路代价、台阶高度、摔落距离、走法、垫脚方块、附近建筑的范围和门、挖掘速度 `DigTask.DigSpeed`），计算线程跑原版 `PathFinder`，下一刻交回主线程照原版 `createPath` 的做法装上（访问转换器开放 `targetPos`、`reachRange`、`resetStuckTimeout`）。等路时 `isDone()` 为 false；同终点只改速度；没找到的终点 10 刻内不重找；停下、换终点、换导航、NPC 没了时丢弃结果。别处直接调 `createPath` / `moveTo` 的（原版目标、飞行）仍是同步。服务端设置 `performance.asyncPathfinding` 可关。
- **区块段拷贝 `SectionSnapshots`。** 每维度 LRU 8192 段，原版 `PalettedContainer.copy()`；`LevelChunkMixin`（`setBlockState`）、区块加载 / 卸载作废，超过 200 刻重拷保底。
- **线程安全措施。** `GdynNpc.hooked` 在池子线程上返回 false（脚本钩子只在主线程跑）；`getPathfindingMalus`、`maxUpStep`、`getMaxFallDistance` 在后台寻路时返回下单时的值；`PathTypeCacheMixin` 让池子线程不碰原版共享的寻路类型缓存。`NpcNodeEvaluator` 通过 `PathWorld` 问建筑、门和挖掘速度（主线程 `PathWorld.live`，后台 `PathJob`），`Clearing.diggable/placeable` 改收建筑判断函数。
- **已迁移。** 脚本后台预编译、素材下载、外置素材目录扫描。
- **测量。** `/lordera workers`：池子状态、寻路下单 / 完成 / 丢弃数、平均耗时、每单段数。
- **没并行的。** 完整度、调度撮合、寻敌的循环里有脚本回调（`matches`、`DispatchPolicy`、寻敌策略），调度还要边分边记账，放到池子里就得在别的线程跑脚本，先不做。完整度可另做不靠线程的优化（按蓝图和旋转缓存格位）。

**Claude 交接 · 第三十三批（崩溃修复、刻耗时显示、后台完整度和寻敌、`Async`）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **崩溃。** 第三十二批让 `NpcNavigation.isDone()` 在后台找路时返回 false，原版导航每刻据此沿路走，路是 null 时空指针。改回原版 `isDone`，新增 `finding()` / `idle()`，`GroundMode.idle` 用 `idle()`。
- **刻耗时。** `TickTimePayload` 每秒发服务端最近 100 刻平均和最近 20 刻最慢一刻（毫秒），控制界面左上角挨着 FPS 显示（平均 ≥ 40 黄、最慢 ≥ 50 红），跟着 FPS 开关。
- **完整度。** 建筑没有脚本格位得分（`matches`）时，复核读区块快照在计算线程算，下一刻交回（同一座不重复下单，建筑没了或挪了丢弃）；有脚本回调的照旧在主线程。`Blueprints.completeness` 多了读任意 `BlockGetter` 的版本；`Dyeables` 的缓存改成并发表。
- **寻敌。** `Targeting.findAsync`：主线程按策略筛候选和排序（脚本回调），拍射线经过的快照，计算线程按顺序查前 8 个的视线，下一刻回调并复核 `candidate`。策略重写 `visible` 时当场查。`core:BasicCombat` 和攻击移动改用它；`Reactions.react` 延后反应时重新复核。
- **公开异步接口。** `api/script/Async`（`snapshot`、`run`、`findBlocks`，按区块段调色板跳段）和 `BlockSnapshot`（`find`、`clear`、原版 `BlockGetter`）。`SnapshotRegion` 实现 `BlockSnapshot`，一次最多 4096 段。
- **每个 NPC 的固定开销。** 阵营色原来每刻查一次阵营表，改成 `Factions.version()`（存档数据每改一次加一）变了才查。
- **推挤降频。** NPC 的原版推挤（每刻按碰撞箱查周围实体再互推）按离玩家的逻辑 LOD 降频：近处每刻、中距离每 2 刻、远处每 4 刻；上一轮碰着的实体达到 `pushCrowd`（默认 6）再翻倍、达到两倍翻四倍，最多每 8 刻，按实体 ID 错开。只在服务端；刚性 NPC（`canBeCollidedWith`）不降；`pushEntities` 的脚本钩子跟着降频。服务端设置 `performance.pushLod` / `pushCrowd`。
- **批量推挤（同步屏障）。** `NpcPush`：每个维度每刻 `LevelTickEvent.Post` 算一次 NPC 之间的推挤。主线程拍位置、碰撞箱、能否被推；计算线程（`parallelFor`）按 X/Z 网格链表分桶只查周围 3×3 格，每个 NPC 只写自己那格结果；主线程统一 `push` 并按同一次计数判挤压伤害。推力公式同原版 `Entity.push(Entity)`，一对实体双方各推一遍的效果保留。NPC 和非 NPC 之间由对方的原版推挤处理。挂了 `pushEntities` / `doPush` / `push` 钩子、在记分板队伍里、骑乘、刚性、无碰撞的 NPC 照原版自己推。降频档仍生效（不该推的那一刻不受力）。服务端设置 `performance.pushBatch`；`/lordera workers` 显示参与数和每刻耗时。移动碰撞（`Entity.move`）不动：它会触发踩方块、摔落这些原版回调，别的模组也常改它。

**Claude 交接 · 第三十四批（推挤降频与批量推挤、GPU 计算骨架）**。游戏内待验证。推挤见第三十三批的「推挤降频」「批量推挤」两条。

- **GPU 计算骨架（可选，默认关）。** `internal/gpu`：`GpuJob`（计算核名、工作组数、4 个整数参数、输入 / 输出 SSBO、同一件事的 CPU 版本）、`GpuBackend`、`Gpu.run / onGpu / onCpu`（GPU 不可用或出错退回线程池，结果格式一样）。客户端后端 `GlComputeBackend`：第一次用时在渲染线程建看不见的 OpenGL 4.3 上下文（不和 Minecraft 共享），交给「Lordera GPU」线程；每个任务上传 → 派发 → 插栅栏，不原地等，栅栏到了取回。计算核放 `assets/gdynworld/shaders/compute/*.comp`。专用服务器没有后端，走 CPU。服务端设置 `performance.gpu`。
- **自测。** `/lordera gpu`（状态）、`/lordera gpu test <份数> [迭代]`：同一计算在显卡和线程池各跑一次，比耗时和误差。
- **常驻缓冲。** `GpuJob` 按绑定号声明 `input`（这次上传）、`output`（取回）、`resident`（按名字常驻显存，只传改了的 `Patch`）。`Gpu.run(job, 没在显卡上跑成时的回调)` 让常驻数据的记账能作废重来。
- **批量视线 `GpuSight`。** GPU 开着时 `Targeting.findAsync` 不再各自开 CPU 任务，射线排进这一刻的批（按维度），`ServerTickEvent.Post` 交一次，每条射线一个线程逐格走（`sight.comp`）。方块按区块段编成每格 2 位（空 / 整格 / 不完整），每个维度在显存里一个 8192 段的槽位池（8 MB），哈希表按段坐标找；段快照对象没换（`SectionSnapshots` 没作废）就不重传。碰到不完整方块的射线交给 CPU 用同一份快照按原版形状精确算，结果和原版一致。射线用整数原点加相对坐标，远离世界原点也准。`/lordera gpu` 显示批数、射线数、交给 CPU 精确算的条数和最近一批耗时。

**Claude 交接 · 第三十五批（NPC 区块加载）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **`NpcChunkLoader`。** NeoForge `TicketController`（`gdynworld:npc_work`）。命令区有正在做的分支，或脚本 `ChunkLoading.keep` 了的 NPC，持有自己所在区块的票；离区块边 `margin`（默认 4）格内连邻块一起。位置键变了才改票，同一块按引用计数只登记一次。闲下来 100 刻放掉。每个主人（无主算一家）最多 `budget`（默认 256）张，超了不加载。票随存档，重启后旧票先留 600 刻等 NPC 接手，没人要的放掉。默认不给随机刻（`randomTicks`）。
- **脚本接口。** `ChunkLoading.keep / kept / held / loaded`；`KeepLoaded` 存在 NPC 存档里。
- **没做。** 超预算时按优先级（玩家命令、战斗优先）挤掉别的票；离线按时间补算。

**Claude 交接 · 第三十六批（寻敌改通知式、区块普查按事件维护、环形搜索）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。原则：不减少策略的自由度，`Policy` 的五个函数照旧全部生效。

- **区块普查。** `ChunkCensus` 改为按事件维护（`EntityJoinLevelEvent`、`EntityEvent.EnteringSection` 跨区块、`EntityLeaveLevelEvent`），查询直接读、不过期，不再每块做 `getEntitiesOfClass`。新增 `any(level, chunk)`。
- **环形搜索。** `score` 是默认（按距离）时，`Targeting.find / findAsync` 由近到远按区块环取候选，每环后把确定比下一环都近的按距离交出去；异步凑够前 8 个就停。重写了 `score` 的照旧全范围找完再排。
- **通知式等敌人。** `Targeting.onSighted(id, 优先级, (npc, 敌人) -> 任务)`；`TargetWatch`：闲着、比手上的事急的 NPC 登记在射程（加 24 格一圈）覆盖的区块上。叫醒：活体进区块、区块里 NPC 换阵营色、自己闲下来 / 换区块 / 射程变、`Factions.version` 变、策略换了、脚本 `Targeting.wake / wakeAround`；上次有候选但看不见或在外圈时 20 刻后再看；`Policy.recheck(npc)` 可要求定时。同一 NPC 两次至少隔 5 刻。`core:BasicCombat` 改用它，不再每秒轮询。
- **兼容提示。** `Reactions.onIdle` 仍是每秒轮询，文档改为只用于真要定时的事。

**Claude 交接 · 第三十七批（轮询改通知：寻路重算、建筑完整度、工地同步、文件热重载、阵营同步、区块战斗）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。原则：零抽象开销、上层不管下层怎么安排、不减少脚本自由度、简洁、贴着原版。

- **寻路重算。** 沿用原版的通知（`ServerLevel.sendBlockUpdated` → `shouldRecomputePath`），`NpcNavigation.recomputePath` 改成后台找、旧路接着走到新路送来；同一条路 20 刻内最多一次，正在找时又变了就找完再来一次。移动树去掉「每 20 刻看有没有进展、没进展就重找」：卡住交给原版导航的卡住检测，这一段走完才找下一段；没找到路 10 刻后再试，不每刻重找。跟随模式目标挪远仍是最多半秒重找一次。
- **建筑完整度。** `BuildingManager` 按区块建索引（`at(pos)`、新增 `near(中心, 半径)` 都走索引，不再遍历全部建筑）。`LevelChunkMixin.setBlockState` 通知范围包含这格的建筑、区块加载、新建、蓝图重载时才复核；默认格位得分的建筑方块没变就不算。脚本写了 `matches` 的照旧轮流复核（它可能读方块以外的东西）。到期、拆除、损坏让住户出来这些慢维护仍每秒轮流看几座。
- **工地同步。** 去掉每 10 刻重建 ID 集合、有施工就每 2 秒强制重发：工地新建、结束（`Groups` 移除时）、进度、加入退出、施工队背包变了（`GdynNpc.onBackpackChanged`）才标脏。
- **文件热重载。** `internal/concurrent/FileWatch`：操作系统的目录变更通知（Windows / inotify）叫醒后台线程记标记，主线程只读标记。外置脚本、服务端着色器、外置素材不再每 1～2 秒在主线程遍历目录。
- **阵营和 OP 显示同步。** `PlayerInfoSync` 原来每刻拼全部玩家和关系表再比对；改为 `Factions.version` 变了、有人进出、`PermissionsChangedEvent` 时才发。
- **反应。** `Reflexes` 按事件分表，没人登记 `onIdle` 时闲着的 NPC 每秒那次问话直接跳过。
- **区块战斗。** `core:BasicBattle` 每个战斗者只看自己寻敌范围（至少 24 格）里的候选（区块普查），不再对整场战斗的所有活体各问一遍；候选仍逐对按策略 `candidate`。
- **住户显示。** 每个玩家只看附近区块的建筑。

**Claude 交接 · 第三十八批（光影包退回原版渲染）**。`compileJava` 和 `compileGameScriptsJava` 通过，没装光影测过。

- **`internal/client/RenderMode`。** `custom()` = 客户端设置「自定义渲染」（`customRendering`，默认开，Esc → 领主纪元设置）开着且没在用光影包。光影包用 Iris 公开接口 `IrisApi.isShaderPackInUse()` 反射问，不加依赖，没装 Iris / Oculus 当没开。
- **退回的东西。** NPC 合批（`NpcBatch`）不接管、照原版缓冲画；模型效果（`ModelFxClient`）不画，皮肤和装备照原版画；世界着色器里要拷画面的扭曲效果在开光影时跳过，其余照画。

**Claude 交接 · 第三十九批（编译提示、P0 修复、深层改树、建筑执行器、P1、落点标记、远处特效闪烁）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **编译提示。** 服务端重载脚本开始时给 OP 发一行灰字；客户端脚本后台编译时左下角提示「正在编译」，编好再提示加载了几个。
- **P0 修复。** 攻击移动修饰只包普通移动、不包跟随（`Movement.following()`）；`CastTask` 走过去阶段按移动节点报部位，快照能展开走位 / 技能节点；供需快照里 NPC 的需求和供给按实时位置；`@Effect` 「写了没有」改为用 ASM 读类文件里实际写出的注解成员（写了默认值也算写了）。
- **快照展开。** `Groups.Joining`（成员子树）、`CastTask`、`UtilitySelector`（活动节点）、`MoveTree.Drive`（步骤）都报 `children()` / `expanded()`。
- **技能参数进参数表。** 技能返回的子树外包 `withParams`，子树里 `Exec.board().get(Tasks.SKILL)` 读这次的 `SkillTarget`。
- **深层改树。** `Behaviors.replace(根, 节点ID, 旧 -> 新)`：组合节点下的 `Live` 格子记下待换节点，下一次推进时（安全点）停旧开新，父节点的子数组不动。经仲裁的入口 `Executor.swap`（`Edit.Op.SWAP`、`edit.nodeId()`），脚本用 `Tasks.swap` / `BuildingTasks.swap`。执行器只有一个分支时不建候选表、不排序（最常见的情况）。
- **建筑执行器。** `BuildingInstance.exec()` 第一次要时才建，`BuildingManager` 只推进有活的（没活了移出，下次下树再进来），建筑移除时整个清掉。脚本入口 `BuildingTasks`（`order`、`resident`、`removeResident`、`swap`、`stop`）。建筑的部位位由脚本自己定。
- **P1。**
  - 住户换职位：右键住户头像，`BuildingBasics.Leave` 带 `swap`，出来后把「回同一座、换到下一个有空位的职位」插队首（`Tasks.front`）。
  - I 键先看虚选：指着的 NPC、左栏建筑格 / 住户头像、世界里指着的建筑，都没有再按正式单选。
  - NPC 近看空心：皮肤改用原版人形怪的镂空渲染（`entityCutoutNoCull`），不用玩家模型默认的半透明。半透明合批后按面排序，袖子外层和手臂贴得很近的面会排错。没复现过，待游戏内确认。
  - 建筑阵营三角缩到 4 行，描边改成半透明细线。
  - 没做：I 详情统一方形布局、按需同步需求和预约进度。
- **落点标记 `ReleaseMarkers`。** 写在选择树上（`SelectionSpec.markers`），跟树一起发到客户端；客户端每帧按已选参数算位置并画圈：`at`、`follow`、`averageOf`、`casters`，带 `when`、`needs`、`radius`、`color`。只对显式写了选择树的技能生效（隐式单目标瞄准不走选择会话）。
- **攻击命令被排到后面。** 战斗树的效用选择器开始前报全程部位 0，攻击命令和谁都不冲突：替换时顶不掉正在做的事，被排在后面等腿和手（像按了 Shift）。`UtilitySelector.fullBody()` 改为腿（战斗都要走位；具体哪招要手由那一招自己报）。左上角刻耗时单位改为 ms/t。
- **远处着色器弹幕闪烁。** 原因：每帧只画最近 64 个，弹幕多时（球加尾迹）名额边上的远处实例一帧有一帧没。改为名额 160、名额和 96 格边界都带滞回（上一帧画了的距离按近 20% 算、边界放宽 1.15 倍），画的时候从远到近、同距离按句柄，叠加顺序稳定。

**Claude 交接 · 第四十批（NPC 名字与标签、统一生成、投射物、防连放、音效库、粒子库、数据驱动特效）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **名字和标签。** NPC 数据表加了名字列（在场时镜像原版自定义名，室内和未加载也能读写）和标签列（按 ID 升序的整数数组，跟着存档，经实体数据同步给客户端，`NpcTags.tagged` 反查）。复制库记录带名字和标签。
- **统一生成 `NpcSpawn`。** `spawn` / `virtual`（只建数据，存在主世界存档 `lordera_virtual_npcs`，`NpcData.materialize` 放出）/ `into`（直接作为住户）。`SpawnReason`，全局修改点 `tree:lordera:npc/spawn`（原版途径经 `finalizeSpawn` 也过）。召唤者、寿命、召唤者死亡连带消失都在数据表里（到期用优先队列，每刻只看队首；`LivingDeathEvent` 通知）。复制库、粘贴、墓档复活已改用它。
- **投射物。** `CustomProj` 加设置（重力、阻力、寿命、穿透、命中间隔、弹跳）、回调（`onLaunch` `onHitEntity` `onHitBlock` `onExpire`）、运动 `Motion`（追踪、加速、摆动、环绕、回旋）和原版箭变体 `arrow(...)`（新实体 `gdynworld:script_arrow`）。回调参数改为 `Proj`；暂存区迁回时 `onHit(level, ThrowableItemProjectile, HitResult)` 拆成 `onHitEntity` / `onHitBlock`。空物品外观不再默认画雪球。
- **防连放。** `UtilitySelector` 选中后按招减分、窗口内恢复（`withRepeatPenalty`、`Choice.key`）。
- **音效库 `Sounds`。** 内置走原版放音包；外置 `server:sounds/x.ogg` 走 `AssetSync` 清单和按需下载，客户端用原版 `JOrbisAudioStream` 流式播放；循环音效按实体登记，开始追踪时补发。
- **粒子库 `Particles`。** 新粒子类型 `gdynworld:sprite`（贴图内置外置同写法，颜色、大小、寿命、重力、帧、发光）。
- **数据驱动特效。** `Vfx` 改为 JSON 定义（内置数据包 `lordera_vfx`，外置 `gdynworld/vfx/`，表达式编译成函数），原来 13 个特效改成内置定义，Java 方法只是简写。`/lordera vfx <ID>` 试任意定义。`/lordera asset url` 支持 `sound`、`particle`。

**Claude 交接 · 第四十一批（渲染第一阶段、表现事件、内置 HUD 脚本、建筑优先开关）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。原则：核心只开放底层能力，表现全部写在客户端脚本里。

- **着色器。**
  - `Shaders` 加真 3D 形状 `sphere` `dome` `cylinder`（`top` 圆台）`torus` `ring`，按参数缓存网格。
  - `Look.texture(采样器, 贴图)` 绑内置 / 外置贴图；`Look.uniform(名字, 值...)` 设自定义 uniform。
  - 内置 uniform：`Center` `CameraPos` `InvProjMat` `InvViewMat` `SunDir`，`DepthSampler` 每帧最多拷一次深度。
  - 内置顶点着色器多给 `fragPos`（相对镜头）。顶点改成相对镜头直接上传，姿态矩阵并进模型视图。
- **客户端脚本渲染。**
  - `ClientScript.renderStage(Stage, WorldDraw)`，6 个阶段，没重写的不调。
  - `Mesh`：球、穹顶、圆柱、圆环体、平圆环、丝带、自加三角形。`ClientShaders.mesh` 常驻，`WorldDraw.shaderMesh` 每帧现画。
  - `WorldDraw.afterimage` 画残影（原版实体渲染器，`NpcRenderer.ghostPass`）。
  - `ClientBones`：人形 NPC 骨骼点的世界坐标，渲染器末层按需记，只记有人问过的。
- **镜头和环境。**
  - `ClientCamera`：视野脉冲、晃动、歪头、顿帧（客户端 `tickRateManager` 冻结，最多 500 毫秒）。
  - `ClientEnv`：雾色、雾距离、天空色，天空色走 `ClientLevelMixin`。
  - `ClientMusic`：背景音乐，`SelectMusicEvent` 让原版音乐让路，淡入淡出。
  - `NpcLook.scale`：原版 `SCALE` 属性，可按来源临时叠倍数。
- **表现事件。**
  - `ScriptEvents`（服务端 → 客户端脚本的通用频道）、`ClientEvents.on/emit`、`HudDraw`。
  - `Hud` 是现成频道：`popup` `mark` `cast` `emote` `banner` `fov` `hitstop` `shake` `env` `music`。
  - 删掉 `SayPayload`、`BarkBubbles` 和客户端设置里的台词两项；`Gdyn.say` 改发 `lordera:say`。
- **内置客户端脚本 `core:BasicHud`。** 画以下全部内容，参数可关：
  - 气泡、生命条（白色延迟条）、伤害 / 治疗飘字。
  - 读条、表情、点名准星、横幅。
  - 镜头事件（按距离衰减）、区域氛围（边缘渐变、淡入淡出）、音乐。
  - `core:BasicCombat` 发现敌人时冒「!」。
- **建筑优先开关。** 控制模式按 Caps Lock（可改键，界面动作 `lordera:building_first`）切换：开着时所有选建筑的地方（左键选中、右键、长按交互、悬停提示、瞄准）都按射线和建筑范围求交，取最近的一座，建筑塌了、方块空了也能点中；关着按点中的方块。统一入口 `ControlPick.building`，射线求交 `ClientBuildings.alongRay`，脚本读 `ClientView.buildingFirst()`。
- **没做（第二阶段）。** 多 Pass 渲染目标、副相机和传送门。

**Claude 交接 · 第四十二批（玩家行为树、玩家技能界面、外置蓝图）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **玩家执行器。** `PlayerExec`：每个玩家一个和 NPC 相同的 `Executor<ServerPlayer>`，部位仲裁、守卫、计时、并行都一样。只推进有活的；死亡全部撤掉，退出清掉。
- **技能返回行为树。** `Skill.task` 的返回类型改为 `Behavior<?>`：NPC 技能照旧返回 `Node`，玩家技能返回 `Behavior<ServerPlayer>`，成功结束才扣消耗、进冷却。
- **断输入，不改原版移动。** `PlayerControl` 把占着的部位和路线发给本人。客户端 `PlayerControlClient` 只在原版读完键盘后的 `MovementInputUpdateEvent` 里改输入：
  - 腿被占：键盘移动断掉；有路线就把路线换算成前后左右的输入，镜头不动。
  - 手被占：取消 `InteractionKeyMappingTriggered`。
  - 玩家的移动和物理仍是原版客户端算。
- **玩家寻路。** `PlayerPaths` 用每个维度一个不进世界的 NPC 替身跑 NPC 的寻路（门、建筑权限、踏面都一样），返回路点。
  - 节点在 `PlayerTasks`：`goTo`、`runTo`、`approach`、`follow`、`root`，以及 `order` / `replace` / `resident` / `stop`。
  - 退格（`player_cancel`）中止。
- **技能界面。** 核心只留输入（`PlayerSkillInput`：Z X C V、鼠标侧键 5 打开界面 `player_skills`、退格中止）和数据 `ClientPlayerSkills`（技能槽本机记住）。
  - 原来核心画的技能栏（`PlayerSkillBar`）删了。技能栏、自动行进提示、技能界面都在内置客户端脚本 `core:PlayerHud`。
  - 鼠标 5 只在手持建筑法杖时被法杖占用（法杖取消事件），其余时候开技能界面。
- **外置蓝图。** `ExternalBlueprints`：服务端 `gdynworld/blueprints/路径.nbt` 是 `server:路径`，所有存档通用。
  - 每个外置蓝图自动登记成建筑类型，旁边的 `.json` 写名字、分类、住户、仓储、领地、用途。
  - 文件监听重读，删文件撤类型；`Blueprints.reload` 对外置蓝图从文件读、校验过才换。
  - 法杖保存改写到 `gdynworld/blueprints/buildings/`。
  - OP 命令 `/lordera blueprint list|reload|delete`。
- **没做。** 玩家脚本宿主在死亡重生时仍重建（冷却会重置）；分组（`Group`）的行为是 NPC 节点，玩家不加入。

**Claude 交接 · 第四十三批（敌我统一、脚本按原版继承分层、原版生物和玩家的回调入口）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **敌我 `Sides`。** NPC、玩家、原版和模组生物统一一个归属和关系入口。NPC 默认只主动打敌对阵营（NPC 和玩家都算），原版生物（包括怪物）、无主、中立、同阵营、盟友不主动打；被打还手改走寻敌策略的 `retaliate`（默认不是自己人、盟友就还手）。原来「玩家一律不算敌人」导致 NPC 不理敌对玩家，已修。脚本可用 `Sides.set` 给原版生物设阵营，驯服的跟主人。
- **脚本分层。** `LivingScript<E>`（任何活体）→ `PlayerScript` / `MobScript<E>`（任何 `Mob`）→ `NpcScript`（`extends MobScript<GdynNpc>`）。宿主按实体所在层收脚本，挂载、技能、参数、冷却、`@Update` 都走同一个 `build`。默认启用的只自动挂到 NPC（玩家脚本到玩家）。编辑器按层列出能挂的脚本。
- **存储。** `LivingEntityMixin` 给每个活体加挂载列表、宿主、回调表字段（`ScriptCarrier`），列表跟着实体存档（`LorderaScripts`）。玩家原来存在持久数据里的挂载列表改到这里，死亡重生抄过去（冷却跟着走）。进出世界建 / 卸宿主，没挂过脚本的原版生物直接跳过。`Mounts`、`MountEdit`（`npc()` 改为 `target()`）收任何活体。
- **回调入口。** `VanillaHooks` 登记原版生物和玩家也有入口的回调，和 NPC 同名回调共用编号；`LivingEntity` / `Mob` / `Entity` 上用 MixinExtras `@WrapMethod` 包住原版方法，没挂脚本只判一次空。规则、维度脚本的钩子只作用在 NPC 上。写了这一层没有的回调挂载时报错。
- **顺带修的。** 内置 `BasicViews` 还引用已删的 `PlayerSkillBar`，脚本编译失败。
- **没做（下一批）。** 原版生物的执行器（往 `goalSelector` 塞目标）、移动节点按执行者类型统一（并掉 `PlayerTasks` 的移动节点）、效用选择器和技能在原版生物身上跑、控制模式可选的框选原版生物开关、公开接口（动画、移动方式、模型效果）按实体类型适配。

**Claude 交接 · 第四十四批（原版生物执行器、通用移动 `Go`、`Orders`、控制模式指挥原版生物、文档核对）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **原版生物执行器 `MobExec`。** 任何原版和模组 `Mob` 第一次被下树时建一个和 NPC 相同的 `Executor<Mob>`，往原版 `goalSelector` / `targetSelector` 各塞一个最高优先级目标：占着腿时原版移动类目标让开，命令区有活时原版不自己换目标；没活原版 AI 照常。只推进有活的；死亡、卸载、换维度撤掉。`Execs.of(实体)` 统一取 NPC、玩家、Mob 的执行器。
- **`Orders`（取代 `PlayerTasks`）。** `order` / `front` / `queue` / `resident` / `removeResident` / `stop` / `busy` / `held` 收任何实体；`Tasks.order` 这些 NPC 写法改为转调它。
- **通用移动 `Go`。** `to` / `runTo` / `approach` / `follow` / `root`：开始时按执行者分派，NPC 走移动子树、玩家走原 `PlayerTasks` 的路线控制（移到 `internal/player/PlayerMove`）、Mob 走自己的原版导航（`MobMove`）。到没到、目标在不在在这一层统一判断。
- **技能在原版生物和玩家身上放。** 技能返回的树统一包 `Committing<A>`（删了 `CastTask.Committing` 和 `PlayerSkills` 里的重复包装）；被动技能返回的树按自主任务交给拥有者自己的执行器。玩家的物品消耗扣物品栏（创造不扣）。`UtilitySelector` 仍只给 NPC（改签名会动所有战斗脚本）。
- **控制模式指挥原版生物。** 客户端设置「框选原版生物」（`selectMobs`，默认关）：框选顺序 NPC → 玩家 → 生物，几类互斥，选中画方框。右键地面移动、右键活物攻击（`MobAttack` 设原版攻击目标）、停止键、Shift 排队，经 `MobOrderPayload`；服务端只许 OP 或同一方（`Sides.key`）指挥，128 格内。
- **文档核对修的。** `ScriptFiles.STARTER` 还在找已移到 `test/script-staging/` 的 9 个示例和建筑脚本，改为只生成 README 和语言文件；README 第 15 节、`CustomBeam` 和玩家技能两处示例说明改为指向暂存区；删掉不存在的 `@NPCHook` 和已删的技能 `when` 的说法；`CLAUDE-HANDOFF` 审查表里第三十九批已修的四项（攻击移动不套跟随、施法接近部位、供需读活位置、注解默认值）和深层改树、建筑执行器改为已修；执行清单第 2 项改为已修待验证；跨区块索敌一行的 `AreaTask` 改为 `Coordinator`。
- **没做。** 动画、模型接口按实体类型适配（用户说先不做）；`UtilitySelector` 泛化；原版生物的命令格按钮、任务栏显示。

**Claude 交接 · 第四十五批（处理 Gemini 反馈、玩家技能栏、吸血和被盯上的通知、文档整理）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **Bug。** `lightning.fsh` 分叉遮罩乘到亮度上；玩家读条技能在途时不能再放（`SkillEntry.inFlight`，提示「正在施放」），放出和扣冷却后马上推送技能栏。
- **头顶条。** `ViewProjector` 存渲染实际的模型视图矩阵；`HudDraw.bar` / `segment` 按小数平移，GUI 放大时不跳格。
- **玩家技能栏。** 2 页 × 6 槽，Alt + 1～6 放、反引号切页（可改键），`core:PlayerHud` 画在右下角；准星没指中时吸附视线 ±13° 内最近的敌人（`ClientPlayerSkills.softTarget`）。
- **新接口。** `Lifesteal.of` 和修改点 `lordera:combat/lifesteal`；`Targeting.onTargetChanged`（原版 `setTarget` 的事件，不轮询）。
- **性能。** `ShaderFx` 每帧复用缓冲、原始类型排序；`UpdateScheduler` 先判到点再建对象；住户脚本对象每分钟清一次（看所有维度）。
- **文档。** COLLABORATION 新增[请求状态总表](#请求状态总表2026-12-10-按代码逐条核对)，替换「容易漏看的已有请求」；CLAUDE-HANDOFF 审查表分成「已修待验证」和「还没做」。

**Claude 交接 · 第四十六批（自治第一阶段：转换与转换图）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。设计见 [自治设计](docs/AUTONOMY-DESIGN.md)。

- **转换 `Process`。** 取代 `Needs`、`Offers`、`Recipe`（已删）：每次吃什么 → 每次出什么、`runs` 想做几次、输入 / 产出渠道、上门服务、任务类型 `work`、在这里做的 `ticks` / `role` / `station`。建筑和 NPC 脚本都只剩一个 `processes(owner, Processes out)`。
- **调度读法。** 需求 = 每种输入 `每次 × runs - 手上有`；库存类产出按建筑实际库存给，状态 / 服务 / 劳动类产出按凑得齐的次数给。`SupplyDemand.Demand` / `Supply` 改成直接带资源、数量、渠道和来源转换，`Demand.cause` 记急迫从下游哪种产出传上来（逐层减一，最多 4 层）。
- **转换图。** 和调度共用一本通知式的账，来源重算时更新索引：`Processes.producers` / `consumers` / `all` / `of`（只读，创造附属可以直接拿来画）。
- **生产。** `Production` 只做建筑声明的、写了 `ticks` 的转换，不读原版工作台和配方表；工位 `station(方块)` 在选的时候查建筑范围；只有正在做的那条对外要原料（取代生产往黑板登记需求）。`ProductionSkill` 不用再重写 `production()`。
- **迁移。** `core:Builder`、`Tasks.need` 的上报（改为一条只有输入的转换）、两份脚本说明；战斗附属的 `CombatEnergy`、`ResidentialRest` 已按新接口改（Codex 请复核）。暂存区脚本迁回时 `needs` / `provides` / `Recipe` → `processes` + `Process`。

**Claude 交接 · 第四十七批（自治第二阶段：任务类型、愿不愿意打分）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **任务类型 `Work`。** 内置挖掘、伐木、搬运、建造、生产、战斗、巡逻、治疗、休息、进食、社交，前五种算劳动；附属 `Work.register` 加。语言键 `work.lordera.*`。
- **打分 `Consider`。** 修改点 `lordera:decide/score`：附属按任务类型、来源（阵营派的 / 自己的打算）、转换、急迫、距离乘倍率或否决。否决或低于 0.05 不做；调度挑人加 `16 × ln(分数)`；自主按分数调急迫（不超过玩家命令）。每个 NPC 记最近 8 次（`Consider.recent`），创造附属可直接读。
- **接入。** 主调度器（`core:BasicDispatch`）派上工、搬运、上门前打分；`Autonomy.propose` 多了带任务类型的重载；看见敌人去打（`Targeting.onSighted`）按 `COMBAT` 打分；闲着时的反应打分。玩家命令、被打还手、施工队自己取料不打分。
- **没做（第三阶段）。** 执行器分支记住任务类型、任务结束事件、职业框架。

**Claude 交接 · 第四十八批（自治第三阶段：任务结束事件、自动职业框架）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **分支记住任务类型。** `Branch.work`（没写时问树：`CastTask`、技能外包层、加入分组的节点都报技能声明的 `@Effect(work)` / `Skill.work()`）。调度的搬运、修建筑、上门，`Autonomy.propose`、看见敌人、闲着时的反应都写上。内置攻击、巡逻、挖掘、快速建造已标类型。
- **任务结束事件 `WorkDone`。** 命令区带类型的分支开始过、结束时发：类型、结果、原因、用了多少刻、谁让做的。常驻区不发。
- **职业 `Professions`。** 新增字符串数据列 `Column.Strings` / `NpcData.stringColumn`；职业列和锁定列存档，启动时登记。职业是任务类型偏好表，`Consider` 自动乘（最低 0.15）。`change` 自动转（锁定不转）、`set` 直接设、`onChanged`。经验和转职时机归附属。
- **I 详情。** 显示职业，能指挥的人可以锁定 / 解锁。为此加了通用的界面操作：`ClientViews.act` → `RuleScript.viewAction`（`ViewNet.Request` 多了 `action`）。
- **设计补充。** 建筑可以归 NPC 所有（双向表、死后默认留给附属处理），写进 [自治设计](docs/AUTONOMY-DESIGN.md)，第四阶段做。

**Claude 交接 · 第四十九批（自治第四阶段：私人财产）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **建筑的 NPC 所有者 `Properties`。** 和阵营归属、住户分开。`give` / `take` 改，建筑存档记所有者，NPC → 房产的反向表在 `BuildingManager` 里随建筑增删和读档重建，发 `onChanged`。
- **房主死亡。** `GdynNpc.die` 确认死亡后标遗产、发 `onOwnerDied`，不改归属；墓档复活撤掉遗产标记。
- **默认规则。** 私宅入住（`Housing.mayLive`）、存放、取出（`BuildingBasics`）默认只有房主，修改点 `lordera:property/access`。主调度器不从私宅搬、不派别人上门写在脚本 `core:BasicDispatch`（`privateOk`），核心 `Logistics` 不管。
- **`Holdings`。** 统一的持有者移动入口，修改点 `lordera:economy/transfer`（改数量、否决）和事件 `onTransfer`。搬运（`HaulTask` 取货、交到人手上、放下）和建筑存取（`Interactions.deposit / withdraw`，按组保留物品组件）都改走它。`store` / `retrieve` 寄放并登记引用（建筑存档 `Deposits`）。`Tasks.deposit / withdraw` 和 `Interactions.StorageAction` 多了建筑参数。
- **I 详情「财产」。** `core:BasicViews` 列房产（遗产标红）和寄放（被别人拿走按实际库存封顶标红）。点一条在世界里高亮还没做。

**Claude 交接 · 第五十批（调度补人、试玩生产链）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **缺人需求。** 建筑里写了 `ticks` 和 `role` 的转换，职位有空位时 `Logistics` 发 `Res.staff(职位)` 需求（数量 = 容量 - 在岗）。`SupplyDemand.canStaff` / `staff` 派人走 `EnterBuildingTask` 入职；路上的人从 `wanted` 扣掉，没进去复用上门的退避。
- **调度脚本。** `core:BasicDispatch` 遇到缺人需求不找供给，按策略分数加 `Consider`（任务类型取转换的 `work`，默认 `PRODUCE`，职业偏好生效）挑附近的人，一轮补满空位。
- **试玩脚本。** `run/gdynworld/server_scripts/demo/DispatchDemo.java`：原石提炼厂 4 圆石 → 1 铁粒，铁匠铺 9 铁粒 → 1 铁剑，生产建筑不共享原料只给产出。Codex 迁回 `StoneRefinery`、`BlacksmithForge` 时可以删掉它。
- **还没做。** 没活时在岗的人不会自己出来；产出没人要时堆在建筑里；`Production.producers` 反查生产方、搬运失败退避。

**Claude 交接 · 第五十一批（技能语义）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **标签 `SkillTags`。** 标准标签不带命名空间（`attack` `melee` `ranged` `heal` `buff` `debuff` `control` `defense` `mobility` `summon` `magic` `area` `projectile` `utility`），近战、远程算攻击，控制算减益。附属用 `register(id, 语言键, 上级...)` 加，上级闭包缓存。`Skill.hasTag` 认下级。语言键 `skill_tag.lordera.*`。
- **查询。** `Skills.of / withTag / has` 收任何活体（NPC、玩家、挂了脚本的原版生物，`ScriptRuntime.skillsOf`）；`Skills.near` 按范围查。
- **限时修饰 `SkillAuras`。** 按「实体 + 来源 + 属性」一条，再施加只刷新数值和截止，到期队列自动撤；施加时撤掉已经不在的技能上的那条。
- **事件。** `Skills.onUsed`，在 `ScriptRuntime.commit`（扣消耗、开始冷却）时发，没人听直接返回。
- **界面。** `SkillState` 同步标签，技能按钮悬停提示列出标签名。
- **内置。** `BasicCommands` 的移动标 `mobility`、攻击 `attack`、挖掘和快速建造 `utility`。Gemini 的脚本已经在用 `attack`、`ranged`、`heal` 这些字符串，直接对得上；`ultimate`、`morph`、`movement` 这些没登记，能用但没有上级和显示名，建议改成 `mobility` 或登记。

**Claude 交接 · 第五十二批（开始施放事件、躲闪和蓄力射击示例；`onCast` 已由第五十三批的预告取代）**。`compileJava` 和 `compileGameScriptsJava` 通过（两个示例临时放进脚本目录编译过），游戏内待验证。

- **`Skills.onCast`。** 执行者开始跑技能的树时发（`Committing.start`），马上生效的技能在生效前一刻发，带这次的 `SkillTarget`。和 `onUsed`（生效时）分开。
- **示例（创造附属 `creation-expansion/run/client/gdynworld/server_scripts/demo/`）。** `Dodge`：听 `onCast`，被远程或范围攻击瞄上时用自己的位移技能 `Sidestep` 侧跳（冷却 60 刻、不占手脚、听令不躲），只按被瞄的人查自己的技能，不轮询。`ChargedShot`：选招里挑，蓄力开始锁定敌人位置并画预警线，16 刻后朝锁定点射箭。两个都挂到 NPC 上就能对打看效果。注意根 `.gitignore` 的 `run/` 会忽略这个目录。

**Claude 交接 · 第五十三批（技能预告 `Intents`、标签改位、默认预警画法）**。`compileJava` 和 `compileGameScriptsJava` 通过（三个示例临时放进脚本目录编译过），游戏内待验证。

- **取代第五十二批的 `Skills.onCast`（已删）。** 技能开始放不等于要打过来了：一个技能可以有好几段。现在由子行为发预告 `Intents.announce(IntentSpec, 施放者, 位置, 朝向, 刻数)`，一份声明管三件事：客户端画面、AI 的 `onThreat`、落地时的命中（`Intent.hits()`，和画的是同一个形状）。
- **声明 `IntentSpec`。** 形状（`IntentShapes` 的单体、圆、环、线、扇形，或者实现 `IntentShape`）、标签、外观（默认 / 自己的着色器 / 客户端脚本画法 / 不画）、谁看得见（全部、自己一方、被打的、都不、自定义判断）、AI 知不知道。静态常量，所有施放共享。
- **运行时（`IntentTable`）。** 各列数组，句柄 = 代数 | 槽位，结束时代数加一、槽位复用（数组格子当池子用，没有对象）。落地和反应挂 256 格时间轮，到点核对时间和代数，改过时间的旧项自然作废。每刻末尾一起同步、通知。行为树节点 `Intents.during(ref, 预告, 子节点)`：被打断撤回。
- **AI。** `LivingScript.onThreat(自己, 预告)`（新回调位 `THREAT`）：按覆盖区块（最多 81 个）找区块普查里的实体，只调写了它的挂载；没有任何脚本写它时不找人。`Intent.react(实体, 提前刻数, 动作)` 约反应，同一人同一 key 再约是替换。
- **客户端。** `IntentNet`：声明每人每版本发一次，之后只发位置和时间，进度客户端算。声明了着色器的直接交给 `ShaderFx`（新增 `playFrom` 按原开始刻）。其余由 `ClientIntents.shape / look` 登记的画法画（`ClientScripts` 在 `renderWorld` 后调）。内置客户端脚本 `core:BasicTelegraph`、着色器 `gdynworld:telegraph`。
- **标签改位。** `SkillTags.bit`、`TagSet`（不可变，按位判断，登记变了按版本重算），`Skill.Spec.tagSet()`。新标准标签 `unavoidable`。登记表进服同步给客户端（`IntentNet.Tags`）。`Shaders.writeLook / readLook / copyOf` 抽出来共用。
- **示例**（创造附属 `demo/`）：`ChargedShot`、`Dodge` 改成预告写法，新增 `TripleStrike`（扇形 → 直线 → 必中的圆，第三段用 `gdynworld:shockwave` 外观）。
- **限制。** 预告开始后才进入 96 格的玩家看不到这一次；自定义形状在客户端 `ClientIntent.covers` 只认目标。

**Claude 交接 · 第五十四批（核对 Gemini 的六条挑刺）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **修了的。**
  - 玩家技能在途计数：分支还没开始就被顶掉、撤掉时不调 `stop`，在途数不减，技能一直显示「正在施放」。改为挂在分支的 `onEnd` 上释放（开没开始都调，只减一次），释放时马上推送技能栏。扣冷却时本来就马上推送。
  - `Targeting.onTargetChanged` 只听原版 `setTarget`，攻击任务只锁定（`TargetIndex.lock`）不调 `setTarget`，收不到。锁定变了也走同一个通知；原版目标已经是它时不重复发。`TargetIndex.lock / unlock` 改收实体。
  - `Lifesteal.of` 加带 `TagSet` 的版本，`Heal.tags` 给改写方区分来源。
  - `Consider.scale` 不再每次 `String.format`，修正项存成 `Consider.Factor(why, factor)`，要显示时才格式化。
- **没改的。**
  - 满血判断的浮点误差：原版 `setHealth` 按上限夹紧，回满时生命值正好等于上限，不会差一点点。
  - `CombatEnergy` 还没按精力给 `Consider` 打分：属于战斗附属（Codex），按 `Consider` 注释里的例子加 `@Around("tree:lordera:decide/score")` 就行。
  - 「缺铁匠铺就自动规划去建」、互斥方案回溯、资源类别（任意食物、任意燃料）：设计上的下一步，不是缺陷。资源类别值得做，单独再定。

**Claude 交接 · 第五十五批（空位池、限时挂载改成原版药水效果、效果脚本）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **空位池 `SlotPool`。** 只能启动时注册的东西统一这样做：启动时先注册一批通用条目，脚本运行时按自己的 ID 占一个，哪个 ID 占了哪个位存在世界存档（`SlotAssignments`，主世界 `lordera_slots`，占了不让）。数量在 `config/gdynworld-slots.json`；用到四分之三下次启动翻倍，用完这次失败、红字提示 OP、下次启动翻倍。客户端连上空位更多的服务器时（`RegistryManagerMixin`）记下服务器的数量，重启客户端就对上。以后属性、物品等按同一套加池子。
- **效果空位。** `EffectSlots`：增益、减益、中性三池各 64 个（`gdynworld:effect_buff_N` / `effect_debuff_N` / `effect_neutral_N`）。`SlotEffect` 只是挂名，名字、颜色、图标按绑定的脚本，绑定按存档填、同步给客户端（`EffectSlots.Sync`），客户端图标由 `EffectIcons` 画（物品、内置或外置贴图、色块）。
- **限时挂载不再自己计时。** 删掉 `ScriptRuntime` 的到期队列（`EXPIRIES`、`tickExpiries`、`enableFor`）。`Mounts.enableFor` 改为加原版效果（`ScriptEffects.apply`，多了带等级的重载），`LivingEntityMixin` 在原版 `onEffectAdded` / `onEffectUpdated` / `onEffectRemoved` 处挂、刷新、摘脚本，原版所有移除方式（到期、`/effect clear`、牛奶、驱散）都算。截止刻仍记在挂载实例里，只是记录。`Mounts.remove` 和抵消摘掉效果带来的挂载时连效果一起去掉；读档时效果已经不在的不挂。再施加照原版规则（更高级或同级更久才换），不再是「刷新成现在起 N 刻」。
- **效果脚本 `EffectScript<E>`。** 继承 `LivingScript`，多了 `color()`、`icon()`（加载时读一次）、`onStart` / `onRefresh` / `onEnd(…, expired)`。进哪个池子看 `@Script(tags)`：`debuff` 及下级减益、`buff` 增益、其余中性。普通脚本用 `enableFor` 也变成效果。
- **统一放在 `internal/slot/`。** 通用的池子、存档和 `/lordera slots` 总览在这一层，每种一个子包（`effect/`），加新种类的步骤写在 `package-info.java`。
- **命令。** `/lordera effect give <实体> <脚本ID> [秒] [等级]`、`clear <实体> [脚本ID]`；`/lordera slots` 看所有池子。`Mounts.effect(实体, 脚本ID)` 读等级和剩余时间。
- **暂存区。** `LightningParalysis` 的 `Mounts.enableFor` 签名不变，迁回后会出现在效果栏。

**Claude 交接 · 第五十六批（规则脚本改配方、标签、掉落）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **接口。** `RuleScript.recipes(RecipeEdits)`、`tags(TagEdits)`、`loot(LootEdit)`；没写的脚本不调（新回调位 `RECIPES` / `TAGS` / `LOOT`，`ScriptHost.HOOKS` 改为 16）。
- **配方。** `DataEdits` 的重载监听排在原版配方后面，记下数据包原来的配方，在新表上按脚本改；脚本重载后从记下的重新算，`replaceRecipes` 后发配方包和配方书。支持删（ID、产出、类型、条件）、有序、无序、熔炉，以及按 JSON 加任何配方类型。
- **标签。** 原版绑好标签后（`TagsUpdatedEvent`，数据包加载）作废记录；改哪个注册表先记下它原来的标签，加上改动后 `bindTags`，上次改过、这次不改的还原。脚本重载后自己发标签包，并补发一次 `TagsUpdatedEvent` 给别的模组。条目可写对象、ID、`#标签`。
- **掉落。** 全局战利品修改器 `gdynworld:script_loot`（`data/neoforge/loot_modifiers/global_loot_modifiers.json`），每次掉落交给写了 `loot` 的规则脚本，没有就直接返回。
- **示例。** `run/gdynworld/server_scripts/demo/DataEditsDemo.java`（默认不启用）。

**Claude 交接 · 第五十七批（脚本物品和方块、材质热改）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。原定交给 Codex 的物品、方块空位池改由 Claude 做。

- **空位池（`internal/slot/content/`）。** 物品 `item_slot_N`（256）；方块按原版定死的性质分四池：实心 `block_solid_N`（128）、透明 `block_clear_N`、无碰撞 `block_ghost_N`、自定义形状 `block_shaped_N`（各 64），每个配同名方块物品。方块都带水平朝向。
- **脚本写法。** 静态句柄 `ScriptItem.define` / `ScriptBlock.define`，脚本重载时扫描每个脚本类（不用挂上），按 ID 占位、绑定，`ContentSlots.Sync` 把 `ContentSpec`（外观和客户端也要算的性质）发给客户端。行为回调只在服务端的句柄里。
- **物品性质。** `SlotItem.components()` 返回一直不变、内容跟绑定换的 `LiveComponents`，物品堆的原型就是它，改了堆叠、耐久、食物以后已有物品马上生效。
- **方块性质。** 硬度、亮度、声音、掉落、形状、挖掘工具（`DataEdits` 算标签时加进 `mineable/`）都按绑定。随机刻只对改了以后放下或重新加载区块的方块生效。
- **客户端。** `SlotPack` 内存资源包（必选、隐藏、最上面），`SlotAssets` 按绑定生成模型、方块状态、贴图：外置文件先下齐（最多等 10 秒，没到的用透明贴图顶上、到了再算）。和现在的内容比，只有贴图像素变了（尺寸、透明轮廓、是否动画不变）时连同 mipmap 原地写进方块图集；其余重载一次资源。3D 几何体和着色器特效走 `SlotItemRenderer`（`builtin/entity` + 额外模型 `item/slot_base/N`）。
- **外置素材。** `AssetSync` 多收 `.json`、`.mcmeta`、`.obj`、`.mtl`，单文件上限 960 KB。
- **其他。** `/lordera give <玩家> <ID> [数量]`（`Givables` 登记，各种脚本内容共用，ID 不用引号、可补全）、创造栏「脚本物品和方块」、`ScriptItem.stackOf / idOf`、`ScriptBlock.blockOf / idOf`。示例 `demo/SlotContentDemo.java`、`demo/Chill.java`。
- **没做。** 方块的 3D 几何体和着色器特效（要方块实体）；改模型时的资源重载仍要等几秒；着色器物品用的是固定的握法和展示角度。

**Claude 交接 · 第五十八批（伤害语义、吸血脚本化）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **自己的受伤事件。** `DamageEvents` 在 NeoForge `LivingIncomingDamageEvent` 最高优先级（原版护甲之前）建 `Hit`：攻击者脚本 `LivingScript.onDeal` → 被打的 `onDamaged`（新回调位 `DEAL` / `DAMAGED`，`HOOKS` 18）→ 修改点 `lordera:combat/damage`；改伤害、加减标签、取消。扣血后（`LivingDamageEvent.Post`）交给 `Damage.onDealt` 的监听者。
- **语义标签。** 和技能标签同一套。原版伤害类型翻译（`projectile`/`ranged`、`melee`、`fire`、`explosion`/`area`、`magic`），`Damage.hurt(..., TagSet)` 自带，技能树推进期间（`Committing`、马上生效的 `task`）打出的伤害带技能标签。新标准标签 `fire`、`explosion`（上级 `area`）、`lifesteal`。
- **吸血。** 内置规则脚本 `core:BasicLifesteal`（默认开，比例参数 0.5）：带 `lifesteal` 的伤害按实际扣血走 `Lifesteal.of`。之后随「领主纪元-战斗」分发（Codex 迁）。

**Claude 交接 · 第五十九批（`/lordera give`、方块实体、按键空位、附魔和伤害类型空位）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- **`/lordera give <玩家> <ID> [数量]`。** 取代 `/lordera item give`。各种脚本内容在 `internal/slot/Givables` 登记来源；ID 不加引号、可补全，重名时写 `种类/ID`（附魔书 `enchanted_book/ID`）。
- **方块实体。** 所有方块空位共用 `gdynworld:script_block`（`SlotBlockEntity`），只有声明了 `geo` / `shader` / `keepsData` / `onTick` 的才建（`ContentSpec.entity`）。`SlotBlockRenderer` 画几何体（跟朝向）和特效，物品栏里的方块物品同一套。
- **按键空位。** 客户端 `ScriptKeys`：启动时登记 `key.gdynworld.script_N`（默认 16 个，`config/gdynworld-keys.json` 记本机的 ID → 位和数量），访问转换器开放 `KeyMapping.defaultKey`。脚本 `ClientKeys.define`。显示名经 `ScriptLanguage`（包在原版语言外面，把固定语言键指到脚本语言表）。
- **附魔、伤害类型空位。** `SlotPool.data`（只记数量）+ 内存数据包（`MemoryPack`，客户端资源包也改用它，删了 `SlotPack`）生成 `gdynworld:enchant_slot_N` / `damage_slot_N`。`DataSlots` 收集 `ScriptEnchant` / `ScriptDamage` 句柄、占位、绑定；能附的物品、附魔标签、伤害类型标签走 `DataEdits` 的标签；附魔效果接受伤事件（`onDeal` / `onDamaged`）和挖方块事件；伤害类型的语义标签进 `Damage.tagsOf`。客户端按 `DataSlots.Names` 改名字和死亡信息。
- **没做。** 附魔最高级定死 5；已放的方块改成要方块实体不会补建；数据空位扩容要重启服务器。

**Claude 交接 · 第六十批（核对 Codex 0.2.1–0.2.8 的核心改动）**。`compileJava` 和 `compileGameScriptsJava` 通过，游戏内待验证。

- 客户端脚本回执成功（就绪、仅本地）只记进 `/lordera scripts delivery`，失败、无效、超时才提醒 OP，不再每次热重载、登录都刷屏。
- 实体附加模型改走独立网络包 `ModelSync.Payload`（`gdynworld:entity_models`），`ScriptEvents` 里写死的 `gdynworld:player_models` 特判删掉；快照内容没变不再重发。网络协议版本升到 5，双端要一起更新。
- 删掉 `Factions.setDirty` 里多余的 `TargetWatch.wakeAll()`（寻敌本来就比 `Factions.version`）。

**Claude 交接 · 第六十一批（脚本继承）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck` 通过，游戏内待验证。

- 脚本类可以继承别的脚本文件里的抽象基类（`internal/script/ScriptInherit`）：技能内部类、`@Update`、四种钩子和编译期改写、`@Button`、`Param`、`@Script` 标签都沿继承链读。方法注解跟着签名走，子类普通重写不写注解也生效；同名内部类顶掉基类技能。
- 参数：一个脚本家族共用一张槽位表（`Param.Slots.add`），子类参数往后加列；同一 id 在链上重复声明报错。参数、按钮的语言键按声明它的类找，技能语言键子类没写时用基类的（`ScriptLang.inherit`）。
- 抽象脚本基类不再报「不是脚本」。示例 `demo/inherit/`（`Volley`、`SnowVolley`、`ArrowVolley`），两份 README 新增「脚本继承」一节。客户端脚本的参数还没走这套。

**Claude 交接 · 第六十二批（组件）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck` 通过，游戏内待验证。

- 技能标签并进组件 ID：`SkillTags` → `Parts`、`TagSet` → `PartSet`，语言键 `skill_tag.*` → `part.*`，同步包 `gdynworld:skill_tags` → `gdynworld:parts`（双端一起更新）。核心、内置脚本、运行目录和创造附属的外置脚本已一起改；暂存区迁回时照改。
- 组件 `ScriptPart`：脚本的实例字段，自带技能、`Param`、`@Button`、`@Update`、四种钩子和编译期改写、`onAttach` / `onDetach`，回调发给组件对象（`ScriptInherit.PartRef` 按字段路径取）。参数名前带组件名，存档在挂载实例 params 下按组件名分子表，同一组件类多份各自独立。组件可嵌套。
- 组件 ID `@Part(value, implies, lang)` 写在组件类上，加载时登记进 `Parts`；`Parts.has / of / part / parts` 按实体读挂着的脚本标签和组件 ID（查询时现算，不缓存）。
- 示例 `demo/parts/`（`Magazine` 组件、`Musketeer`），两份 README 新增「组件：用字段拼脚本」一节。

**Claude 交接 · 第六十三批（参数存放位置、所有脚本的继承和组件、手持物品动作、客户端 → 服务端事件）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck` 通过，游戏内待验证。网络协议升到 6，双端一起更新。

- **参数存放位置。** `Param` 链上 `.perPlayer()` / `.onItem()` / `.global()`，读写 `get(player)` / `get(stack)` / `get()`（以及 `set`）。存档键 `声明它的类名.id`：玩家存 `getPersistentData` 的 `lordera_params`（死亡重生抄过去），物品存 `CUSTOM_DATA` 的 `lordera_params`，全服存 `ScriptState` 的 `GlobalParams`。每个玩家一份的出现在单位面板上，看的人看到、改的都是自己的值；全服的进服务端设置页「外置脚本」（`ScriptParams.collectGlobalSettings`）。
- **物品、方块脚本。** 抽象基类本来就跳过；`@Before` 等钩子改沿继承链读（`ScriptInherit.methods`）；组件字段接上脚本（`ScriptInherit.bindParts`），`@Part` 进物品的组件 ID。`Parts.has / of(物品堆)` 两端可用（`IntentNet.Tags` 带物品 → 组件 ID、物品 → 动作名，重载时广播），`Parts.part / script(物品堆)` 只在服务端。
- **手持物品动作。** `@Action("名")` 方法收 `(ServerPlayer, ItemStack)`，写在物品脚本或组件里；客户端 `ClientKeys.define(...).heldItemAction("名")`，主手有用主手、否则副手。走新的通用频道 `ScriptEvents.ToServer`（`gdynworld:script_event_c2s`）：客户端脚本 `ClientEvents.toServer(...)`，服务端 `ScriptEvents.onClient(频道, (玩家, 数据) -> ...)`，重载脚本时清，每个玩家每刻最多 32 包。枪械模板只是例子，没做；用户定的换弹默认键是 G（避开 R）。
- **客户端脚本。** `ClientPart`（同一套回调和参数），引擎经 `ClientScript.engineInit / engineTick / engineRender*` 先调脚本再调组件；参数沿继承链读，同一家族共用槽位表，组件参数键 `组件名.id`，本机按组件名分开存。
- **NPC 只能组合。** 实体类定死，行为全靠挂脚本和组件；README 写明。
- **没做。** 组件直接挂在实体上（不经脚本）；客户端脚本的组件 ID 查询；`.perPlayer()` 参数在玩家自己的脚本面板之外（比如 Esc 设置）显示。

**Claude 交接 · 第六十四批（供需做成组件）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck` 通过，游戏内待验证。

- `ScriptPart.processes(Object owner, Processes out)`：建筑脚本和 NPC 脚本的组件都能声明转换，`ScriptRuntime.buildingProcesses / npcProcesses` 在脚本自己的之后问写了它的组件（`ScriptType.processParts`，加载时定）。转换 ID 自动加组件名（`Processes.engineScope`），同类组件放两份不撞。
- 面板上改参数后对这个建筑或 NPC 调 `SupplyDemand.touch`，供需马上重算（原来改参数不会重算）。
- 示例 `demo/parts/Kitchen.java`（组件）、`demo/parts/Bakery.java`（两份厨房）。下一步：技能也做成组件（技能 ID 用字段名，内部类写法保留为简写）。

**Claude 交接 · 第六十五批（技能做成组件、组件不用声明、组件参数初始值）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck` 通过，游戏内待验证。

- **技能是组件。** `Skill<O> extends ScriptPart`。技能字段（`final Volley wide = new Volley(60);`）就是一个技能，ID 是字段名，`EffectDef.field` 直接用字段里那份；同一类放好几份各自独立。内部类 `@Effect` 写法保留为简写（ID 是类名），和字段重名报错。语言键 `effect.<脚本>.<字段>` 没写时用 `effect.<技能类>`（`ScriptLang.alias`）。冷却存档键随技能 ID（`cd.<字段名>`）。
- **组件不用声明。** `internal/script/Components`：脚本类加载器里的类，有参数句柄、`@Update` / 钩子 / `@Action` / `@Button`、`@Effect` 内部类、`@Part`、生命周期方法（`onAttach` `onDetach` `processes`，客户端 `init` `tick` `render*` `close`）或含组件字段的，放进字段就是组件；只有数据的不算。没继承 `ScriptPart` / `ClientPart` 的：所在脚本和名字记旁表（`Parts.scriptOf / nameOf`），参数槽位记在槽位表的旁表里（多一次查表），生命周期按签名找并缓存。`ScriptPart` / `ClientPart` 变成可选基类。
- **参数初始值。** `ParamHolder.with(参数, 值)`、`Parts.with(组件, 参数, 值)`：没有存档值时用它。
- **其余脚本种类的组合。** 物品、方块挂到已有 ID 时，组件里的 `@Before` 等钩子也挂；九类内容脚本（流体、附魔……）接上组件，脚本回调里直接调组件方法。`ScriptDef`（函数式定义）没有类，不适用继承和组合。
- 示例：`demo/parts/Volley.java`（字段技能）、`demo/parts/Archer.java`（同类两份），`Kitchen` 改成不继承任何东西的组件。

**Claude 交接 · 第六十六批（热重载卡顿：计时、后台预加载类、配方标签没变不重发）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 通过，游戏内待验证。

- **分段计时。** 每次重载在日志写一行 `Script reload on the server thread: N ms (scan …, load classes …, detach …, slots …, attach …, lang …, broadcast …, data slots …, recipes+tags …, settings …)`，`/lordera scripts reload` 另有 `Client script release after reload`。编译在后台，不算在里面。
- **类加载挪到后台。** 走 `ScriptImports.prepare` 的重载（命令、推送），后台编完接着建新一代类加载器，把所有类定义好并经反射链接（`ScriptLibrary.preload`），不初始化类（静态初始化留在主线程）。主线程 `newGeneration` 直接拿这份，日志里显示 `load classes (preloaded)`。
- **配方、标签没变不重发。** `DataEdits` 记住上次换上去的配方表和每个注册表绑上去的标签，算出来一样就不换表、不 `bindTags`、不发配方包和标签包（客户端也不重建配方书、标签缓存）。配方按引用比，脚本加的按编码比。数据包重载照旧全换。
- **只换受影响的脚本（P1「缩小脚本重载范围」的服务端部分）。** `ScriptLibrary.build`：按字节码表的引用判断谁变了（编译成功才换表），删掉的也算，再用 ASM 读常量池里引用的类（缓存）一层层加上依赖它们的。新一代加载器只装这些脚本的字节码，别的类名交给原来那一代（`ScriptClassLoader.others`），没改的脚本还是同一个类。后台预加载按副本的分代状态建，主线程接过来（`epoch` 防换存档后误用）。
- **宿主就地更新。** `ScriptRuntime.updateHosts`：规则、维度、区块、建筑、NPC、玩家和原版生物的宿主按挂载列表对一遍（`reconcile`），类型换了的、不该挂的按实例摘掉（`detachInstance`），缺的挂上，按列表排序后重绑（`rebindHost`）；没动的宿主不碰，规则或维度动了才全部重绑回调链。没改的脚本复用上次的 `ScriptType`（`ENTRY_TYPES`，按主类引用核对）。`FxLibrary.clearCustom` 和 `ScriptEvents` 的客户端事件只清被换掉的脚本登记的（`ScriptLibrary.stale`，lambda 按所在类算）。服务器第一次加载或换存档时照旧全建。
- **行为变化。** 没改的脚本重载后静态字段、普通字段都还在，不再调 `onDetach` / `onAttach`。两份 README 已写明。客户端脚本仍整套重新 init（客户端库每次全换）。
- **测试。** `clientSyncCheck` 新增 `generations`：改 A 只换 A 和引用它的 B，C 还是同一个类且静态值保留；没改时什么都不换；删 C 时 C 算受影响；`forgetLoaded` 后全换。

**Claude 交接 · 第六十七批（开服不卡、进服不读目录）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 通过，游戏内待验证。

- **开服。** `ScriptRuntime.onServerStarted` 原来在主线程同步 `reload`：要等启动预编译放锁，再补编改过的、加载全部类、建宿主，期间服务器不走刻。改为等预编译（`PREWARM`）做完后走 `ScriptImports.prepare`：补编和预加载类在后台，主线程只挂载。挂上之前 NPC 没有脚本（宿主本来就按 `generation` 惰性建），默认规则晚几秒开始。
- **编辑器保存世界脚本**（`ScriptNet`）也改走 `ScriptImports.prepare`，不在主线程扫目录。
- **进服。** `ClientScriptSync` 每个玩家登录都在主线程遍历 `client_scripts/`、读全部源码、算 SHA-256 清单。现在登录和重发直接用缓存的发布；目录变了由已有的文件监听（每秒看一次）发现并重新发布。每次重载后的 `broadcast` 先比目录修改时间戳，没变不读文件、不重算清单。
- **README** 补了开服时脚本晚几秒生效的说明。

**Claude 交接 · 第六十八批（组件按实际类型、共享、冲突报错）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 通过，游戏内待验证。

- **按实际类型。** `ScriptInherit.parts` 建一个原型对象读字段里实际放的对象：`Volley wide = new SnowVolley()`、匿名子类新加的钩子、参数、按钮都能读到；技能的 `@Effect` 沿继承链找（`ScriptInherit.annotated`）。抽象类、没有无参构造的照旧按声明类型。
- **共享。** 同一个对象放进几个字段只算一个组件（第一次出现的路径），其余是引用。`ScriptInherit.attachParts` 统一绑定（宿主、客户端脚本、物品方块），每个对象核对布局和原型一致：类型不同、共享关系不同都报错（存档键和回调按布局定）。
- **冲突。** 同一脚本里同一点、同优先级的两个 `@Replace`：外层（脚本自己、外层组件）盖里层，并列的（两个兄弟组件、同一个类两个方法）加载时报错。物品的 `@Action` 同名同理，原来是静默取第一个。
- `InheritCheck` 新增 `actualTypes`（子类、匿名子类、共享、布局不一致报错）。`@Replace` 冲突检查没写单元测试。README 新增「覆写组件里的方法」「共享和冲突」两节。

**Claude 交接 · 第六十九批（换世界不重载资源）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 通过，游戏内待验证。

- **原因。** 客户端内存资源包按空位编号命名（`item_slot_N`、`textures/item/slot/N/...`），不同存档的空位分配不同，内容就不同，每进一个新世界都要 `reloadResourcePacks`。
- **按内容 ID 生成。** `SlotAssets`：外置贴图按文件路径（`gdynworld:item/ext/<路径>`，仍在方块图集里），外置模型 `models/ext/<路径>`，物品 `item/script/item/<ns>/<路径>`（带特效的另有 `item/script_fx/...`），方块 `block/script/<ns>/<路径>`，专用物品 `item/script/<种类>/<ns>/<路径>`。空位自己的模型、方块状态是固定占位；`sounds.json` 列整个池子；盔甲贴图 `ArmorSlots.textureId(ref)` 按路径；液体贴图 `SlotAssets.extSprite`。
- **转发。** `SlotModels`：`RegisterAdditional` 登记包里所有按 ID 的模型；`ModifyBakingResult` 把空位物品和方块的模型换成转发层。物品在 `getOverrides().resolve` 里换成绑定的那份（拉弓等覆盖接着套），方块在 `getQuads` 里转发，朝向在转发层里按北面模型旋转（每种朝向、每面的结果缓存）。目标按代数缓存，绑定一变就作废。方块绑定变了且没重载时 `allChanged()` 重建区块网格。
- **并集。** 每次生成的盖在上次的上面（上限 4096 条），存进 `slot_pack_cache.bin`（版本 2，旧缓存作废）。只有出现新 ID、模型 JSON 变了才重载；只改像素原地写图集，盔甲贴图改了从 `TextureManager` 放掉重读。
- **代价。** 第一次见到的 ID 仍要重载一次（图集要拼新贴图）；转发每次画物品多一次代数比较，方块只在区块编译时转发，旋转后的面缓存，绑定不变时没有额外分配。

**Claude 交接 · 第七十批（空位池按已用加余量、脚本方块多状态）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 通过，游戏内待验证。网络协议升到 7，双端一起更新。

- **空位池不再翻倍。** `SlotAssignments.assign`：已用 + 预留空位超过现有数量时，下次启动按「已用 + 预留」注册；用完时这一个也算进去。预留数是服务端设置「空位池 → 预留空位」（`slots.spare`，默认 16，设置页可改）。脚本按键池同理，预留数在 `config/gdynworld-keys.json` 的 `spare`（默认 4）。池子只会变大，缩小直接改 `config/gdynworld-slots.json`。
- **脚本方块多状态（接口请求 #13）。** 所有方块空位加原版属性 `SlotBlock.STAGE`（0～15）。`ScriptBlock.stage(i, s -> …)` 给某个状态改外观（`cube` / `model` / `obj` / `geo`）、`emissive`、`light`、`signal`、`shape`，没写的跟状态 0 一样；`ContentSpec` 多了 `signal` 和 `stages`（每个状态一份完整描述，`stage(i)` 取）。`stageOf` / `withStage` / `setStage`，`signal(强度)` 输出红石信号，`onNeighbor` 在周围方块或红石变了时调。`SlotBlock` 的亮度、形状、信号、渲染方式都按状态读，方块实体和渲染器按状态取描述。
- **客户端。** 空位的方块状态 JSON 改成一个 `""` 变体（所有朝向、状态共用一份占位，只烘焙一次）；每个状态一份按 ID 的模型（状态 0 `block/script/<ns>/<路径>`，其余 `block/script_stage/<i>/<ns>/<路径>`），`SlotModels` 按状态选、按朝向转，旋转结果按状态、朝向、面缓存。
- **代价。** 方块状态数从每个空位 4 个变成 64 个（默认 320 个方块空位，共约 2 万个状态）；模型只按占位烘焙一份，不随状态数增加。
- **示例。** `demo/StageBlockDemo.java`：开关灯（右键或红石点亮，亮时输出 15 级信号）、水晶芽（随机刻长到晶簇，越大越亮）。

**Claude 交接 · 第七十一批（客户端脚本只换受影响的、客户端缺口、玩家自定义动作）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 通过（分代加载服务端、客户端各测一遍），游戏内待验证。协议仍是 7（第七十批已升），双端一起更新。

- **客户端热重载只换受影响的。** `ScriptLibrary.build` 客户端也按字节码依赖分代（删掉了「客户端每次全换」）；`ClientScriptLoader` 按类名记上次的脚本对象，类没换就复用同一个对象。`ClientScripts.install`：留下的不 close、不 init；被换掉和删掉的 close，再 `purge` 它们登记的，然后只 init 新的；第一次、开关、上次 init 出错仍整套重来，失败照旧整套回滚。
- **注册表记登记者。** `internal/client/script/ScriptOwner`：`caller()` 用 `StackWalker` 找最近一层脚本类（nest host），`Tags` 记「键 → 登记者」。`ClientInputs`、`ClientKeys`、`ClientAnimations`、`ClientUi`（按钮、界面、面板、工具栏、命令格）、`ClientChoices`、`NpcBadges`、`ClientEvents`、`ClientPlayerModels`、`ClientEnv`、`ClientCamera`、`ClientHud` 加了 `purge`；`RenderHooks` 的绑定、`TerrainTints`、`FeedbackStream` 记 owner 字段；`ShaderFx` 按客户端句柄记（到期的不经过 stop，记录多了按还在的清一次）。判断「被顶掉」用 `ScriptLibrary.stale`（同服务端）。镜头脉冲、骨骼缓存、徽章闪烁这类自己会过期的不撤。
- **客户端缺口（接口请求 #17）。** `ClientCamera.fovScale(来源, 倍数, 秒)` 持续缩放（只缩世界、按时间常数平滑、回 1 自动撤）；`ClientInputs.onScroll(DoublePredicate)`（`MouseScrollingEvent`，倒序问、true 取消）；新类 `ClientHud.hide / show`（原版 GUI 层 + `RenderHandEvent`）。C2S 事件和客户端重载命令之前已有。
- **玩家自定义动作（取代原计划的 `setForcedPose`）。** `NpcAnimation` 收任何活体（NPC 用原字段，其余存 `WeakHashMap`），`AnimPayload` 发给跟踪者和自己；`PlayerModelMixin` 在原版 `setupAnim` 末尾套关键帧动作并对齐外层（NPC 跳过，NPC 模型自己套）。新 `Actions`：`pose`（玩家两端 `setForcedPose`，新包 `PosePayload`，换维度补发）和行为树节点 `act(姿势, 动画, 刻数, 部位)`，部位走现有仲裁（玩家占腿断键盘移动）。语言键 `phase.gdynworld.acting`。
- **没做。** 第一人称手臂不套动作动画；玩家不支持程序动画和默认姿势；`NpcAnimation` 名字没改（现在也给玩家用）。

**Claude 交接 · 第七十二批（脚本维度壳子、临时世界）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 通过，游戏内待验证。

- **维度类型空位。** `internal/slot/dimension/DimensionSlots`：内存数据包注册 `gdynworld:dimension_slot_N`（默认 8，参数暂时全是主世界那套），按 ID 占位走 `SlotAssignments`。访问转换器开放 `MinecraftServer.executor` / `storageSource`。
- **常驻维度。** `ScriptDimension.define(id).terrainLike(维度)` 静态句柄，重载脚本时收集（和 `DataSlots` 同一时机），没有就运行中建 `ServerLevel` 放进世界表（`createLevel`，世界边界跟主世界联动），原版推进和存档。`Dimensions.teleport` 走原版 `changeDimension`。删掉的句柄已加载的世界不卸。
- **临时世界 `Arenas`。** `open(spec)`（平地层 / 虚空、群系、结构模板、没人自动关、关闭回调），共用一个类型空位 `gdynworld:arena`，世界 ID `gdynworld:arena/<随机>`；`enter` 记来处再送进去；`close` 在服务器刻末尾送人回去、卸世界（`unloadLevel`：发 `LevelEvent.Unload`、移出世界表、撤边界监听、`close`）、删文件夹。关服全部关掉，开服清残留。示例 `demo/ArenaDemo.java`。
- **没做。** 按句柄改维度类型参数（下次启动生效）、自定义生成器构建器、客户端天空和雾的外观、维度列表给客户端补全。没验证：运行中建的世界在客户端切换、区块票和 NPC 区块加载在卸世界时的清理、在竞技场下线再上线。

**Claude 交接 · 第七十三批（光影核心第一批 1a：地形分层、材质 ID、地形多输出）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck`、`test/model/VanillaHooksCheck`（LevelRenderer 16 处、SectionCompiler 2 处挂点）通过，游戏内待验证。对应 [光影挂点清单](docs/CLAUDE-RENDER-HOOKS.md) 01、02、04、06。

- **兼容范围改了。** 清单开头原写「无需 Iris 兼容」，用户确认要和 Iris（连同 Sodium）共存，OptiFine 不管；已改清单。「不做兼容」只指不给我们自己的旧脚本留兼容层。
- **地形分层（01）。** `LevelRendererMixin` 在 `renderSectionLayer` 里换 `RenderSystem.getShader()` 的返回值（`TerrainPasses.choose`），`apply` 之后绑输出、`clear` 之前换回，整帧结束兜底恢复。脚本程序由 `ShaderFx.blockShader` 按 `BLOCK` 格式热编译（服务端着色器多了第三种格式，缓存分开）。
- **材质 ID（02）。** `TerrainMaterials` 按方块状态编号 / 流体编号建只读字节表（主线程、客户端刻，规则或标签变了重建并 `allChanged`）。`SectionCompilerMixin` 在画每个方块 / 流体前把编号交给 `BufferBuilderMixin`，它在 `beginVertex` 返回时写进顶点偏移 31（原版空字节）；`VertexFormatMixin` 把这个字节开成整数顶点属性 5（原版着色器不读）。没有规则时不写。
- **地形多输出（04）。** 换了程序的层另绑一个帧缓冲：0 号 = 当前画面颜色，深度 = 当前画面深度（有模板时按深度模板挂），1 号起是脚本输出（`TerrainLayers.Format`，整数格式最近邻），每帧第一次写清零，数据输出关混合。`ShaderFx` 后处理读 `terrain:<名字>`。
- **光照输入（06）。** UV2、`Sampler2`、原版雾 uniform 在换掉的程序里照填；保留 / 替换原版光照和雾的开关没做。
- **公开接口** `api/render/TerrainLayers`；示例 `examples/terrain-layers`；两份 README 新增一节。
- **Iris 可能不兼容的地方**：装 Iris 必带 Sodium，Sodium 整个替换了区块编译和分层绘制，01、02、04 都不生效（`unavailable()` 返回原因）；光影包开着时我们让出。要在 Iris 关着光影时也能用，得另写 Sodium 的区块渲染挂点，未做。
- **没做。** 1b：03 图集与材质资源、05 不透明场景边界；逐面 / 逐 sprite 材质；透明层和流体单独处理（第二批）；新附件计入渲染面板显存（`TerrainPasses.bytes()` 已有，没接面板）。

**Claude 交接 · 第七十四批（光影核心第一批 1b：图集旁路数据、不透明边界）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck`、`VanillaHooksCheck`（LevelRenderer 17 处）、Iris Xe 离屏 `SceneCheck`（56 项）通过，示例着色器在 OpenGL 3.3 核心模式下离线编译链接通过，游戏内待验证。对应 [光影挂点清单](docs/CLAUDE-RENDER-HOOKS.md) 03、05。

- **Iris / Sodium 以后做兼容附属**（用户 2026-12-16 定）。核心只检测、让出并报原因（`TerrainLayers.unavailable()`），不在核心里写 Sodium 挂点。
- **图集（03）。** `TerrainAtlas` 只在地形通道要用时生成，方块图集每重拼一次（`TextureAtlasStitchedEvent`）换一代：矩形表（按所有贴图位置和尺寸的最大公约数分格，RGBA16 存 `u0 v0 u1 v1`）、贴图材质（R8UI，`TerrainLayers.spriteMaterial` 按贴图 ID 或前缀）、后缀数据图集（`atlasData`，后台读 `<贴图><后缀>.png` 排成图集布局，线性 RGBA8，好之前给 1×1 默认值）。`TerrainLayers.Builder` 新增 `atlasRects()`、`spriteMaterials()`、`atlasData(...)`；内置 include `gdynworld:terrain_atlas.glsl`（取矩形、局部 UV、屏幕导数切线基、LabPBR 法线解码）。服务端着色器生成 JSON 时也收 `usampler2D` / `isampler2D`。
- **按代一致。** 区块编译开始时钉住当前材质表（`TerrainMaterials.pin`），整段用同一代；换代后 `allChanged` 丢掉旧任务。改参数或着色器不重建区块。
- **不透明边界（05）。** 新后处理阶段 `OPAQUE`，挂在 `renderLevel` 里第一次无参 `BufferSource.endBatch()`（破坏裂纹批次）之后、半透明地形之前。核对过 `AFTER_BLOCK_ENTITIES`：旗帜、盾牌、附魔光效、`translucentCull` 批次在它之后才提交，不够。脚本编号是 10（原 1～9 不变，`PostStages` 内部按执行顺序排桶），`FrameInfo.x` 也报脚本编号；`SceneInputs.Stage` 加 `OPAQUE`，早晚比较改按枚举顺序。
- **示例** `examples/terrain-layers` 加模式 4（局部 UV、贴图材质）和 LabPBR 法线扰动；两份 README 和 surface-passes README 的阶段表补 OPAQUE。
- **没做。** 数组纹理、动画帧号和逐帧数据图；数据图集按整张图生成 mipmap（高层级会跨贴图渗色）；旁路纹理计入 `TerrainPasses.bytes()` 但面板还没显示。

**Claude 交接 · 第七十五批（光影核心第二批：流体、透明深度与混合、天空环境、手持物阶段）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck`、`VanillaHooksCheck`（新增 GameRenderer 1 处）、Iris Xe 离屏 `SceneCheck`（56 项）和 `SurfaceScriptCheck` 通过，示例着色器 OpenGL 3.3 离线编译链接通过，游戏内待验证。对应 [光影挂点清单](docs/CLAUDE-RENDER-HOOKS.md) 07～10。

- **流体（07）。** `TerrainLayers.waterlogged(键, 流体)` 给含水方块里的流体单独编号（`TerrainMaterials` 多一张表，区块编译时按「流体所在方块是不是流体方块」选）。原版流体顶点法线一律朝上、顶点格式只剩一个空字节，面朝向、顶 / 侧面、液面高度、流向改在片元里求：新 include `gdynworld:terrain_fluid.glsl`（推导过原版流动贴图的旋转，贴图 +v 的世界方向就是流向）。`gdynworld:terrain_vanilla.glsl` 是原版区块片元的同款计算，通道按材质分支只改水、其余照原版，每面只画一次。
- **透明深度和混合（08）。** 新 `DepthCopy`：着色器（地形或世界后处理）声明 `OpaqueDepthSampler` 时，在不透明边界按原格式 blit 一份主深度，同一帧有效，空闲两秒放掉，计入渲染显存。地形输出加 `Blend`（REPLACE / ALPHA / ADD / MIN / MAX，逐目标混合要 GL 4.0 或 ARB_draw_buffers_blend，不支持退回 REPLACE，`TerrainLayers.perTargetBlend()`）和清除值；`Builder.depthWrite(false)`。画完把 1 号起的混合函数对齐 0 号。
- **天空环境（09）。** 新 `api/render/SkyState`（太阳 / 月亮方向、时间、雨雷、相机介质、维度和天空类别、天空光、变暗、星星），着色器 uniform `MoonDir`、`CameraMedium`（`SunDir` 原来就有），地形通道和世界后处理都填（`SkyInputs` 每帧算一次）。保留 / 替换 / 跳过沿用现有 `RenderHooks` 天空通道，没加新挂点。
- **手持物阶段（10）。** 新 `GameRendererMixin`：原版清深度画手之前按需拷世界深度（`WorldDepthSampler`），`renderLevel` 末尾跑 `PostStage` 11（`HAND`）的通道。不进帧内路由，读不到命名目标；`DepthSampler` 此时只有手。`SceneInputs.Stage` 加 `HAND`。
- **示例** `examples/water-surface`（只改水、水厚度、流向、液面、含水、水下暗角、手持物描边、深度写入开关）；两份 README、surface-passes README 阶段表、示例导航已补。
- **没做。** 粒子、天气的程序替换和逐粒子分类；多层透明的厚度；含水方块在流体网格里的其他标记（只有材质编号）。

**Claude 交接 · 第七十六批（光影核心第三批 3a：动态几何身份、真实动态速度）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck`、`VanillaHooksCheck`（LevelRenderer 19 处）、Iris Xe 离屏 `SceneCheck`（56 项）、`SurfaceScriptCheck` 通过，示例着色器 OpenGL 3.3 离线编译链接通过，游戏内待验证。对应 [光影挂点清单](docs/CLAUDE-RENDER-HOOKS.md) 11、12。

- **接口** `api/render/ObjectLayers`：`pass()`（着色器、输出、实体 / 方块实体筛选、距离默认 64、每帧对象数默认 256、uniform）、`material(键, 实体类型或 #标签, 方块实体类型, 贴图或前缀*)`（贴图规则优先，盔甲可以单独一种）、`materialIndex`、`tracked()`、`unavailable()`。后处理读 `object:<名字>`。`TerrainLayers.Format` 加 `RGBA16UI`。
- **记录（11）。** `LevelRendererMixin` 用 `@WrapOperation` 包住 `renderLevel` 里 `renderEntity` 和 `BlockEntityRenderDispatcher.render` 两处调用（只在主画面，副视图、GUI 预览、阴影不经过），选中的对象拿到包一层的缓冲源：原版照常写主缓冲，`NEW_ENTITY` 四边形另抄一份进 `ObjectPasses` 的流（每顶点 60 字节，多出 `PrevPosition` 和 `ObjectInfo`）。对象号写在顶点上，共享批次不串对象，不改全局 uniform。`NpcBatch.route` 把记录包回合批缓冲；GLB 走显卡蒙皮时额外按 CPU 蒙皮的顶点只交给记录。
- **画。** 不透明边界（`ShaderFx.opaque` 开头）上传一次，每个通道按记录的绘制类型 `setupRenderState`（贴图、剔除）后换成脚本程序再画，深度只读、多边形偏移 -1，输出和地形输出共用 `TerrainPasses` 的目标池（键带 `object:` 前缀），清除和逐目标混合抽成共用函数。
- **速度（12）。** 每个对象一画完就按顶点顺序对齐上一帧记录（绘制类型序列和每段顶点数一样、上一帧连续、一帧不超过 8 格、`FrameHistory` 有效），填上一帧位置（相对上一帧相机）和有效位；存的是蒙皮后的顶点，不单独存骨骼矩阵。地形通道也绑上一帧矩阵（`RenderFrame.bindHistory`）。新 include `gdynworld:object_motion.glsl`：左下 UV、当前减上一帧、去掉两帧各自抖动。
- **访问转换器** 开放组合绘制类型的贴图状态（`CompositeRenderType.state()`、`CompositeState.textureState`、三个 `cutoutTexture()`），按贴图分材质用。
- **示例** `examples/object-motion`（速度 / 对象号 / 材质 / 绘制类型四种显示）；两份 README 新增一节、示例导航已补。
- **没做。** 非 `NEW_ENTITY` 格式（光束、拴绳、脚本特效）不记录；半透明实体只留最前一层；对象数和顶点（13 万）超了的这一帧不记；3b（13 多视图和阴影、14 空间数据与失效通知）。

**Claude 交接 · 第七十七批（光影核心第三批 3b：多视图和阴影、空间数据与失效通知）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck`、`VanillaHooksCheck`、`SceneCheck`（56 项）、`SurfaceScriptCheck` 通过，示例着色器离线编译通过，游戏内待验证。对应清单 13、14。

- **`api/render/RenderViews` + `ViewPasses`**：AFTER_SKY 按预算（普通约 400 万像素，快速画质和降档减半）把 ViewArea 里已编译的区段和 ViewActors 动态模型画进独立深度图或共享图集区域；正交（按像素对齐）/ 透视 / 自定义矩阵，`every` 更新频率，`terrainShader` 复用主画面地形程序（`ViewPass` uniform）。着色器（后处理、地形、对象通道）按 publish 前缀读矩阵、范围、状态、纹理。没人读两秒不画，再两秒放图；显存计入 `RenderFrame.bytes`。
- **`api/render/SpatialData` + `SpatialIndex`**：`LevelRendererMixin` 在 `setSectionDirty(IIIZ)` 头部通知，加区块加载卸载事件；只记订阅范围内的区段版本；订阅移动时新进入的区段排队；快照按版本缓存，区分未加载和空气。
- **示例** `examples/view-shadows`。**没做**：深度数组纹理、反射示例、GPU 侧体素上传（归 15）、EffectBlocks 改用 SpatialIndex。

**Claude 交接 · 第七十八批（渲染所有权与能力判定统一，Sodium 后端准备）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck`、`VanillaHooksCheck`、`SceneCheck`（56 项）通过，游戏内待验证。对应 [光影清单 P0](docs/CLAUDE-RENDER-HOOKS.md#iris-sodium)「所有权与切换」1、2、4。用户 2026-12-16 定：Iris / Sodium 兼容直接做在核心里，按分层设计，为以后迁 Vulkan 留边界（取代第七十四批「以后做兼容附属」的说法）。

- **`RenderMode`**：光影包 `NONE / OFF / ON / UNKNOWN`（查询失败有限重试，不再一次失败就永久让出），地形后端 `VANILLA / SODIUM / OTHER`，每个主帧开头取一次，变了加版本号。
- **`RenderCapabilities` + 公开 `api/render/RenderSupport`**：原因集合、`onChange`；`TerrainLayers` / `ObjectLayers` / `RenderViews` 的 `unavailable()` 和地形实际替换共用；所有权变了作废历史和额外视图。原因代号 `"sodium"` 改为 `terrain_backend_pending` / `terrain_renderer_unsupported`。
- **`SodiumTerrain`**：地形接入层的 Sodium 后端占位，Sodium 0.6.13 的程序替换方案已写进清单。下一步：受支持时才加载的 Sodium Mixin + 前置代码生成程序，需实机验证。

**Claude 交接 · 第七十九批（Sodium 地形后端：地形分层在 Sodium 0.6 下可用）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 通过，两个示例地形着色器（`terrain_debug`、`water_surface`）经改写后 GL 3.3 核心模式离线编译链接通过（`test/model/SodiumGlslCheck`），**游戏内没测**。

- **构建**：`compileOnly 'maven.modrinth:sodium:mc1.21.1-0.6.13-neoforge'`，不打包、不是运行依赖；新 mixin 配置 `gdynworld.sodium.mixins.json`（`required: false`，`SodiumMixinPlugin` 只在 Sodium 0.6.x 时应用）。
- **接入层**：`ShaderChunkRendererMixin` 在 Sodium 选好程序后（Iris 关包时同一处）换成脚本通道的程序，不碰 `compileProgram` 和程序表；`TerrainRenderPassAccess` 取层的 `RenderType`。
- **着色器**：`ShaderFx.sodiumBlockShader` 用同一份 BLOCK 着色器加 `SodiumGlsl` 前置代码编（虚拟命名空间 `gdynsodium`，不和原版版的程序缓存撞名），`#moj_import` 的公共文件去掉被接管的声明。`Normal`、`MaterialId` 为 0。
- **执行**：`internal/client/fx/sodium/SodiumPrograms`（只在装 Sodium 时加载）把 `ShaderInstance` 包成 Sodium `GlProgram`，接口设 Sodium uniform（都可缺）、脚本采样器挪到 2 号单元起，`setupState` / `resetState` 调 `TerrainPasses.beginDraw` / `endDraw`。访问转换器开放 `ShaderInstance.samplerNames` / `samplerLocations`。
- **能力**：`SodiumTerrain.supports(TERRAIN_LAYERS)` 放行（`-Dlordera.sodiumTerrain=false` 关），`RENDER_VIEWS` 仍报 `terrain_backend_pending`。
- **待实机**：仅 Sodium、Sodium + Iris 关包两种环境跑 `examples/terrain-layers` 和 `examples/water-surface`，看画面、多输出、开关光影包切换、F3+T 重载。

**Claude 交接 · 第八十批（光影清单 15–17：通用 GPU 资源、光源提交、光影包生命周期）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 和离线 `test/model/GpuResCheck`（10 项）通过，游戏内待验证。

- **`api/render/GpuResources` + `GpuRes`**：缓冲纹理、3D 纹理、纹理数组，局部更新，最多 16 个，占 32 号起的高位纹理单元（不碰原版、Sodium 的低位单元），在地形、对象、后处理着色器准备 uniform 时按名字绑；能力 / 上限查询；计入渲染显存。
- **`api/render/SceneLights` + `SceneLightTable`**：按批提交光源，默认并入 GLB 模型发光，默认视锥 + 距离裁剪、可替换，每帧上传一次到 `LightBuffer`（每灯 4 纹素）和 `LightCount`。
- **`api/render/ShaderPacks` + `ShaderPackManager`**：一个脚本一个包；依赖、顺序、能力、预设、失败回滚；撤下走新的 `RenderHooks.purgeResources`（按脚本撤渲染内容）并作废历史；渲染所有权变了时重新判定；本机 `config/gdynworld-shaderpacks.json`。
- **没做**：光影包选择界面、计算着色器通道（只报能力）。

**Claude 交接 · 第八十一批（光影补缺：Sodium 视图与材质、计算通道、粒子天气、光照开关、逐面材质、帧号、深度数组）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 通过，离线 `SodiumGlslCheck`（两个示例）、`GpuResCheck` 通过，游戏内没测。分层：公共 `api/render` 不变或只加方法，换后端只换接入层和执行层。

- **地形接入层 `TerrainAccess`**：原版 `VanillaTerrain`、Sodium `sodium/SodiumViews`（按名字加载，不装 Sodium 不碰 Sodium 类）。`RenderViews`、太阳阴影 `TerrainViews` 都经过它；Sodium 下额外视图可用（自建区域绘制列表，不动主相机可见集，只画实心和镂空）。
- **Sodium 材质编号**：写进紧凑顶点材质字节高 5 位，最多 31 种，`TerrainLayers.materialLimit()`；新 Sodium Mixin 四个、访问器两个。
- **逐面材质** `TerrainLayers.faceMaterial`（朝向、贴图），原版 `ModelBlockRendererMixin`，Sodium `bufferQuad`。
- **计算通道** `api/render/GpuCompute` + `ComputePasses`（源码字符串或资源包 `.comp`，`<名字>Image` 写 GpuResources，`every` 每帧派发）。
- **粒子 / 天气** `api/render/ParticleLayers` + `ParticlePasses`（`GameRenderer.getParticleShader` 替换、`ParticleSheet` 分类）；`ShaderFx.particleShader`（`PARTICLE` 格式）。新功能项 `RenderSupport.Feature.PARTICLE_LAYERS`。
- **原版光照开关** `RenderHooks.VANILLA_LIGHT`（`LightTextureMixin` 填白）；雾用 `FOG_RANGE`。
- **帧号** `TerrainLayers.Builder.atlasFrames()`（`SpriteTickerMixin` 登记计时器，AT 开放 `SpriteContents` 动画字段）；**深度数组** `RenderViews.Builder.array`；**透明厚度** include `gdynworld:terrain_thickness.glsl`。
- **公共接口去 GL**：`TerrainLayers.Format.internal()` 删了（GL 常量移到 `TerrainPasses.glFormat`）。
- **待实机**：Sodium 下阴影视图和面剔除方向、精美画质重绑、材质高位不影响 Sodium 的 mip / 镂空、粒子替换与 Sodium 粒子路径、光照开关对 Sodium 地形、计算着色器在 Iris Xe 上。

**Claude 交接 · 第八十二批（物理框架 A 批：风场、受力、原版移动交接的最小闭环）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 通过，游戏内没测。网络协议升到 8，双端一起更新。

- **核心 `api/physics`**：`Physics.attach`（单个实体）、`region`（范围，按区段问附近实体，每边最长 512 格）、`impulse` / `kick`（一次性，下一步消费一次）、`mass`、`velocity`、`stats`；`ForceSource.apply(Body, Forces)`，`Body` 是这一步的只读快照，`Forces` 收力（除质量）和加速度（不除）。单位格、秒、质量单位，`dt` 固定 0.05 秒。
- **`internal/physics/PhysicsEngine`**：`LevelTickEvent.Pre` 每维度一步，没有登记直接返回；同一物体的来源按登记先后相加，非有限数和抛错按来源拒收；写回走原版增量模式（之后原版照常算重力、摩擦、碰撞）。玩家的增量经 `PhysicsPayload` 发给本人客户端加上。实体离开世界撤它身上的来源，脚本重载撤被换掉的脚本登记的（`ScriptRuntime` 两处调用 `purge`），关服清空。
- **质量属性** `gdynworld:mass`（`GdynAttributes.MASS`，所有活体类型，默认 1，`Physics.MASS`），中英语言键。
- **脚本库** `run/gdynworld/server_scripts/physics/`：`VectorField`、`ScalarField`、`WindSet`（多风源先合成）、`LinearDrag`、`ConstantAccel`、`SpeedController`（限力目标速度）。示例 `demo/PhysicsDemo.java`：一轻一重两个盔甲架共用同一片风，运行中加风源、冲量、开关控速器、全部撤销。两份 README 新增「物理框架」一节。
- **没做**：B 批（掉落物、水、船、跨实体重力倍率、多人预测）、受控模拟和轨迹模式、子步和约束、离线回归测试（引擎要 `ServerLevel`，没写单元测试）。

**Claude 交接 · 第八十三批（物理框架 B 批：接入原版）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 通过，游戏内没测。网络协议仍是 8（`PhysicsPayload` 多了实体 ID，第八十二批未发布，双端一起更新）。

- **`Body`** 加 `gravity()`（原版这一刻的重力换算成格/秒²，含属性，无重力为 0）、`submerged()`（最深流体高度 ÷ 碰撞箱高度）、`eyesInFluid()`。
- **写回按运动所有权**：乘客不写；玩家和玩家驾驶的载具（`getControllingPassenger`）发给驾驶者客户端，客户端只在 `isControlledByLocalInstance` 时加；其余服务端直接加。各类实体由谁负责重力、阻尼、主动移动和碰撞见[物理设计](docs/PHYSICS-DESIGN.md) B 的表。
- **重力**：没加 `getGravity` 的 Mixin。区域和非活体用力源补 `(1 - 倍率) × g`，原版增量模式下和原版的重力、阻尼顺序一致，结果精确；单个活体用 `Physics.gravityScale`（原版 `minecraft:gravity` 临时修饰，客户端同步，玩家没有延迟）。
- **脚本库** `physics/GravityScale`、`physics/Buoyancy`；示例 `PhysicsDemo` 新增「低重力」，中英语言键。两份 README 已同步。
- **没做**：受力的客户端预测（玩家和驾驶的载具受力晚一刻）、C 批（受控模拟、轨迹、子步、约束）、D 批回归与性能。

**Claude 交接 · 第八十四批（脚本包：加载、依赖、命名空间、世界包）**。`compileJava`、`compileGameScriptsJava`、`inheritCheck`、`clientSyncCheck` 通过，游戏内没测。规范见脚本手册「0. 脚本包」（`run/gdynworld/packs/README.md`），设计稿 [SCRIPT-PACKS](docs/SCRIPT-PACKS.md)。

- **目录。** 外置内容全部按包放：全局 `gdynworld/packs/<id>/`、世界 `<存档>/gdynworld/packs/<id>/`（同 ID 世界包优先），文件夹或 zip（解到 `gdynworld/.pack_cache/`，只读）。包内 `server_scripts/ client_scripts/ shaders/ assets/ lang/ blueprints/ vfx/`。旧的 `gdynworld/server_scripts|client_scripts|shaders|assets|vfx|blueprints` 不再读，运行目录已迁到 `packs/local/`。
- **`pack.json`。** `id`（即命名空间）、`version`、`apiVersion`（= `0.3`）、`name`、`side`、`depends` / `optionalDepends`（semver 范围）、`after`。`internal/pack/Packs`（发现、解析、拓扑排序、缺依赖 / 版本不符 / 成环连带剔除、`packs.json` 开关）、`Semver`、`PackEvents`（开服切世界）、`PackCommands`（`/lordera packs [list|reload|enable|disable <包> [world]]`）。
- **命名空间。** 原来的 `server:` 换成包 ID（`local:`、`mypack:`），脚本 ID、着色器、素材（同步键 `包/路径`）、特效、蓝图、空位外观都改了；判断外置统一 `Packs.externalNamespace`（不是 core、minecraft、已加载模组）。钩子优先级 core 0、模组 1、包 2。
- **依赖强制。** 编译后按字节码引用检查：用了不在自己依赖闭包里的别的包的类报错（`ScriptLibrary.dependencyLeaks`）。所有包类全名仍全局唯一。
- **可写包。** OP 导入、法杖存蓝图、`/lordera asset` 下载写进 `local`（自动建）。**`ScriptImport` 路径改为 `包ID/相对路径`**（如 `local/demo/A.java`），语言在包根 `lang/`。
- **示例。** `packs/demo-lib`（库，`Shockwaves`）+ `packs/demo-arena`（依赖它的玩家技能 `Stomp`）。`gameScripts` 源码集改指这三个包。两份 README 仍保持一致（`run/gdynworld/packs/README.md` 与内置副本）。
- **Codex 要跟着改（创造附属）。** 镜像同步、MCP（`McpFiles.ROOTS`）、AI 代理工具（`AgentTools` 的 `server_scripts/friends/...`）、`BlueprintService` 的写入路径，都要加 `包ID/` 前缀、按新目录走；`run/client/gdynworld` 下的外置脚本迁成包，`server:` 改为包 ID。
- **没做。** 包的所有者 / 上传权限（按包授权给玩家）、跨包 GLSL `#include`、`exports`、包列表同步给客户端（客户端按「不是已加载模组」判外置）。

**Claude 交接 · 第八十五批（脚本包按包授权）**。`compileJava`、`compileGameScriptsJava` 通过，游戏内没测。

- **所有者。** `Packs.owners / ownedBy / setOwner / mayEdit`，存在包所在目录（全局或世界）的 `owners.json`，和加载无关，改了不重载脚本。OP（二级）什么都能改。
- **上传。** `ScriptImport.denied(玩家, 条目)` 按路径第一段的包 ID 返回没权限的包；`ScriptImportPayload` 改用它（原来只许 OP）。**创造附属（Codex）的同步、MCP 推送请同样先调 `denied`**，就能让包所有者只推自己的包、只拉自己的包。
- **命令。** `/lordera packs owner add|remove <包> <玩家>`（OP）、`mine`、`create <ID> [world]`（`Packs.create` 建空包；非 OP 按服务端设置 `packs.perPlayer`，默认 0，建的人是所有者）。`enable/disable/reload` 仍限 OP，非 OP 的 `list` 只列自己的。
- **安全。** 脚本不在沙盒里，所有者等于能在服务器上跑 Java，客户端脚本也会发给信任服务器的客户端；文档和设置说明都写了。
- **没做。** 只读权限（看别人包的源码）、所有者变更通知、按包限额（文件数、大小）。

**Claude 交接 · 第八十六批（处理 Antigravity 2026-12-17 的 Sodium 跟进和异步、增量优化清单）**。核心 `compileJava`、`compileGameScriptsJava`、`VanillaHooksCheck`、test/model 的 GLB 检查，创造附属 `compileJava`、`syncTransactionCheck` 通过，游戏内没测。**核心网络协议 8 → 9，创造同步协议 4 → 5**，双端一起更新。载具系统、Iris 开包时保留 GLB PBR 属于大设计，待用户确认，没做。

- **素材同步。** `AssetSync` 按 `(mtime, size)` 只重读变了的文件；`CURRENT` 只存元数据，请求时在 `Workers.io()` 读、读前读后核对（不符不发、重扫推新清单），8 份软引用缓存；清单超过 4096 条分批发并警告，客户端超长包报错不截断。`ShaderSync`、`ClientScriptSync` 同样按 `(mtime, size)` 缓存源码。
- **重载。** `DataEdits.reapply(server, force)`：写了 `recipes` / `tags` 的规则脚本（按对象和顺序）、空位内容的标签都没变时跳过，日志 `recipes+tags (skipped)`。注意：`recipes()` / `tags()` 读运行时参数的，只改参数不会重算。`ExternalBlueprints.scan` 读盘在后台、主线程登记；`Packs` 的 zip 本来就按大小和时间增量解压，没改。
- **建筑同步。** `BuildingsPayload(full, buildings, removed)`，单座变化只发增量；登录、换维度、归属 / 升级 / OP 改阵营仍全量。`ResidentDisplay` 下线清缓存。
- **客户端素材和 GLB。** `ClientAssets` 读写缓存在后台，贴图上传后、OGG 落盘后放掉字节（`DATA` 48 MiB 按最久未用淘汰），`texture()` 后台解码、未好返回 null。`GlbGpu.draw` 去掉每模型的 `glGet*`，按贴图换状态，结束统一解绑。`GlbModel` 采样零分配，CPU 顶点按需分配。副视图 GPU 蒙皮只评估：要改 `SecondaryBuffers` / `ViewActors` 接口，单独排期。
- **Sodium / Iris。** 新 `SodiumSectionDirtyMixin` 挂 `SodiumWorldRenderer.scheduleRebuildForChunk(IIIZ)V` 通知 `SpatialIndex`（Sodium 0.6.x 就挂，不受 `lordera.sodiumTerrain` 开关影响）；核对过 Sodium 全部 `@Overwrite`，其余挂点不冲突。开光影包时 HUD 屏幕通道可只读拷主画面给 `SceneSampler`（要深度的照旧跳过，世界通道照旧让出）；行为变化：屏幕通道每次都拷最新画面（含手持物）。`SlotAssets` 外置文件暂未读到时沿用上次生成的条目，不再因等满 10 秒换占位而全量重载。
- **创造同步（Codex 请复核）。** 上传改为 ACK 窗口（2 片，`PushAck`），服务端超时按最后一片计；客户端镜像哈希走 `(mtime, size)` 缓存（锁校验仍读实际文件）；服务端清单和拉取在附属自己的 `lordera-opsync-io` 线程；回滚按 SHA-256 只读差异文件，删了旧的全量路径；`syncTransactionCheck` 离线拿不到配置目录时用默认值。
- **没做。** `glbTexture` 内嵌贴图仍同步解码；`onData` 小文件 SHA-1 在主线程；`GlbBloom`、`PbrBuffer` 的 `glGet*`；回滚读快照清单仍全量算哈希。

**Claude 交接 · 第八十七批（外置素材推送和加载排查）**。核心 `compileJava`、`compileGameScriptsJava`，创造附属 `compileJava`、`syncTransactionCheck` 通过，游戏内没测。协议都没变（核心 9、创造同步 5）。起因：玩家在 `packs/` 做好的素材推上服务器后没变化、有时不加载、推送慢。原因是 `sync push` 只读镜像 `op_sync/<服务器>/` 不读 `packs/`，超上限或有冲突整次作废，被跳过的素材只写日志。

- **`/lordera_creation sync upload <包ID> [delete]`（Codex 请复核）。** 直接读本机 `gdynworld/packs/<包ID>/`，以本机为准覆盖服务器上哈希不同的文件；按 `maxUploadFiles` / `maxUploadBytes` 自动分批，每批成功后重要清单再发下一批，灰字报进度，失败后重跑只发还有差异的。服务器多出的文件默认保留并提示数量，带 `delete` 才删。请求 id 带 `1<<30` 标记，服务端据此列出包内语言文件、不改道到 `local`，服务器没有这个包或是 zip 包回 `pack_missing`。不动镜像和基线。包所有者（非 OP）可以用 upload 推自己的包（每片 `Packs.mayEdit`），push / pull / log / rollback 仍限 OP。分批上限读本机配置，服务器配置更小时一批会被拒。
- **素材被跳过时提示。** 服务端扫描时文件名不合法、超过上限、PNG 不合格，新出现的问题红字发给在线二级 OP（最多列 5 条），OP 登录时再汇总；文件没改不重复报。客户端 PNG 校验失败、哈希不符黄字提示自己，每个哈希一次。修了 GLB 哈希不对无限重下。语言键 `message.gdynworld.asset.skipped.*`。
- **下载流水线。** 每个大文件最多 3 片在途，乱序按 offset 写入；同时 4 个大文件的名额满时暂存第一片排队，不再丢弃重下。服务端同一哈希并发请求合并成一次读盘。遗留：服务端因文件已变不回片又没发新清单时，这个哈希会卡住。

**Claude 交接 · 第八十八批（自研物理引擎阶段 0：独立求解器）**。`compileJava`、`compileGameScriptsJava` 和离线检查通过。**还没接进游戏，游戏里没有任何变化。**

- `internal/physics/solver/`：`World`（刚体世界）、`Grid`（方块位图，地形和船共用）、`Shape`、`Collide`（窄相）、`Broad`（包围盒树）、`Hinge`（限位、马达、弹簧、断裂）、`Kernel` / `WideKernel`（普通 / SIMD 接触内核，改一边必须同改另一边）、`Crew`（几个线程做一步）。不引用 Minecraft。
- `compileJava` 加了 `--add-modules jdk.incubator.vector`。运行时不带这个参数就自动用普通写法。
- 检查：`./gradlew.bat physicsCheck` 或 `sh test/physics/run.sh [1-6|bench]`，说明见 `test/physics/README.md`。有耗时门槛，没挂在 `check` 下面。
- 结果和已知不足见 [PHYSICS-RESEARCH](docs/PHYSICS-RESEARCH.md) 的「阶段 0 结果」。下一步是阶段 1：做成后端，接 `RigidBodies`。

**Claude 交接 · 第八十九批（自研物理引擎阶段 1：接进游戏）**。`compileJava`、`compileGameScriptsJava`、`physicsCheck` 通过；隔离测试服 `test/sable/smoke.gradle` 不带 Sable 和带 Sable 分别 32、29 项通过；单人实机试过，联机没测。网络协议升到 13，双端一起更新。

- **接口。** `api/physics/Bodies`（创建、查询、射线、爆炸）、`RigidBody`、`Joints`（固定、铰链、限位、伺服、马达、断裂）。旧 `RigidBodies` 已删，不留兼容。冲量改为世界方向，盒子写全尺寸。
- **后端。** `internal/physics/backend/Backend`，服务端设置 `physics.backend`（builtin 默认 / sable / valkyrienskies 还没接），也可用 `-Dlordera.physics=`。没装的退回内置并红字提示 OP。
- **内置。** `internal/physics/builtin/`：求解在 `Workers` 上算、晚一刻，每游戏刻三步。地形按区段载入，改方块会叫醒。区块卸载时连着的一组一起冻住，`keep` 的存在 `lordera_bodies`。
- **同步。** `BodySync` 每人每刻一个包，睡着的不发，客户端晚两刻插值（`ClientBodies`）。
- **求解器改动。** 高速撞上几块分开的小盒子会弹飞，改为迎面速度过 12 格/秒时多解几遍。醒着的物体受不变的力也能睡。
- **顺带修的。** 新加的枚举设置在旧配置里没有这一项时会让服务器启动崩溃，已修。
- **实机反馈修的。** 刚体推动玩家时不再冲掉「踩着地」和「撞着东西」的标记（跳不起来、疾跑断续）；蹭着刚体按最近几刻走不走得动判断疾跑（`movement/Scrape`）；陡侧面只在水平方向让开，不吃掉起跳；陷进刚体时每刻推出来（`Movement.free`）。高速撞击只对碰着的那几块多解；一刻算超 30 毫秒就少走几步，动作变慢、服务器不等（`/lordera physics` 的 `speed=n/3`）。
- **示例。** `demo/PhysicsWand.java`。开发启动参数加了 `--add-modules jdk.incubator.vector`，不带也能跑，慢一些。
- **没做。** 和 `Colliders` 平台互撞、三角网格、瓦尔基里后端、和 Sable 的性能对照。

**Claude 交接 · 第九十批（自研物理引擎阶段 2：连接、车轮、物理组件、小轿车）**。隔离测试服不带 Sable 36 项、带 Sable 29 项通过，单人手感待实机，联机没测。网络协议升到 14，双端一起更新。脚本写法见手册「刚体」一节。

- **求解器。** 摩擦改成圆形（原来斜着滑阻力大 √2 倍）。地面按方块分摩擦和弹性。新增六向连接 `SixAxis`、`Rope`、`Gear`、`Wheel`，和 `Hinge` 共用 `Joint`。普通写法和 SIMD 逐位一致。
- **接口。** `Joints` 新增 `custom / slider / ball / rope / gear / wheel / between`，`fix` 的 b 可以是 null（钉在世界上）；`Bodies` 新增 `surface / find / assemble`；`RigidBody` 新增 `pose / data / onTouch`；新 `Seats`。Sable 后端不支持新的连接和车轮，用到会抛错。
- **脚本。** 新种类 `BodyScript`（`Kind.BODY`），组件基类 `BodyPart`、图纸 `BodyPlan`。挂载列表存在 `lordera_bodies` 里，旧的连接存档不兼容。
- **核心没有轴承、车、门。** 它们是脚本 `packs/local/server_scripts/physics/parts/` 和 `demo/machines/`，仓库副本在 `examples/physics/`。物品 `demo:machine_kit`。
- **顺带修的。** 贴着歪刚体起跳偶尔被清零：分段位移相加差一个末位，原版按完全相等判断撞没撞头。
- **给 Codex。** 旧轿车模型已删，要用见第九十四批的备份。
- **待测。** 带耗时门槛的 `physicsCheck` 第 1、4 项要插电重跑（这次只跑了不计时的 2、3、5～8）。
- **没做。** 引擎声、绳子的模型（现在用粒子点出来）、受力的客户端预测、和 Sable 的性能对照。

**Claude 交接 · 第九十一批（AI 测试和调试工具）**。编译、`inheritCheck`、`clientSyncCheck`、`coroutineCheck`、附属 `mcpCheck`、`syncTransactionCheck` 通过；测试命令和四个 MCP 工具在真的测试服、隐藏的创造客户端里调过。用法见 [AI-TESTING](docs/AI-TESTING.md)。

- **给 Codex / Gemini：改完脚本先跑 `python test/run.py --changed`**，几秒出结果。新玩法把测试写在包的 `tests/` 里，写法见手册「给脚本写测试」，照抄 `packs/local/tests/machines/`（仓库副本 `examples/physics/tests/`）。要看画面加 `--view`。不用再为了验证脚本往 `test/sable/` 里加 Java。
- **核心。** 新增 `api/test/`（`ScriptTest`、`TestSite`、`TestPlayer`、`Expect`、`Inspect`）、`internal/testing/`、`internal/client/testing/`、`internal/script/TestScripts`。只在带 `lordera.test` 系统属性的测试进程里生效。
- **连接受力。** `Joints.Joint.force() / torque()`，第一次读时开始统计。
- **求解器。** 物体全部移除后从头发编号：以前同样的摆法会因为编号顺序不同算出不同结果。
- **创造附属。** MCP 加 `lordera_screenshot`、`lordera_inspect`、`lordera_trace`、`lordera_test`；「标记问题」键默认 F8，存到 `gdynworld/marks/`。
- **没做。** 联机双客户端测试；带 Sable 的测试仍走 `test/sable/smoke.gradle`。

**Claude 交接 · 第九十二批（船上方块的隐藏世界，小样第一步）**。编译和脚本测试通过，还没接进玩法，游戏里没有变化。

- **做法改了。** 不再每艘船一个小世界，改为每个维度一个共用的隐藏世界，船要跑机器时把自己的方块段直接挂上去。设计和实测见 [BLOCK-SPACE-DESIGN](docs/BLOCK-SPACE-DESIGN.md)。
- **代码。** `internal/physics/space/`；访问转换器开放 `ServerLevel.chunkSource`；`LevelChunkMixin` 对隐藏世界不发地形、建筑通知。
- **测试。** `packs/local/tests/space/HiddenWorldTest.java`：同一套机器和地面逐刻比对 1500 刻完全一样，中途收回再挂上也一样。
- **场景物品。** 用户定：旧的场景物品以后整个重写，不再默认 Sable。现在先不动。
- **没做。** 实体、光照、声音、网络、存盘、刚体对接；模组机器没试。

**Claude 交接 · 第九十三批（模型和方块是同一种物体）**。编译、`inheritCheck`、`clientSyncCheck`、`coroutineCheck`、创造附属编译通过，脚本测试带画面 33/33 通过。联机、模组机器、带 Sable 没测。网络协议升到 15，双端一起更新。写法见手册「刚体」一节，实现见 [BLOCK-SPACE-DESIGN](docs/BLOCK-SPACE-DESIGN.md) 第 9 节。

- **方块。** 刚体可以带几片方块（`BlockPiece`），边走边放、挖、开箱子，红石和熔炉照常，跟着存档。真实坐标用 `BlockPiece.world / real / of`。
- **零件。** `parts / partAt / breakOff / mount / onDamage`，`BodyPart.touched / damaged`。`mount` 把静态物品装到船上；`physics/Placing.java` 一套写法管地上和船上。
- **哪里能放。** `BodyPlan.build / buildArea / buildAreas`，GLB 里名字以 `BUILD_` 开头的长方形平面。互相插进去的放不下（`Bodies.free`）。
- **兼容靠统一换算，不逐个方块适配。** `FarZone` 加几个 Mixin：查区块、改方块、声音、实体、量距离、模组包。床和重生锚能用（`Berth`）。
- **撞击。** 核心只发 `Bodies.IMPACT`、`Bodies.RAMMED`，声音、碎屑、撞人伤害在新的内置规则脚本 `core:BasicImpacts`。
- **测试框架。** `TestSite.eye / press / screens / reopen`；测试玩家现在会被船带着走，切到非旁观模式会落地。
- **给 Codex。** `examples/sable` 已删，见第九十四批。

**Claude 交接 · 第九十四批（删掉旧的场景物品）**。用户定：只删，不重写。编译、脚本测试通过，带 Sable 的测试只编译没跑。

- **删了。** `examples/sable` 整个目录（场景库、轿车、房子、三槽锁、叠放和装配工具、两盒连接演示、模型和生成脚本），以及开发实例和创造附属单人包里的同一批文件和语言键；核心 `MovingSpaces`、`SableGrid`。
- **影响。** 存档里以前放的这些东西不再出现。现在不能把我们的物品放到 Sable 船上，等以后做适配。发布流程不再打包场景试玩 ZIP。
- **还在。** 可选的 Sable 刚体后端、`PartRay`、`SpatialNode`、`Colliders`。`internal/physics/SablePoints` 只在内部用，让射线和 Sable 船上的方块比得出远近。
- **以后做场景物品** 用 `BodyScript`、`BodyPlan`、`RigidBody.mount`，照 `examples/physics/` 写。
- **备份。** 本机 `run/gdynworld/old-scene-objects-20261223.zip`，不进 git。`stack-stage` 里的旧副本没动。
- **测试。** `test/sable` 只留和旧场景无关的部分，`sceneCheck` 改名 `movementCheck`。
- **待查。** 带画面跑完整套 33 项后关测试客户端，有一次卡在保存世界两分多钟（主线程一直在转），被强行关掉。单独跑船和隐藏世界两组都几秒退出，没重现。
- **物理计时。** 插电补跑：第 1、4 项通过；第 5 项「改一格」约 77 微秒，通过。

**Claude 交接 · 第九十五批（物理引擎：形状、分组、感应、弹簧曲线；点击和射线走原版）**。编译、`inheritCheck`、`clientSyncCheck`、`coroutineCheck`、创造附属编译通过；求解器离线检查通过，普通和 SIMD 写法逐位一致；脚本测试 40/40，带画面的船、甲板、形状三组 15/15。联机、模组机器、带 Sable 没测。网络协议升到 17，双端一起更新。写法见手册「刚体」一节。

- **形状。** 求解器新增 `Form`（球、胶囊、最多 64 点的凸包），滚过方块接缝不颠，有滚动阻力，高速不穿墙。`Colliders.Box` 多一个可空的 `form`，生物站立、射线、插模检查、存档、同步都认它。
- **接口。** `Bodies.touching / sweep / sensor`、碰撞分组 `group / ignore`、`RigidBody.onBlock`、`Joints` 的弹簧曲线、`BodyPlan.shape / breakable`。Sable 后端不支持这些，用到会抛错。
- **点击走原版。** 射线返回真世界落点加船上的方块坐标，按键、方块专用的转发代码都删了。模型零件写了 `breakable` 就能选中、挖掉，选中框和裂纹是原版画的。射线以后按落点写方块的也会落到船上（`Landing`）。
- **顺带修的。** 关服时区块还在生成会卡在「保存世界」（原版 `processUnloads` 转不出来），已修（`ChunkUnloadMixin`），第九十四批待查的就是它。
- **脚本。** `physics/parts/` 新增 `LeverPart`、`PlatePart`；机械箱新增操作台、各种形状；飞行甲板不单独配音，脚步、放、挖用原版的。
- **没做。** 挖断后分成两半、结构受力、软体、按真实坐标扫方块的模组。

**Claude 交接 · 第九十六批（挖断分两半、结构受力；压力板、模型侧面放方块、圆形外观）**。编译、`inheritCheck`、`clientSyncCheck`、`coroutineCheck`、创造附属编译、求解器离线检查通过；脚本测试 50/50（真手操作的几项只在带画面时跑），带画面的 8/8。联机、模组机器、带 Sable 没测。网络协议升到 18，双端一起更新。写法见手册「刚体」一节，实现见 [BLOCK-SPACE-DESIGN](docs/BLOCK-SPACE-DESIGN.md) 第 9 节。

- **断开。** 身上的方块被挖断、炸断会变成两个物体，箱子内容、速度、转动各跟各的。通知是 `Bodies.SPLIT`，声音和碎屑在 `core:BasicImpacts`。脚本、连接、座位留在原来的上。
- **结构受力。** 太长、太重、撞太狠会从最吃紧处断。强度由原版抗爆性推出来，不逐个方块配。`strength(倍数)`、`stress()`、`weakest()`；服务端设置 `physics.stress` 可关。**给写脚本的：以前拼的很长的方块船现在可能会自己断，不想断写 `plan.strength(0)`。**
- **模型侧面放方块** 走原版右键流程，动作、声音、扣数量都是原版的，客户端先画出来不用等服务端。
- **压力板。** 真玩家站着不动时服务端多半记成「没踩着地」，重量时有时无；改为按位置和速度判断，睡着的物体也收得到重量。
- **圆形外观。** 球和胶囊的面朝反了，已修。

**Claude 交接 · 第九十七批（点零件也走原版、每面摩擦、压弯、软体）**。编译、`inheritCheck`、`clientSyncCheck`、`coroutineCheck`、创造附属编译、求解器离线检查（1～3、5～12）通过；服务端脚本测试 64 项通过，真客户端 63 项通过，不带 Sable 的旧测试 31 项通过。联机、模组机器、带 Sable 没测。网络协议升到 19，双端一起更新。写法见手册「刚体」和「软的东西」两节，实现见 [BLOCK-SPACE-DESIGN](docs/BLOCK-SPACE-DESIGN.md) 第 9 节。

- **统一转发。** 隐藏世界里的查询、掉落物、声音、数据包整体换算到真实位置，修了打碎后掉落物先卡一下、放不下的方块闪一下、方块变黑、箱子没声音。左右键点模型零件改走原版点方块的流程，自己写的点击代码（`BodyTouch`、`BodyAim`）删了。
- **还写死的。** 床和重生锚（原版只记世界坐标，得另记是哪艘船）、活塞正在推的方块、方块重量按声音种类估、模型撞击一律当铁的声音。
- **每面摩擦。** `形状.grip(面, 摩擦)`、`plan.grip(...)`；身上的方块按各自种类算。
- **压弯。** 快断之前先弯，只改画面，碰撞不变。顺带修了受力两处错：上下都压着东西时力会互相抵掉，吊点离方块远时力会丢。**以前算少了的船现在可能会断。** 客户端设置「压弯画面」可关。客户端逐帧过渡（0.2 秒，三百格每帧约 0.3 毫秒），断开的两半也从弯的慢慢变直。
- **死循环热修。** `BodyBase.partAt` 在带方块的物体正好撞在零件上时出不来，整个服务端卡死；回归测试 `CarTest.crashWithBlocksOn`。
- **软体。** `Softs.cloth / jelly`、`SoftBody`，新功能项 `Bodies.Feature.SOFT`。机械箱加了蹦床、旗子、果冻、压弯的天平。
- **测试框架。** 测试玩家死了会马上复活；换键会先松开上一个。真客户端一项一项实时跑，全套要十分钟，平时跑服务端全套，加 `--view` 只挑要看的几项。

**Claude 交接 · 第九十八批（弯了以后站得对点得对，材料，断裂特效，玩家体重）**。编译、`inheritCheck`、`clientSyncCheck`、创造附属编译、求解器离线检查（7、11、12）和脚本测试通过。联机、模组机器、带 Sable 没测。网络协议升到 20，双端一起更新。写法见手册「刚体」一节。

- **跟着弯。** 站立、点击、踩踏、选中框都按弯了的位置；物体之间互相撞还是按直的。
- **材料。** 方块重量改按原版硬度，**木头比以前重一倍多，用推力飞的木船可能要加力**。弯曲能力按软硬，黏液块很容易弯。脚本接口 `Bodies.blockWeight / blockBend`。
- **断裂特效。** 在 `core:BasicImpacts`。
- **玩家体重。** 服务端设置「玩家体重」，默认 2（以前是 1），脚本改 `gdynworld:mass` 属性是在它上面乘。

**Claude 交接 · 第九十九批（撞击和零件、水和气室、空气动力、创造附属物理物品、过山车）**。联机、模组机器、带 Sable 没测。网络协议升到 22，双端一起更新。写法见手册「刚体」一节，物品用法见 [创造附属说明](creation-expansion/README.md)。

- **撞击。** `Bodies.RAMMED` 改成 `Bodies.BLOW`（被撞、甩出去撞墙、被夹住都发）。推东西按玩家体重算；箭、弹幕、人掉下来都算冲量（`knock`）。站在急刹的甲板上会打滑，下船带着船的速度。
- **零件怎么掉。** `BodyPlan.hold / on / tack` 写清零件连在哪几处，力真的从那里过。金属弯过头回不来。**模型件没挨着方块等于没装上，会自己掉。**
- **水和气室。** 浮力、进水、沉船、密封房间、热气。服务端设置「水」「空气」。
- **空气动力。** 一格厚的方块板就是机翼，会失速，越高越稀。`Wing`、`Physics.wind`、`FlapPart`、`PropellerPart`，飞机和热气球在机械箱里。
- **脚本接口。** 方块拿起来 / 放回去 `Bodies.lift / land`；改空气、水的力和拦下断裂 `AIR_FORCE / WATER_FORCE / BREAKING`；作用在一点上的力；沿曲线滑 `Curve`、`Joints.rail`；`loads / lifts / syncId`；客户端 `ClientPhysics`、`WorldDraw.tube / xrayQuad`、`ClientInputs.onClick`。
- **创造附属。** 物理调试物品 11 件、过山车 2 件，全是内置脚本。
- **给写客户端脚本的。** 只在变化时发给客户端的数据，隔几秒整份补一次，不然客户端脚本热重载后就丢了。

**Claude 交接 · 第一百批（联机、装饰碎块、布娃娃、乱撞长测）**。网络协议升到 23，双端一起更新。模组机器、带 Sable 没测。写法见手册「刚体」一节，测试见 [AI-TESTING](docs/AI-TESTING.md)。

- **联机。** 新增 `python test/run.py --guest`，再开一个真的客户端从网络连进来测。修了站在开着的船上会往后漂：两端改传「踩着哪个物体、身上哪一点」（`Riding`）。
- **装饰碎块 `Decor` / `ClientDecor`。** 只在客户端算，不挡路、不存档。客户端设置「装饰物理数量」。
- **布娃娃**是内置脚本 `core:BasicRagdolls`，默认开，关掉就是原版的倒下。新信号 `Damage.KILLED`。GLB 模型的 NPC 和末影龙照原版倒。
- **乱撞长测 `SoakTest`。** 查出并修了两处崩服、一处力算到无穷大、存档留空壳、停着的船机器偷偷转。
- **给写脚本的。** `Joint.onBreak` 现在装在上面的物体没了也会调。

**Claude 交接 · 第一百零一批（飞行特效、连接物品连不上）**。网络协议升到 24，双端一起更新。

- **飞行特效重做。** 翼尖拖尾改成柔边、平滑的雾带，不再抽搐；客户端设置「飞行特效」可选关闭、翼尖拖尾（默认）、风丝、全部。旧的「气流画面」开关删了。
- **连接物品。** 真手右键点会动的物体时，弹簧、绳子、调节器这些一直把它当成世界，全都连不上，已修。
- **受力。** 焊接（`Joints.fix`）的力以前会丢，现在从两个物体挨着的地方过。重量直接长在梁上、焊、弹簧、绳子吊，梁的吃紧程度一样。**以前焊着大件没断的，现在可能会断。**
- **上船视角跟随倾斜。** 客户端设置，0～100，默认 0（关）。准星不受影响。
- **接口。** `ItemScript.useFirst()` / `ScriptItem.useFirst(true)`：物品先于方块生效。点模型零件时也按原版顺序先问手里的物品。

**Claude 交接 · 第一百零二批（原版实体上船、驾驶、撞凹、船灯；关掉 Photon）**。网络协议升到 25，双端一起更新。模组机器、带 Sable 没测。

- **掉落物、原版船、矿车、TNT** 待得住在动的船上，活塞能推人和物体。
- **开车** 画面少晚两刻。**大堆物体** 接触计算省四成多，一千个的大堆整刻大约快三成。
- **模型撞凹** `RigidBody.dent / dents / mend`，规则在 `core:BasicImpacts`。机械箱加了铁皮油桶。
- **船灯** 照亮周围的地面，只是画面。
- **创造附属** 加了阻尼器、陀螺仪。
- **Photon 已移除**，jar 挪到 `creation-expansion/run/client/mods-disabled/`。**给 Gemini**：两份方案 [界面库](docs/UI-KIT-PLAN.md)、[特效编辑器](docs/VFX-EDITOR-PLAN.md)。
- **给写物理脚本的。** `RigidBody.inertia()` 可以拿到转动惯量。

**Claude 交接 · 第一百零三批（物品合批、视野远景、天穹光影重写）**。只在客户端，网络协议不变。没有在 Sodium、Iris 下测。数字和没做的见 [RENDER-PLAN](docs/RENDER-PLAN.md)。

- **物品合批** 默认开，一地掉落物和经验球明显变快，样子不变。
- **视野远景** 默认关，在客户端设置里开，走过的地方才有。
- **天穹光影** 默认关。它是内置资源，核心 Java 不认识它：脚本 `lordera_scripts/shaders/CelestialShaders.java`，着色器 `shaders/core/celestial/`。想改画面用资源包盖掉，或照着抄进自己的包。创造附属里的旧版已删。
- **船、车、箱子** 进了阴影和地形通道，自己写光影的看手册「会动的方块」。

**Claude 交接 · 第一百零四批（自有界面库进游戏验收，去掉 LDLib2）**。网络协议不变。没有在 Sodium、Iris 下测。写法见手册「自己写界面」。

- **创造附属不再依赖 LDLib2 和 Photon**，只要两个 JAR。本机的 ldlib2 jar 挪到了 `creation-expansion/run/client/mods-disabled/`，没删。
- **八个界面**都换成自有界面库，在真客户端里逐个打开看过。面板能拖成单独的系统窗口。
- **蓝图编程以前是坏的**（生成的代码编译不过，写进没人读的旧目录），已修：生成的脚本真的挂到 NPC 上跑过。
- **内联标记重做。** 核心只解析、转义、嵌套和排版，每个标记的意思由脚本用 `InlineText.Scope` 登记，能写按钮。旧写法不兼容，见 [内联标记](creation-expansion/docs/inline-example/README.md)。
- **客户端设置「界面主题」**：暮色（默认）、浅色纸、原版、液态玻璃。
- **给写界面脚本的。** 用 `api/ui` 的 `View`、`Build`、`Widgets`、`Dock`、`Graph`，自己画用 `ui.canvas`。不要再用 LDLib2。
- **顺带修的。** 从主菜单进世界时，启动时编好的客户端脚本被丢掉又从头编一遍，头顶血条、技能栏晚几秒到二十几秒才出来；现在进世界约 1 秒。
- **测试。** `test/run.py` 加了 `--addon`，把创造附属装进测试客户端。
- **给 Gemini。** 界面库这些文件现在归 Claude，要改先写请求。
- **没做。** 脚本包 `ui/` 目录同步、服务端界面会话、特效编辑器。

**Claude 交接 · 第一百零五批（窗口、行为树、修一批实机问题；1/16 错位的设计和压测）**。没有在 Sodium、Iris 下测。

- **窗口。** 顶层 `ui.window` 自带标题栏，右上角是铺满和关闭，能拖、能拉边拉角，双击标题栏铺满，位置、大小、分栏都记在本机。自有界面不再跟着原版自动缩放放到最大，窗口里装得下东西。**给写界面脚本的：不用再自己画叉号。** 顺带修了窗口总比写的小一圈。
- **行为树**按从上往下的树画，双击收起，`Graph.autoLayoutTree`。
- **修的。** 方块物体热重载后贴图变成别的方块、软体不见；远景停在一处不刷新；掉落物在动的甲板上抖；TNT 点燃没声音、穿模；飞机起不来、自己散架；热重载后脚本静态块里登记的监听被清掉。
- **车、甲板的最高速度**由动力等于阻力得出，不再写死上限。**爆炸射线**在 CPU 上复用查过的方块，两百个 TNT 约快三倍，结果和原版一致。
- **手柄**能定住，按住 Tab 用鼠标转。新接口 `ClientInputs.onTurn`、`ClientHud.Element.TAB_LIST`。
- **光影。** 天穹光影中、高档默认开光线追踪，中档约多 1.6 毫秒显卡时间；只认方块，船、车、生物不挡光，船身照普通光算。掉落的、手持的、着火的会照亮周围（内置脚本 `core:BasicGlow`，三样各有开关）。新接口 `SpatialData.tones / glow`、`Volume.pack`、`SceneLights.glow / paint`，写法见手册，数字见 [RENDER-PLAN](docs/RENDER-PLAN.md)。
- **远景。** 没走过的地方由服务端生成地形补上。镜头突然抬高往下看时，近处陡坡谷底还会露出几小片天空，待查。
- **白天光影抽搐，找到一个原因并修了。** 画地形的影子时，着色器里还留着上一个物体的姿态。附近有船、车在动，树和房子的影子就会没掉或者跟着乱甩。回归测试 `CelestialTest.terrainShadow`。

**Claude 交接 · 第一百零六批（1/16 错位的层，第一步）**。网络协议升到 27，双端一起更新。联机测过，Sodium、Iris 没测。写法见手册「错开几个 1/16 格的方块」，实现和数字见 [BLOCK-SPACE-DESIGN](docs/BLOCK-SPACE-DESIGN.md) 第 10 节末尾。

- **微调键**（默认 V，可改）按住放方块：按 1/16 格跟准星走，差一两格像素自动吸齐，潜行不吸，滚轮调离面多远。不按就是原版。
- **接口。** `Bodies.place(level, 角, 方块)`、`Bodies.create(...).still()`（钉住的物体）。
- **画面。** 钉住的方块按世界区段合着画，1024 层同屏一帧约 1.4 毫秒，同样多的普通方块约 0.9。
- **光影下**影子和灯光正常，只是不进光线追踪，砖面比旁边的普通方块偏亮一点。
- **还没做。** 会动的船上微调、半相连和焊接、多格物件、斜面。

**Claude 交接 · 第一百零七批（音效、镜片放大、光影包切换、模型）**。双端一起更新。没有在 Sodium、Iris 下测。

- **音效。** 山洞、船舱里有回声，隔墙变闷，开过去变调。客户端设置里三个开关，默认开，全关就是原版。车和螺旋桨有引擎声。接口 `Sounds.loop(刚体)`、`tune`，墙的软硬用方块标签 `sound_soft / sound_hard`。
- **镜片里单独放大 `ZoomView`。** 只有镜片里放大，外面不变，不画手和 HUD，切世界、重载自己释放。棱镜已经换过去。它会把世界再画一遍，开镜时一帧大约多 5 毫秒。
- **光影包切换。** 状态判断单独拿出来做了离线检查；开了光影包就放掉 `GpuStream`、`ZoomView` 的显存，关掉后从头开始。
- **模型。** 同一帧里一样的 GLB 刚体和碎块合成一批画；远近换档动作不断；细手臂（Alex）皮肤自己认出来，不用设置；动画标记 `GlbAnimation.events`；感应区 `Colliders.triggers`。
- **Blender 插件和检查工具**在 `tools/blender/`，用法和名字约定见那里的 README。插件还没在 Blender 里跑过。
- **离线检查。** 新增 `modelCheck`，挂在 `check` 下面。

**Claude 交接 · 第一百零八批（行为树）**。

- **生产** 几样产物一起算放不放得下，不再只放下一部分。
- **受伤记录** 免伤帧或被取消的不再留在内存里；受伤途中又挨一下时，外面那下的 `Damage.DEALT` 也会发。
- **建筑技能** 返回要做一会儿的节点时，交给建筑自己的执行器（按钮、定时、`Effects.cast` 都是）。没做完再点会提示「正在施放」。
- **等手脚、等共享资源** 改成有变化才重新安排，先后规则不变。
- **给写节点的。** `body()` 只应该在节点自己推进时变；等着的节点要是因为外面的事变了，调一下 `Executor.wake()`。
- **没做。** 通用上层效用节点，以及建造修复、去食堂、攻城三条闭环，由 Claude 以后做。

**Claude 交接 · 第一百零九批（脚本包第二阶段）**。写法见手册「脚本包」「写代码的环境」「着色器里引用公共文件」。

- **热重载。** 改注释不再连带重编，改代码只重编真正引用它的。一组脚本接不上时一起退回旧版。
- **着色器。** `#include <包>:路径.glsl` 引用依赖包的公共文件，报错带包、文件和行号。
- **`pack.json`。** 新增 `exports`（只开放列出的类和着色器）、`permissions`（能力清单，只列不拦），OP 用 `/lordera packs audit` 查看。
- **给写脚本的。** 依赖检查现在也看方法体，以前漏掉的跨包调用会报错，在 `depends` 里补上即可。
- **创造附属。** `/lordera_creation ide [gradle]` 生成带补全的工程。

**Claude 交接 · 第一百一十批（创造附属收尾）**。

- **AI 创作台** 去掉了大段介绍文字，文件和包页面小窗口也排得下。特效编辑器（Gemini 写的）接进了创作台。
- **包所有者**（不是 OP）能拉自己那个包在服务器上的文件；新建包时 ID 撞上已有的会被拒绝。

**Claude 交接 · 第一百一十一批（按 Gemini 三份规划：物理涌现、音效、渲染和光影）**。网络协议升到 30，双端一起更新。没有在 Sodium、Iris、Sable 下测，声音没有人耳验收。逐项状态见 [施工单](docs/PHYSICS-EMERGENCE-WORK.md)，写法见手册「拟真规则」「音效库」。

- **拟真默认全关。** 服务端设置「拟真」有三档预设和十五个单独开关（`PhysicsRule`）。**压弯折断现在默认也是关的**，想要就打开。撞坏地图不跟预设，只能单独开，不破坏建筑和保护区。
- **物理。** 裂纹统一一张表（挖、炸、撞、子弹）、弹道和跳弹、扭转、发热烧红、燃烧烧塌、气室温度和超压、地面效应和尾流、高空吸人、撞飞倒地；开车不再回弹，脚下不打滑。实验方块和发电机是脚本。
- **音效。** 一个声音怎么变写在 `.sound.json` 里，脚本只给参数；能不用录音直接合成。总线、压低、限流、远处晚到、门窗传声、分层音乐，创造附属有声音编辑器。单个声音上限 8 MB，可以是 WAV。
- **渲染。** 地形、箱子合批、墙后的不画、后台降帧默认开；「树冠里面的不画」默认关。都有开关。新的「世界分辨率」「自动降分辨率」，界面保持清楚。
- **天穹光影。** 真实大气、体积云和云影、软阴影、染色玻璃投色、雨后积水、LabPBR 资源包、最多 255 盏灯、抗锯齿、眼睛适应明暗。每项有开关。
- **给写光影的。** 要亮过 1 的颜色登记 `RenderHooks.FLOAT_SCENE`，自己在 `PostStage` 8 压回来；命名目标总上限改为 512 MB；屏幕大小用 `ScreenSize`，别用窗口大小。
- **求解器。** 几个连接对着拉同一个很轻的物体，不再越拉越快把它甩飞。
- **实机反馈修的。** 撞碎很多格时一刻里只有前十格喷原版碎屑（那一下的卡顿主要在这）；「撞坏地图」关着，地面也会留裂纹；烧黑和烧红合成一层画，不闪了；远景平地上的泥土色条纹；傍晚脚边一圈暗。
- **没做。** 紧凑顶点、文字合批、Hi-Z、ReSTIR、跳空砖（试过或估过，没有好处或换来的不多）；船和生物不进光追；远景在镜头突然抬高时，陡坡谷底可能露出几小片天空。


**Claude 交接 · 第一百一十二批（磁力、引力源）**。写法见手册「拟真规则」。

- **两个新开关**，在服务端设置「拟真」里，默认关，跟「拟真」档一起开。
- **`Magnets`、`Gravity`** 只管力怎么算；永磁铁、电磁铁、引力核心、重力板是脚本方块 `demo/lab/FieldBlocks.java`，地上、船上都能放。
- **没做。** 脚下方向跟着引力变（绕着小行星走、倒立）；引力不影响粒子；电磁铁只认红石信号，没有真的电路。

**Claude 交接 · 第一百一十三批（设置界面重新分类）**。

- **客户端** 分成常规、画面、远景、性能、声音、光影、外置脚本；**服务端** 分成拟真、物理、性能、脚本与管理、外置脚本。存档里的设置键没变。
- **`ServerSettings.CORE` 删了**，核心的服务端设置分在四页里；`gdynworld:` 开头的页可以用 10 以下的顺序号，附属照旧从 10 开始。
- **漏翻译的检查** 在 `tests/ui/SettingsTest.java`：打开每一页截图，服务端每个选项的名字、说明、选项值没翻译就报错。加设置后跑一下。

**Claude 交接 · 第一百一十四批（开发者工具、求解器提速、C++ 对照）**。用法见 [AI-TESTING](docs/AI-TESTING.md) 第 4 节，MCP 见 [创造附属说明](creation-expansion/README.md)。

- **`test/run.py` 新参数。** `--bench` 跑分并和基准比，差别比自己的波动小就写「看不出差别」；`--profile` 出火焰图；`--check` 0.1 秒查脚本；`--api` 查接口；`--log` 折叠日志；`--approve` 存截图基准。
- **游戏里。** `/lordera profile [秒]`；「性能 → 卡顿记录」打开后按 F8 带上最近 30 秒，默认关。
- **给 Gemini / Codex。** 改完脚本先 `--check`，再跑测试；说「变快了」之前先跑 `--bench`。
- **C++ 求解器不引入。** 内层循环快 1.4～2.2 倍，但整刻只省一成多到两成多，没到方案里定的四成。数字见 [NATIVE-SOLVER-BENCH-PLAN](docs/NATIVE-SOLVER-BENCH-PLAN.md)。没测 Rust 和带连接、车轮的场景。
- **顺带提速。** Java 求解器原来每次计算都在产生垃圾，已改：一千个物体每刻垃圾 7.7 MB → 0.5 MB，两百个物体求解 0.79 → 0.36 毫秒，结果逐位不变。
- **顺带修的。** 取消了的延时任务会把整代旧脚本留在内存里；脚本里的文本块写到「class … extends ClientScript」会被当成客户端代码删掉。

**Claude 交接 · 第一百一十五批（区块加载和生成）**。数字和做法见 [CHUNK-LOADING](docs/CHUNK-LOADING.md)。

- **开关** 在「服务端设置 → 性能 → 区块加载」，全关就是原版。「多线程生成」默认关，打开后跑图约快三成，地形和存档跟原版逐格一致。
- **临时世界不再漏内存。** 给写脚本的：按世界记东西的表一律用 `PerLevel.map()`，别用 `HashMap` / `WeakHashMap`。
- **没做。** 真客户端里的帧数、`PERF-AUDIT-PLAN` 的六个场景、和 Sodium / Sable / DH 的对比。没和别的地形模组一起测。

**Claude 交接 · 第一百一十六批（传送门小样）**。网络协议升到 31，双端一起更新。设计见 [PORTAL-DESIGN](docs/PORTAL-DESIGN.md)，写法见手册「传送门」。

- **能看穿、能走过去**，玩家、生物、掉落物、箭、单个刚体都行。先只有同一个维度、直立的门，不存档。
- **接口 `Portals`、`ClientPortals`。** 门框和道具是脚本，在创造附属里。
- **`WorldView`** 是底层口子：换个机位再画一遍世界。以后镜子、监控屏接它。
- **开关。** 客户端调同时看穿几扇、看几层；服务端有总开关和数量上限。
- **没测。** 插电的帧数、真地形、Sodium 和 Iris。

**Claude 交接 · 第一百一十七批（无感物理化、推方块、飞机、载具视角、发光、清理）**。网络协议升到 32，双端一起更新。没有在 Sodium、Iris 下测。写法见手册「拿起来、放回去」。

- **方块变成物体看不出来。** 不再偏白，贴图不换朝向，沙子不会掉出去。一刻拿起 200 块，第一次从约 1000 毫秒降到 343，热身后从约 600 降到 25～100（用电池量的）。
- **推方块马上动**，以前要等三四刻。超滑块真的滑了。
- **裂纹。** 火把、花草不再裂，直接掉。
- **传送门** 穿过去那一下不会再看见自己的脸。
- **飞机** 平视、稍微往下看都能起飞，自己爬到安全高度，空格拉起，离地前不压机头。
- **载具视角。** 第一人称跟着车转、左右歪；第三人称按车的大小拉远，不被自己挡。客户端设置能关、能调。
- **发热发光** 改成柔和的渐变，加在原来的贴图上；蹭着的地方一点亮光加火星。
- **清除法杖** `demo:clear_wand`，接口 `Bodies.clear`、`Damages.clear`、`Heat.clear`、`ClientEffects.clear`。**黑洞** `demo:black_hole` 是吸方块的例子。
- **给写着色器的。** json 里的 `blend` 以前不起作用（这个版本的原版不读），现在脚本特效认它，能写加色、预乘。
- **公共接口** 去掉了三处内部类型，`Ui.world` 返回 `WorldPanel`。新增 `gradlew apiCheck`，挂在 `check` 下面：`api/` 再露出新的内部类型会报错，已有的 34 个记在 `test/client-sync/api-internal.txt`，只减不增。
- **没做。** 拿起来的灯不再照亮地面；放到别处会重新随机贴图朝向；转了以后明暗还是原来的；第三人称躲障碍时不管别的车。

**Claude 交接 · 第一百一十八批（换资源不卡、加载消息单独开小窗）**。网络协议升到 33，双端一起更新。数字和没做的见 [RESOURCE-RELOAD-OPT](docs/RESOURCE-RELOAD-OPT.md)。大材质包、Sodium、Iris 没测。

- **脚本物品、方块**加了或改了贴图、模型，直接换上，几毫秒，不再整个重载。
- **F3+T** 不弹全屏，后台换，换上去停约半秒。
- **消息小窗。** 编译、下载、同步、上传、报错都显示在右上角，不进聊天栏，按 F9 看全部。玩家敲命令问的结果照旧在聊天栏，创造附属的 `sync status` 和 `log` 会直接打开窗口。
- **给写代码的。** 这类消息用 `Notices.send`（服务端）和 `ClientNotices`（客户端），别再用 `sendSystemMessage`。写法见手册「加载和上传的消息」。

**Claude 交接 · 第一百一十九批（自由的传送门、物体过到一半、服务器压力、换资源残留停顿）**。网络协议升到 35，双端一起更新。写法见手册「传送门」「服务器压力」，做法见 [PORTAL-DESIGN](docs/PORTAL-DESIGN.md)。

- **传送门** 朝向、大小、轮廓随意，能边开边转、变形，默认单面。刚体能停在一半，两边都受力。太大的卡在门框上。客户端「看几层」设 0 就不画。
- **隔着门放、挖、打、开箱子**，和在露出来的那半截上放、挖。服务端的射线、占位、掉落物测过，**真鼠标那项没过，改了还没重跑**。
- **统一的服务器压力 `ServerLoad`**，五档，两端都能读。以后要按忙闲增减的都用它，别自己量。物理的逻辑分级还没接上。**只编译过。**
- **换资源的残留停顿** 见 [RESOURCE-RELOAD-OPT](docs/RESOURCE-RELOAD-OPT.md)。**只编译过，新加了一个 Mixin，先看能不能启动。**
- **没做。** 跨维度的真实传送门。

**Claude 交接 · 第一百二十批（物理物体减负、几个 AI 同时测试）**。协议不变。**游戏内都没测**，只编译过；分槽和排队用假进程验过。

- **停稳的物体合起来画**，一动就分开。客户端设置「停稳的物体合起来画」可关。开光影时，整块当外观的那种物体仍然一个个画。
- **墙后的小物体不画**，跟「墙后的不画」同一个开关。
- **闲着的方块物体**十秒后收起来，不占服务器；看它、挖它、往上放方块时自己回来。
- **碎块名额**跟着服务器压力变少，多出来的小碎块直接掉成物品。
- **给所有 agent。** `test/run.py` 现在自动分槽、排队，命令不变。`--stop` 只关闲着的，别人正在用的不会被关。测试目录改到 `build/test-slots/`。写法见 [AI-TESTING](docs/AI-TESTING.md)。
- **连击标签 `rapid`**（`Parts.RAPID`）：带它的伤害不受受伤后半秒无敌的限制，也不占别人的。写法见手册「伤害语义」。
- **没做。** 会动的物体的光照搬到显卡上算。

**Claude 交接 · 第一百二十一批（射击手感、原版底层提速）**。协议不变。

- **射击延迟补偿。** 新接口 `Rewind`：玩家开枪按他屏幕上看到的位置算。`CustomBeam` 已经用上。**给写枪和激光的：** 用 `Rewind.ray` / `pierce` 代替原版的实体射线，写法见手册「自定义射线和区域场」。只补活物，刚体和船不补。
- **看得多远按大小。** 大船最远 512 格，小碎块几十格外就不发。
- **原版底层。** 自动存档分到很多刻里做；服务器忙时远处的原版生物少想几次；飞得快不再因为服务器卡一下被拉回。三项在「服务端设置 → 性能 → 原版」，都能关。
- **省内存和省算。** 方块状态表共用一份，测试服省 54 MB（启动参数 `-Dlordera.compactStates=false` 可关，装了 FerriteCore 自动让开）；走路不再逐个问附近的生物挡不挡路；寻路记住哪些方块烫。结果和原版逐个核对过。
- **修了。** `Damage.hurt` 带的标签会一直粘在原版共用的伤害来源上，之后别的伤害也被当成连击或吸血。
- **给 Gemini。** 测试单在 [TEST-HANDOFF](docs/TEST-HANDOFF.md)，结果写到 `docs/TEST-RESULTS.md`。
- **红石整张网一次算完。** 「服务端设置 → 性能 → 原版 → 红石整片计算」，默认开。900 根红石线的场地开关各一次，120 → 18 毫秒，结果逐格和原版比过。**靠更新先后顺序工作的红石机器可能不一样，不对就关掉。**
- **生物合起来画。** 所有生物、玩家、名字、告示牌，不再只是 NPC；240 多只同屏每帧 10.4 → 6.2 毫秒。`NpcBatch` 换成了 `EntityBatch`。**给写渲染的：** 在实体渲染器里自己改状态后要调 `endBatch`，这样攒着的会先画掉。
- **顶点快速上传、长声音最多 32 个**（原来 8 个）。
- **给所有 agent。** 编译用 `python test/run.py --compile`，会排队；几个人同时直接跑 `gradlew` 会互相删输出目录。`--limit` 默认 1500 秒。
- **没做。** 近战的延迟补偿、把整块碰撞箱做成零分配（火焰图里只占几个百分点，先不动）。

**Claude 交接 · 第一百二十二批（中文输入、拼音搜索）**。协议不变。真人打字的手感没验过。

- **输入法**（只管 Windows）。没在打字时输入法断开，WASD、Shift、空格直接归游戏；输入框有光标时自动接上，候选框跟着光标。聊天栏打 `/` 自动切英文。
- **拼音搜索。** 创造栏、配方书、世界列表、脚本列表和自有界面库的搜索，全拼、首字母、混打都行。模糊音默认关。
- 三个开关在「客户端设置 → 常规 → 打字和搜索」。
- **给写界面的。** 自己画的输入框，画光标时调一下 `InputMethod.typing`；自有界面库和原版输入框不用管。自己写的搜索用 `PinyinSearch.matches(名字, 输入)`，别用 `contains`。
- **没做。** 正在拼的字不画进输入框；命令补全不认拼音。

**脚本改写操作**。Before 在目标执行前运行，可调整输入。After 在目标正常完成后运行，可读取或改写返回值。Replace 用签名兼容的新实现替代目标。Around 包围目标，通过 `orig` 调用下一层，允许改参数或跳过原逻辑。Remove 跳过目标语句和它的参数求值，首版只接受能独立移除的语句，若调用位置需要返回值则用 Replace 提供。相同锚点上的 Replace 与 Remove 按脚本优先级选一个生效。已编译的改写仅在对应脚本已绑定时生效，启停只更新绑定。

**Claude 核心交接 · 整方法 Before / After。** 编译阶段识别哪些目标方法声明了整方法 `@Before` 或 `@After`，在入口、正常返回处各生成对应的回调入口。运行时参照原版 NPC 钩子，在脚本挂载、启停、卸载或重载时按宿主和目标方法签名预绑定有序回调。调用时只取已绑定的回调，池为空直接执行原路径。每个回调绑定到自己的脚本对象，以挂载实例 ID 和处理方法标识区分。同一个脚本多开两次就有两个绑定，各读自己的参数和状态，停用一份只移除对应绑定。同优先级按稳定挂载顺序。首版范围为整个方法的 Before / After，方法内部 AST 锚点及其他改写操作沿用现有入口。验收覆盖两份同类脚本各执行一次、禁用一份以及重载后无重复绑定。

**给 Claude · 统一 AST 中的 Before / After。** 用户确认把上一条整方法的回调生成规则推广到所有受支持的 AST 锚点，包括方法内的调用点和命名步骤。

- AST 在编译前解析插入声明。合法锚点按位置和阶段生成共享入口，同一位置的多个 `@Before` 共用一个入口，多个 `@After` 也共用一个入口。Before 在目标执行前调用，可以调整输入。After 在正常完成后调用，可以读取或调整结果。延迟执行的命名步骤要把原逻辑留到执行入口，Before 先于原逻辑运行。
- 挂载、启停、卸载和重载时按宿主、锚点和阶段预绑定有序回调。运行到锚点时直接取已绑定的回调链，空链走原路径。链上每项绑定各自的脚本实例。多开两份就有两个绑定，停用其中一份只移除那份。同优先级沿用稳定挂载顺序。
- 已生成入口的启停只更新绑定。第一次引入未生成的锚点时，增量改写并编译受影响的目标脚本。验收至少覆盖整方法、方法内调用点和命名步骤，检查参数只求值一次、多开与停用、热重载及目标抛错时不触发 After。
- 编译时找不到任何改写声明指向某个命名步骤，就把壳子展开成原表达式或原语句。这个位置无需生成回调入口、参数数组或用于调用原逻辑的闭包。已有改写声明但当前宿主未绑定时，沿已生成入口的空链路径执行原逻辑。
- 战斗树将 `lordera:combat/utility` 作为节点级锚点，传给改写方的业务参数只有 `UtilitySelector` 节点。NPC 仍作为钩子宿主，当前敌人等数据在后续评估候选时传入。当前核心战斗树已有同样只传节点的树钩子。若将战斗树迁入脚本编译器管理的源码，再用命名步骤实现同一入口。

**Claude 交接 · 原版 NPC 回调已扩充**。Codex 先接入 `PathfinderMob` 直接声明的 9 个签名和 `travel`、`move` 等 16 个继承签名，再按完整清单补了 340 个玩法签名，目前共开放 380 个。通用原版入口在 [NpcVanillaHooks](src/main/java/com/gaodynasty/gdynworld/internal/npc/NpcVanillaHooks.java)，`GdynNpc` 中已有处理的回调就地接入。包括牵引、火焰免疫、流体、传送门准入、目标筛选、战斗、掉落、药效、装备、生成和表现。保留实体身份、序列化、网络同步、命令权限及单纯读取内部状态等基础方法的原有入口。四种原版回调注解共用入口，重载按 `params` 区分。绑定时只为实际使用的回调创建临时列表，执行仍直接按编号取已绑定的钩子链。用法见 [脚本说明](run/gdynworld/server_scripts/README.md)。游戏内行为待验证。

#### P1 · 已有功能修复与基础接入

下列独立修复可以在 P0 实现期间并行。依赖项按核心接口完成后接入。

| 请求 | 难度 | 架构影响 | 依赖与分工 |
|---|---|---|---|
| 脚本挂载编辑页 `ScriptEditorScreen` 的未保存提示。用当前启用列表与打开时的列表按顺序比较。添加、移除或重排造成差异时启用「保存」，完全恢复后置灰且不可点击。无改动时「取消」、关闭按钮和 Esc 直接退出；有改动时显示「有未保存的更改，确定关闭吗？」并提供「继续编辑」和「放弃更改」。确认放弃才关闭。点击保存后直接关闭，沿用现有返回控制界面的路径。新增文字走中英文语言文件。 | 低 | 低 | Claude。验收覆盖 NPC、建筑、世界脚本，以及恢复原列表后保存重新置灰。 |
| 修复 NPC 物资交付：代运传入需求 NPC，复核接收容量并按实际送达结算，本人取货沿用已有入口。 | 低 | 低 | 可独立修复，Claude。 |
| 修复占领与染色：排查无归属占领者、守军阻塞、显式占领入口和进度提示；归属生效后只替换可换色方块，给内置小屋、仓库、能源站预留阵营色材料。 | 中 | 中 | 可独立修复；核心建筑由 Claude 负责。 |
| 修复非整方块导航和预览。栏杆、楼梯、半砖、耕地使用实际碰撞面。规划、执行、鼠标落点和排队路点统一复核有效踏面。 | 中 | 中 | 可独立修复，Claude。 |
| NPC 装备耐久。核心只保留盔甲、盾牌、近远程武器和工具的原版耐久路径，避免重复扣除。现有 `WEAR_MULTIPLIER`、倍率规则及天赋修饰迁往「领主纪元-战斗」。 | 中 | 中 | 战斗附属拆分时迁移，由 Claude 提供通用耐久接入点。 |
| NPC 物品使用接口。核心公开物品使用行为树节点及模组适配注册入口，接收 NPC 的物品格和使用目标，执行后按实际结果回写物品与副产物。优先复用原版实体接口或物品专用适配器，需要玩家类型且支持服务端代理时才用 `FakePlayer`。代理的作用域限于一次受控交互，保持 NPC 的物品与动作归属，并复核目标与权限。 | 中 | 中 | 依赖动作节点与权限入口。Claude 做通用接口，Codex 可做物品适配与示例。 |
| 修复建筑左栏滚轮，按实测内容高度统一计算滚动范围及滚动条。建筑低完整度标红，非友方建筑显示实际阵营。缩小后保留阵营标记，NPC 圆形、建筑三角。 | 低 | 低 | 可独立修复，Claude。 |
| NPC 渲染 LOD。客户端按镜头距离及投影大小判断详情级别，配置档位决定边界和允许降级的渲染项。首批可配置动画采样、模型、装备层和阴影，复用视锥裁剪与切换滞回。RTS 可见的阵营圆点、选中提示及选取保留。 | 中 | 中 | Claude 接入客户端渲染。按同屏场景测各档模型提交、动画采样和帧耗时。 |
| 服务端逻辑 LOD。按维度及区块共享粗略距离或基准档位，粗筛可用区块 X/Z 曼哈顿距离。NPC 第一次需要 LOD 时结合区块和自身活动状态算出有效档位，同一 NPC 的多处逻辑直接复用，缓存随区块档位或 NPC 位置、活动状态变化失效。玩家跨区块、换维度、进出按受影响范围更新。`@Update` 的 `OFF` 默认按原间隔，`MEDIUM` 允许降频，`HIGH` 允许关联范围无玩家时暂停。阈值及间隔倍率可配置。`@Update` 回调可在现有参数后选填 `int deltaTime`，单位是游戏刻。传入该回调上次实际执行到本次间隔的游戏刻，计入降频和跳过的刻。首次执行以配置间隔为默认值。单对象按回调和对象或挂载实例记时，区域回调按维度、区域及回调记时，负责人变化时沿用同一组的时间。原来只接收对象或列表的签名继续可用。攻击距离、视线及即时事件走各自规则，寻路可独立配置重算频率和预算。 | 中 | 中 | Claude 定按需缓存和调度，测有效档位计算次数与 tick 开销。 |
| NPC 分段距离。提供统一的距离分档、范围判断和候选排序入口，默认索敌也使用该入口。逻辑 LOD、远处估算和粗筛优先用曼哈顿距离；需要精确半径、射程或排序的调用可显式选择欧氏距离平方，阈值也平方，避免开方。同一次候选排序使用一致的比较策略，精确复核可用保守粗筛过滤后再做平方判断。 | 中 | 中 | Claude 定分段策略与默认索敌接入。 |
| 蓝图热更新。提供按模板 ID 重载的统一入口，供脚本、外部 `.nbt` 导入及法杖保存调用。校验通过后重算对应蓝图的格位满分和总权重，刷新建造预览、尺寸与材料，并标记引用该版本的建筑实例，由核心按 LOD 复核。重载校验失败继续使用上一份有效定义。实体建筑的方块改造走施工或升级流程。 | 中 | 中 | Claude 接入热重载与完整度缓存失效。 |
| OP 外置文件管理。创造附属负责镜像、拉取、推送、删除与回滚。 | 中 | 中 | 核心提供权限检查、原子导入、编译诊断与重载。 |
| 命令修饰与导航。小键盘支持短按一次、长按持续和组合提交。0 是攻击移动修饰，1 是清路，2 是游泳候选。建树时把命令修饰快照挂到任务自己的移动节点，排队、重算路径和交战后恢复移动时继续使用该节点的修饰。核心发布通用寻路事件，带上当前移动节点、修饰集合和寻路上下文。世界脚本通过订阅该事件读取修饰并调整本次寻路的策略、允许的动作或代价。移动技能只负责传递修饰和组织任务。攻击移动保留 0 的交战切换，移动分支继续携带 1、2，让清路和游泳的订阅逻辑能组合生效。默认移动可打开沿路允许交互的门，规划和实际开门均检查门类型与权限。清路可在安全时挖脚下一格，同一条路线可组合步行、游泳、搭桥和许可挖掘。 | 高 | 中 | 依赖命令参数与事件。Claude 开放路径接口，战斗行为由 Codex 接入。 |
| 控制键与标记。右键地面保留移动快捷入口。A 点中单位时直接提交单位，点地时提交落点给攻击脚本。攻击脚本优先加入落点 10 格内目标最近的有效战斗任务，其次攻击最近敌人。已有任务通过脚本内的目标到任务 ID 索引查找。Ctrl 左键的单击和拖拽调用同一个挖掘选择入口，均提交两个方块坐标，单击时两个坐标相同。挖掘技能在服务端 `cast` 中用选中的区域查找仍有效的共享挖掘任务，命中时把整批合格 NPC 加入已有任务，否则创建一个任务并让整批加入。单击时命中包含该方块的已有工地，否则新建单格挖掘；重复提交同一区域复用已有任务。拖拽区域部分重叠时的处理由 Claude 定。挖掘技能的红框由内置客户端脚本绘制。单击与拖拽预览读取客户端当前的两个方块坐标，提交后的工地红框读取服务端同步的任务标识、区域和状态。核心提供通用的选择输入、任务同步与绘制接口。Ctrl 右键拆建筑，Alt 左键复用快速建造节点。清路移动使用绿色空心三角，普通移动保留绿色方框，确认、执行和排队标记一致。OP 的 Q 组合操作和暂停／恢复走独立权限入口。 | 中 | 中 | 依赖选择树及命令修饰。Claude。 |
| 入住和岗位。建筑脚本返回职位表，包含稳定 ID、容量、名称、组和颜色，多个脚本取并集。建筑存档记录 NPC UUID 与职位 ID，运行时可解析成索引。缩减容量时保留已有住户及职位关系，只限制新的入住和预约，离场由玩家或脚本显式发令。一个入住 Effect 接收整批 NPC、目标建筑和职位，统一处理准入、自动预约、移动与抵达复核。 | 高 | 高 | 依赖统一技能、多人任务、预约和 NPC 数据。Claude 做核心，Codex 迁移食堂、医院与铁匠铺。 |
| 住户命令与任务延续。以 NPC UUID 选建筑当前住户；进屋暂停室外任务并保留队列，出屋后恢复。单人离屋是可改写的脚本技能，O 和全部出来批量调用它。换位组合为离屋后把返回同建筑的命令插在队首。脚本以实际发令权限批量下令。 | 高 | 高 | 依赖入住与任务队列。Claude。 |
| 住户选择和详情。进出屋保持 UUID 选中状态，主动取消后不抢回选区。左栏头像支持悬停信息和进度环。I 优先打开虚选 NPC／住户的背包或虚选建筑的详情，支持回退正式单选；顶部原版与脚本属性都保留。I 详情统一方形布局，按需同步需求、预约和实际配送进度。 | 中 | 中 | 依赖住户身份与调度状态。Claude。 |
| 技能声明。类型支持战斗、恢复及扩展标签。可组合声明多种消耗，区分发动者属性、背包和建筑库存；基于岗位选择执行者时只扣其个人资源。显式注解优先于类回调，统一做资格校验与整组扣费，避免部分扣费。 | 中 | 中 | 依赖统一技能及岗位。Claude。 |
| 自动技能使用。只考虑授权自动施放且满足资格、目标、冷却与消耗的技能，按技能类的 `utility` 评分选，再复用施法、自主优先级和身体资源仲裁。 | 中 | 中 | 依赖状态、统一技能和任务入口。Claude 做评估接口，Codex 做玩法规则。 |

**本轮代码审查待办 · 由 Claude 分批处理**

- **已处理（第五批）。** 资源授权、升级验收、并行部位冲突、周期性寻路重算都已改，见上方第五批交接。游戏内待验证：进食占手时走到清路点、跨区块施工和取消。
- **Codex 已修。** 复活失败保留墓档。小键盘修饰在按压期间已用于命令时，松开不会再次挂起。空闲控制界面跳过建造专用射线。移动节点恢复覆盖前的寻路代价。世界和维度脚本逐个更新 NPC 时按 NPC UUID 独立计算 `deltaTime`。Java 编译通过。

- **增量编译与重载。** 依赖追踪覆盖删除脚本与传递依赖。编译、注解和钩子校验通过后再发布新版本，失败保留之前的挂载。无有效代码变化时复用现有类和挂载。

**Claude 客户端交接 · 脚本参数、FPS 与控制模式帧耗时**

- **NPC 近距离模型空心。** 用户截图里从侧后方看，手臂和袖口边缘有明显的透空。请在正常和细手臂皮肤上从近距离侧后方复现，核对底层模型、皮肤外层、背面剔除和动画混合后的部件可见性。验收覆盖空闲、挥手和进食，以及控制模式和普通视角。
- **建筑上方阵营标记。** `BuildingTags.farTriangle` 画出的橙色倒三角较大，粗黑边抢过建筑本身。请把它改小，减轻描边，使建筑三角与 NPC 阵营点在同屏时大小协调。保留阵营色和跟随位置，缩远后仍能辨认。

- **客户端脚本参数。** 允许 `ClientScript` 字段使用 `@Param` 或复用同等的参数声明与校验机制。在 Esc 菜单的「领主纪元」设置页增加客户端脚本参数入口，按稳定脚本 ID 分组，显示本地化名称、默认值和范围。值由客户端本地保存，脚本初始化前恢复。设置修改后更新对应实例，热重载保留按脚本 ID 和参数 ID 关联的值。
- **控制模式 FPS。** 控制模式左上角显示小号 FPS。复用 Minecraft 已经统计的帧率，显示开关可以放在同一个 Esc 设置页。
- **帧耗时排查。** 对比相同场景、尽量相同镜头构图下的帧耗时，分别给指针检测、头顶标签、工地标记和控制界面加性能采样。优先合并同一帧重复的地形射线，保留碰撞形状和轮廓形状两种用途。指针选实体用射线附近的空间查询，同一帧复用候选。标签先做视野和距离粗筛。工地标记按同步数据变化更新几何，远处用外框，在视野外跳过。验收同时覆盖没有选中单位、选中大量单位和多个工地的场景。

- **Shift 命令追加。** 核心采集 Shift 的按键状态，交给客户端脚本的 `ClientInputs.enqueueRule`。默认内置脚本定义按住 Shift 时提交 `APPEND`，其他脚本可替换此规则。服务端命令入口执行解析后的入队方式，世界脚本仍可调整该方式。继续检查新增和旧指令入口是否共用这条路径。Shift 框选和控制组属于各自的输入用途。
- **建筑交互翻译。** 内置脚本中英语言表已有 `effect.BuildingBasics.enter`。`ControlInteractMenu` 和 `ControlBuildingHover` 当前直接用原版 `Component.translatable`，导致界面显示脚本语言键。两处统一用 `ScriptText` 解析交互名和脚本定义的职位名称，保留原版语言和英语兜底。拼接职位与人数前，用 `Interactions.langKey(id)` 统一处理职位后缀。验收覆盖中英文、带职位和无职位的菜单项，以及建筑悬停提示。

#### P2 · 依赖核心接口的扩展

| 请求 | 难度 | 架构影响 | 依赖与分工 |
|---|---|---|---|
| 脚本参数编辑。右键挂载实例集中编辑参数，字段可固定到左栏；同一参数共用校验和存档。复杂值可通过选择树编辑，取消保留原值。 | 中 | 中 | 依赖挂载实例与选择树。Claude。 |
| 状态资源与履约扩展。在人手、可迁入人口、储物空间、电力和服务之间分别定义类型、容量、资格和交付方式。供给紧急度用于择源，保留实际接收需求和原来的抢占规则。 | 高 | 中 | 依赖状态与调度。Claude 做接口。 |
| NPC 临时修饰。按原版属性思路区分基础值和有效值。每个修饰有来源、类型和值，可设置有效期。到期或手动取消时移除对应的修饰。数值沿用原版属性修饰器；阵营和命令权限由核心结合当前基础值与仍有效的修饰得出。临时阵营保留主人，听令状态独立于下令权限。临时不听令时保留队列，恢复后复核。路径状态和移动输入可供脚本访问，修饰输入能保留原目标和任务。 | 高 | 中 | 依赖 NPC 数据和环绕钩子。Claude。 |
| 外交积分与阵营归属。以统一入口读写阵营对的分数，推导 Relation；Use 单独定义建筑权限。两个无阵营 NPC 默认中立，同一主人仍为己方。建筑归属变更集中处理保存、领地、染色和同步；默认占领迁到战斗脚本。 | 高 | 高 | Claude 做关系和归属接口，Codex 做计分与占领玩法。档位、默认积分和守军处理待定。 |
| 建筑升级。每座建筑按稳定 ID 保存已完成升级与依赖，支持分支组合。纯脚本升级可变更岗位容量、技能、配方和产能。结构升级由只读形状回调按目标升级方案返回相对基础蓝图的新增、替换与移除格位，核心负责旋转、占地和冲突校验，并生成施工差量。修复按已完成的升级合成结构，保留原建筑身份、库存和住户。 | 高 | 高 | 依赖施工任务和建筑存档。Claude 接入升级与形状回调，Codex 写示例。 |
| 建筑完整度与逻辑 LOD。脚本的 `matches` 直接返回格位得分，默认匹配得 1，否则得 0。完整度检查共用一个格位循环，在循环内选择默认匹配或已解析的脚本回调，装卸与重载时更新生效回调。核心以预期状态作为当前状态计算满分，按蓝图版本及评分规则共享格位满分和总权重的 SoA 列。建筑保存运行时蓝图索引和实际得分，存档使用稳定 ID。版本或权重变化时只刷新受影响的列和实例。检查及 LOD 由核心调度，方块变化批量标记建筑，施工、修复或运作需要最新状态时优先复核，跳过未加载区块。 | 中 | 中 | Claude 接入匹配回调与 SoA，Codex 用铁匠铺验证。 |
| 天赋、科技与建造资格。战斗附属负责 NPC 等级与天赋、阵营科技树和研究点。核心开放只读解锁查询、建筑类型级建造条件和菜单状态，提交时复核。阵营完成科技后，战斗世界脚本可为符合条件的 NPC 开放招降等技能。 | 高 | 中 | 依赖世界脚本、技能和建筑入口。Claude 做通用接口，Codex 做玩法。 |
| 建造分类与区块视图。建筑类型加用途分类，供建造界面筛选。区块边使用实际阵营色，交界渐变，公共边只画一次。地理评分归战斗世界脚本，按加载区块和依赖变更缓存。 | 中 | 中 | Claude 开放类型与区块数据，Codex 做评分。 |
| 客户端脚本入口。按稳定 ID 注册按钮和替换界面，支持 HUD、预览、目标标记和表现回调。技能悬停走本地化描述。技能落点以专用封装描述零到多个固定、跟随或平均位置，按需生成，客户端逐帧插值；也可按完整参数包绘制命令标记。首版仅内置脚本允许客户端、服务端共文件，外置分端加载。 | 高 | 高 | 依赖选择与按钮协议。Claude 做入口，Codex 在创造附属内接 LDLib2。 |
| 脚本动画与同步。模型层提供中立基准姿势，默认空闲、待命等姿势由内置客户端脚本声明，可按 ID 替换或停用。动画按骨骼定义位置、旋转和缩放轨道，客户端按骨骼混合。同一骨骼冲突时按动画优先级仲裁，例如进食的低头与持物手臂覆盖走路的默认姿势，腿继续走路。加载时解析骨骼名称，播放时复用解析结果。空闲动画由客户端按现有状态本地计算；动作状态只同步动画 ID、起始刻、实例和必要参数，结束或中断时清理，仅有变更或玩家开始追踪 NPC 时发送。 | 中 | 中 | 依赖动作生命周期和客户端脚本入口。Claude 做模型入口与同步，Codex 做动画样例。 |
| 详情与选取组件。脚本可请求背包格子、有权限的容器只读视图和可复用选项界面；购物确认走服务端库存和扣费。脚本可设置或追加选区，允许显式注册可选的非 NPC 实体。 | 中 | 中 | 依赖界面与选择入口。Claude 开放接口，Codex 提供内容用例。 |
| 状态图标、按钮动效与位置告警。NPC 阵营标记上方显示拾取等短时事件，下方显示饥饿、残血等持续状态。技能可用 Fx 触发按钮动画，建筑受损或脚本事件可发视野边缘告警；按权限、维度和可见性展示，重复事件可合并。 | 中 | 中 | 依赖客户端脚本入口。Claude。 |
| 内联文本和着色器。创造附属提供方括号内联标记、链式物品图标、头像、旗帜、字号和多行布局。脚本着色器按客户端资源 ID、位置或跟随实体及时间呈现，按可见性与预算执行。 | 中 | 中 | Claude 开放渲染入口，Codex 做创造附属实现。内联排版见下。 |
| 多语言脚本编译。核心提供编译适配与产物加载入口，编译错误定位到作者源文件；创造附属管理语言适配和编译器依赖。 | 高 | 中 | 依赖脚本加载和热重载。Claude 做接口，Codex 做语言适配。 |
| AI 台词迁到创造。核心移除现有的模型调用、AI 台词自动触发、模型设置和 AI 专用脚本挂钩，保留通用事件与文本展示能力。创造提供公开的脚本接口，世界、NPC、建筑等脚本均可提交台词请求，指定说话者快照、事件、上下文、模型用途和展示方式；可异步取得文本用于气泡、聊天或自定义界面。死亡台词复用同一入口，实体移除后仍可用快照完成请求；失败或超时时使用脚本提供的本地文本。 | 中 | 中 | Claude 清理核心并提供通用入口，Codex 在创造附属实现台词和公开 API。 |
| 创造附属的 AI 脚本创作和调试。按台词、写码、修复等用途配置模型。OP 可在游戏内用一句指令生成或修改脚本，按实际 API 版本查询文档与样例，生成候选、编译并回传诊断；请求启用时走核心 OP 发布和热重载。为调试提供只读的任务、需求、预约及拒绝原因记录，让 AI 根据游戏实际发生的决策解释故障。 | 高 | 中 | Claude 提供编译与发布入口和必要的诊断数据，Codex 在创造附属实现模型路由、版本化索引和工作流。 |
| 地图结构建筑化。仅映射原版村庄指定分件与少量明确列出的野外结构，按稳定生成标识一次登记。分件就绪后以实际边界建档，区块重载不重复刷建筑和守卫。普通村庄守卫按警戒范围处理闯入，强化村庄和可招募怪物的鬼屋由内容扩展定义。 | 高 | 中 | Claude 提供登记接口，Codex 做模板与脚本。 |
| 自定义注册内容。自定义火焰和流体的基类及通用运行逻辑归领主纪元核心。注册本轮暂缓。后续按继承基类和类名派生注册 ID，静态成员类带外层路径。复用原版火焰和流体机制及预算；`CustomProj` 已复用共用实体、客户端渲染器与外观同步。 | 高 | 高 | Claude 负责核心通用入口及后续注册与加载，Codex 写脚本内容。 |
| 自定义方块实体。核心基类 `CustomBlockEntity` 已加入，直接继承原版 `BlockEntity`。脚本方块实体继承该基类，由所属方块的 `newBlockEntity` 创建，跟着原版区块加载、保存和卸载，只在需要时配置服务端 ticker 或客户端同步。其 `BlockEntityType` 和支持的方块随自定义注册工作接入，库存等能力可沿用原版与 NeoForge 机制。 | 中 | 低 | 注册暂缓。现有货箱可作为构造、保存和能力接口的参考。 |
| 通用节点与平衡调整。提供 `Tasks.health` 治疗节点，复用原版 heal；下调原版 TNT 威力，保留原版爆炸流程，3.0 为试调值。 | 低至中 | 低 | 核心节点及原版接入由 Claude 负责。 |

**给 Claude · 临时修饰封装。** 用户确认改用基础值加修饰记录的模型。当前 `Modifiers.faction` 覆盖持久阵营字段再登记还原函数，续期和重叠会覆盖本应保留的基础值。请将阵营、不听令等临时状态按 NPC、种类和来源独立登记。重复施加只更新这条记录的值和截止刻，较早的到期事件不影响续期后的记录。

**给 Claude · 技能属性及射程。** 属性挂在技能实例上，按脚本挂载实例和技能标识索引。同一个 NPC 的多开脚本分别保存。按属性建立基础值列和有效值列（SoA），仅在基础值或其修饰变化时重算。施法距离是首个技能属性，空间选择节点未显式指定距离时默认读取其有效值，显式 `.within(...)` 覆盖默认值。技能射程与是否走到目标附近再施放各自定义，支持已有需要走近的技能。多人释放按各参与者的有效值处理，客户端范围圈使用同一份射程数据。背包容量沿用已有的 `BACKPACK_SLOTS` 实体属性。NPC 自动索敌复用原版 `FOLLOW_RANGE`，默认 32 格；寻路保持 64 格，A 左键空地的近点查找沿用独立的 10 格。

**给 Claude · 技能语义与外部修饰。** 技能声明可组合、可查询的语义标签，例如攻击、治疗。施法距离和冷却时长是可由外部脚本读取与修饰的技能属性。效果脚本可筛选附近友方当前持有的攻击类技能，再给支持施法距离属性的实例添加来源独立的 ×2 修饰。离开范围、效果到期或解绑时移除该来源的修饰，保留其他来源及基础值。同一光环反复刷新时更新同一条修饰。默认射程节点和范围圈共享有效射程。冷却时长修饰默认用于下一次开始的冷却，正在倒数的剩余时间单独记录。

**给 Claude · 冷却门槛与推进方式。** 冷却属性公开的是一轮冷却所需的进度总量。基础门槛优先用三位数作为配置尺度，数值越大代表所需进度越多。允许零冷却及需要更小或更大的特例。外部修饰优先用乘法或除法，例如冷却减半即门槛 ×0.5。技能独立声明进度来源和每次推进量。计时冷却可以每游戏刻推进 1，仍以截止刻计算；事件冷却只由符合条件的事件推进，例如门槛 300、每击败一名计入的 Boss 推进 100，共需 3 次。倍率默认从下一轮生效，当前一轮继续使用开始时的有效门槛。按钮按推进方式显示剩余时间或事件进度。

**给 Claude · 冷却规则接口。** 保留 `@Effect(cooldown = 300)` 作为计时冷却的简写，并提供技能可重写的规则函数（拟名 `cooldownRule()`）。该函数选择计时、击杀或自定义事件。击杀规则可指定归属、目标筛选和每次进度；自定义规则声明监听的事件，事件到来时调用脚本函数，由函数返回本次增加的进度。规则在挂载时解析，事件按类型派发给相关宿主正在冷却的技能。核心在技能生效后开启一轮，保存当轮的有效门槛和进度，在完成或解除挂载时摘除事件索引；读档与重载恢复仍有效的冷却。按钮、服务端放行和重置入口共用这份状态。技能可用性统一归选择树：根节点读取冷却和消耗状态、筛选参与者并返回 `Usable`，子节点处理各自的参数与条件。现有 `Skill.usable(owner)` 是遗留入口，把其调用者和覆写迁入选择树后移除，避免按钮预览、正式提交和任务开始分别执行不同的脚本判断。

有效值在基础值或修饰变化时更新，常规读取走缓存。阵营冲突由核心定义明确的覆盖顺序；多个不听令效果可并存，全部解除后按基础权限执行。敌友、命令权限和客户端阵营标记各自读取对应的有效值，基础数据照常存档。验收覆盖同来源续期、不同来源交错到期、提前移除、期间修改基础阵营和读档时没有临时值污染。

**给 Claude · 动画关键帧按需同步。** 支持运行中声明或更新关键帧动画。脚本提供动画 ID、定义版本和轨道数据。播放消息复用 NPC、动画 ID、实例号、开始刻和结束刻，并携带定义版本。客户端先查本次服务器连接的版本化缓存。命中直接播放，缺失时对同一动画版本只发一次请求。服务端按请求返回时长、骨骼、关键帧、插值和优先级等数据，客户端校验并现场组装动画定义，然后缓存复用。

动画定义到达后按原开始刻继续采样，已结束或已取消的实例直接跳过。热改关键帧发布新版本，下次播放使用新定义；仍在播的实例沿用原版本。已有客户端本地动画可直接播放。验收覆盖首次收到新动画、多个 NPC 共用一次定义、定义迟到、断开后切服，以及游戏运行中更新关键帧后无需重启就能看到新版。

#### P3 · 待评估与可选项

| 请求 | 难度 | 架构影响 | 评估条件 |
|---|---|---|---|
| 碰撞、视线等查询缓存。按实际查询及相关实体、区块和脚本区域版本失效，先复用原版 `Sensing`；权威命中和碰撞按现状复核。 | 中 | 中 | 先测重复查询及收益。 |
| 基地自治。低频汇总区域供需、人员和建设计划，先给出补粮、调工、扩建或新建建议，再评估自动建造。 | 高 | 中 | 等状态、施工与自治附属接口稳定。 |
| `CustomBeam`、`CustomField`。射线命中和区域进入／离开使用核心基类。烟雾类效果沿用 `CustomField` 的原版效果云配置。 | 中 | 低 | 现有原型用法见脚本目录。 |
| GPU 寻路与碰撞粗筛。用带区块版本的只读快照异步计算，CPU 负责精确复核，可随时回退。 | 高 | 高 | 先测 CPU 批处理的瓶颈，再决定原型范围。 |
| 精力玩法。可用战斗脚本数值列设计劳动消耗、睡眠恢复和单位面板显示。 | 低至中 | 低 | 暂留玩法候选，等待脚本属性接口。 |

#### 创造附属的内联标记显示规格

| 位置 | 排版 |
|---|---|
| NPC 和建筑头顶名牌 | 单行按宽度裁切，旗帜建议限到 8 GUI 像素。建筑阵营名称遵循前述非友方显示规则。 |
| RTS 缩小视角的头顶标记 | 缩小后隐藏难以读清的详情，但保留有阵营的可见 NPC 和建筑的阵营色标记。NPC 头顶用圆形，建筑顶部用三角形。详情缩放与标记可见性独立，图形保持可辨认的最小 GUI 像素尺寸，继续跟随各自的世界坐标锚点。`UnitTags` 和 `BuildingTags` 复用已经加载或同步的数据及屏幕裁切。 |
| 底部单位栏 | 选中后可显示较大的头像（例如 16 GUI 像素）、名称和编队。建筑材料、药水和库存需要时附内联图标。 |
| 操作栏按钮 | 技能和快捷操作可以并列显示。使用图标与短名，极窄时只画图标，完整名称和适用的快捷键在悬停说明中可见。 |
| 技能悬停说明 | 支持多行，完整展示技能名、物品或状态效果图标、消耗、触发条件与失败原因。 |
| 建筑详情、队列和通知 | 详情支持旗帜、库存和多行信息。队列使用小图标区分任务。渐变给短状态使用，短时动画只改变绘制位置和颜色。 |

内联格式由客户端解析、测量和绘制，复用已有同步数据。头顶标签先做距离与可见性筛选，再做排版；列表只绘制可视区内的行。静态文本使用有界布局缓存，文本、可用宽度、语言或资源发生变化时刷新。动画沿用已排好的文字和图标位置。验收比较大批 NPC 同屏时开启和关闭标记的客户端帧耗时，并留意物品模型与头像的绘制数量。

### 参数选择树伪脚本

以下是 Java 脚本写法示例，接口待实现。黑洞的根节点只组织流程，`mode` 是第一个参数节点。目标生命值可能在多选途中变化，因此显式开启重查。客户端可为不同分支提供预填入口，切换和手势推断由客户端输入层处理。建筑入住通过 `@Effect(interact = true)` 声明。

示例里的 `selection()` 是编写选择入口的便利写法。运行时按钮引用选择入口 ID，选择结束后把筛选后的发动者和被选参数交给服务端 `cast`。例如挖掘脚本在 `cast` 中根据选区查找已有工地，有则按任务 ID 加入，没有则创建。

```java
@Effect
public static class BlackHole extends Skill<GdynNpc> {
    @Override
    public SelectionSpec selection() {
        return SelectionSpec.root().recheckOnChange().then(Select.mode("mode")
            .branch("enemy", Select.units("targets")
                .alive().enemies().healthAbove(10).exactly(5).unique())
            .branch("ally", Select.units("targets")
                .alive().allies().healthBelow(10).exactly(3).unique()));
    }

    @Override
    public ReleaseMarkers releaseMarkers(SelectedArgs args) {
        var targets = args.entities("targets");
        int required = args.is("mode", "enemy") ? 5 : 3;
        if (targets.size() != required) {
            return ReleaseMarkers.none();
        }
        return ReleaseMarkers.averageOf(targets);
    }

    @Override
    public void cast(GdynNpc caster, SkillTarget target) {
        var targets = target.entities("targets");
        BlackHoles.spawn(caster, Positions.average(targets)).pullOnly(targets);
    }
}
```

多选的数量和目标条件归对应节点。客户端可以根据 `ReleaseMarkers` 描述画出逐帧跟随的平均点。服务端用当时有效的目标复核，通过后调用 `cast()`，按释放时的平均位置生成黑洞。混选节点可指定命中优先级，限次循环可声明达到最少数量时开放确认和达到上限时结束。

入住从根下的 NPC 数量节点开始。该节点定义允许多少个 NPC，并检查候选。客户端交互菜单读取当前建筑职位声明，从选区填入执行者，点击职位选项时填入职位 ID。建筑每次确认只收到一次 `cast()`，`args.actors("actors")` 是这次提交的整批 NPC，`args.command()` 带本次批次 ID 和入队方式。

```java
@Effect(interact = true)
public static class Enter extends Skill<BuildingInstance> {
    @Override
    public SelectionSpec selection() {
        return SelectionSpec.root()
            .then(Select.units("actors").npcs().min(1).unique())
            .then(Select.role("role").fromOwner());
    }

    @Override
    public void cast(BuildingInstance building, SkillTarget args) {
        EnterOrders.submit(building, args.actors("actors"), args.id("role"), args.command());
    }
}
```

常规技能可直接用 `@Effect(target = TargetType.BUILDING)` 选一栋建筑，在 `task()` 或 `cast()` 中通过 `target.building()` 读取结果。

## 改动记录

**Codex · 创造附属闪光弹与烟雾**　新增 `lordera:flashbang`、FlashbangClient 和独立模型，共用投掷动画。服务端只向可见范围内的玩家发送闪光事件，白屏随距离、视角和屏幕效果设置衰减。烟雾改为统一投影、动态边缘，8 条原创音效经 JOrbis 解码通过。15 个外置脚本通过 javac、ECJ，游戏日志确认脚本和烟雾着色器热加载。待实机验证多人白屏、遮挡、烟雾动态和混音。

**Codex · 创造附属投掷物**　手持模型缩小并下移，HUD 移到另一侧下角。保留普通手雷 ID，修正原版爆炸排除投掷者的问题。新增 `lordera:smoke_grenade`、独立模型、SmokeCloudClient 与 smoke_cloud.fsh。14 个外置脚本通过 javac / ECJ。修复 GLSL 内置 noise3 命名冲突，游戏日志已确认第 3 版编译成功。待实机复核烟内外遮挡、多人同步、手持位置及自伤。

**Codex · 创造附属外置脚本**　修复 ClientScripts 登出后未重新初始化、连续重载漏装新实例的问题。五组 HUD 监听器按实例注销，对应服务端脚本定期清理离线玩家状态。新增 `items/EnderGrenadeItem.java` 和 `hud/EnderGrenadeClient.java`，沿用 ClientViews、CustomProj 和原版持续使用。13 个外置脚本通过 javac 和 ECJ 检查。待实机验证重进世界、连续重载、滚轮调节、投出和取消。脚本在创造附属本地 run 目录，Git 默认忽略。

**Codex · ScriptDef 匿名挂载**　五层静态定义接入 ScriptType、Hooks.Chain、Param.Slots 和 AttachmentList，移除临时 Mounts.hook / Hooks.ANON。编辑器按挂载实例 ID 保存多开参数，网络包变更需客户端与服务端同步更新。示例见 `demo/ShieldDefinitions.java`。复用本地游戏构建产物离线重编 compileJava、compileGameScriptsJava 通过，两份 README 比对一致。离线验证覆盖五层扫描、四种钩子、独立参数、NBT 恢复及删除首份保留第二份。待实机验证 NPC 双护盾调参、挨打消耗、热重载与重进世界、规则设置和定时更新。

**Codex · 九类独立内容脚本。** 新增 FluidScript、ArmorMaterialScript、AttributeScript、PotionScript、EnchantScript、DamageTypeScript、TabScript、SoundScript、StatScript。统一归为 CONTENT，列入 scripts list，排除宿主挂载。StandaloneContent 复用 AdditionalSlots 和 DataSlots，同类同 ID 先收集者生效，流体和附魔只桥接实际重写的回调。两份 README 已逐字节核对。复用本地 NeoForge 产物强制重编本体和游戏脚本成功，离线验证九类收集、去重、回调、内置注册表反查及重载清理。待实机验证存档绑定、附魔与伤害类型动态键、流体回调和命令列表显示。

**Codex · 接口请求 #5。** 新增 `BlockScript` / `ItemScript`、`ContentDefinitions`、`VanillaContentHooks`。新 ID 走空位池，已有 ID 走 NeoForge 事件。已有方块支持使用、放置、破坏，已有物品支持使用、对方块使用、直接命中、使用完成、背包或装备更新和本地提示。远程专服不下发 Java tooltip。独立类型不进挂载目录。两份脚本 README 含晶灯与苹果示例。复用本地 NeoForge 产物强制重编 `compileJava`、`compileGameScriptsJava` 成功，离线验证类型、查找、回调桥接、收集分流和重载清理。待实机验证创造栏与 give、原版和他模组交互、挂载列表及重载移除。

**Codex · 创造窥视镜。** `NpcStatsView` 和 `NpcTreeView` 共用 LDLib2 `CreationWorkbench` 的原生标签页与检查器。待实机验证切换目标默认显示基础属性、节点详情和未瞄准时的开发台入口。

**Codex · 创造窥视镜。** 创造附属新增 `CreationNpcEditor` 与 `NpcEditorScreen`，`SpyglassClient` 瞄准 NPC 时默认打开基础属性页，第二页复用 `NpcTreeView` 实时树和节点详情。服务端逐次检查二级 OP，分段收齐修改后校验写入，指挥者无 OP 时只读。待实机验证右键入口、名称/体型/生命上限与当前生命/攻击/护甲/移速和各开关即时生效、满血/清仇恨/归属我、切页实时刷新及非 OP 拒写。

**Codex · 创造附属客户端 AI 对话。** `AiClient.chat` 支持四类接口，`complete` 共用请求与解析逻辑。新增 `AiChatSession` 和 `AiCommands`，`/lordera_creation ai <消息>` 保留最近 10 轮成功问答，退出世界清空。待实机验证 DeepSeek `deepseek-chat` 多轮追问、`clear` 清空记忆、`status` 只显示密钥配置状态，以及断网或错 Key 时提示脱敏、界面不卡顿。

**Codex · 服务端密钥与 AI 设置。** `ServerSettings` 新增 `SECRET` 和 `secretField`，快照、冲突与广播只发送掩码或空串，草稿保留首次编辑基线。创造附属新增 `ServerAiConfig`、`ServerAiSettingsPage`，独立保存服务端配置。待实机验证「服务端 → AI 设置」显示、OP 换 Key 后快照仅含掩码、非 OP 只见已配置或未配置、双 OP 冲突与重启后配置保留。

**Codex · 任务循环崩溃与激光收尾。** `TaskManager.tickAll()` 改为遍历可复用的当轮任务快照。区块战斗在更新中新增的子任务立即可查询、下一刻再执行共享更新，避免遍历活动任务表时触发 `ConcurrentModificationException`。炫动者激光使用独立的 `chromatic_beam.fsh`，光束收细并从起点向命中端熄灭，命中端保留余光和延时散开的粒子。

**Codex · 激光瞄准与可选死亡演出。** 炫动者的激光和视线都以目标碰撞箱上半部为准。下方炫动者记录中的全局默认溶解已撤回，`DeathDissolve` 现在是手动挂载的 NPC 脚本。脚本已通过编译。

**Codex · 炫彩之神。** `run/gdynworld/server_scripts/combat/ChromaticGod.java` 是独立 Boss 脚本。常驻材质用 `ModelFx.Mode.REPLACE` 让史蒂夫模型的顶点连续弯曲，装备层限制见上方接口请求。首招「炫彩龙卷风」接入战斗效用选择器，风柱的 Shader 直接求视线与倒圆台侧面的交点，在圆台上绘制四股主风带和半透明流彩。低处转得更快，同一高度的主风带和流彩也有不同的转速。风柱随服务器锚点移动，高 13 格，持续 112 刻。敌人在外缘被吸向中心，进入漏斗后每场龙卷风只抛飞一次。螺旋线的端点和彩虹尾迹都会收细熄灭。

**Codex · 龙卷风流纹与折射。** `run/gdynworld/shaders/chromatic_tornado.fsh` 在同一个倒圆台表面合成三组螺旋纹，基准转速为每秒 0.32、0.62、0.98 圈，沿高度渐变。背景仍通过风柱内的场景纹理采样产生扭曲和轻微色散。已通过 OpenGL 编译和离屏侧视、俯视、收尾和遮挡检查。

**Codex · 流彩打击。** `ChromaticGod.Strike` 是炫彩之神第二招，手动和战斗效用选择器都能使用。按顺序发射三颗 `CustomProj`，服务端沿独立曲线调整速度，末段追踪移动目标，命中保留原版方块与实体碰撞。施法的双层法阵、球体、曲线尾迹、撞击星芒和地面光环用服务端 Shader 绘制。脚本编译和着色器离屏检查通过。

**Codex · 流彩打击外观和风柱形变。** 流彩球采用珍珠色球壳和低饱和柔光，外围使用场景采样折射，尾迹按真实路径逐刻采样并用重叠圆头处理接缝。龙卷风仍为单一风柱，顶点着色器采样摆动的中心轴，片元着色器据此求弯曲外壁。三组流纹与折射沿弯曲风柱绘制，服务端卷入判定使用同一套中心轴公式。改动在 Boss 脚本与服务端 Shader，无核心改动。

**Codex · 彩虹穿刺与龙卷风持续逻辑。** `ChromaticGod.Pierce` 沿真实地形碰撞结果冲刺并扫过敌人。沿途细线展开成由多段共边几何拼接的扭转光面，被击中的敌人身上呈现三道收束彩环，并向路线侧边击退。龙卷风施法 28 刻后释放手、腿，已释放的风柱靠 `Gdyn.later` 继续随锚点移动和卷入目标。Java 脚本及 Shader 链接通过，离屏绘制已检查风柱、流彩球柔光和光面展开。

**Codex · 炫彩之神第四至第六招。** `BeamField` 在目标周围最多布置 14 道高低和倾角不同的细光束，预警后分三波点亮，方块按实际碰撞截断。`Recovery` 使用坐姿并在地面留下持续 160 刻的涟漪罩，友方 NPC 在罩内受到抗性和治疗，多个罩子的击退修饰和治疗间隔共享。`AirScatter` 升空悬浮 124 刻，分三波发射九颗不同大小的低伤害追踪弹，轨迹统一在施法结束时淡出，悬浮用的原版重力修饰在任务结束时移除。`Pierce` 受阻时继续尝试冲刺到本段结束。龙卷风保留同一表面的三种转速，用浅蓝、淡紫和青白柔光，中速带最粗。脚本编译与相关着色器离屏检查通过。

**Codex · 炫彩之神第七、第八招与既有技能调整。** `RainbowCrash` 可在高度足够时自动使用，也可接在空中散射结束后。落地后带折射的虹彩冲击波沿地面扩散，命中和粒子随半径推进。`RainbowLance` 发射一道带真实世界空间光环的射线，将首个敌人向前上方击退。`AirScatter` 改为每两刻沿固定径向交错射出三种尺寸的直线弹幕，三张 Shader 批量绘制受地形裁切的轨迹，施法结束统一淡出。命中时另绘扩张、变浅的淡出光团。`Pierce` 延长到 14 步，开始冲刺后若原战斗任务结束，由延时回调继续走完剩余步数，光面每段用三段插值过渡。弯曲龙卷风保留柔光并加强蓝、紫、青三色。脚本编译、相关 Shader 链接及离屏渲染通过。

**Codex · 化身彩虹与战斗调整。** `Avatar` 沿预先复核净空的半椭圆飞行，暂时替换炫彩之神的模型材质，在起点留下直径逐渐扩至约 13 格的折射传送门。进门后随机传送至同维度附近已加载区块的无碰撞天空。`RainbowCrash` 让命中者缓缓上升，回飞的生命光球实际到达才按敌人减少的生命等量治疗。`RainbowLance` 的环放大并改用浅色柔光与光晕。`AirScatter` 延长至 176 刻，弹幕先径向发射再逐渐转向附近敌人，全部起射线保留并对后续转向轨迹限额采样。脚本编译、Shader 链接和传送门离屏增长检查通过。

**Codex · 空中散射外观修正。** `AirSeed` 保留原版投掷物碰撞和位置同步，用随弹体移动的球体 Shader 绘制三种尺寸，物品模型缩至不可见。删除按固定发射方向预绘的直线。近端尾光跟着弹体，远端取真实轨迹采样。命中、过期和中断清掉球体及贴身尾光，已留存的尾迹在施法结束时一起淡出。每次最多 24 发同时在飞，保留最多 12 段历史轨迹，避免占满世界 Shader 的绘制名额。Java 编译和 Shader 离屏绘制检查通过。

**Codex · 空中散射轨迹与水平传送门。** 移除会漂浮到散射结束的历史线段。每颗球只挂一个尾迹实例，用最近三个实测位置拼出连接弹体的转弯轨迹，并处理遮挡和透明收尾。命中、过期和中断时清除尾光。化身的半椭圆半径和光带宽度调大，留在起点的门是水平圆盘，逐渐长至约 17.6 格直径，以站上门面为触发条件。离屏验证了转折处不会出现跨角直线，也验证了水平门扩张。

**Codex · 炫彩之神散射、星云和近战。** 空中散射从胸口发射，脚本按三种球径扫掠检测碰撞，已发射的小球在收招后继续飞行。球心和尾光使用同一份真实轨迹样本逐帧插值，视觉缓冲两刻，并在命中或飞行结束时淡出。新增彩虹星云，六团云球缓慢接近敌人并扫射，本体转两圈扫射。彩虹长枪改为 `doHurtTarget` 的 `@After`，普通近战命中时追加光束和击退，移除独立技能及效用候选。仅修改脚本、对应语言键和 Shader。脚本编译及 GPU 离屏绘制通过，散射轨迹在样本交界处连续。

**Codex · 彩虹星云持续扫射。** 每个发射源持续显示一束光，Shader 用三刻的位置样本逐帧旋转光束。脚本每刻检测命中，地形截断射线，沿用同目标 11 刻的伤害间隔。正常收招播完最后一段扫射，被打断时立即停止。脚本编译和连续帧 Shader 离屏验证通过。

**Codex · 星云、化身与暗影之神。** 星云改成开场一次生成六团，高约 5.5–7 格，常规收招后留 30 秒，单团在 12 格内出现敌对 NPC 才扫射。柔光、接触火花与两层云雾共享插值位置，待机期间也绘制云雾。化身彩虹跳跃上限 44 格，水平门面直径约 30 格，十格内至少有三个敌对 NPC 时提高手段权重，自动跳向脱离包围的方向。流彩打击和空中散射用同一套真实轨迹逐帧绘制球、尾光与溢光，空中散射单发寿命 76 刻。新增 `ShadowGod`，黑色烟尘、血红暗纹及「潜入黑暗」，2.8 秒后现身回复四分之一最大生命值。

**Codex · 暗影撕裂。** `ShadowGod` 新增第二招，以附近敌对 NPC 或施法起点为中心寻找随机安全落点，最多闪现四次，沿有效踏面留下黑线。收招时所有黑线同时展开成直立暗幕，约三刻后结算一次伤害。沿线敌对 NPC 每次施法最多受击一次，伤害 28 点。接入战斗效用选择器，修改范围为脚本、中英文语言键及 Shader。脚本编译、暗幕从地面升起和淡出的离屏检查通过。

**Codex · 暗影之神第三至第六招。** 「召唤暗影」最多生成八个 1 生命幻兵，持续 12 秒，有幻兵时本体半透明、伤害减半，幻兵死亡走独立溶解 Shader。「强大幻影」生成三个 36 生命幻兵，使用原版命令存储保存原 NPC，离场期间核心保留同 UUID 的数据行。幻兵全死或两分钟到期后恢复原实体。「虚影剑」以持剑突刺动作发送四波穿透弹幕。「虚影环」无身体资源占用，八颗旋转暗影球会击退沿途敌对 NPC。

**Codex · 暗影之神防御与血条。** 100 点最大生命值、48 格基础索敌半径和常驻抗击退，现有战斗脚本的直接击飞也检查完全抗性。红色首领血条在死亡、离场及卸载时撤掉。战斗中偶尔出现四道半透明虚影抵消一次超过 2 点的伤害，成功受伤后发出缓慢追踪的骷髅头。全部使用外置脚本和 Shader。

**Codex · 潜入黑暗撤离。** 第一招探测 10–22 格内的安全落点，战斗时优先背离敌人。模型沉入阴影后，烟流 Shader 与粒子使用同一条轨迹，烟流抵达时实体才移动并重新现身，随后恢复四分之一最大生命值。烟流移动期间拦截伤害。

**Codex · 暗影幻兵索敌。** 将普通幻兵和强大幻影的基础索敌半径提高到 48 和 64 格，读实时 `FOLLOW_RANGE`。追击的脚本上限是索敌半径的 1.5 倍，仍经过自主攻击任务的保留策略。未锁定时错开查找并复用区块普查，只纳入敌对 NPC。已生成的幻兵会在重新挂载脚本时更新属性。

**Codex · 裂幕接缝与骷髅反击。** 「暗影撕裂」最后的可见幕面从瞬移路径连续生成，挂接两边使用同一个世界端点和累计距离。暖机裂线和伤害仍跟随有效踏面与遮挡。骷髅弹幕只对归因于另一名 NPC 的伤害触发。

**Codex · 暗影苏生。** 使用 `@Before("killedEntity")` 捕获暗影之神击杀敌对 NPC 的事件。从阵亡点升起持续 30 秒的深红暗影，归属暗影之神并自主战斗。对每个双方支持的属性，复制受害者阵亡时的有效值为新单位基础值，满血参战。苏生暗影的索敌按继承值，和第三、第四招的幻影独立。

**Codex · 幻影物品与深红复活。** 普通、强大、深红三类幻影和虚影剑禁用物品拾取及死亡掉落。核心击杀自动入包直接访问背包，幻影以零格容量退回这条路径上的战利品，击杀产物留在地上。深红保留所复制的背包基础属性，幻影规则将有效容量压到零。暗影之神受致命伤时消耗 16 格内最近的自有深红暗影，按其当前血量在原地复起，限本体最大生命。深红暗影受到的伤害乘 0.75。Boss 血条、实体名和暗影六招的普通组件翻译补进资源语言表，外置语言表仍为脚本界面提供名称与说明。

**Codex · 鲜血之神。** 100 点最大生命值和红色 Boss 血条。第一招常驻，在真实战斗状态下每 20 刻抽取 10 格内视线可达的敌对 NPC，沿用吸血鬼的饥饿伤害类型，每次上限 4 点。飞回的血滴按敌人实际扣血量治疗，Shader 每帧更新血滴和尾迹。

**Codex · 鲜血献祭与血分身。** 第二招成功召满十个人形仆从时扣除 25% 最大生命。仆从存活 18 秒，复用地面导航追敌，近身吸血并将血滴送回施法者。第三招召出三个持续 20 秒的血分身，分身围绕本体移动，以随实体更新的血带相连。分身只跟随和转圈，不执行攻击。受到伤害时本体取消该次命中，把原伤害传给靠近来袭方向的存活分身。两招分别提供中英文技能提示，临时单位使用对应的实体名。

**Codex · 鲜血侍从。** 鲜血之神降至半血时自动召唤三名侍从，侍从跟在它身后，以各自间隔施法。药师使用原版喷溅治疗药水且不扣背包；结界侍从绘制半径 6 格的 Shader 血环，周期伤害敌对阵营单位；血弹侍从每轮发射三颗相隔 30 度的视觉弹幕，命中时播放撞击特效。半血阶段和分工分别持久化，中英文语言键已追加。

**Codex · 鲜血献祭与血刺。** 鲜血献祭和血刺接入战斗效用选择器。献祭先用原有站位，失败后向八格内补找可站位置，仍在召满十个后才扣生命。血刺在圈内按实际地形长出，碰撞高度随 Shader 生长，伤害查询每两刻按整片范围收集目标并对单个敌人限频。吸血回流和血弹使用带球面高光的 Shader 球体外观，血弹命中使用独立的扩张和消隐阶段。

**Codex · 炫动者。** `run/gdynworld/server_scripts/effects/ChromaticWeaver.java` 使用 `ModelFx.Mode.REPLACE` 播放贴在模型上的自定义效果。手写的 `run/gdynworld/shaders/chromatic_weaver.vsh` 和 `.fsh` 采用皮肤 UV、视角法线和每实体进度，实现常驻虹彩、晶格消隐复原和极光顶点形变。三招分别是可被地形阻挡的远程光束、带落点校验的闪身斩和扩张范围冲击，均可由战斗效用选择器使用。独立规则脚本 `effects/DeathDissolve.java` 默认启用，NPC 死亡后用原版模型溶解效果替换尸体渲染。Java 脚本编译通过，游戏内待验证。

**Codex · 爆炸之神。** `run/gdynworld/server_scripts/combat/ExplosionGod.java` 提供原版 Boss 血条和爆炸减伤，额外生命上限 300。主动技能接战斗效用选择器，包含原有爆炸招式及火焰轮、连环升空炸、爆炸迷宫与吞食 TNT。战斗中定期标记落弹，死亡阶段使用可破坏地形的原版 TNT 爆炸交互，其他爆炸保留地形。进食消耗背包 TNT，每 1200 刻可用一次，完成后治疗 70 并给 300 刻力量 II、速度 I、抗性提升 I。中英文各自加键。

爆炸之神的摔落伤害降低 90%。默认索敌距离为 96 格，普通攻击任务最多追至 120 格，超出单次寻路范围时分段追击。爆炸迷宫边长约 22 至 30 格，直接在 8×8 网格的边上一次抽取墙段，整座保留 79 段墙和两个外沿缺口。墙面红色、上下和端部金黄，粒子分批刷新。每座迷宫共用一次附近敌人查询和命中间隔，并按敌人所在格反查墙段，最多并存三座。

**Codex · 影剑法师。** `run/gdynworld/server_scripts/combat/ShadowSwords.java` 对接战斗效用选择器。背包剑种分别决定钻石／下界合金剑雨、铁剑护身、巨型金剑横扫或竖劈、木／石剑阵；成功施放后经原版物品耐久接口磨损。所有剑统一用固定朝向的原版物品展示实体。剑雨剑尖朝下，铁剑沿圆周切线转，巨剑分别水平横扫和沿纵向下劈，木／石剑尖朝推进方向。飞行剑用原版方块射线和实体命中检测。贴身会优先展开护身剑并尝试后撤。

**Codex · 泰山压顶与战斗脚本。** `combat/MountainSlam.java` 提供高跳砸地和投掷原版风弹，各自消耗一个风弹。砸中敌方 NPC 时追加缓慢 II，持续 100 刻。该脚本还提供主手重锤的震飞技能，沿用原版近战伤害和耐久，配上左右手挥锤动作、冲击环、音效和击飞拖尾。把烟雾、棱镜射线、牵引射线、迟滞场、恢复法阵和金苹果进食接入原有战斗效用选择器，各自保留手动入口及资格条件。核心 `FOLLOW_RANGE` 默认值从 10 格改为 32 格，NPC 寻路和 A 点地搜索使用各自的范围。

**Codex · 吸血鬼战斗脚本。** `run/gdynworld/server_scripts/combat/Vampire.java` 提供猩红法阵和血影瞬移，通过现有战斗效用选择器出招。法阵使用手部关键帧、效果库和飞行粒子；原版伤害事件走可绕过装备与抗性的伤害类型，按实际生命损失生成吸血粒子。瞬移满足贴身条件时寻找附近可站立落点，成功后冷却 300 刻。中英文已补，核心代码未改。

**Codex · 控制模式隐藏云层。** 客户端 `LevelRendererMixin` 在控制摄像机激活时跳过云层绘制，退出后沿用原有云设置。主代码与资源构建通过。

**Codex · 超级弓箭手和冲击波。** 运行目录的 `combat/SuperArcher.java` 和 `combat/Shockwave.java` 分别挂载到 NPC，接入现有战斗效用选择器。弓箭手遇到 6 格内的敌人时尝试寻路后撤，使用主手原版弓和背包里的原版箭。连射中每刻一箭，箭的基础伤害乘 2.5 且至少为 6。左右手各有一套持续举弓姿势，射击任务结束才停。冲击波在 3.25 格内有可见敌人时可触发，击飞 4.5 格内看得见的敌人。使用服务端关键帧和效果库，补齐中英文。脚本编译通过，游戏内待验证。

**Codex · 自定义内容首批脚本原型。** 已有 `CustomProj` 投掷物。`SmokeCloud` 用原版效果云实现落地烟雾和范围减速；`PrismBeam` 用原版射线实现墙体遮挡和一次命中；`RestorationField` 用定时脉冲实现进入／离开并按场实例去重治疗。三者可分别挂载到 NPC。烟雾遮挡视线或选择树需要通用查询入口，暂未接入。另在 `test/dimension-slots` 提供两个固定维度槽的数据包原型。自定义火焰和流体归核心，本轮暂缓注册。

`CustomField`、`CustomBeam` 已提为领主纪元核心脚本基类。恢复法阵、迟滞场和烟雾继承 `CustomField`，棱镜射线和牵引射线继承 `CustomBeam`。烟雾关闭额外成员采样，直接让原版云施加减速。区域场的成员回调留给脚本，射线复用原版碰撞查询。此次未新增实体类型或注册流程。

未来的 `CustomLiquid` 用于在核心定义新的液体类型，复用原版流体状态与流动机制。实现留到液体注册工作。

**Codex · 战斗效用选择器**。按用户要求在 `Fight.engage` 新增可监听的 `tree:lordera:combat/utility`。脚本可用 `withTask` 或 `withCandidate` 加评分候选，用 `withOverride` 在评分前直接选招。`ThrowTnt` 挂在该节点，复用已有的 `Effects.task`。已移除通用任务的 `combatTarget` 回查接口以及试做的通用选招辅助接口。身体资源仍由现有任务系统负责。

**Codex · 自定义投掷物**。实现共用实体 `gdynworld:script_projectile` 和脚本基类 `CustomProj`。原版处理飞行、碰撞和物品外观同步，脚本内部类提供服务端 `onTick` / `onHit`。`ThrowTnt` 用它实现落地爆炸和飞行烟迹。

选择树默认根节点的阵营筛选对 OP（`hasPermissions(2)`）放行。OP 跨阵营时仍按技能归属和当前释放条件计算人数，技能栏预览和提交共用规则。

**Codex · 选择树根节点与链式构造**。按用户确认，`SelectionSpec.root(...)` 统一筛选并生成 `Usable` 人数。同阵营且拥有技能的人数为分母，当前可释放人数为分子。新增单节点简写、`points`、多节点 `then`、`enemyUnits`、`alliedUnits` 和 `between`，已迁移 `BasicCommands` 中的移动、攻击、巡逻、挖掘和快速建造。主代码和脚本编译通过。

Codex 新增 `content/animation/BasicNpcAnimations.java`。基础库以原版 `AnimationDefinition` 提供 `gdynworld:npc/` 下的空闲、走路、左右手进食和左右手挖掘。客户端注册入口由 Claude 接入后读取 `definitions()`。走路定义四肢轨道，进食只写头与持物臂，挖掘只写用镐手臂。

原版扩展由 Codex 在 `vanilla-expansion/` 独立开发。已加入轻羽挂坠、Curios 项链槽配置和独立客户端；联调客户端通过扩展侧的 `coreJar` 参数读取 Claude 产出的主模组 JAR。命令见 `vanilla-expansion/README.md`。

Codex 新增本地 NPC 脚本 `run/gdynworld/server_scripts/custom/ThrowFireBomb.java`。技能消耗一个原版火焰弹，沿用雪球的客户端显示和抛掷，在服务端命中时点燃附近的敌对 NPC，并发送火星和冲击动效。中英文键追加到运行脚本语言文件。此示例通过脚本法杖安装到指定 NPC，未修改核心或安装流程。

Codex 更新燃烧弹命中效果，加入小型原版爆炸、地面火焰、发射声与碎瓶声。地面火焰遵守原版生物破坏规则，爆炸冲击保持地形方块完整。

Codex 新增矿场和圆石提炼厂。建筑类型与脚本安装由独立内容类 `content/MiningIndustry.java` 负责，编辑版脚本在 `run/gdynworld/server_scripts/custom/`，随模组分发的副本在 `gdynworld_scripts/custom/`。矿场在己方基础能源站覆盖下每 10 秒推进一层 3×3 矿井，掉落物进料桶；提炼厂使用 `needs` 请求圆石，通过 `provides` 提供铁粒和金粒。供电暂按同区块和八个相邻区块内有可用能源站判断。提炼厂无供电时可由一名住户以三分之一速度工作。核心代码归属照旧。

Codex 增加两个矿业调度测试脚本。`MiningShuttle` 让 NPC 在选定提炼厂和附近己方矿场之间循环走动，抵达时做标记。`MiningWarehouse` 挂到仓库类型后，每座仓库单独启用「接收矿物」并设目标库存，启用时保留库内物资，通过 `needs` 让现有 `Market` 安排搬运。手动往返和自动搬运可分开观察。

Codex 新增基础魔法台与 NPC 冰霜行者脚本。`content/BasicMagicTable.java` 注册可建造蓝图并安装脚本，`MagicTableMana` 通过建筑交互和 `provides` 提供上门回蓝，`FrostWalkerSpell` 低法力时通过 `needs` 申请服务。施法使用现有 `@Effect` 法力消耗，持续 200 刻，脚下附近的裸露原版水源结成会自然融化的霜冰。运行脚本与内置副本同步，未修改核心法力、调度和寻路代码。

| 作者 | 改动 | 路径或验证 |
|---|---|---|
| Claude | 用户说明主模组由 Claude 开发。各项核心功能的具体提交归属看 Git 历史或交接记录。 | 主模组 `src/main/`。 |
| Codex | 16×16 手绘紫水晶图标和 8 倍预览。 | `test/`，已逐像素检查尺寸、配色和透明度。 |
| Codex | 紫水晶测试方块和碎片。用镐破坏方块会掉落一个碎片。 | 源码在 `test/crystal-mod/`，由主项目的 `runClient` 加载。 |
| Codex | 汉化 Java、Gradle 和访问转换器里的项目自有注释。在主 Gradle 工程中登记运行目录的脚本源码，便于直接编辑。 | Java 注释改动已逐文件核对，注释外的内容保持一致。运行目录只同步了与内置模板一致的四个示例。 |
| Codex | NPC 背包 TNT 脚本。技能后的移动指令提供目标，行为树负责放置和返回。 | `run/gdynworld/server_scripts/custom/BackpackTnt.java` 与脚本目录的 `lang/`。 |
| Codex | NPC 快速土墙脚本，复用原有的方块放置和材料扣除。 | `run/gdynworld/server_scripts/custom/QuickDirtWall.java` 与脚本目录的 `lang/`。 |
| Codex | NPC 拆弹回收脚本，将附近未爆炸的已点燃 TNT 收回背包。 | `run/gdynworld/server_scripts/custom/RecoverTnt.java` 与脚本目录的 `lang/`。 |
| Codex | 木构食堂蓝图与 NPC 就餐，复用现有建造、入住和存档机制。 | `content/Canteen.java`、`data/gdynworld/structure/builtin/canteen.nbt`，以及两份模组语言文件的食堂名称。 |
| Codex | 食堂供餐改为可编辑建筑脚本。饥饿时才接收入住，吃饱后自动离开。铁匠铺复用建筑仓储和建筑脚本，每 10 秒尝试锻造一把铁剑。 | `content/`、两座建筑的蓝图及 `gdynworld_scripts/custom/`。共用接入点是建筑脚本入住回调、入住任务和默认脚本挂载。 |
| Codex | 铁匠铺增加一个工位。锻造成功才扣工匠饱食度，归零自动离开。铁匠铺的 NPC 仓储菜单改为只收锻造材料、只取铁剑。 | `content/Blacksmith.java`、`BlacksmithForge.java`、建筑交互的菜单过滤和两份语言文件。 |
| Codex | 瞭望塔单人驻守、周围士气提升及大范围领地。中立军火铺可用绿宝石购买 TNT。 | `content/Watchtower.java`、`content/OrdnanceShop.java`、`WatchtowerMorale.java`、两座蓝图。建筑法杖为中立类型登记无主实例。 |
| Codex | 食堂入住门槛放宽到饱食度低于一半，与自动供餐调度一致。只有成功入座才报告服务成功。 | 运行脚本与内置模板的 `custom/CanteenMeals.java`。 |

开发时用原 GdynWorld 工程启动游戏。用户负责游戏内操作和验收。

Codex 新增医院蓝图、建造类型和 `HospitalCare` 脚本，并给 `BlacksmithForge` 的两个交互补上失败提示。共用文件只新增 `ScriptFiles.java` 的医院脚本登记以及中英文语言键。医院的病床模型、入住和治疗复用现有接口。

Codex 新增粘液球蛋糕、手绘贴图和测试工坊蓝图。蛋糕资源留在 `test/crystal-mod/`，`content/SlimeWorkshop.java` 仅在测试物品存在时登记。运行脚本 `SlimeCakeWorkshop.java` 复用现有原料搬运、上门领取和自动进食，用于检验需求与供给的接口边界。

Codex 更新食堂、铁匠铺、医院、瞭望塔、军火铺及测试粘液球工坊的蓝图配色。保持蓝图尺寸、方块坐标和功能方块，校验新材料及蓝图可读性。

Codex 给粘液球工坊增加一个烘焙工位。工坊有住户才烘焙，单位栏用现有 `Bar` 显示三种原料和成品的彩色库存，工坊脚本省略独立工位条和重复缺料提示。

**2026-12-13 · Codex · 创造外置输入与棱镜。** 在 creation-expansion/run/client/gdynworld 下新增 HeldItemControls、PrismClient、PrismRepeater、prism_repeater.json 与中英语文本。五份旧物品及客户端脚本改为显式攻击与按住瞄准，G 可改绑。运行版 ScriptLibrary 离线测试 45 份服务端和 11 份客户端外置源码，增量恢复与全编字节码一致。独立视口需求见上表。待实机检查按住和松开、连续反向、换弹切槽、左右手模型及热重载。

**2026-12-13 · Codex · 棱镜输入更新。** HeldItemControls 统一六件物品的短按切换、长按松手退镜（220 ms）。PrismClient 与 PrismRepeater 增加烟雾、视角上移，换弹时间独立于瞄准。输入状态测试通过，45 份服务端和 11 份客户端外置脚本离线增量恢复字节码与全编一致。待实机检查开镜换弹中退镜、粒子位置及多人同步。

**2026-12-13 · Codex · 棱镜过渡方案。** 按用户最新选择，PrismClient 用原版世界 FOV 平滑放大 4×，镜外同步放大。PrismLens 使用手部变换绘制镜片、径向变形和刻度。独立视图可用后移除世界 FOV 调整，将镜片输入切为副视图纹理。单改 PrismLens 实测只重编 PrismLens 和 PrismClient。待游戏内验收手部遮挡、镜面深度和切换物品。

**Codex · 客户端脚本信任与重载（测试阶段）**  核心和创造的 Gradle runClient 默认启用 lordera.devTrustAllClientScripts，仅用于受控测试环境。普通启动默认关闭，在「客户端 → 外置脚本」可按当前服务器地址覆盖，下一次同步或重连生效。授权会让服务器提供的 Java 代码以本机游戏进程权限运行。每次收到同步都检查本机目录，受信任的同路径远端源码在当前连接优先，断开后丢弃编译缓存。新增 ClientScriptSync.Receipt，服务端按玩家和批次接收一次加载数量、错误数和仅本地状态，回执仅作诊断。双端需同时升级核心。核心、游戏脚本、创造附属构建和离线覆盖、重连、增量、回执编解码测试通过。待实机验证双客户端推送、取消信任和连续重载。

**Codex · 客户端脚本分发第一阶段**  详见 [发布与恢复设计及分阶段验收](docs/client-script-delivery.md)。协议 3 需要两端同步更新本体和创造附属。可信联机的外置 Java 脚本以远端完整清单为准，覆盖上一条记录的同路径叠加策略。SHA-256 内容版本、已确认基线差量下发、过期回执过滤、超时有限重试、候选库隔离和 OP 历史摘要已接入。根工程 compileJava、compileGameScriptsJava、clientSyncCheck、jar 和附属 compileJava、processResources、jar 通过。服务器分发目录 12 份外置客户端源码离线验证 78b590af7b，重复检查重编 0 份。尚未实测双客户端断网和初始化恢复。下一阶段优先持久化提交 ID、断线结果查询、写入日志、崩溃恢复和历史落盘后再对外发布。

**Codex · OP 事务与创造栏过滤**  创造同步协议 4，核心分发协议 3，双方都要更新。增加 sync result、按玩家与 UUID 持久化结果、修改前副本和 pending.json，索引提交后分发，附属构造期先恢复。核心 compileGameScriptsJava、clientSyncCheck 与附属 syncTransactionCheck、两端 jar 通过。五个独立 JVM 中断测试通过，真实断电、丢回执重连和磁盘写满仍需实机验证。见 [发布恢复文档](docs/client-script-delivery.md)。CreativeSlotFilter 对原版创造栏及搜索页过滤空药水、药箭和空附魔书，保留已绑定条目。待验证进服、热重载、切服和搜索刷新。

**Codex · 0.2.1 玩家附加模型（用户授权核心）**  PlayerScript.bodyModel 与 ClientPlayerModels.register 配合原版玩家层，按挂载和跟踪变化同步模型 ID。纯模型脚本也能进编辑器。脚本法杖右键玩家、潜行右键自己，仍需二级 OP。内置 CrystalRegalia 默认关闭。核心、脚本和创造附属构建通过，待双端验证两种皮肤、单人开关、远离再靠近、重生、脚本重载、非 OP 拒绝。未部署。

**Codex · 0.2.2（用户授权）**  ScriptModel、LivingScript.models、Models.attach/remove 和 ClientModels.draw 支持外置几何体与人形挂点，玩家可查询 ClientBones。紫晶冠饰演示声明和回调组合。自主技能分支绑定 onEnd，在拒绝和无执行器时释放在途计数。创造同步增加分服工作区、拉取撤销日志、force 清单复核、超时提示和完整 status。核心增加 OP scripts delivery/resend。两端 jar、compileGameScriptsJava、clientSyncCheck、syncTransactionCheck 通过。待双人实测法杖、晚加入与重生、CPU/GPU 负载、被动技能打断、并发发布、磁盘写满与断网重连。未替换运行目录模组。

**Codex · 0.2.3 调度热修**  两次服务端崩溃均指向 UpdateScheduler.tick 原第 83 行。ScriptHost.index 缓存定时挂载快照，回调前按实例身份检查，分区负责人失效则跳过，重绑同步注册状态。核心 jar、compileGameScriptsJava、clientSyncCheck（含 @Update 自卸载、重开及排序）通过。附属 JAR 与 0.2.2 仅清单不同，附属测试进程因自动审批中断。尚未实机重现，未部署。游戏内助手设计见 docs/mc-agent.md。

**2026-12-14 · Codex · 创作台** 用户授权核心新增 ScriptValidation，ECJ 在内存返回路径、行列及诊断，不定义或执行生成类。创造附属新增 /lordera_creation ai、共享额度与可选本地通道、沙盒草稿与试编、预览确认及撤销、独立投稿审核队列、AgentRegistry。详见 creation-expansion/README.md。Java 21 直接编译和 checks 模拟流程通过。Gradle 用户缓存锁无写权限。待实机核验独立服网络握手、共享 SSE 与中止、多人额度、切服隔离、LDLib2 布局与输入、截图拖图、非 OP 投稿及 OP 审阅确认推送。未打包、未替换、未推送。

**Codex · 创作台附件** 新增胶囊标签、剪贴板图片与文件、F2 目录与最新 PNG、DynamicTexture 灯箱、系统打开。图片发送仅走个人视觉模型，聊天存档不写入附件。Java 21 直接编译及 6 组检查通过。待实机验证 Windows 剪贴板、LDLib2 胶囊与灯箱、系统关联打开及视觉模型。


### 2026-12-14 · Codex · GLB 动画开发版

ScriptModel.animation、GlbModel、ClientAssets 与 AssetSync 支持节点动画、四权重 CPU 蒙皮、后台解析和分块传输。协议 4，需两端同步更新。示例见 examples/aurora-wings。已验证示例编译、姿态、循环、NBT 和非法输入。待实机检查 F5 挂点、多人首次下载、切服与高面数帧耗。

### 2026-12-14 · Codex · GLB 材质第一阶段

见 docs/model-pipeline.md。ScriptMaterial 通过 ScriptModel 同步材质覆盖，GlbMaterial 与 GlbEmission 读取内嵌自发光并绘制独立发光层。羽翼样例使用 Crystal 呼吸光和 LightStrip RGB。已测材质参数、遮罩引用、模型快照、骨骼和循环。待实测黑暗、遮挡、半透明表面和多人帧耗。

### 2026-12-14 · Codex · GLB GPU 与距离分级

GlbGpu、GlbLod、glb_skin 着色器和三档羽翼示例已接入；CPU 回退保留。显卡变换反馈和材质回归通过。实机待测项见 docs/model-pipeline.md。

### 2026-12-14 · Codex · GLB 状态动作和挂点

ScriptModel.when / transition 与 ClientBones.socket 已接入玩家和人形实体渲染。examples/aurora-wings 三档模型更新，补充 AuroraTrails 客户端脚本。已测过渡打断、模型配置存取、姿态隔离与世界坐标转换。待实机测试潜行、冲刺、鞘翅、多人和远近切换。

### 2026-12-14 · Codex · GLB 材质光照

GlbMaterial、GlbGpu、glb_skin 支持金属粗糙度、AO、切线法线和近似环境反射。羽翼三档材质、脚本手册与测试同步更新。核心和创造附属构建通过，Iris Xe 通过像素读回、蒙皮和动作回归。待实机检查光影回退、暗处和多人帧耗。Bloom 尚未接入。

### 2026-12-14 · Codex · 模型泛光与特效

新增 GlbBloom、模型泛光开关、MeshFx 和配套着色器，更新 AuroraTrails、三角形预算及遮挡回归测试。两端构建与示例试编通过，两份手册一致。待实机检查光影回退、透明物体、多人帧耗、跨服释放和 VAT 资产。未替换服务器文件。

### 2026-12-14 · Codex · 渲染 P0 / P1

ShaderFx 删除旧颜色、深度复制和矩阵缓存，统一由 RenderFrame 与 SceneSnapshot 管理。GlbBloom 生命周期并入同一阶段，直接采样主深度合成，不再独立订阅事件。沿用 Shaders / ClientShaders 增加 point_light、projected_decal、soft_particle。两份手册已同步。SceneCheck 在 Iris Xe 测试深度、两种深度模板格式、非主目标及局部视口回退、三种着色器像素。核心与游戏脚本编译通过，未打包。

需实机验证 Iris 开关、Sodium / Embeddium、精美画质分离目标、界面预览、调整窗口、重载和切服。未知光影接管状态从保守路径回退。点光无阴影，贴花按可见表面向下投影，深度效果不处理未写深度的透明物体。

### 2026-12-14 · Codex · 特效 P2 首批

复用 ShaderFx 接入 swarm 实例化粒子，新增 EffectTimeline 和 GLB 节点 extras.lorderaSwing。两份手册一致，核心、资源与脚本编译通过。Iris Xe 验证粒子运动和淡出，另测时间轴补发、取消、弹簧隔离与传送重置。待游戏内验证 Blender 节点方向、多人粒子开销和模组组合。仅既有极光羽翼示例部署到本地服，服务端热编译与两名在线玩家的脚本同步已确认，P2 未打包。

### 2026-12-14 · Codex · 轻量世界后处理

沿用 Shaders.screen / ClientShaders.screen 和 RenderFrame，新增可选 depth_focus 与 color_grade。AFTER_LEVEL 阶段先景深后调色，原版手持物与 HUD 随后绘制。共享 effect_depth.glsl，未接管地形、天空和阴影。默认关闭，同类只绘制最近的有效实例。核心编译、资源、脚本以及 Iris Xe 离屏像素回归通过。待游戏内检查透明材质、第三方光影切换、不同 GUI 缩放与帧耗。未打包、未部署。

### 2026-12-14 · Codex · 局部体积与示例索引

volume_mist 和 energy_field 共用 effect_volume.vsh、effect_depth.glsl 与 effect_medium.glsl。沿用 Shaders.billboard 和原有效果预算，新增快速画质限制。examples/README.md 索引羽翼、VolumeField、SceneSequence 和原有脚本。Gradle 编译通过，四份示例试编通过，Iris Xe 离屏验证遮挡、运动、出入体积、折射和淡出。待实机检查多人帧耗、透明材质和模组兼容性。未打包、未部署新示例。

### 2026-12-14 · Codex · 单人特效试玩

四份示例脚本、三档 GLB 已写入 creation-expansion/run/client/gdynworld 并逐文件校验。单人日志确认服务端 70 脚本、客户端 25 脚本零编译错误。ShaderFx 改为首次按实际顶点格式编译，热更新仅重编请求过的变体，删除和登出释放两类缓存，链接失败保留旧版。核心编译通过，离屏测试确认 7 个特效和 4 个旧模型程序可链接。源码修复需下次更新开发 JAR 后实机复测。未打包，未改独立服。

### 2026-12-15 · Codex · 单人体积特效视角与遮挡

AFTER_SKY 发生在全局模型视图栈乘入相机旋转之前。RenderFrame 改用事件的视图矩阵。effect_medium 根据近、远两点重建视线并以近面为遮挡距离起点。VolumeField 触发时检测前方 5 格方块碰撞，遇阻将中心放在命中面外侧。四方向、俯仰、投影位移、转开与墙体遮挡的 GPU 测试通过。已更新单人开发 JAR 和单人示例，待进游戏复核，无发布包和独立服变更。

### 2026-12-15 · 客户端接触暗部
ShaderFx 在景深和调色前复用 RenderFrame 快照，新增默认关闭的接触暗部（SSAO），快速/其他画质 6/12 采样。已同步双份脚本手册。Iris Xe 离屏 SceneCheck 和核心、脚本编译通过，仅更新创造附属单人开发 JAR。待实机检查墙角、透明物、光影包切换与帧耗。

### 2026-12-15 · 局部方块碰撞与遮挡
EffectBlocks 为 swarm 负速率下落和 point_light 参数 1 遮挡提供共用的 8×6×8 完整方块掩码。仅按需采样已加载区块，4 刻刷新。两份脚本手册一致。Iris Xe 离屏碰撞、反弹、遮挡及旧效果回归通过，核心和脚本编译通过。仅更新单人开发 JAR，未新增示例。待实机验证多发射器帧耗、移动和方块刷新。

### 2026-12-15 · 地面 SSR 与模型 HDR 泛光
surface_post 合并接触暗部和地面反射，SSR 默认关闭。GLB 泛光链路使用 RGBA16F，保留高强度发光，主画面仍为 LDR。Iris Xe 离屏反射、天空、遮挡、HDR 与材质测试通过，核心与脚本编译通过，手册已同步。仅替换单人开发 JAR。待实机验证运动边缘、草地反光、帧耗和光影包切换。

### 2026-12-15 · 世界 HDR、自动曝光、太阳阴影和地形视图
WorldPass 包裹 LevelRenderer.renderLevel，WorldExposure 在手持物前完成浮点世界合成与平滑测光。TerrainViews 复用已编译实心及镂空网格，提供地形投影和 world_view 画中画 / ViewSampler。未覆盖实体和透明层。两份脚本手册一致。核心、脚本编译和 Iris Xe 离屏测试通过，仅更新单人开发 JAR。待游戏内检查 Mixin 加载、跨维度恢复、主画面状态、兼容性和性能。

### 2026-12-15 · 渲染性能面板
RenderTimers 采用四组时间戳查询，GPU 未就绪时跳过采样，无硬件支持时显示 CPU。RenderProfile 汇总世界及阶段耗时、客户端脚本回调前三、已接入绘制与缓冲估算。客户端设置默认关闭。详见 docs/model-pipeline.md。核心、脚本编译及 Iris Xe 离屏 RenderTimersCheck、SceneCheck、GlbGpuCheck 通过，已更新单人开发 JAR。待游戏内复核文字、各阶段开关、跨世界和多人负载。

### 2026-12-15 · 地形复用和缓冲回收
ViewReuse 增加 50 ms 地形缓存和阴影矩阵修正。连续世界后处理共用深度，空闲目标两秒后回收。渲染面板增加复制次数、复用率和特效筛选计数。核心与脚本编译、Iris Xe 三组回归测试通过，仅替换单人开发 JAR。待实机测转向、方块变化延迟、跨维度及第三方渲染模组切换。

### 2026-12-15 · 自动渲染预算
AdaptiveBudget 复用世界计时器，按连续窗口控制 swarm 数量、体积与后处理采样、阴影复用和 NPC/GLB 切档距离。客户端默认关闭，目标 60 FPS，面板显示实际目标与降档。核心与脚本编译、AdaptiveBudgetCheck 和 Iris Xe 三组离屏测试通过。仅更新单人开发 JAR。待游戏内验证压力变化、NPC 密集场景、垂直同步和画质切换。

### 客户端 · 第二视图动态模型与太阳阴影

TerrainViews 接入 ViewActors / ViewMesh，按帧重绘玩家、默认人形 NPC、部分原版生物和箱子等方块实体，复用静态地形深度。两份手册已同步。核心、脚本编译和 Iris Xe 离屏移动、遮挡、状态恢复测试通过。已替换单人开发 JAR。待实机检查第二相机下的角色动作、箱盖开合、日影与大量 NPC 的帧耗时。自定义 GLB 和装备层暂未接入。

### 客户端 · 副视图骨骼挂件与盔甲

ViewActors 通过 SecondaryBuffers 复用人形 ScriptModel 挂件、GLB 动画与 Geo，增加标准盔甲层。副视图不回写主视图挂点。三档翅膀容量拒绝和完整提交、播放状态、离屏遮挡及 GPU 测试通过，两份手册已同步。单人开发 JAR 已更新。未发现第二相机或翅膀重复注册。待实机验证潜行折翼、盔甲与太阳阴影，副视图暂不含半透明、发光和手持物。

### 客户端 · 副视图材质及双手物品

单人 RenderSelfTest 移除遮挡准星的 VAT 测试片，序列帧移至世界落点，完整测试保留在 examples/render-selftest。第二相机复用 GLB 自发光遮罩与动画，透明批次按实体距离排序且不写深度。增加双手普通烘焙物品。编译与离屏混合、深度、GLB 回归通过。沿用单人 0.2.7 开发 JAR，待实机复测回响碎片、彩色翼灯与双手持物。专用渲染器、透明面内部排序与泛光未覆盖。

### 客户端 · 副相机泛光与特殊手持物

BloomTargets 统一主副视图泛光，第二相机用多渲染目标记录可见发光，随模型泛光设置开关。ViewActors 增加原版盾牌图案、三叉戟、箱类、床与潜影盒。两份手册已同步。编译和 Iris Xe 主副视图泛光、遮挡、透明、GLB 回归通过，单人 0.2.7 开发 JAR 已更新。待实机验证双手持物方向、盾牌图案、翅膀泛光开关及其他模组兼容。

### 客户端 · GLB 材质动态灯光

GlbLights 根据主视图动画挂件发光参数与顶点采样生成逐帧点光，复用 ShaderFx 和 EffectBlocks，显式灯优先。modelLights 默认开启。两份手册同步，核心、脚本及三档翅膀、离屏回归通过。单人 0.2.7 开发 JAR 已更新。待游戏内第三人称复测夜间墙面与实体受光、切换动作、多角色帧耗。仅处理主视图已绘制挂件，光源位置不按遮罩像素细分。

### 客户端 · GLB 动态点光材质

PbrBuffer 按需采集 GPU GLB 法线、金属度、粗糙度、基础色及独立深度，point_light 与 glb_skin 共用 model_light.glsl。超过 420 万像素或压力 3 级回退，空闲两秒释放。脚本手册同步，编译及 Iris Xe 离屏材质、遮挡和回收测试通过。单人 0.2.7 开发 JAR 已替换并备份。待游戏内检查移动灯光、其他渲染模组及 1080p GPU 耗时。

### 客户端 · 金属环境反射

GLB 与地面共享 surface_post SSR，金属材质支持倾斜面、粗糙度过滤、颜色和可见天空。复用 PbrBuffer，脚本手册已同步。编译、Iris Xe 离屏墙面、天空及遮挡对比通过。仅单人 0.2.7 开发实例启用 screenReflections，原配置和 JAR 已备份。待实机用 AuroraWings 第三人称检查翼面反光、屏幕边缘过渡与帧耗。

### 渲染框架分工和资源重载

核心保留 PBR、渲染通道与资源管理。BloomTargets、WorldExposure、TerrainViews 的 GLSL 已迁到 assets/gdynworld/shaders/pass，资源包 F3+T 后按需重编，同一会话失败回退已验证。脚本特效沿用 server: 和 ShaderSync。单人开发 JAR 已同步，地面 SSR 关闭，可选包 LordEra-Bloom 默认不启用。已完成编译、离屏替换与泛光强度验证。待实机检查 F3+T、切包、退出世界及其他模组兼容性。

### 2026-12-15 外置反射模块

ShaderFx 支持世界后处理与按需材质输入，外部着色器 JSON 自引用随热编译版本更新。地面和 GLB 金属 SSR 移到 examples/ground-reflections，由 visuals.GroundReflections 提供 set、current、remove。保留默认关闭的客户端开关。待单人实机检查开关、脚本重载、着色器重载及光影包回退。

### 2026-12-15 世界选择与表面模块

RenderFrame 增加 CameraLocal。外部 WorldMask 支持选择已加载方格，GroundReflections.onlyFluid 按流体筛选。接触遮蔽与太阳阴影 GLSL 独立替换。ECJ 跨脚本编译、离屏相邻格排除与跨边界测试通过。待单人实测流动水、脚本流体、含水方块、切维度及 F3+T。透明表面取决于深度写入。

### 2026-12-15 定向体积光

ShaderFx 支持 VolumePass，现有雾和能量场共享 effect_volume.glsl。外部 visuals.VolumeLight 与 volume_light.fsh 控制方向、流动、形状和明暗。Iris Xe 离屏测试通过，待单人验证热重载、快速画质与多效果同屏、光影包回退。

### 2026-12-15 材质筛选与通道顺序

ShaderFx 在注册时稳定排序 WorldPost，景深 100、调色 200。外置 SurfacePass 支持 GLB 材质范围、法线与底色筛选，提供三种混合模式。Gradle、ECJ、乱序及同序注册与撤销、Iris Xe 离屏材质和顺序合成测试通过。单人开发实例已同步，待实机检查热重载、同屏多层开销及其他光影包回退。

### 2026-12-15 原版渲染挂点

新增 api.render.RenderHooks，复用 LevelRendererMixin、ViewportEvent 与 ClientScripts 重载清理。天空、云、降水、雾、主画面实体共九个通道。ECJ 手册示例、六处调用描述符、错误隔离与重载测试通过。待游戏内验证 Mixin 实际注入、切维度、与 ClientEnv 叠加、F3+T 和其他渲染器接管。

### 2026-12-15 第二批原版渲染挂点

RenderHooks 增加天体、落地粒子、生物图层和双手共十个通道。TerrainTints 提供方块染色面与流体颜色快照。新增四个客户端 Mixin。VanillaHooksCheck 验证 17 个目标及规则撤销，DreamSky 示例 ECJ 通过。待实机核对 Mixin 注入、主副手互不干扰、云雨和月相、区块网格刷新、光影与第三方渲染器回退。

### 2026-12-15 命名目标和历史帧

PostTargets 负责同尺寸离屏颜色缓冲、按需双缓冲、128 MiB 上限与生命周期。外部 SurfacePass 提供 output、input、previous、capture、blend。Gradle、ECJ EchoFrame、Iris Xe 连续像素读回、尺寸和 HDR 切换、世界隔离及异常恢复通过。单人开发实例已同步。待实机验证 F3+T、切维度、长时间显存与第三方光影切换。

**Codex 交接 · 脚本分层约定（2026-12-15）**。在 AGENTS 和两份手册补充分层原则、组件字段存档边界与面包房示例，修正技能仅限内部类的旧说明。当前工作树的 compileJava、compileGameScriptsJava、inheritCheck、clientSyncCheck 通过。待实机检查两份厨房参数的存取和重载。继承与组件改动在 0.2.8 提交之后，联机需使用相同协议的双端构建。

### 2026-12-15 · 0.3.0 外部特效组件

本体、创造附属及其本体最低依赖升为 0.3.0。examples/scene-sequence 的 visuals.EffectTrack 复用 ClientPart 和 EffectTimeline，管理独立轨道、延迟触发及逆序回收。荧石粉示例已迁移。未改渲染核心、开发实例或服务器。Gradle 双端编译、inheritCheck、clientSyncCheck、EffectTrackCheck、ECJ 双文件试编及组件装配通过。待 0.3.0 实机验证暂停、切维度、热重载和后处理恢复。

### 2026-12-15 · 0.3.0 外部特效曲线和发射器

examples/scene-sequence 新增 FxCurve、FxPattern、FxPreset。EffectTrack 增加逐帧图层，荧石粉示例组合倾斜光环和球面扩散。仅外部脚本，沿用 MeshFx 批绘制。EffectTrackCheck、五文件 ECJ 试编和 ClientPart 绑定通过。实机待验证暂停恢复、光环遮挡、远近切档和帧耗。旧开发实例未替换。

### 2026-12-15 · GPU 粒子预设和拖尾

外部 FxSwarm 复用 gdynworld:swarm 的实例化、下落反弹和预算。FxTrail 复用 ClientBones 和 Mesh.ribbon，荧石粉和极光羽翼共用。安装羽翼要带上 examples/scene-sequence/client_scripts/visuals/FxTrail.java。EffectTrackCheck、八文件 ECJ、组件绑定和 GlbGpuCheck 离屏测试通过。待实机验证切换视角、翼尖轨迹、瞬移及提前关闭。未修改核心或运行实例。

### 2026-12-15 · 0.3.0 GPU 跨帧状态

api.render.GpuStream、internal.client.fx.FeedbackStream 以 OpenGL 3.2 Transform Feedback 保存每条记录的两个 vec4。复用 PassState、RenderFrame 与 RenderHooks.clearAll。具体力场、寿命、局部反弹、着色在 examples/persistent-particles，依赖外部 EffectTrack。未改 swarm、脚本运行时或开发实例。compileJava、compileGameScriptsJava、九文件 ECJ、EffectTrackCheck、Iris Xe FeedbackCheck 与 GlbGpuCheck 通过。实机待验荧光墨囊触发、暂停与维度切换、热重载、光影包与多发射器帧耗。

### 2026-12-15 · GpuStream 地形和液体采样

复用 EffectBlocks 的 8×6×8 方块缓存，FeedbackStream 按更新代码中的导入标记加载 stream_environment.glsl。外部 PersistentParticles 决定反弹、浮力、阻力和熔岩响应。双手册同步。本体编译、九文件 ECJ、Iris Xe 合成网格 384 格及五种响应、原 swarm 和 GLB 回归通过。实机待验证区块边界、方块增删、含水方块与实际液面。未部署或打包。

### 2026-12-15 · 实体扰动与外部力场

GpuStream.inputs 给更新阶段传入最多 48 个 vec4。外部 FxFields 负责实体筛选、扰动、径向力、旋涡和移动球壳，PersistentParticles 按刻上传。示例依赖 FxFields 和 EffectTrack。核心编译、十文件 ECJ、Iris Xe 合力方向、范围、缩容和清空断言通过。待实机验证多人经过、隐身与旁观过滤、密集 NPC 帧耗。未打包或部署。

### 2026-12-15 · GpuStream 可选深度采样

FeedbackStream 从现有 SceneSnapshot 按需读取主画面深度，每个渲染阶段重新判定快照有效性。stream_depth.glsl 提供可见表面查询和片元间距，反弹和软交界在外部 PersistentParticles。Gradle 编译、十文件 ECJ、Iris Xe FeedbackCheck、SceneCheck、GlbGpuCheck 通过。实机待验台阶、模型遮挡、视角切换、透明表面和光影包兼容性。未打包或部署。

### 2026-12-15 · GPU 跨记录信号和子发射器

FeedbackStream 按需将上一模拟步缓冲绑定为只读纹理。stream_history.glsl 提供上一步记录及单步信号，外部 FxEvents 定义三种事件和固定子槽。普通流布局不变。编译、11 个外部脚本 ECJ、Iris Xe 事件时序与轨迹、子槽回收及纹理绑定恢复验证通过。待实机观察碰撞火花、低画质和重载。未打包或部署。

### 2026-12-16 · GPU 粒子贴图与脚本材质

GpuStream.texture 复用 ClientAssets，绘制阶段开放 ViewSize、StreamTexture 和 HasTexture。外置 FxMaterial 负责序列帧、插值和屏幕速度拉伸。Gradle 编译、12 份外置源码 ECJ、Iris Xe 离屏像素与状态恢复测试通过。待实机验证资源延迟到达、热重载和低画质。未打包或部署。

### 2026-12-16 · 粒子环境光和场景采样

FeedbackStream 按导入启用 stream_light.glsl 和 stream_scene.glsl。EffectBlocks 缓存方块光与天空光，RenderFrame 合并场景颜色与深度复制，PassState 按需恢复第三个纹理单元。外置 FxMaterial 实现环境配色、自发光和带前景深度判断的热浪。Gradle、12 份外置源码 ECJ、Iris Xe 离屏验证通过。待实机检查夜间火把、墙角遮挡、多流画面复制成本与脚本重载。未部署。

### 2026-12-16 · GPU 网格粒子

GpuStream.mesh 复用 FeedbackStream，StreamMesh 负责静态模板和实例绘制。历史采样和网格状态共用纹理缓冲单元 3。外置 FxMaterial 提供水晶模板和切面着色，主手荧光墨囊、副手紫水晶碎片、按潜行触发。Gradle、12 份脚本 ECJ、Iris Xe 离屏模板快照、两种记录布局、深度和混合测试通过。待实机检查多模组环境、低画质和重载。未打包或部署。

### 2026-12-16 · GPU 多步历史与光带

GpuStream.samples 在首次绘制前配置，StreamSamples 通过 GPU 环形缓冲按固定模拟步保存记录。外置 FxRibbon 复用网格实例绘制，主手荧光墨囊、副手羽毛、按潜行触发。Gradle、13 份脚本 ECJ、Iris Xe 离屏回绕、补步、重生、瞬移、状态恢复及涡流测试通过。待实机验证墙角、低画质、热重载和帧耗。未打包或部署。

### 2026-12-17 · Sodium 0.6.13 + Iris 启动崩溃记录与待跟进

- **崩溃现象**：同时加载 Sodium 0.6.13 + Iris 时，在客户端初始化阶段 `LevelRendererMixin` 应用失败，抛出 `InvalidInjectionException: @At("INVOKE") on LevelRenderer::gdynworld$terrainShader cannot inject into LevelRenderer::renderSectionLayer(...) merged by net.caffeinemc.mods.sodium.mixin.core.render.world.LevelRendererMixin`（Sponge Mixin 对已被 `@Overwrite` 合并的方法在 `findTargetNodes` 阶段直接报错，即使标了 `require = 0` 也会崩），进而导致 `RenderType.<clinit>` 失败。
- **当前临时拆分**：通过 `GdynMixinPlugin` 检测到 Sodium 时跳过原版 `LevelRendererVanillaTerrainMixin`（包含 `renderSectionLayer` ×3 与 `setSectionDirty`），地形分层与额外视图仍自动走 `gdynworld.sodium.mixins.json` + `SodiumTerrain` 后端。
- **后续交给核心完善**：
  1. 在 Sodium 后端（`gdynworld.sodium.mixins.json` / `RenderSectionManager` 或 `SodiumWorldRenderer`）补接 `SpatialIndex.dirty(x, y, z)`，避免 Sodium 模式下空间索引漏标脏区块；
  2. 核对 Sodium + Iris 组合下其他 `LevelRendererMixin` / `BufferBuilderMixin` / `VertexFormatMixin` 挂点与 Iris 着色器管线的协同切换策略；
  3. **Iris 开启时放开 HUD 屏幕着色器的 `SceneSampler`**：当前 Iris 光影包开启会让 `RenderMode.custom() == false` → `RenderFrame.enabled = false`，导致 `ShaderFx.renderScreen`（HUD 层，此时 Iris 已完成世界合成并写回 `mainRenderTarget`）中声明了 `SceneSampler` 的屏幕特效（如狙击镜 `sniper_scope.fsh`、全息镜、闪光弹等）在 `RenderFrame.bind`（`RenderFrame.java:197`）直接返回 `false` 被整层跳过。建议在 HUD 屏幕通道（非 `WorldPost`）允许只读 `mainRenderTarget` 颜色拷贝，与 Iris 世界光影解耦。

### 2026-12-17 · 美术与载具核心需求记录（供后续核心迭代）

1. **金属质感与 Iris 共存**：
   - `worldHdr` / `autoExposure` 被 `CelestialShaders` 覆盖为 `false` 的问题已修，并恢复了客户端「光影与视觉」页面的持久化开关；
   - **待核心评估**：Iris 光影开启时 `RenderMode.custom() == false` 导致自研 GLB PBR（金属度/粗糙度/法线/自发光）整体回退，希望评估能否与 Iris 共存或至少保留法线/粗糙度/自发光；以及评估 GLB PBR 管线是否增加环境反射/IBL 强度参数与 glTF 扩展（`KHR_materials_anisotropy` / `KHR_materials_clearcoat` / `KHR_materials_iridescence`，当前仅支持 `KHR_materials_emissive_strength`）。
2. **飞船 / 载具系统（《无人深空》造型飞船 D1~D9）**：
   - 需求要点：独立载具实体（多 GLB 分件 + 各自 LOD + 自定义渲染/LOD 距离）、服务端运动权威 + 客户端平滑插值（脚本自动航线状态机 & 玩家进驾驶座接管控制）、多座位绑定与权限/归属、载具相机挂载、区块卸载与重启持久化、碰撞箱/着陆检测/血量损毁事件、命名节点（`seat_*` / `thruster_*` / `gear_*` / `canopy` / `muzzle_*`）坐标暴露与特效/音效/灯光绑定。属于独立核心子系统，留待后续专项设计。

### 2026-12-17 · 0.3.4.1 服务端卡死热修复与版本号规范

- **版本规范**：后续每次小修复统一使用四段版本号（如 `0.3.4.1`、`0.3.4.2`）。
- **卡死根因与修复**：`NaturalSpawns.onPotentialSpawns` 在每次原版刷怪判定时高频调用 `NaturalSpawns.rules()`，原实现无条件触发 `Packs.stamp()` → `Packs.topStamp()` 在服务器主线程反复同步扫盘（多包场景下主线程延迟飙升至 50s+）。已在 `NaturalSpawns.rules()` 加入无锁 `volatile` 快路径 + 1s 节流并仅在 `Packs.Watcher.changed()` 时重扫，同时给 `Packs.refreshIfChanged()` 增加 500ms 节流（`Packs.refresh()` / `setWorld()` 仍立即失效重扫）。

### 2026-12-17 · 异步化与增量处理优化清单（供核心 / Claude 直接跟进）

> 已完成前置优化：`NaturalSpawns.rules()` + `Packs.refreshIfChanged()` 扫盘节流（`0.3.4.1`）；`OpSyncHistory.push()` 增量硬链接快照 + 后台异步 `prune`（`0.3.4.3`，单文件推送从 ~10s 降至毫秒级）。

#### 一、值得搬到后台线程的（主线程仍在做重 I/O / 重计算）
1. **`OpSyncNetwork.manifest` / `pull` 后台读盘**（`creation-expansion/.../sync/OpSyncNetwork.java:306-350`）：首次扫描与 `pull` 读取大 GLB 切片目前在 `Server thread` 同步执行，应改由 `Workers.background()` 组装后回主线程 `PacketDistributor.sendToPlayer`。
2. **`ScriptRuntime.reload` 按需跳过 `recipes+tags` 重建**（`internal/script/ScriptRuntime.java`）：实测单次热重载 `1566 ms` 中 `recipes+tags` 独占 `1043 ms`；仅当本次变动脚本涉及配方/标签注册时才重建，纯逻辑/战斗/模型改动直接跳过。
3. **`ClientAssets` 贴图/音效本地缓存读写异步化**（`internal/client/asset/ClientAssets.java:279-300`）：GLB 已在 `Workers.background()` 加载，但 PNG/OGG 的缓存 `Files.write` / `Files.readAllBytes` 仍在客户端主线程，多张 2K 贴图同步时易掉帧。
4. **`Packs.resolve()` 大 `.zip` 包解压异步化**（`internal/pack/Packs.java:672-690`）：大体积 zip 包解压到 `.pack_cache/` 目前在调用线程（通常为主线程）同步执行。
5. **`ExternalBlueprints.scan()` 异步读 NBT**（`internal/building/ExternalBlueprints.java:142-173`）：`ServerTickEvent` 中 `Files.walk` + 读蓝图 NBT 改为后台读完再回主线程注册 `BuildingTypes`。

#### 二、值得改成增量处理的（目前仍在全量重读 / 重建）
1. **`AssetSync.read()` 增量缓存（最高优先）**（`internal/asset/AssetSync.java:125-156`）：任意 1 个文件改动都会全量 `Files.readAllBytes` + 重算所有包（55+ MB）的 SHA-1 和 PNG 校验；应按 `(Path, lastModifiedMillis, size)` 缓存未改动的 `Asset` 对象，只重读真实变化的文件。
2. **`OpSyncHistory.rollback()` 改为增量比对**（`creation-expansion/.../sync/OpSyncHistory.java:103-111`）：目前仍全量 `OpSyncFiles.snapshot(live)` + `snapshot(target)` 逐字节比对，应先对比 `FileMeta.sha256()` 只读差异文件并复用 `commitIncremental`。
3. **`ShaderSync` 与 `ClientScriptSync` 增量缓存**（`internal/client/fx/ShaderSync.java:69`、`internal/script/ClientScriptSync.java:278`）：按 `(mtime, size)` 缓存未改动源码，避免包规模增长后每次全量 `Files.walk` 重读。
4. **`SlotAssets` 避免无关改动触发全量资源包重载**（`internal/client/slot/SlotAssets.java`）：仅改动 GLB 或脚本逻辑、未增删物品/方块贴图模型时，跳过耗时 6~8 秒的 `ReloadableResourceManager` 全图集重建。

#### 三、内存占用、客户端渲染与网络增量同步
1. **`AssetSync.CURRENT` 服务端取消全量字节常驻（高优先）**（`internal/asset/AssetSync.java:86-175, 289-299`）：当前所有外置包 `.glb`/`.png`/`.ogg` 原字节永久常驻服务端堆内存（且重载期间双份峰值）；改为只常驻 `(path, filePath, hash, length, mtime)` 元数据，收到 `AssetSync.Request` 时在 `Workers.io()` 按 `offset` 读取 960 KiB 切片发回（可配小容量 LRU 软引用缓存）。同时放宽/同步 `AssetSync.Index` 客户端 `4096` 条硬编码上限（`AssetSync.java:255`），避免多包资源超限时静默截断。
2. **`ClientAssets.DATA` 释放非 GLB 原字节 + `texture()` 异步解码 PNG**（`internal/client/asset/ClientAssets.java:53, 275-307, 383-415`）：PNG/OGG 上传纹理或落盘后应从 `DATA` 释放原 `byte[]`（与 GLB 一致）；普通 `texture()` 复用 `decodeMap()` 后台解码 `NativeImage`，避免 2K 大图在渲染线程同步解码卡帧。
3. **`GlbGpu.draw()` 减少每模型 `glGetInteger*` 查询与每部件重复状态切换（高优先）**（`internal/client/asset/GlbGpu.java:133-179`）：避免每次绘制做 5~7 次 `glGetInteger*` 同步查询，并将 `setupRenderState()` / `setDefaultUniforms(...)` / `clearRenderState()` 提到模型级或按材质合批。
4. **`GlbModel` 零分配动画采样 + 延迟分配 CPU 顶点缓冲 + 副视图路径**（`internal/client/asset/GlbModel.java:70-73, 663, 677-695`）：`Track.sample` 复用临时 `Quaternionf` 消除每骨骼每帧分配；`Part.vertices`（`values.clone()`）仅在 CPU 回退或 `SecondaryBuffers` 时按需分配；评估阴影/副视图（`SecondaryBuffers`）支持 GPU 蒙皮以降低高模 NPC 阴影开销。
5. **`BuildingSync.sendBuildings` 改为脏建筑增量同步**（`internal/building/BuildingSync.java:100-114`、`BuildingManager.java:449-452`）：单座建筑变化时不再全量广播整个维度的所有建筑，改为按脏建筑发送增量 `upsert` / `remove`。
6. **`ResidentDisplay.LAST` 清理离线玩家**（`internal/building/ResidentDisplay.java:65`）：监听 `PlayerLoggedOutEvent` 移除离线玩家快照，避免长运行服务器缓慢堆积。
7. **`OpSync` 推送滑动窗口流控 + 客户端本地哈希缓存（高优先，解决大包上传 KeepAlive 超时踢人）**（`creation-expansion/.../sync/OpSyncClient.java`、`OpSyncNetwork.java`、`OpSyncTransfers.java`）：
   - **现象与根因**：实测穿透链路 ~1.3 MB/s 下一次推 63 MB（71 片）时，客户端盲发把全部分片瞬间塞满本机 TCP 发送缓冲区，导致客户端回复的原版 `KeepAlive` 心跳包被堵在几十 MB 队列末尾，约 26 秒后被服务端判定 `Timed out` 踢出（尽管服务端一直在收分片）。
   - **修复方案**：
     1. 为 `OpSync` 上传引入轻量**滑动窗口 ACK 流控**（例如在途窗口 2 片 / ~1.8 MB，服务端每收到分片或每 2 片回一个极小 `PushAck(id, transferId, nextPart)`，客户端收到后再发下一批），确保 TCP 队列中在途数据始终 < 2 MB、原版 `KeepAlive` 能在 1~2 秒内送达，任意大体积上传不再超时掉线；
     2. `OpSyncClient`（`OpSyncClient.java:243`）接入 `OpSyncFiles.ManifestHashes` `(mtime, size)` 本地缓存，避免每次 `push`/`pull`/`status` 全量重读几十 MB 镜像算 SHA-256。

### 2026-12-17 · 0.3.5 打包与创作者工作流交接（Antigravity 接手 Claude 剩余项）

- **已合入并编译打包 `gdynworld-0.3.5.jar` + `lordera-creation-0.3.5.jar`**：
  1. **推完马上看结果**（`OpSyncNetwork` / `OpSyncClient`）：`sync upload` 和普通 `push` 完成后，服务端将本次涉及包的已加载脚本数、编译报错（带文件与行号）、跳过素材及原因回传给发起人，每条报错/跳过项支持点击直接复制到剪贴板；
  2. **`/lordera packs diff [包ID]`**（`internal/pack/PackDiff.java`、`PackCommands.java`、`GdynNetwork` 协议 `9 → 10`）：后台线程扫描对比本机全局包与服务端活跃包的差异（版本、依赖、各类文件数；指定包 ID 时按 SHA-1 逐文件列出 `+ 仅本机` / `- 仅服务端` / `~ 内容不同`）；
  3. **素材热更新看得见**（`AssetUpdates.java`、`ClientAssets.java`、`GdynClientConfig`、`GdynSettingsScreen`）：补齐中英语言键（右上角热更新轻提示 + 设置开关 + 客户端指令 `/lordera_client assets reload [purge]`）；
  4. **性能与稳定项**（Claude 已同步落地）：`AssetSync` 按需读盘不常驻字节、`GlbGpu` 降状态切换、`GlbModel` 零分配采样、`BuildingSync` 脏建筑增量广播、`RenderFrame` HUD 放开 `SceneSampler`（Iris 兼容瞄准镜）、`SodiumSectionDirtyMixin`、`OpSync` 滑动窗口 ACK 流控与 `sync upload` 分批上传；
  5. **Web 服务器管理台**（`web-admin/`）：零依赖 Node.js 控制面板（多账号注册/邀请码/审核、分包权限隔离、整文件夹/ZIP HTTP 直传、资源体检、3D GLB 在线预览与 LOD 对比、行号编辑器、RCON 一键配置、Jar 部署与硬链接快照回滚）。

### 2026-12-21 · 给 GPT：场景物品小轿车原型反馈与待修清单

> 已作废：旧场景物品和小轿车已删（第九十四批），不用再修。下文只作记录。

**相关文件**：
- `examples/sable/generate_sedan.py` + `examples/sable/assets/models/sedan_{body,door_fl,door_fr,door_rl,door_rr}.glb`
- `examples/sable/server_scripts/demo/SedanTool.java`、`SedanDoorItem.java`
- `examples/sable/client_scripts/demo/SedanView.java`
- `examples/sable/lang/{zh_cn,en_us}.json`（已同步到 `creation-expansion/run/client/gdynworld/packs/local/` 与专服 `packs/local/`）

**用户目标**：
1. 基于最新 `SceneObject` + `Colliders` + `BlockMotion` + `SceneImpacts` + `RigidSceneView` 做一个小轿车场景物品；
2. 4 扇车门作为独立子部件（前铰链开关门），可被近战 / 弓箭 / 爆炸**单独打坏脱离**，打坏后立即移除对应 OBB 碰撞箱；
3. 车身和车门碰撞箱精确（中空座舱、引擎盖/车顶/后备箱/地板可行走、无陷地变黑）；
4. 使用官方物理接口（`BlockMotion.slide` / `BlockMotion.sweep` + `Colliders.moveTo`）正常上车驾驶。

**当前实机反馈（单人 `creation-expansion/run/client` 仍存在的问题，请 GPT 排查并彻底修好）**：
1. **右键车门没反应 / 仍然进不去车里**：
   - `RigidSceneView.java:183` 目前只在手持 `BlockItem` 时转发 `build: true` 右键，不转发空手右键交互；建议在 `SceneObject` / `RigidSceneView` 层补齐**通用的空手右键部件交互（`interact` / `usePart`）**，而不是各脚本自己轮询 `keyUse.isDown()`。
   - 同时请核查 `SedanTool.java` 的 `ScriptEvents.client("demo:sedan_use")` 订阅（`ensureInputHook()` 在 `configure()` 里注册，增量热重载后跨代类加载器或旧实例可能失效）以及 `objects.aim(player)` 对 `BODY_REGION` / `DOOR_SPECS` 的射线命中与进舱碰撞空间，确保**空手右键车门必开关、空手右键车身/座位必能上车并正常用 `BlockMotion` 开走**。
2. **车身光照与贴地验证**：
   - 原版初版因碰撞盒底面在 `y = 0.22` 导致轮胎陷地、根节点落入草方块变黑；最新已改为根节点抬高至离地 `+0.80`（`Y_SHIFT = -0.80`），请在实机重新放置新车后确认轮胎贴地不陷、车身采光正常、且座舱内玩家不会卡头或被顶出。
3. **跨代类加载器坑**：
   - 增量热重载时，新加载的 `SedanTool` 与旧加载器里的 `SceneObjects` 不能互相访问包私有方法（如 `SceneObjects.clearGeometry` 曾触发 `IllegalAccessError`），注意场景库对外给其他脚本调用的方法保持 `public`。
