# 泰拉瑞亚移植设想

[文档索引](INDEX.md) · 历史任务与停用方案 · 停用

保留跨游戏方案比较。世界观中的跨游戏设定不代表移植已排期。

相关文档　[世界观设定集](worldbuilding/README.md)

这份说明写给在泰拉瑞亚项目里工作的 agent：领主纪元（GdynWorld，Minecraft NeoForge 1.21.1）里哪些设计可以搬、为什么这样设计、踩过什么坑，以及在 tModLoader（C#）里大概对应什么。

- **只搬设计，不搬代码。** Java 代码依赖 Minecraft，照抄没有意义。先读懂一个机制要解决什么问题，再用 C# 和泰拉瑞亚的方式重写。
- **源码位置。** 下文的路径都相对于 `C:\Users\18109\Desktop\ComputerScience\Claude\GdynWorld\`。`核心/` 是 `src/main/java/com/gaodynasty/gdynworld/` 的简写。需要细节时直接去读源码。
- **还要读的文档。** `docs/AUTONOMY-DESIGN.md`（自治）、`docs/CLAUDE-HANDOFF.md`（执行器审查）、`run/gdynworld/server_scripts/README.md`（脚本 API 全貌）。`COLLABORATION.md` 里的「Claude 交接 · 第 N 批」是每一批改了什么、为什么。
- **标注说明。** 「待查实」表示我对 tModLoader 的说法没在代码里核对过，动手前先查 tModLoader 源码或文档。

## 1　总原则（两边都一样）

| 原则 | 意思 |
|---|---|
| 不做兼容层 | 改就改全，旧写法直接删。 |
| 先复用原版 | 原版有的逻辑和回调先用原版的，看得见的地方要触发原版回调（别的模组才能联动）。 |
| 核心只给机制，玩法放脚本 | 核心不写死「怎么打」「怎么调度」「怎么画」：给修改点和登记入口，默认行为由内置脚本提供，可以整份换掉。 |
| 通知代替轮询 | 不每刻扫全部实体和建筑。状态变了才标脏，按资源和区域建索引。 |
| 一份定义多处用 | 同一个形状既画出来、又给 AI 判断、又算命中；同一个选择树既给按钮预览、又给服务端复核。 |
| 显示文字全进语言文件 | 中英两份。 |
| 快捷键避开 E 和 R | Minecraft 的习惯。泰拉瑞亚的默认键位不同，重新确认用户的要求。 |

## 2　可以搬的机制

### 1　执行器：NPC 做的每件事都是一个分支

**源码：** `核心/internal/exec/Executor.java`、`Branch.java`、`Arbiter.java`、`Behavior.java`、`Behaviors.java`、`Exec.java`

- 每个能干活的单位一个执行器（NPC、玩家、原版生物、建筑、上层调度者都用同一个类）。
- 两个区：**命令区**（玩家命令、技能、排队的事，第一层就是界面上的任务栏）和**常驻区**（一直挂着的行为）。
- 分支带来源命令、修饰、优先级（CRITICAL 20 > ORDER 15 > HIGH 10 > NORMAL 5 > LOW 1）、回执和状态。
- **所有结构修改走仲裁**（提交、移除、重排、停止）：脚本可以在修改点 `lordera:tree/edit` 否决或改写，最里面是内置的「听令」规则。
- 入队方式：`REPLACE`（替换）、`APPEND`（Shift，排队尾）、`FRONT`（插队首）。

**为什么：** 玩家命令、技能、自主决策、调度派单以前是四套系统，互相抢 NPC。统一成分支后，谁能打断谁只看优先级和部位。

### 2　身体部位仲裁（手、腿……）

**源码：** `Executor.java` 的 `tickConcurrent` 部分、`Behavior.body() / fullBody() / plannedBody()`

- 每个节点声明自己要占哪些部位（位掩码），比如走路占腿、挖掘占手。不冲突的分支并行跑（边走边吃）。
- 每刻先登记所有运行中的占用，再处理等待项。等待项按优先级 + 等待加成（防饥饿）+ 先后顺序**一次取全**所需部位，取不到就一项都不持有。
- 抢占：优先级更高，或者同为玩家命令且更新。被抢的暂停、交出导航，恢复时调 `resumed`。
- **无死锁约束：** 一次取全；换阶段先放旧的再申请新的；持有者不等待依赖同一资源的动作。

**踩过的坑：**
- 边遍历边累计占用，导致早入队的等待项抢到晚入队但已经启动的资源。必须先登记全部占用。
- `start()` 必须在拿到授权之后调。
- 组合节点换下一步时，先按下一步的部位申请，**下一刻**拿到才 `start()`。
- **未开始的分支被取消时不会调 `stop()`。** 挂在 `stop()` 里的清理会漏，要用 `Branch.onEnd`（开不开始都调）。第五十四批刚修了一个这样的 bug：玩家技能一直显示「正在施放」。

### 3　行为树节点

**源码：** `Behaviors.java`（通用）、`核心/internal/npc/ai/Nodes.java`（NPC 简写）

- 组合：`sequence`、`fallback`、条件分支、`parallel(ALL|ANY)`。
- 装饰：`retry`、`timeout`、`every`、`until`、`guard`（每刻判断，中途不成立判失败）、`reserve`（共享设施的租约）、`withParams`（节点自己的参数表，读不到往外层找）。
- 懒展开子树 `subtree`：开始执行才建，走完放回对象池（移动子树就是这样）。
- **深层改树** `Behaviors.replace(根, 节点ID, 旧 -> 新)`：在安全点（下一次推进）停旧开新，父节点的数组不动。
- 只读快照 `TreeView`：给调试界面看，不调回调、不展开懒子树，限 1024 个节点。

**C# 建议：** 节点用类，但执行器、分支表、参数表这些高频的数据可以用 `struct` 数组。

### 4　技能：选择树 + 整批 `cast`

**源码：** `核心/api/script/Skill.java`、`SelectionSpec.java`、`Select.java`、`Casters.java`、`核心/internal/script/SkillBatch.java`

- 技能只有类这一种写法。注解 `@Effect` 的每一项对应一个可重写的同名方法：注解里写了就用注解的值，没写就调方法。
- 一次框选的全部单位整批交给选择树的**根节点**：默认筛掉不同阵营的、没这个技能的（分母），再筛掉冷却、消耗不过的（分子）。分母为 0 不显示，分子为 0 变灰。
- 子节点是被选参数（单位、方块、点、选项），可以分支、多选、循环。客户端逐步选，**服务端提交时按最新状态复核**。
- 确认后整批**只调一次** `cast(SkillTarget)`。默认为整批建一个共享分组；脚本可以改成派一人、分组、加入已有任务。
- 每个执行者调 `task(SkillTarget)` 拿自己的行为树，返回 null 表示当场生效。外面包一层 `Committing`：成功结束才扣消耗、进冷却。
- 冷却上限和射程是**技能属性**（基础值 + 来源独立的修饰，跟原版属性的算法一样），光环可以按标签批量修饰。

**为什么：** 以前每个 NPC 各自 `cast`，十个人放同一个技能会建十个任务，也没法表达「三人里一人会，就三人一起去」。

### 5　预告 `Intents`：画面、AI、命中一份定义

**源码：** `核心/api/script/Intents.java`、`Intent.java`、`IntentSpec.java`、`IntentShapes.java`、`核心/internal/script/IntentTable.java`、`IntentNet.java`、客户端 `核心/api/script/client/ClientIntents.java`、内置画法 `src/main/resources/lordera_scripts/BasicTelegraph.java`

- 一个技能的每段子行为各自宣告「打这里、几刻后落下」：静态声明 `IntentSpec`（形状、标签、外观、谁看得见、AI 知不知道）+ 运行时 `announce`。
- 客户端按声明画（默认地面预警）；被罩住的单位收到 `onThreat`，约一个「落地前 N 刻」的反应；落地时 `hits()` 用同一个形状算命中。
- 运行时是**数组表**：句柄 = 代数 << 32 | 槽位，结束时代数加一、槽位复用，旧句柄自然失效。落地和反应挂 256 格时间轮，到点核对时间和代数。

**踩过的坑：** 一开始做的是「技能开始放」事件 `onCast`，错了：一个技能有好几段，开始放不等于要打过来了，躲闪和锁定还会抢时机。

**泰拉瑞亚：** 这套几乎可以原样搬，而且和 Boss 弹幕预警的玩法很契合。形状判定换成 2D（矩形 `Hitbox`），时间轮照搬。

### 6　自治：转换、调度、打分

**源码：** `核心/api/script/Process.java`、`SupplyDemand.java`、`核心/internal/economy/Logistics.java`、`核心/api/script/Consider.java`、`Professions.java`、`Autonomy.java`、`Production.java`、`Holdings.java`、`Properties.java`；设计见 `docs/AUTONOMY-DESIGN.md`

- **转换 `Process`：** 「每次吃什么 → 每次出什么」，加上想做几次、渠道、是否上门服务、任务类型、在哪做、要多久、什么职位。需求和供给合在一条里：NPC 累了是一条只有输入的转换，宿舍是一条只有产出的转换。
- **调度：** 每个维度一本通知式的账（来源 → 需求和供给）。来源状态变化时标脏，只重算脏的；版本号没变就不撮合。急迫沿供应链往上游传（逐层减一，最多 4 层）。
- **打分 `Consider`：** 调度派单、自主决策前都过修改点 `lordera:decide/score`。附属按任务类型、来源、距离乘倍率或否决，职业偏好自动乘上。
- **自主决策统一入口 `Autonomy.propose`：** 不要直接抢任务。听令（H）的 NPC 不做任何自主的事。
- **私人财产：** 建筑可以归 NPC 所有；物品移动统一走 `Holdings.transfer`（有修改点和事件）。

**已知短板：** 资源是精确匹配，「任意食物」「任意燃料」要一条条写，资源类别还没做。没有「缺设施就规划去建」。

### 7　脚本、挂载、修改点

**源码：** `核心/internal/script/ScriptRuntime.java`、`ScriptHost.java`、`ScriptRewriter.java`、`Patches.java`、`核心/api/script/HookPoints.java`、`Mounts.java`

- 脚本按层：任何活体 → 玩家 / 原版生物 → NPC；另有规则（世界）、维度、区块、建筑脚本。
- 挂载实例有持久 ID，可以多开、限时挂载、按实例启停，**启停只改绑定，不重编、不重建宿主**。
- 修改点：每个改写点编译时拿一个编号，宿主在挂载变化时预绑定有序的回调链；运行时按编号取链，空链直接走原逻辑。
- 运行时编译 Java 源码、热重载，失败保留上一版。

**泰拉瑞亚：** 运行时编译 C# 要另外评估（tModLoader 自带模组的构建和重载，运行时编译单个脚本是否可行待查实）。第一版可以先不做运行时脚本：「脚本」就是附属模组里的类，修改点用 C# 委托链实现。先把**挂载实例 + 预绑定回调链**这个结构做对，编译方式以后再换。

### 8　数据与性能

| 机制 | 源码 | 说明 |
|---|---|---|
| NPC 数据表（SoA） | `核心/internal/npc/data/NpcTable.java`、`核心/api/script/NpcData.java` | 按 UUID 和稳定字段 ID 定位，在场、住在屋里、未加载时都能读写，跟着存档。附属注册自己的数据列。 |
| 标签位掩码 | `核心/api/script/Parts.java`、`PartSet.java` | 第一次出现分位号，上级关系算成位闭包，判断是一次按位与。 |
| 时间轮 | `核心/internal/script/TimeWheel.java` | 冷却、到期、预告落地都挂这里。 |
| 区块普查 | `核心/api/script/ChunkCensus.java` | 按实体进出区块的事件维护，查询直接读。 |
| 通知式寻敌 | `核心/internal/npc/ai/TargetWatch.java`、`核心/api/script/Targeting.java` | 闲着的 NPC 登记在射程覆盖的区块上，有活体进来才叫醒；寻敌策略五个函数（`range`、`candidate`、`visible`、`score`、`keep`）。 |
| 线程池 | `核心/internal/concurrent/Workers.java` | 池子里不碰世界、不跑脚本：主线程拍快照，计算线程算，下一刻交回主线程（每刻最多花 2 毫秒应用）。 |
| 批量推挤 | `核心/internal/npc/NpcPush.java` | 网格分桶、并行算、主线程统一应用。 |

## 3　tModLoader 对照（大多待查实）

| 领主纪元 | tModLoader 里大概用什么 |
|---|---|
| `GdynNpc`（自定义 NPC 实体） | `ModNPC`；给原版 NPC 加能力用 `GlobalNPC`（`InstancePerEntity`）。 |
| 每个维度一份的管理器 | `ModSystem`（`PostUpdateNPCs`、`PostUpdateWorld` 这类钩子；世界存档 `SaveWorldData` / `LoadWorldData`）。 |
| 实体 UUID | 泰拉瑞亚的 NPC 用槽位 `whoAmI`，槽位会复用，最多 200 个（`Main.maxNPCs`）。要自己发**稳定 ID**，并配代数防止旧引用。 |
| 网络包 | `ModPacket`；NPC 自带的 `ai[]` 加 `netUpdate` 适合同步少量数值。 |
| 原版寻路（`PathNavigation`） | 泰拉瑞亚没有通用的地面寻路，城镇 NPC 只是简单走动。要自己在物块网格上写 A*（考虑平台、斜坡、跳跃高度、门），这是最大的一块新工作。 |
| 视线 `Sensing` | `Collision.CanHitLine` 一类。 |
| 区块 | 泰拉瑞亚没有区块加载这回事（世界整个在内存里）。区块普查改成固定大小的网格分桶（比如 32×32 物块）。`NpcChunkLoader` 不用搬，但要注意离屏 NPC 的更新和消失规则。 |
| 建筑（蓝图、完整度、入住） | 泰拉瑞亚有原版住房判定（房间大小、墙、光源、家具、门）。先复用原版住房，自定义建筑再按物块范围做。 |
| 阵营 `Sides` | 原版只分 `friendly`、`townNPC`、敌怪。阵营和关系要自己做一层，判断敌友一律走这一层。 |
| 客户端脚本、着色器 | 原版的 `Filters` 和 `Effect`（HLSL），还有 `SpriteBatch`。预告默认画法用 `SpriteBatch` 画 2D 形状就够。 |
| 控制模式（RTS 视角） | 泰拉瑞亚本来就是 2D 俯视侧面，框选、命令直接在游戏画面上做，比 Minecraft 简单。 |

**C# 带来的变化：**
- Java 里因为只能用对象才做的 SoA 和句柄，C# 可以用 `struct` 数组、`Span<T>`、`ref` 返回直接写，更自然，GC 压力更小。
- 委托、事件、泛型约束都比 Java 方便，修改点链可以直接是委托数组。
- 但是**先测再优化**的原则不变。

## 4　不用搬的

- Minecraft 专属：原版寻路适配、区块加载票、区块段快照、方块状态调色板、GPU 视线批处理、NPC 渲染合批、模型和皮肤、披风、多体节（泰拉瑞亚的多节蠕虫有原版做法）。
- 运行时 Java 编译、源码改写（`ScriptRewriter`）。

## 5　建议的起步顺序

1. NPC 数据表和稳定 ID（解决槽位复用）。
2. 执行器、分支、部位仲裁、行为树节点（不带脚本，先用 C# 类写节点）。
3. 网格上的寻路和移动节点。
4. 命令：框选、移动、攻击，经执行器排队。
5. 技能：选择树、整批 `cast`、冷却。
6. 预告 `Intents`。
7. 转换和调度、打分（自治）。
8. 修改点和挂载实例（附属模组可以改行为）。

每一步先和用户确认设计再动手。
