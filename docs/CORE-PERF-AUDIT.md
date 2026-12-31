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
3. **高优异常（`MarchOrderTest.independent` 采样结束时 14 单尚未完成）**：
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


---

## 八、第 5～6 批精读：算法复杂度死扣（Physics & Client）

### 1. 第 5 批：`internal/physics/`（148 文件，重点压降 `O(N²)` 与热路径 Stream）
- **`physics/backend/BodyBase.java` 多处 `O(N²)` 与重复 Stream 分配**：
  - `:438` `parts()` 每次调用都在 `Arrays.stream(parts).filter(...).distinct().toList()`，且在 `:532`、`:655` 的循环里反复调 `parts().contains(...)`（`O(P²)`）。
  - `:377`、`:385` 在循环里调 `digList.indexOf(d)` / `list.indexOf(l)`（`O(N²)`）。
  - `:518-536`、`:679` 零件脱落/断裂循环内多次 `holds.stream().filter(...).toList()` 与 `holds.contains(h)`。
  - **优化**：缓存不可变 `Set<String> partSet`（仅零件增删时重建）；用 `IdentityHashMap` 或索引数组替代 `indexOf`；拆掉全部 12 处热路径 `.stream()`。
- **`physics/air/Buoyancy.java:88`**：每刻浮力检查 `body.pieces().stream().noneMatch(...)` 改为普通 `for` 循环短路，零分配。
- **`physics/PhysicsEngine.java:258`**：`sources.sort(...)` 在活跃循环里重复排序，改为仅在增删外力源时排序（`O(1)` 读）。
- **`physics/air/AirMap.java:396, 398, 523, 601`**：体素遍历中高频 `contains(long)` 哈希查表，改用局部包围盒紧凑 `long[]` 位图，单次查表降至 1 次位运算。

### 2. 第 6 批：`internal/client/`（319 文件，消除每帧渲染分配与 UI 重复扫描）
- **`client/fx/ShaderFx.java:1068, 1085`**：每帧对所有光源/特效循环 `new AABB(pos, pos).inflate(radius)` 做视锥裁剪 → 改用无分配 6 坐标裁剪判定，彻底消灭每帧数百个 `AABB`。
- **`client/physics/BodyDebug.java:62, 85, 87` & `client/physics/ClientBodies.java:140, 146`**：渲染循环内每帧 `new Quaternionf(...)` / `new Vec3(...)` / `new AABB(...)` → 复用渲染线程私有临时对象。
- **`client/control/BuildingsPanel.java:47-56`、`ChunkPanel.java:82`、`BuildingWandScreen.java:268`**：UI 绘制帧里反复 `ClientBuildings.buildings().stream().filter(...).toList()`（`O(N)` 拷贝 + 分配）→ 按 `ClientBuildings` 变更版本号缓存列表，UI 零 GC。
- **`client/npc/NpcRenderer.java`**（前序基准已测 100 NPC 占 34.2% CPU）：按距离分层 LOD（32 格外省次要部件、64 格外隔帧复用骨骼矩阵）+ 同皮肤合批绘制。

## 九、第六至八节实施记录（已编译，待实测）

- **寻路**　`NpcNavigation` 在换单、停走和直接接管路径时撤销尚未开始的计算，立即释放票据持有的快照引用。排队满 20 游戏刻后允许一个备用线程参与领取，队列上限 64，满时隔 10 刻再试。两个队列共享同一领取权。计算中的任务不会重复启动，交付仍走原有主线程预算及过期校验。
- **装备**　`NpcDirty` 在原有装备扫描中验证全身无附魔。只在响应式和空装备优化同时开启、槽位与组件受监控、默认附魔查询且实时无监听器时跳过整轮遍历。
- **建筑与网络**　工地按维度、建筑 ID 建索引，查询仍实时检查结束状态。建筑巡检复用结构快照。仓储只缓存模板要求的容器坐标与方块状态，实际方块、区块加载及能力仍实时查询。模板替换和蓝图重载失效。居民显示缓存补齐换维度和关服清理，姿态枚举数组复用。`BuildingTypes.get` 已有主线程缓存。
- **物理**　零件名和外观、挖掘索引随结构更新，连接强度按零件汇总。浮力短路、外力源有序拼接、气动薄板连通标记复用、舱室与轻质格位图均已接入。混合来源顺序交错时仍排序。
- **客户端**　建筑列表按同步快照和筛选条件失效。原版视锥在自定义渲染开启且未用光影包时可直接调用六坐标裁剪，其他路径保留原判定。调试线框减少临时对象。`ClientBodies.measure` 在结构变化时执行，本次减少逐盒临时数组。
- **待复测**　按万人战后接 `MarchOrderTest.independent` 的原顺序复测，异常时保留 `/lordera workers` 的 queued、running、delivery、rescued、cancelled。分别验证换单、取消、换装附魔、动态监听、蓝图重载、工地结束、断件、破舱进水及 Iris 切换。基础编译与战役用例源码编译通过，暂无新版 MSPT 或实机结论。
- **仍待分析**　执行中卡住的寻路任务、`getOnPos` 调用链、NPC 远距骨骼与合批、Mixin 装箱和结构整理。本轮未修改测试断言或 NPC 显示距离。

## 十、支撑格、远档 NPC 与连击（仅编译）

