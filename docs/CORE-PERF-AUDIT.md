# 核心源码性能与隐患体检报告（第 0 + 1 + 2 批）

> **审计范围**：第 0 批全库静态扫描（排除 `internal/client/`，共 ~700 个服务端核心 Java 文件）+ 第 1 批精读（`internal/npc`、`internal/exec`、`internal/concurrent`、`internal/config`）+ 第 2 批精读（`internal/script`、`internal/co`、`internal/slot`）。  
> **目标**：挖出早期直写未测埋下的热路径分配、反射、配置/存档重复查找、JVM 退化及内存泄漏隐患，并提供架构级重构建议，供 GPT 逐项施工。

---

## 一、第 0 批全库静态扫描雷达摘要

按高频反模式命中数排序（服务端核心）：
- `internal/mixin`：`@WrapOperation` / `Operation<...>` **193 处**（第 3 批重点逐一筛查基本类型装箱与单态内联退化）。
- `internal/script`：`.stream()` 51 处、反射 `invoke` 18 处、`synchronized` 18 处、字符串拼 Key 12 处、`toArray(new T[0])` 5 处。
- `internal/config`：`ConfigValue.get()` 仍有 **58 处**直读。
- `internal/physics`：反射 44 处（主要是 Sable 桥接）、`.stream()` 42 处、`ThreadLocal` 5 处。
- `internal/building` / `script` / `slot` / `co`：`getDataStorage().computeIfAbsent(...)` **9 处**（多处无内存缓存，火焰图已实测占 **2.8%**）。

---

## 二、第 1 + 2 批精准缺陷清单（按收益与风险排序）

### P0 · 立刻修（已验证或肉眼可见的高频热点）

| # | 位置 | 问题现象 | 修复方案 |
| :---: | :--- | :--- | :--- |
| **1** | `internal/script/UpdateScheduler.java:258-262` & `internal/script/Hooks.java` | **高频反射调用**：`@Update` 与 `@Before/@After/@Around` 钩子链在热路径上仍直接调用 `java.lang.reflect.Method.invoke(...)`，每次触发都产生 `Object[]` 可变参分配、`int delta` 装箱，并彻底阻断 JIT 内联。 | 在 `ScriptType` / `Hooks` 加载解析阶段，用 `MethodHandle`（或 `LambdaMetafactory`）一次性编译成强类型函数式调用器（至少为 0 参 / 1 参 / `(Object, int)` 三种高频签名做无装箱特化）。 |
| **2** | `internal/mixin/NpcSlotsMixin.java:18-19` | **破坏 JVM 单态内联**：`observe(slots)` 返回自定义 `NonNullList` 子类，把全服所有生物/玩家高频的 `NonNullList.get()` 从单态内联退化为虚调用（火焰图实测 ON 组新增 **2.5%～2.7%** `NonNullList.get` 热点）。 | 不要替换 `NonNullList` 实例；改为在 `Mob.setItemSlot` / `LivingEntity.onEquipItem` 处用轻量 Mixin 置脏位，配合低频（如 20 刻）兜底校验。 |
| **3** | `internal/script/ScriptRuntime.java:2128` | **每刻全量数组拷贝**：`onLevelTick` 里 `for (ScriptHost h : tickers.toArray(new ScriptHost[0]))` 每刻都分配新数组并拷贝整张表。 | 改用脏标记维护的不可变快照数组（仅增删时重建），每刻遍历零分配。 |
| **4** | `internal/config/GdynServerConfig.java`（剩余 ~40 个 getter） | **高频配置直读**：虽已把 16 个性能开关缓存为 `hot*` volatile 字段，但 `UpdateScheduler.dueAt` 调用的 `lodMediumMultiplier()`、`lodHighMultiplier()` 以及 `targetSearchBudget()`、`pushCrowd()`、`airWeight()` 等仍每次直读 `ModConfigSpec.ConfigValue.get()`。 | 将所有运行期高频读取的配置项统一并入 `hot*` volatile 字段并在 `ModConfigEvent.Loading / Reloading` 统一刷新。 |
| **5** | `internal/script/ScriptAssignments.java:24`, `ScriptState.java:27`, `slot/SlotAssignments.java:23`, `building/BuildingTypes.java:27` | **热路径重复 `DimensionDataStorage.computeIfAbsent`**（火焰图 ON 组飙至 **2.8%**）：每次调用都 `new SavedData.Factory<>(...)` + lambda 并查 `DimensionDataStorage` Map。 | 参照 `DamageStore` / `BuildingManager`，用 `PerLevel.map()`（或按 `MinecraftServer` WeakMap）缓存 `SavedData` 实例，仅首次加载时调用 `computeIfAbsent`。 |