- **服务端**　`GdynNpc.getOnPos` 受 `reactiveOptimization` 与 `npcFastSupport` 双开关控制。仅在原版两个分支返回同一坐标时复用当前支撑格，不缓存跨刻地形。原版返回和快路径共用 `FarZone.supportCell`，保留移动甲板查询。
- **渲染**　沿用 `EntityBatch` 同皮肤合批。最近 64 名的距离阈值改为固定容量最大堆，LOD 使用距离平方并保留滞回。成人模型按烘焙时的部件顺序绘制，隐藏的无子节点外层省去矩阵变换。幼体、肢体捕获、自定义渲染关闭或 `fastNpcModels` 关闭时保留原版遍历。没有隔帧冻结骨骼。
- **Mixin**　`PlatformEntityMixin` 改为直接变换返回值。`LivingEntityMixin` 将连击冷却判断限制在 `BYPASSES_COOLDOWN` 读取后的第一次标签判断，连击和受击无敌时间均直接处理基本类型。其他带脚本拦截或允许跳过原调用的包装暂保留。
- **复测**　万人战对比 `getOnPos` 占比并检查栅栏、台阶、船面边缘。比较普通受击、快速连击及无敌时间恢复。检查 64/65 人切换、远档有子节点的外层、幼体和 Iris 开关。编译不能确认运行时 Mixin 注入或性能收益。

## 十一、UI 公共组件与求解器拆分（仅编译）

- 游戏内浮窗移至 `uikit/window/FloatingPanel`，保留原布局 ID。独立系统窗口仍由 `uikit/window/UiWindow` 管理。两者共用 `UiCursor` 和公开的 `Cursor` 枚举，按窗口记录光标，控制模式继续按帧仲裁拖动与缩放请求。
- 像素图标移至 `uikit/render/PixelIcon`、`PixelIcons`。保留原图案与 ID，`UiIcons.draw` 也接受 `lordera:heart` 等像素图标 ID。旧界面中的按钮、主题和绘制辅助仍有调用方。
- `NativeSolver` 负责按开关延迟绑定可选计算库。`ContactLayout` 负责接触分组与装填，复用分组计数并预存求解偏移。`ContactPass` 按颜色屏障调度 Java 和原生计算，保留串行溢出、只补算未执行分片及世界级统计。
- 复测重点包括浮窗拖拽和四角缩放、切换系统窗口后光标恢复、像素图标、密集堆叠的串行溢出、休眠唤醒、撞墙和原生开关下的接触结果一致性。核心及创造附属 Java 编译通过，未运行游戏或基准。

## 十二、连续碰撞、休眠岛与挂载清理（仅编译）

- `ContinuousCollision` 接管高速体筛选、相对运动扫掠、旋转采样和回退。沿用窄相工作区，按高速体序号存放并行计算结果，全部完成后按原顺序提交位姿修正。
- `SleepIslands` 用接触、关节和轮地关系分组，只排序本轮入睡的成员。空闲岛编号使用可复用栈。入睡前多扫一次接触表，按刚体一次分配完整的冲量记录，避免每条记录追加时复制前面的数据。速度阈值和静止时长未变。
- `ScriptLifecycle` 汇集挂载与卸载回调。手动停用单份 NPC 挂载与热重载都关闭该实例持有的资源。宿主整体关闭仍先派发卸载回调，再释放资源。组件回调异常时仍执行解绑并继续清理其他组件。
- 复测连续碰撞时覆盖两高速体交叉、旋转薄片、可穿透材料和原生加速开关。休眠覆盖多岛反复休眠唤醒、堆叠和轮地约束，检查唤醒首帧接触冲量。脚本覆盖同宿主双实例停用其中一份、重启用、热重载及卸载回调抛错，观察订阅、句柄、参数槽和技能冷却。

## 十三、增量重载、被动技能与 NPC 回调（仅编译）

- `AttachmentReload` 每代构建一次脚本名、ID 和默认挂载表。按挂载记录身份、脚本类型及顺序比对。相同宿主跳过差异集合构建，规则或维度变化仍强制重绑。只改变顺序时重排回调，不重建保留的实例。
- `PassiveSkills` 每个维度维护一个可按索引删除的最小堆。技能条目直接存储到期刻和堆下标，周期触发不再分配 Due。停用、移除、宿主关闭时撤出队列，回调中途停用后不再重新排队。
- NPC 原版回调沿继承链依次放在 `NpcMovementHooks`、`NpcAiHooks`、`NpcCombatHooks`、`NpcVanillaHooks`。原注册语句共 335 条，拆分时逐条核对顺序。最后一层仍由 GdynNpc 直接继承。
- 核心与创造附属编译通过。待验证同刻多技能、回调内自停、维度卸载、仅重排脚本、热重载保留倒计时，以及 NPC 移动、索敌、受击和表现回调。

## 十四、客户端界面与着色器（仅编译）

- `ControlPicking` 接管点选、框选和同屏选择。框选复用 `ViewProjector.ScreenPoint`，保留方块遮挡和多部件命中规则。
- `ClientSettingPages` 集中定义七个内置客户端页面，`GdynSettingsScreen` 保留导航、控件、服务端草稿和保存逻辑。
- `ShaderPrograms` 管理编译、缓存、失败重试和卸载。资源包四边形着色器的采样器与混合元数据共用一次 JSON 读取，原版 ShaderInstance 仍自行加载。热更成功后替换混合设置，删除配置时清除旧值。渲染调度仍归 `ShaderFx`。
- 待实机验证：框选优先级、隔墙点选、七页设置保存、着色器编译失败后修复及移除混合配置，含 Sodium / Iris 环境。回归建议跑 `BatchTest.same` 和 `TerrainTest --view`。

## 十五、寻路、多人同步与休眠优化（仅编译）

| 范围 | 本轮改动 | 复测关注点 |
|---|---|---|
| P0 寻路 | 保留排队 20 刻的抢单机制。执行超过 3 秒的任务按新地形重新提交一次，禁用共享流场，每服务端刻最多处理两单超时。换单时旧搜索在扩展节点时检查取消标记，交付仍以任务身份判定。 | 万人战紧接 MarchOrderTest.independent。记录 /lordera workers 的 queued、running、delivery、slowRetries、expired 和 queueMs、computeMs、deliveryMs。后三项是累计均值。阻塞在外部调用里的线程不能强制回收。 |
| P0 建筑 | 超过 16 座时通过现有区块索引获取附近建筑再精确相交。局部候选超过 16 或同体积重叠时回退原遍历，维持门权限优先顺序。 | 远处分散建筑、同体积重叠与嵌套、负坐标跨区块、不同阵营进门。 |
| P1 同步 | reactiveOptimization 开启、同维度多人且至少 256 个刚体时，为全量视野查询按帧建立 128 格空间索引。远距离大件独立保留，增量帧直接收集移出视野的编号。 | 玩家反向移动、传送、退出重进、巨型载具、睡前最后一个位姿与移除包。 |
| P1 实体 | 推挤按实际碰撞箱最大偏移裁剪不可达邻格。空气判定支持最多四个相邻区块，校验所有涉及的区段版本。 | 密集推挤、非对称模型、负坐标边缘、四区块交界倒水和放方块、卸载重进。 |
| P2 物理 | 关节按原颜色与顺序缓存清醒成员，拓扑变化和睡醒时失效。单体岛和单接触记录分别最多复用 512 份。 | 关节链、车辆反复停启、断轴、受冲击整岛唤醒、休眠前后接触稳定性。 |
| P2 客户端 | 单次 NPC 绘制复用皮肤解析和顶点写入器，合批只提交有内容的图层。保留既有模型和 LOD，未新增 GPU 实例化或远景代理资源。 | BatchTest.same、近远档切换、透明层、皮肤热替换、Iris 与 Sodium。 |
| P2 存档 | 区块和实体自动存档队列直接复制原版集合到可复用 long 数组。暂停跨批次时才合并去重。保留原序列化、时限与强制存档流程。 | VanillaLoadTest.autosave、暂停恢复、存档中途卸载与强制落盘后读回。 |

核心、创造附属和内置规则编译通过。没有新运行数据，不能把第六节的旧数据当作改后性能。

## 十六、NPC 实例化与远景代理（仅编译）

- 原有物品、GLB 和粒子已有硬件实例化。新增 `NpcInstances` 和 `NpcMesh` 只处理普通成年 NPC 的皮肤。按模型、皮肤和档位分组，同一帧同款第二次出现才启用。原来的动画、骨骼挂点和装备继续工作。每次提交一组独立的骨骼矩阵与光照，16 KiB 调色板每批最多容纳 27 个十二部件或 53 个六部件实例。
- 客户端 `npcInstancing` 和 `npcFarProxy` 默认开。需要开启实体合批、快速 NPC 模型和自定义渲染。代理依赖实例化，达到中档距离后每个立方体的三组对面各选择一面，三角形数量减半。沿用原有视距和远档外层隐藏规则。未改变服务器追踪距离。幼体、光影包、受击叠色、轮廓发光与非标准缓冲走原路径。
- Gemini 验收建议：固定镜头跑 BatchTest.same，分别关闭实例化、只开实例化、两项都开。渲染性能面板查看实例、其中的代理、实例绘制次数。对照同皮肤 128 名、混合宽细手臂、透明外层、背面和俯视、受击、传送门、Iris 与 Sodium、资源重载和离服重进。Java 编译不验证显卡上的 GLSL 或画面差异。

### 物理结构上的 NPC 行为（源码调查，未实施）

- 同步视线通过 BlockClipMixin 和 FarZone 检查移动方块。默认异步索敌读取世界区段快照，回调只复核候选资格。优先对可能跨过动态结构的候选在服务端交付时复核实际射线，被挡则继续下一个。按空间粗筛，避免每名 NPC 每刻遍历所有刚体。
- MarchField 已通过 Movement.held 避开甲板和邻近刚体，但常规 PathJob 读取的 SnapshotRegion 没有船内局部可行走图。建议路径点携带空间标识和局部坐标，平移旋转只更新跟随目标。开门、破坏和断裂按影响范围更新通行边。底层提供空间查询和转换，脚本保留行为选择。
- 同船先做多层甲板、门和楼梯，跨空间再加跳板、舱口等临时连接。执行前复核距离、净空、相对速度和落脚点。结构断开后只撤销失效段。测试覆盖观察者与目标分处不同层、旋转中追击、门开关、断船、岸船间上下船。


## 十七、物理结构上的 NPC（仅编译，待实机）