### P1 · 高价值内存、泄漏与结构性优化

| # | 位置 | 问题现象 | 修复方案 |
| :---: | :--- | :--- | :--- |
| **6** | `internal/gpu/GpuSight.java:50` | **维度卸载内存泄漏**：`PENDING = new HashMap<>()`（旁边第 51 行 `CACHES` 用了 `PerLevel.map()`，唯独 `PENDING` 忘了），且 `flush` 异常路径若跳过 `clear()` 会钉死整个 `ServerLevel`。 | 改为 `PerLevel.map()` 或在 `LevelEvent.Unload` 时 `PENDING.remove(level)`。 |
| **7** | `internal/npc/GdynNpc.java:149-167` | **出生期过重 `SynchedEntityData` 分配**：每个 NPC 出生建 17 个同步数据槽，含 2 个 `new CompoundTag()`。10,240 个普通士兵仅此一项就凭空多出 **20,480 个空 `CompoundTag` 常驻堆对象**，且每刻同步检查都要遍历 17 项。 | 使用共享只读空 `CompoundTag` 常量作为初始默认值（仅真正写入队列/身体覆盖数据时才替换新实例）；无自定义皮肤/模型的普通兵跳过冗余同步。 |
| **8** | `internal/npc/GdynNpc.java:244` & `Hooks.java` | **高频钩子 0 参特化缺失**：`GdynNpc` 有 45 个可挂钩回调，其中 `tick`、`aiStep`、`isPushable` 是万人战最高频入口；一旦挂了任意脚本钩子，每刻都会构造 `new Object[0]` + lambda `a -> ...` 进 `Hooks.call`。 | 为无参 `void` / `boolean` 钩子提供专用 `Hooks.callVoid0` / `Hooks.callBool0` 入口，彻底免去 `Object[]` 和 lambda 捕获分配。 |
| **9** | `internal/script/ScriptRuntime.java:1990, 2030` | **重复解析 `ResourceLocation` 与查 `BuiltInRegistries.ITEM`**。 | 在加载/首次解析后缓存 `Item` 引用。 |

---

## 三、架构级升级建议（面向 10,240+ NPC 与真实多人服）

### 1. 脚本执行层「去反射化」（MethodHandle / LambdaMetafactory 统一编译层）
- 当前 `UpdateScheduler`、`Hooks`、`ScriptRuntime` 多处依赖 `Method.invoke`。在万人规模下，哪怕每个 NPC 只挂 1 个 `@Update` 或 `@After("tick")`，每秒就是 **20 万次反射调用**。
- **建议**：在 `internal/script/` 抽一个统一的 `ScriptInvoker` 工具类，脚本类加载时一次性把所有 `@Update`、`@Before/@After/@Around`、`@Skill` 方法编译成 `MethodHandle` 或 `LambdaMetafactory` 强类型接口，运行时 **0 反射、0 装箱、支持 JVM 内联**。

### 2. 服务端实体「同刻区块与环境上下文缓存」（Per-Tick Entity Context）
- 火焰图显示 `Level.getChunk` / `LevelReader.getChunk` 占主线程 **3.6%～4.6%**，`FlatGround` / `onlyAir` 占 **5.5%～7.5%**。同一个 NPC 在同一刻内会被 `baseTick`、`aiStep`、`move`、`TargetWatch`、`NpcPush` 各自查 5～8 次脚下同一个 `LevelChunk`。
- **建议**：在 `GdynNpc` 上挂轻量同刻缓存 `(long cachedTick, int cachedCx, int cachedCz, LevelChunk cachedChunk)`（跨 tick 自动失效，零内存泄漏风险），将同刻重复 `getChunk` 压到 1 次。

### 3. `EventBus` 零分配短路统一化（把 `EmptyEquipment` 的思路做成通用基础设施）
- 火焰图里 `EventBus.post` 仍占主线程 **~4.2%**。目前只有 `GetEnchantmentLevelEvent` 和少数事件做了无监听器短路。
- **建议**：把 `EmptyEquipment` 里的 `ListenerList` 引用缓存抽成一个通用工具 `FastEvents.hasListeners(Class<? extends Event>)`，统一覆盖 `GdynNpc` 每刻触发的高频原版事件（如 `LivingBreatheEvent`、`MobDespawnEvent`、`EntityTickEvent` 等），在无任何模组监听时彻底跳过 `new Event(...)` 与 `EventBus.post`。