- `Targeting` 在 CPU/GPU 异步候选交付时用 `Platforms.mayBlockSight` 粗筛，附近有物理结构则按当前视线复核，被挡时继续检查其他候选。自定义策略沿用原有同步入口。
- `MoveTree` 和 `NpcNavigation` 接入 `DeckPath`。同一内置 Piece 上的地面 NPC 用局部坐标保存目标和路径，每刻把下一步映射到世界坐标，沿用移动和跳跃控制。结构版本变化使旧路径失效，行走中复核支撑与净空。
- 每刻单次搜索最多展开 32 个节点，服务端总预算 1024，单条路线最多展开 1024。首版限宽 ≤ 1、高 ≤ 2、距离 ≤ 128 格、局部向上轴的世界 Y 分量 > 0.8。关闭的门视为障碍。跨船、上下船、传送门折叠中和第三方 Sable 独立子空间未覆盖。
- Gemini 验收建议：CPU/GPU 分别验证最近目标被移动舱壁挡住时改选可见目标，移走墙后恢复。平移并旋转船体，检查定点移动、追击、绕墙、台阶和开关门。途中拆下一步及终点甲板，检查停步或重算。回归普通陆地 MarchOrderTest。


## 十八、移动节点树与跨空间寻路（暂停扩展，待定方案）

第十七节是同甲板首版记录。以下为后续代码现状。使用自研 Piece、SpaceLevel 和物理运动系统。上一轮只通过编译，尚未实机验收。

| 范围 | 已接入 | 边界 |
|---|---|---|
| P0–P2 | MoveTree 直接接缝、跳跃预测、等待靠岸、船梯上行、游泳登船、甲板开门 | 游泳和开门受 PathRequest 控制。主动沿梯下行未做。 |
| P3 | NavLinks.connect、通行排队、局部反向流场 | 共享受 marchFields、移动规则、目标与体型限制。跨空间仍以直接连接为主。 |
| P4 电梯 | NavLinks.elevator、lordera:move/elevator | 脚本登记本地轿厢支撑格和世界站点，可接收呼梯与目的层请求。脚本控制动力，节点等待停靠、检查支撑、排队上下。 |
| P4 传送门 | lordera:move/portal、NavLinks.travel | 地面定点移动考虑直立门的同维捷径。跨维需显式目的维度和直连门，出口区块已加载，检查体型、落脚和净空。换维后新实体重新提交移动命令，未迁移任意任务队列。 |

**先保留的决策**：是否采用多空间联合规划，如何给等待、拥堵和换乘计价，跨维后如何保留任务、引用和取消语义，结构拆分合并后如何重定位目标，是否支持倾斜门与主动下梯。等用户确定后再推进。

插电后建议先验收双向排队、提前离站与拆梯、关门和堵出口、缩放门、跨维命令仅恢复一次、重载与取消释放名额。另回归普通陆地移动。

## 十九、服务端优化候选（原始审查，实施情况见第二十节）

1. 优先核对刚体查询。FarZone.search/part、Bodies.near、BodyEvents.shove 按维度遍历候选，Doors.tick 逐门调用 near。评估复用已有空间索引，保留大件、传送门两端、无表面刚体、同距离命中顺序和同刻位姿更新语义。
2. BodyEvents.arrow 已取得碰撞表面 ID，仍扫描刚体找归属。考虑按维度维护 surface ID 到刚体的映射，覆盖重建、拆分、跨维与卸载。
3. Movement 在平台附近有实体时创建多份临时集合，循环中重复扩张同一包围盒。先外提不变量，按需分配集合，再根据分配火焰图决定是否复用。保留移动顺序及重入安全。
4. 插电后固定局部密度，增加远处刚体数量。分别记录射线、推挤、门查询的候选数、分配量和服务端 P50/P99，每组另核对实际命中与全扫描一致性。


## 二十、自研刚体查询与平台携带（已修改源码，未编译、未实测）

| 范围 | 当前做法 | 复测重点 |
|---|---|---|
| 服务端 BodyGrid | 每个自研物理世界按 32 格 XZ 分桶。创建、恢复、跨维迁入、移除、姿态、质心、形状及折叠变化时维护。桶覆盖未变时不重建。 | 负坐标、跨桶、同刻传送、重启恢复、拆分及跨维来回。 |
| 查询 | Bodies.near、刚体射线、FarZone 视线与部件、支撑、接触、推挤、落地和爆炸部件损伤接入粗筛。Doors 的附近刚体查询经 Bodies.near 复用。 | 对比全扫描的结果与顺序，尤其是等距命中、偏心物体和跨传送门两端。 |
| 回退 | 少于 16 个刚体或单轴查询跨度超过 512 格时全扫。折叠中或索引半径超过 96 格的刚体单独保留。其他后端继续使用原查询。 | 小场景、超长射线、大船、其他后端。 |
| 投射物 | 服务端按碰撞表面 ID 查刚体，换表面和移除时撤销旧映射。 | 旧碰撞包不得命中新表面，核对箭、三叉戟、雪球。 |
| 平台 | 线程内复用携带记录，重入隔离，退出时释放实体引用。平台未跨区块时复用原桶并维持遍历顺序。 | 转动甲板、跳跃继承、受挤时整步拒绝、回调重入和大量乘员。 |

插电后由 Gemini 先编译核心及创造附属，再执行第十九节的对照。此处没有性能实测数据。第十八节的寻路方案继续暂停。


## 二十一、服务端 P0 第二轮（仅源码，未编译、未实测）

| 范围 | 改动 | 插电后验收 |
|---|---|---|
| Followers | EntityRegions 按 32 格 XZ 分区采样刚体、跨门另一半和软体附近的实体，跨区去重。单轴超过 512 格的区域独立查询。 | 固定两端载具附近人数，逐渐增大间距和中间空白区域内的 NPC 数。记录候选数量、MSPT 和临时分配，检查跨区实体只进入一次。 |
| BodyEvents | 撞击与平台携带分别共享阶段内的局部实体候选，撞击回调后重新取样，携带后失效邻区。 | 多车交错、同刻推挤和回调拆车，检查重复受击与漏带。 |
| ImpactIndex | 至少 32 个盒子时，按原序每 8 盒建立局部包围范围，形状重测后重建。 | 与全扫对照站立豁免、夹伤、命中点及等距选择，覆盖长条盒和旋转结构。 |
| BodySync | reactiveOptimization 开启且有玩家时，按拓扑版本缓存 Piece 顺序。方块、事件、弯曲、损伤写入脏位集合，舱内水量独立保留四刻节奏。关闭时全量检查。 | 开关对照，连续改方块、同刻增删、仅改水量或损伤、拆分、睡醒、首包分批、离开重进。确认客户端最终状态一致。 |
| CrossingIndex | 跨维门按扫掠线段覆盖的 XZ 分区查找，沿原顺序精确求交。移动门、超大门、长距离扫掠保留保守回退。 | 负坐标、门同时移动、高速穿越、多门同刻命中、重连和关闭。核对最先命中的门及出口维度。 |

本轮不涉及 NPC 寻路策略。未获得新的性能数据。

## 二十二、服务端 P1 第二轮（仅源码，未编译、未实测）

延续第二十一节的物理与传送门优化。第二节旧 P1 的四项已有实现。移动节点树和寻路策略保持原样。

| 范围 | 实现 | 待验收 |
|---|---|---|
| 远距离姿态补发 | 响应式同步按玩家记录延期槽位，与活跃列表去重。刚体增删、顺序变化、玩家移动或视距改变时重查视野。 | 两名玩家分别在 48、96 格分频边界两侧，刚体停在非发送刻后入睡，检查最终姿态、拆分与移出视野。 |
| 物理方块视野 | 按刚体缓存方块片范围，稀疏视野只枚举相关片段。移除时从玩家已知片段反查归属，取消待发分页。 | 多人反向移动、分页中离开再进入、同刻拆分与迁移，开关对照。 |
| 乘员与射线 | 同次更新复用附近刚体列表，软体命中后提前结束查找。至少 32 盒的形状按组粗筛，零件与方块壳独立失效。 | 五点脚底支撑、旋转平台、折叠过门、异形件、同刻换形，对比命中编号与压力。 |
| 同维门 | 至少 8 扇门时复用空间索引按顺序精确求交，移动门保留完整判定。 | 多门等距、连续传送、移动门扫过静止生物、重连与删除。 |

## 二十三、服务端 P2 第二轮（仅源码，未编译、未实测）

本轮沿用第二十一至二十二节的范围，不改寻路、网络格式或物理参数。

| 范围 | 实现 | 待验收 |
|---|---|---|
| 刚体过门 | Halves 同维选门复用空间索引，按半径和速度保守外扩。门表被回调替换时保留原快照与顺序。 | 7/8 扇门切换、偏心高速旋转、移动门、双门重叠和半穿时断开。 |
| 爆炸 | 推力与零件伤害均使用附近刚体候选，索引覆盖质心偏移及半径补偿，沿用精确距离与遮挡检测。 | 固定爆心附近物体，增加远处刚体数。核对边界、偏心、遮挡与折叠物体的受力点和破坏结果。 |
| 方块片首包 | 每次发送从等待队列单次选出最多四个最近片段，保留等距入队顺序、每次四页及原字节预算。 | 进服、传送、同体多片、分页中途离开、重进与取消，检查最终状态及发送顺序。 |
| 临时分配 | 实体查询分区先合并坐标，采样时创建包围盒。刚体候选已按原顺序排列时跳过排序，复用撞击点速度与推挤射线向量。 | 多实体跨区、移动后重新采样、超大件混排、落地与推挤，对照分配量及候选顺序。 |

## 二十四、局部爆炸与裂纹（仅源码，未编译、未实测）

脚本在服务端线程调用。普通 TNT 沿用原版爆炸，已有弹坑边缘裂纹保留。压力波为显式选用的 CPU 求解，最大半径 15 格。没有开启建筑物理化。

```java
Explosions.at(level, center).sphere(6).power(3)
    .pressureWave(8).breaksBlocks(true)
    .waveCracksOnly()
    .detonate();
```

- 开启 PhysicsRule.DAMAGE 才会保留裂纹。waveCracksOnly 只限制方块破坏，实体伤害、击退与刚体冲量独立。移除此调用可按累计损伤开孔。breaksBlocks(false) 完全关闭方块损伤。
- waveMaterial(state -> ...) 可以按方块状态返回 BlastMaterial(传递系数, 吸收系数, 强度倍率)，前两项范围 0 到 1，倍率大于 0。返回 null 沿用默认值。每次爆炸按状态缓存，回调只做纯查询。
- 先用世界坐标提交潜在受损格给 Detonate，旋转船板按局部格去重。保留的格才可损伤和开孔。压力迭代内按峰值计一次，开孔在下一子步生效。世界方块实际移除沿用分帧队列，损伤与船板处理在当刻完成。实体和刚体仍按各自受力规则结算。
- 普通爆炸对物理方块的非致命损伤也能累计至断裂。默认 TNT 对世界方块的破坏列表仍由原版决定。