---

## 四、后续待扫批次
- **第 3 批**：`internal/mixin`（185 个文件，重点查 193 处 `@WrapOperation` 是否存在基本类型装箱与重复逻辑）。
- **第 4 批**：`internal/building`、`internal/network`、`internal/portal`、`internal/economy`、`internal/far`、`internal/chunk`、`internal/faction`。
- **第 5 批**：`internal/physics`（148 个文件）。


---

## 五、第 3～4 批补扫：屎山代码、上帝类与重复造轮子清单

### 1. 明确重复造轮子（新旧两套并存）
- **两套 UI 基础设施并存**：`internal/client/ui/` 与 `internal/client/uikit/` 同时各自实现了一套 `UiCursor`、`UiIcons`、`UiWindow`：
  - `client/ui/UiCursor.java` vs `client/uikit/window/UiCursor.java`
  - `client/ui/UiIcons.java` vs `client/uikit/render/UiIcons.java`
  - `client/ui/UiWindow.java` vs `client/uikit/window/UiWindow.java`
  - **建议**：把 `client/ui/` 里的旧窗口/图标/光标统一迁到 `client/uikit/` 并删除旧副本（遵循 `AGENTS.md` 不留兼容层原则）。

### 2. 失控膨胀的“上帝类”（维护噩梦 & 编译/重载拖累）
以下 8 个单文件超过 1,500 行，职责高度耦合，极易产生改一处崩一片和多人协作冲突：
1. `internal/npc/NpcVanillaHooks.java`（**3,871 行**）——可按「战斗/伤害、物品/背包、移动/交互、繁殖/AI」拆为 4 个独立文件。
2. `internal/physics/solver/World.java`（**3,048 行**）——将步进调度、岛屿休眠、接触着色、原生 JNI 桥接拆开。
3. `internal/script/ScriptRuntime.java`（**2,597 行**）——将「生命周期/热重载」「每刻调度」「实体挂载/存储」「技能释放」拆成 4 个清晰模块。
4. `internal/client/control/ControlModeScreen.java`（**2,395 行**）——UI 渲染、输入状态机与指令编排混杂。
5. `internal/npc/GdynNpc.java`（**1,647 行**）、`internal/client/fx/ShaderFx.java`（**1,597 行**）、`internal/client/GdynSettingsScreen.java`（**1,596 行**）、`internal/exec/Behaviors.java`（**1,524 行**）。

### 3. 高频服务端 Mixin 基本类型装箱风险（共 20 处 `@WrapOperation`）
`LivingEntityMixin`（`hurt` / `rapidHit` / `keepInvulnerable` / `addEffect` / `canBeAffected` / `invulnerableTo` / `canAttack`）、`MobMixin`（`doHurtTarget` / `grief`）、`BlockStateMixin`（`movementTag`）在高频战斗与移动路径上使用 `Operation<Boolean/Integer/Float>`，未短路走 `original.call()` 时会产生装箱；建议高频方法改为 `@Inject` + `CallbackInfoReturnable` 或确保快速路径不落入 `original.call()`。

### 4. 同名跨包易混淆类
- `Lattice`（`physics/soft/Lattice.java` vs `physics/space/Lattice.java`）
- `Materials`（`building/Materials.java` vs `physics/backend/Materials.java`）
- `Skin`（`client/physics/Skin.java` vs `physics/solver/Skin.java`）
- 建议按语义重命名（如 `SoftLattice` / `SpaceLattice`、`BuildingMaterials` / `PhysicsMaterials`），避免 import 冲突与误用。


---

## 六、V2 复测记录与待修缺陷（2026-12-29）