待 Gemini 验收同墙连续弱爆、只裂不拆、禁用方块破坏、保护事件移除、破墙前后背面压力、旋转船板多采样、偏心冲量与关节受力、分帧期间换块。对照空旷与封闭空间下的服务端单刻耗时及分配量。

## 二十五、跨门压力波和实验 GPU 求解（仅源码，未编译、未实测）

```java
Explosions.at(level, center).sphere(10).power(4)
    .pressureWave(8).wavePortals(true).waveGpu().detonate();
```

- 只作用于显式调用 pressureWave 的脚本。wavePortals 默认开启，遵守总传送门开关。原版 TNT 不自动切换。waveGpu 默认关闭，另需服务端 performance.gpu 开启。
- 按相邻体素中心的连线与门洞真实轮廓求交，截断穿门的局部传播。每扇门选最强入射样本，通过 Way 映射出口点，按剩余半径与衰减压力在出口前方重新求解。每次最多一跳、四个已加载出口。出口扩大会摊薄压力，缩小不放大能量。未加载区域不强载。
- 出口在目标维度重新触发 Detonate 过滤，原点优先，再按出口强度处理。每个实体、世界格、船体局部格和受力刚体分别去重。跨在同维门两侧的刚体通过 Fold 还原采样点、冲量和作用点。出口是近似的半空间脉冲，亚格门洞可能漏采样，尚未模拟双向连续耦合。
- 使用 15 次迭代的大范围静态波才尝试 GPU。同批最多四场，每场一个 256 线程工作组，处理 4991 个可达体素。单人用 OpenGL 4.3，独服尝试系统 OpenCL GPU。跨门、附近有刚体、小波、队列忙或无后端直接走 CPU。GPU 仅解数值场，服务端负责保护、伤害与写块。
- GPU 请求会延后结算。刻末提交，最多等待三个后续刻，超时走 CPU，迟到结果丢弃。设备错误或破坏阈值临界也回退。要求同刻回调时不要用 waveGpu。/lordera gpu 可看已提交批次、采用结果数和回退数。

待 Gemini 对照同维与跨维旋转门、异尺寸门、门后实墙、出口保护、同体跨门、双门回环、区块卸载。另做 GPU 开关对照、四场同时触发、超时及停服重启、OpenCL 流场寻路回归。比较压力峰值、破坏格集合、重复受击、主线程耗时和结算延迟。

## 二十六、脚本实例化渲染（仅源码，未编译、未实测）

客户端脚本在 init 中创建，在 renderStage 的 ENTITIES 阶段绘制。下面示例使用核心默认材质，draw 的第二个参数由脚本提供原版绘制逻辑。

```java
private ClientInstances.Batch copies;
private ClientInstances.Handle part;

@Override public void init() {
    copies = ClientInstances.create(Mesh.sphere(0.35, 16))
            .floatsPerInstance(8).build(this);
    part = copies.add(0.5, 70, 0.5, 0xF000F0).color(0xffddbb66);
    part.data(0, 1, 2, 3, 4);
}

@Override public void renderStage(WorldDraw.Stage stage, WorldDraw draw) {
    if (stage == WorldDraw.Stage.ENTITIES)
        copies.draw(draw, () -> drawFallback(draw));
}
```

- build(this) 由脚本托管。附属用 build() 后自行 close。remove 交换尾行，其他句柄仍有效。只在创建时自动采光，需要跟随光照变化时更新 light。远距离实例宜按区域分批，位置相对首实例存储。
- create 也接受已注册的独立模型资源 ID。首版支持静态、无染色索引的标准四边形与脚本三角网格。材质采用不透明或裁剪模式。Iris 光影、特殊渲染模式、不支持的模型或着色器出错时执行回退回调。资源重载后重新烘焙。
- shader("example:motion") 读取 assets/example/shaders/instanced/motion.vsh 与 .fsh。顶点输入 Position、UV0、Color、Normal，四列 iCol0 到 iCol3 为局部矩阵，iPositionLight.xyz 为相对批次原点的位置，w 为方块光加天空光乘 16，iTint 为 RGBA。aData0 到 aData3 由 floatsPerInstance 按四个 float 一组申请。输出 result。
- ViewProjection 和 Origin 分别是相机相对矩阵与批次原点相对镜头的位置。默认 uTime 为 4096 秒取模的实时时钟，可传自定义秒数。Atlas 和 Lightmap 为主纹理及光照图。animationTexture 绑定 Animation 采样器，VAT 需自行按 gl_VertexID 和帧号采样，模型四边形展开顺序为 012、023。该通道不生成动画资源。
- 创造附属 KineticRenderer 将四类固定传动件分批。动效由附属 kinetic.vsh 计算。船体挂件维持原绘制。未移除原有的 100ms 发现扫描与每帧拆除检查。
- 待验收同类五千件、混合四类、各轴向反转和长时间相位、改变单行、删中间行、资源重载、退服、Iris 开关、Sodium、显存占用及实际每帧上传量。没有性能实测。


## 二十七、脚本查询、缓存和增量同步（仅源码，未编译、未实测）

- `WorldWatch.onChange(level, bounds, callback)` 监听方块写入，按方块中心匹配，刻末合并同一位置。脚本用 `own(...)` 管理。初次发现及重载后用 `findInSections` 补扫，谓词须无副作用。区块加载、容器内容变化不会伪装成方块写入。
- `WorldCache.section(level, sectionPos)` 和 `snapshot(level, bounds)` 返回只读凭据。按需校验区块、区段对象身份和写入版本，标签更新、世界卸载也失效。大区域校验成本随覆盖区段数增长。缺失区块按缺失处理，加载后重新计算。
- `var cache = own(WorldCache.watch(level, box, () -> readStructure(level, box)));` 调用 `cache.get()` 才重算。读取函数只读，切换维度后重建缓存。光照、库存、时间等额外依赖由调用方触发 `invalidate()`。不缓存底层 NPC 临时数组和爆炸工作区。
- `SpatialQuery<T>` 每个坐标空间一份。脚本注册和移除点位，卸载时自行清退。范围回调禁止修改索引。最近 K 查询复用调用方的坐标和距离平方数组，实体查询复用列表和世界自己的实体索引。
- `GraphNet<K>` 维护无向连通关系，拆边最坏遍历受影响的整个分量。有方向、传动比等规则由脚本处理。`SparseSolver.solve` 用于对称正定矩阵，`solveGeneral` 为重启 GMRES，脚本负责 CSR 组装、参考节点和收敛失败处理。
- `own(new DeltaSync(level, "example:speed", 1))` 只绑定真实服务端维度。用 `put/remove` 维护行，客户端 `ClientDelta.get("example:speed", pos, 0, 0)` 取值。区块初次发送时补全，离开时清除。表本身不持久化，生产方须移除失效记录。
- 更新第二十六节。创造附属固定转速改走增量同步，移动船体继续按投影位置同步。传动可视化保留原 96 节点搜索限制，缓存转向和传动比，检测到路径周围区段变化才重建。客户端每 100 ms 校验附近 5×5 列，仅重扫变化列，取消逐帧遍历验证，光照每 500 ms 刷新。
- 验收覆盖同刻写后读、负坐标跨区段、区块重载、标签重载、换维、脚本卸载、离合器切换、船体随动、多玩家进出视野、超过 512 行的补发、稀疏矩阵残差和最近 K 与穷举对照。


## 二十八、GLB 节点动画合批和骨骼动画纹理 P0–P1（仅源码）

- 入口为 `WorldDraw.glbInstances(model, copies)` 和已有的场景 `GlbCopies`。同一个 ScriptModel 使用同一动画片段，按 LOD、光照拆组，每组最多 256 份，每个 primitive 和附加通道分别绘制。实体挂件、控制器和动画混合未接入。
- `new WorldDraw.GlbInstance(pos, rotation)` 沿用模型时钟，`new WorldDraw.GlbInstance(pos, rotation, seconds)` 指定片段局部秒数，自动循环，调用者自行推进。单个副本和回退路径也保留指定时间。
- 同步的刚性节点共享一次姿势计算。蒙皮或异步节点使用 RGBA32F 矩阵纹理，沿用 30 Hz 采样，首次用到某帧时由 CPU 算出矩阵并上传，缓存命中时复用。每个 LOD 保留最近 256 个片段帧，最多 512 个合计矩阵，单 skin 仍限 256 骨，全局纹理预算 64 MiB。超预算、半透明、形变及开启光影包时回退逐个绘制。
- Gemini 验收建议用同款节点模型与蒙皮模型分别对比单件和批量，覆盖独立采样时刻、混合刚性附件、跨 256 份边界、LOD 切换、静止绑定姿势、外置贴图、发光、PBR、Iris、重载回收及超过缓存容量的长片段。记录提交实例数、帧时间和显存。GlbGpuCheck 反射签名已同步，未改断言。


## 二十九、实例动画 P2–P4 与前两轮集中验收（交 Gemini）

本节更新第二十八节。当前仅完成源码和静态检查，未编译或实测。不要将旧版基准当成本次结果。

### 客户端脚本示例

```java
// 下列字段随每个角色或对象保存。示例骨名、动作名需要与 GLB 对应。
private GlbPose motion = GlbPose.loop("Walk", 1.0);
private final GlbAnimation.Target neck = new GlbAnimation.Target("neck", "Head");
private final GlbAnimation.Target arm = new GlbAnimation.Target("upper_arm.R", "arm_r");

// 在状态变化时执行一次
void run() { motion = motion.fadeTo("Run", 1.35, false, .18); }
void pause() { motion = motion.speed(0); }
void resume() { motion = motion.speed(1); }

// 每帧从基础姿势派生，避免把同一次瞄准反复叠加到上一帧
void collect(List<WorldDraw.GlbInstance> batch, Vec3 pos, Quaterniond q, double yaw, double pitch) {
    var pose = motion.aim(neck, yaw, pitch, .6)
            .rotate(arm, GlbAnimation.Blend.REST, 1, -75 + pitch, -yaw, 0);
    batch.add(new WorldDraw.GlbInstance(pos, q, pose));
}
// 所有同款对象收集完，调用 draw.glbInstances(model, batch)，记录返回的实例数，再清空 batch。
```