1. **V2 目标热点清零确认**：`reactiveOptimization = true` 下 `EventBus.post`、`NonNullList.get`、`FlatGround + gdynworld$clear`、`Long2IntOpenHashMap.get` 全部退出 Top 列表；稳态中位 `109.95 ~ 112.77 ms`（均值 `121.5 ~ 123.9 ms`），GC 次数由 `38.7` 降至 `32.7`。
2. **新浮现主线程 Top 1**：`EnchantmentHelper.runIterationOnEquipment`（**4.37%～4.91%**，三轮稳居第一），外加 `Entity.getOnPos`（2.71%）与 `Object2ObjectOpenHashMap.get` / `Reference2ObjectArrayMap.get`（~5.5%）。建议把 `EmptyEquipment` 短路扩展到 `EnchantmentHelper.runIterationOnEquipment`。
3. **高优 Bug 铁证（`MarchOrderTest.independent` 异步寻路 14 单永久挂起）**：
   - 复现轮次：`1229-175229-1c03`（`V2-ON-R2`）
   - 现场：`early (age=50)` 与 `late (age=170)` 跨越 120 刻始终 `pending=true, path=null, position=(66547.5, 150.0, 70656.5)`，`submitted=80407, finished=80393`（差值恰好 14 = 全部 14 名测试士兵）。高负载后异步寻路池存在任务未完成或交付丢失风险，需优先排查 `Workers` / `NpcNavigation`。


---

## 七、第 3～4 批精读发现（Mixin 层 + 建筑/网络/传送门/经济/远距）

### 1. 第 3 批：`internal/mixin/`（185 文件）
- **同目标类 Mixin 过度碎片化**（叠加注入链、增加维护与排查复杂度）：
  - `Entity` 被 **6 个 Mixin** 同时注入：`EntityAirMixin`、`EntityKilledMixin`、`EntityWallMixin`、`FlatGroundMixin`、`NpcAirProbeMixin`、`PlatformEntityMixin`。
  - `LivingEntity` 被 **4 个 Mixin** 同时注入：`BerthSleepMixin`、`LivingEntityMixin`、`LivingInputAccessor`、`NpcDemandMixin`。
  - `ServerGamePacketListenerImpl` 被 **4 个 Mixin** 同时注入：`AboardMenuMixin`、`FastMoveMixin`、`PlatformPlayerMixin`、`ReachPacketMixin`。
  - `ChunkMap`（3 个：`ChunkMapMixin`、`ChunkSaveMixin`、`ChunkUnloadMixin`）与 `MinecraftServer`（3 个：`AutosaveMixin`、`EarlySpawnMixin`、`ServerPaceMixin`）。
  - **建议**：按业务内聚合并（例如 `FlatGroundMixin` + `NpcAirProbeMixin` 合并进 `NpcMovementMixin`；`ChunkSaveMixin` + `ChunkUnloadMixin` 合并进 `ChunkMapMixin`），减少同一高频方法上的多重 Mixin 栈帧。
- **好消息**：静态扫描确认 185 个服务端 Mixin 内部几乎无直接集合/Stream 分配，主要优化空间集中在上述 20 处基本类型 `@WrapOperation` 去装箱与同目标合并。

### 2. 第 4 批：`building` / `network` / `portal` / `economy` / `far` / `chunk` / `faction`
- **`O(Buildings × WorkSites)` 嵌套线性扫描**：
  - `building/BuildingManager.java:440`、`building/BuildingUpgrades.java:96`、`building/Expiry.java:43` 均在建筑检查内遍历 `WorkSites.get(level).all().stream().anyMatch(...)`。
  - **建议**：在 `WorkSites` 上维护 `Map<UUID, List<WorkSite>> byBuilding` 索引，将查找从 `O(W)` 降为 `O(1)`，彻底消灭 `.stream()` 分配。
- **每刻/周期全表拷贝**：`building/BuildingManager.java:392`（`new ArrayList<>(buildings.values())`）与 `:277`（`new ArrayList<>(buildings.values()).stream()...`）。
- **静态 Map 清理风险**：
  - `building/BuildingStorage.java:23`：`private static final Map<UUID, List<BlockPos>> POSITIONS = new HashMap<>();`（全局静态，需确保建筑拆除与关服/换世界清理）。
  - `building/ResidentDisplay.java:65`：`private static final Map<UUID, Payload> LAST = new HashMap<>();`（需确保玩家断线/卸载清理）。
- **网络解码多余数组分配**：`network/PosePayload.java:50` 每次解码调用 `Pose.values()` 分配新数组，应改为 `private static final Pose[] POSES = Pose.values();`。
- **`building/BuildingTypes.java:27`**：无内存缓存，重复 `server.overworld().getDataStorage().computeIfAbsent(...)`。