- P2 支持同一模型同批不同片段与速度、一次性动作末帧保持、暂停续播、双轨权重和定时过渡。默认使用客户端单调实时时钟，创建播放对象后应跨帧保存。自备游戏时钟用 `GlbPose.at("Walk", seconds)`。连续打断过渡从上一次目标轨开始，未保存多层混合快照。
- P3 先混合局部位移、缩放和四元数，再按顺序应用 ADD 或 REST 旋转，角度单位为度，最多 256 条。瞄准输入相对身体。按别名选第一个非固定节点，缺失和重名跳过。这里负责姿势，不求 IK，不自动渲染手持物。
- P4 复用模型 LOD 距离和缩放，自动时钟按近 30、中 15、远 10 Hz 采样，不积累降频误差。`motion.lod(false)` 保留近档时间精度，不锁定几何 LOD。显式脚本时钟由脚本控制。节点、混合和骨骼覆盖在 CPU 生成最终矩阵，BAT 缓存命中的帧由 GPU 复用。每帧不同的瞄准角会增加烘焙和上传量。
- 范围是 WorldDraw 世界实例与已有物理场景收集器。普通逐个 glb 调用、玩家与 NPC 的逐实体挂件不会自动跨调用合批。多材质、不同光照、LOD 和附加渲染通道仍会拆批。每批至多 256 份，GLB 矩阵纹理全局上限 64 MiB。

### 建议验收顺序

1. 按工程构建方式编译核心、创造附属与两端脚本。不要修改断言。以下各项串行，优先报告第一条完整错误栈。独立 Java 检查与 test/run.py 脚本分开执行。
2. 模型检查开启 Java 断言。先 GlbSkinCheck、GlbBatchLodCheck、GlbPlaybackCheck、GlbControlCheck、GlbGripCheck，再 GlbGpuCheck。后者位于本工作区 test/model，当前被 .gitignore 忽略，需要本机资源、辅助类及 OpenGL。新增检查覆盖三档混合、别名瞄准、还原、采样降频以及双实例顶点反馈与 CPU 参考值。另用 two_bones.glb 的 Bend 验证蒙皮，不要仅凭羽翼用例认定蒙皮通过。
3. 游戏内对照同场景逐件与批量，数量取 1、2、255、256、257、1024。分别测全同帧、错开进度、不同片段、半混合、每件不同瞄准。先固定光照和距离，后切换 LOD 与光照。检查暂停、一次性末帧、拆卸、换资源包、退出重进、无光影、Sodium、Iris 开启。记录 glbInstances 返回值、实际绘制次数、CPU/GPU 中位和 P99、纹理占用、首帧与热态。回退返回 0 也要确认画面正常。
4. 第二十六节通用实例化。检查 ClientInstances 增删中间行、变换、每实例参数、动画纹理及着色器重载。创造附属用同款和四类混合齿轮对比，观察固定转速时上传、灯光刷新、可见性及船体随动。
5. 第二十七节服务端与网络。WorldWatch 验证同格多写、回调中再写和船内变化。WorldCache 验证同刻写后读、负坐标、换区块对象、标签重载、手动失效与关闭。GraphNet 验证成环、断桥、孤点和无关分量版本。SparseSolver 分别检查正定、非对称、不定、奇异系统和实际残差。SpatialQuery 比对穷举最近 K 与换位删除。DeltaSync 用两名玩家跨区块进出、513 行快照、单行变更、归零移除、切维度和脚本重载。传动网补测相邻空区段接轴、离合器、反转、船上运转和最后一个动力源移除。
6. 回归命令按顺序运行，每条结束再开始下一条。以下老用例不能代替前面的新接口专项。

```powershell
python test/run.py BatchTest.same --view --close
python test/run.py BenchTest --bench --view --close
```

回传每项环境、结果目录、失败堆栈、截图及与相同场景基线的对照数据。没有可用基线的项目单独标注。


## 三十、跨实体 GLB 合批和 GPU 姿势计算（更新第 29 节边界，源码待测）

- 实体主视图复用 EntityBatch 的阶段与中断提交。玩家、NPC 的 GLB 挂件按已解析网格、材质、纹理和光照归组，挂载矩阵和动画逐件独立。每次最多 256 件。不开实体合批、特殊通道、透明、破坏覆盖、凹陷及光影包等不符合条件的绘制沿用已有路径。
- GPU 骨骼姿势计算开关 glbCompute 默认开启，可与 entityBatching 分开对照。OpenGL 4.3 计算着色器对 BAT 缺失行执行局部 TRS 混合、关节旋转、父链合成和逆绑定矩阵运算。支持最多 256 个活动节点。超过限制、关闭开关或无法创建计算程序时使用 CPU 矩阵。关闭计算仍可合批。
- CPU 仍选择动作、采样关键帧、保存切换起点、处理脚本回调。挂点查询、子挂件、灯光和对象记录按需保留 CPU 镜像。GPU 不回读。缓存命中不重新派发。
- 本地 GlbGpuCheck 增加 -Dlordera.checkCompute=true 模式，需 GL 4.3 和包含 assets/gdynworld/shaders/core/glb_pose.comp 的资源 classpath。明确要求命中 GPU 行，检查同批不同根变换、混合、瞄准顶点与 CPU 参考误差。默认模式保留 GL 3.2 回退检查。
- 实机串行对比 entityBatching 关、仅开合批、合批及计算都开。用同款玩家与 NPC、不同模型 ID、相同材质与亮度，分别检查 1/2/256/257 件、动作与转头隔离、手持和子挂点、一次性动作和过渡、跨 LOD、着色器热重载、退出重进。用 /glbdebug 查看合批和 CPU/GPU 姿势来源。记录 CPU/GPU 帧时间、P99、绘制次数、不同姿势数量，避免只测同一帧同一姿势。
