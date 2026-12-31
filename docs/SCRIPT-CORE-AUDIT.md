# 脚本系统核心逐字精读与架构体检报告（`api/script` + `internal/script`）

> **审计目标**：规范统一、零冗余、热路径高性能、支持**跨脚本计算结果复用**。  
> **协作约束**：本报告为只读源码审计与重构蓝图，核心 Java 修改交由 GPT / Claude 落地。

---

## S1 · 脚本引擎心脏与调度（已完成逐字精读）

**精读范围（11 文件，~4,400 行）**：`ScriptInvoker`、`ScriptLifecycle`、`ScriptHost`、`UpdateScheduler`、`UpdateWheel`、`TimeWheel`、`Hooks`、`AttachmentReload`、`PassiveSkills`、`CallbackProfiler`、`ScriptType`（前半）、`ScriptRuntime`（2,428 行全读）。

### 总体评价（亮点先肯定）
- **去反射已到位**：`ScriptInvoker` 已用 `MethodHandle.invokeExact` 编译 `@Update` 与 `@Before/@After/@Around`；
- **调度骨架先进**：`UpdateWheel` 用稀疏相位桶避免长周期数组分配，`PassiveSkills` 用自带下标的最小堆实现 O(log N) 调度/取消与零每刻扫描，`AttachmentReload` 按挂载 ID 就地差分更新，不影响未改动脚本的计时器与状态。

---

### 一、P0 · 泄漏、状态残留与复杂度暗坑（建议立刻修）

| # | 位置 | 现象与根因 | 建议修复 |
| :---: | :--- | :--- | :--- |
| **S1-1** | `ScriptRuntime.java:1458` (`OVERRIDES_MATCHES`) | **热重载类加载器泄漏**：`Map<Class<?>, Boolean> OVERRIDES_MATCHES = new ConcurrentHashMap<>()` 强引用动态脚本 `Class<?>`，且在 `reload()` 和 `onServerStopped()` 中**从未清理**，每次热重载都会把上一代 `ScriptClassLoader` 永久钉死在堆里。 | 把 `matches` 重写检测并入 `ScriptType` 的位标记（删除该 Map），或至少在 `reload()` / `onServerStopped()` 中 `clear()`。 |
| **S1-2** | `ScriptRuntime.java:536` (`SKILL_OWNERS`) & `:2400` (`onServerStopped`) | **跨存档残留**：`SKILL_OWNERS` 是强引用静态 `HashMap<String, Set<UUID>>`，在 `onServerStopped()` 里**漏清了**，换存档后旧存档的 NPC/建筑 UUID 仍留在表里。 | 在 `onServerStopped()` 补 `SKILL_OWNERS.clear()`（以及 `BUILT_FROM.clear()`）。 |
| **S1-3** | `ScriptType.java:60` (`anyThreat`) | **重载后永不回落**：`anyThreat` 仅在发现 `onThreat` 时置 `true`，热重载移除所有带 `onThreat` 的脚本后不会重算，导致预告系统永久走扫描通知。 | 在 `ScriptRuntime.reloadScripts()` 完成 `types` 替换后按新 `types` 重算 `anyThreat`（同理顺手缓存 `hasAnyChunkScript`、`hasEagerChunkScripts`、`hasDefaults` 布尔值，消灭热路径反复扫 `types.values()`）。 |
| **S1-4** | `TimeWheel.java:42` (`Item.cancel`) | **O(N) 取消退化**：`slot.remove(this)` 是 `ArrayList.remove(Object)`，万人 NPC 协程/冷却取消集中落在同一时间槽时退化为 O(N²)。 | 像 `PassiveSkills` 一样维护槽内下标做 O(1) swap-remove，或仅置 `action = null` 并在 `advance()` 时惰性跳过。 |

---

### 二、P1 · 高频热路径性能浪费

| # | 位置 | 现象与根因 | 建议修复 |
| :---: | :--- | :--- | :--- |
| **S1-5** | `UpdateScheduler.java:80, 119-148` | ① 每刻无条件 `new LinkedHashMap<>()`（`grouped`），哪怕没有任何 `region > 0` 的 `@Update`；<br>② 每刻遍历全服几百个 `types.values()` 查找 `DATA_ONLY / DATA_OR_ENTITY`；<br>③ 同一刻多个住户脚本到期时，内层反复扫所有 `BuildingManager.get(level).all()` 与 `b.residents()` 并重复解 NBT `Scripts.List`。 | ① `grouped` 懒初始化（真正有 `region > 0` 任务才分配）；<br>② 重载时预筛 `List<ScriptType> residentUpdateTypes`；<br>③ 按「建筑 → 住户」外层扫一次，内层匹配该刻到期的住户脚本。 |
| **S1-6** | `ScriptHost.java:155-160` (`index`) | 每次建宿主/重载都连续跑 **21 次 `.stream()`**（`updates` + `hasParams` + 19 个 `HOOKS` 槽），产生大量短期 Stream 分配。 | 改为单次遍历 `attached` 计数并直接填充数组，零 Stream 分配。 |
| **S1-7** | `CallbackProfiler.java:36` (`enter`) | 每次 `@Update` 和 `@Before/@After/@Around` 钩子热路径都调一次 `ThreadLocal.get()`。 | 增加 `private static volatile boolean active;`，未开采样时单次 volatile 读直接返回 `null`。 |
| **S1-8** | `ScriptRuntime.java:70` (`type`) & `:2266` (`anyChunkScript`/`eagerChunkScripts`) | `type(String)` 按脚本 ID 查找时每次线性遍历 `types.values()`；`onChunkLoad` / `wakeChunk` 每次也线性遍历 `types.values()`。 | `reload()` 时同步构建 `typesById` Map（O(1)）并缓存 `anyChunkScript` / `eagerChunkScripts` 布尔值。 |
| **S1-9** | `UpdateScheduler.java:188` (`global`) | 全局 `@Update(NpcData)` 在 `nearPlayers > 0` 时对每行 `new Vec3(...)` 且反复调用 `level.hasNearbyAlivePlayer(...)` 遍历玩家列表。 | 该刻外层先抓一次 `List<ServerPlayer> alivePlayers`（或直接用原始 `double x, y, z` 比较距离平方），零 `Vec3` 分配。 |

---

### 三、P2 · 规范统一与去冗余

1. **两处完全重复的实现可直接合并**：
   - `Hooks.table()`（`Hooks.java:420-455`）与 `Hooks.chainOf()`（`Hooks.java:378-391`）写了完全一致的排序与 `Replace` 去重逻辑，前者直接调 `chainOf(...)` 即可。
   - `ScriptRuntime.rebind(LivingEntity, ScriptHost)`（`ScriptRuntime.java:791`）与 `ScriptRuntime.rebindHost(ScriptHost)`（`:420`）几乎重复，可合并为单一入口。
2. **`ScriptRuntime.java`（2,428 行）上帝类建议按职责拆分为 4 个清晰文件**：
   - `ScriptReload.java`：预编译、增量加载、热重载事务、代际切换；
   - `ScriptHosts.java`：6 类宿主（Rule / Dimension / Entity / Building / Body / Chunk）的建/绑/卸与查询索引；
   - `SkillCasting.java`：技能准入、消耗检查/扣费、提交与冷却；
   - `ScriptRuntime.java`：仅保留极薄的对外门面与事件入口。
3. **两套脚本定义方式（继承 `ScriptBase` 类 vs `ScriptDef.Definition`）并存**：
   - `ScriptType` / `Hooks` / `ScriptRuntime.damage()` 中有多处 `if (definition == null) ... else ...` 分支，后续在 S5 评估 `ScriptDef` 的真实使用面，明确两者的边界规范，避免脚本作者迷惑。

---

### 四、面向「跨脚本计算结果复用」的引擎层挂点观察（衔接 S3）

精读 `ScriptRuntime.onLevelTick` 与 `UpdateScheduler.tick` 后发现：
- 目前引擎只管“按时间轮触发各脚本回调”，**没有同刻共享帧（Per-Tick Context）与共享派生缓存注册表**；
- 建议后续在 S3 结合 `WorldWatch` / `WorldCache` / `SpatialQuery` 设计统一的 **Shared Derived Cache**，并在 `ScriptRuntime.onLevelTick` 末尾（`LevelTickEvent.Post` 结束点）统一做同刻临时缓存帧的自动失效与热重载清理。

---

## S2 · 编译、检查、重写与脚本规范（已完成逐字精读）

**精读范围（9 文件，~3,100 行）**：`ScriptCompiler`、`ScriptCheck`、`ScriptAudit`、`ScriptClassLoader`、`ScriptBytecode`、`ScriptRewriter`、`ScriptLibrary`、`ScriptImports`、`ScriptInherit`。

### 总体评价（亮点先肯定）
- **引擎级基础设施非常成熟**：分代 `ScriptClassLoader`（用 `WeakReference` 避免旧代链式钉死）、`ScriptBytecode`（全库 SHA-256 磁盘缓存 + 原子替换）、`ScriptLibrary.rollBack`（字节码符号级联动回滚防 `NoSuchMethodError`）、`ScriptImports`（带符号链接防护的事务性导入/回滚）、`ScriptCheck`（不加载类的离线诊断 + "did you mean" 提示）。

---

### 一、P0 · 编译隔离与冷编译性能

| # | 位置 | 现象与根因 | 建议修复 |
| :---: | :--- | :--- | :--- |
| **S2-1** | `ScriptCompiler.java:81` & `ScriptLibrary.java:320` | **服务端运行期编译未屏蔽客户端类**：`ScriptCompiler.validate(Side.SERVER, ...)` 传了 `serverOnly = true` 屏蔽 `net/minecraft/client/`，但 `ScriptLibrary.compile()` 调用的 3 参 `ScriptCompiler.compile(...)` 写死了 `serverOnly = false`。单人集成服下服务端脚本误引客户端类能过编译，上独立专用服即崩。 | 将 `ScriptLibrary.server` 透传给 `ScriptCompiler.compile(..., server)`（并在 `ScriptBytecode.compile` 中同步透传）。 |
| **S2-2** | `ScriptCompiler.java:192-211` (`readClass` & `isPackage`) | **ECJ 查包名盲扫 ~70 个 JDK 模块**：`isPackage()` 每次判断 `com`、`com/gaodynasty` 等多级包前缀时都会先走 `find(name)` → `readClass(name + ".class")`，未命中后顺序遍历 `ModuleLayer.boot().modules()` 全部 ~70 个模块做 `getResourceAsStream`。 | 仅当 `resource` 以 `java/`、`javax/`、`jdk/`、`sun/`、`org/w3c/`、`org/xml/`、`org/ietf/` 开头时才扫描 `ModuleLayer.boot()`，非 JDK 包直接返回 `null`。 |

---

### 二、P1 · 热路径分配、Windows 缓存稳健性与规范兜底

| # | 位置 | 现象与根因 | 建议修复 |
| :---: | :--- | :--- | :--- |
| **S2-3** | `ScriptRewriter.java:438-452` (`siteEdit`) | **改写点空链仍分配 `Object[]`**：只要目标方法被打了 `@Before/@After` 锚点，即使运行时该宿主无任何改写方绑定，改写后的代码也会先 `new Object[]{...}` 再进 `Patches.site(...)`。 | 0 参锚点复用静态常量 `EMPTY`；对热路径可生成 `Patches.has(self, slot) ? Patches.site(...) : 原调用`，未绑定时零数组/lambda 分配。 |
| **S2-4** | `ScriptBytecode.java:149` (`store`) | **Windows 原子移动无降级**：`Files.move(tmp, path, REPLACE_EXISTING, ATOMIC_MOVE)` 在 Windows 下遇到索引/杀毒瞬时占用或跨卷会抛异常导致整次缓存白算。 | `catch (AtomicMoveNotSupportedException | AccessDeniedException)` 降级为普通 `REPLACE_EXISTING` 移动。 |
| **S2-5** | `ScriptCheck.java` + 构建流程 | **规范检查器尚未拦截 3 类最高频踩坑**：① `resources/lordera_scripts/` 在 Gradle 构建期不跑编译检查（如 `new AABB(BlockPos, BlockPos)` 逃过 `jar` 进游戏才炸）；② 脚本里手写 `static Map<ServerLevel, ...>` 未用 `PerLevel.map()` 极易维度卸载泄漏；③ 重复类名（如 `local/physics/parts/` 与 `lordera_creation/physics/parts/`）直到进服才报错。 | ① 增加 Gradle `compileScriptsCheck` 预编译门禁；<br>② 在 `ScriptCheck.warn` 里用 ASM 扫描非 `PerLevel` 的 `static Map` 持有 `ServerLevel`/`Level` 给警告；<br>③ 保持「同名类只归属单一包/层」硬规范。 |

---

### 三、P2 · 脚本构造器规范（`ScriptInherit.prototype`）

- `ScriptInherit.java:137-146` 为了探测组件字段的真实运行时类型，在类加载分析阶段会调用无参构造器建一个**原型对象**（`ctor.newInstance()`）。
- **规范要求**：必须在脚本开发规范里明确写出——**脚本和 `ScriptPart` 的无参构造器必须纯初始化字段、严禁有任何游戏世界/注册表/静态集合副作用**（所有副作用一律放在 `onAttach` 中）。

---

## S3 · 响应式感知与「跨脚本计算结果复用」底座（已完成逐字精读）

**精读范围（14 文件，~1,800 行）**：`WorldWatch`、`WorldCache`、`ChunkCensus`、`SpatialQuery`、`SpatialSignal`、`GraphNet`、`PerLevel`、`ActiveSet`、`DirtyFlags`、`BlockPorts`、`BlockSnapshot`、`ChunkArea`、`Footing`、`Distance`、`Lod`。

### 一、现有底座评价与 4 处精准缺陷

- **已有极佳积木**：`ChunkCensus`（按事件维护的跨脚本共享活体索引）、`Lod`（维度级玩家距离缓存）、`WorldCache`（O(sections) 区段版本号失效戳）、`SpatialQuery`（区段分桶 + 最近 K 个查询）、`GraphNet`（增量连通分量）、`BlockPorts`（统一北向端口注册 + 自动四向旋转 + 最近端口查询）。
- **需修正/去冗余的 4 处**：

| # | 位置 | 问题与建议 |
| :---: | :--- | :--- |
| **S3-1** | `SpatialSignal.java:68` (`blocks`) vs `WorldWatch.java:14` (`onChange`) | **重复入口**：两者底层完全一样（都调 `BlockSignals.of(level).on(...)`），且 `WorldWatch` 功能更全（支持客户端与 `ChunkPos`）。建议移除 `SpatialSignal.blocks` 统一走 `WorldWatch.onChange`。 |
| **S3-2** | `Lod.java:29, 49` (`byChunk`) | ① `Map<Long, Lod>` 每次查询装箱 `Long`，应换 `Long2ObjectOpenHashMap<Lod>`；<br>② `refresh()` 未把 `lodHighChunks` / `lodMediumChunks` 编入失效 key，运行期改配置不会立即刷新缓存。 |
| **S3-3** | `ChunkCensus.java:155` (`around`) | 每次范围查询都分配 `ArrayList` 且强依赖 `Vec3`；建议补充零分配访客重载 `visitAround(ServerLevel, double x, double y, double z, double range, Consumer<LivingEntity>)`，让电击、推力、光环、清理脚本全部复用 `ChunkCensus` 而不再直调原版 `getEntitiesOfClass`。 |
| **S3-4** | `BlockPorts.java` 未被附属接入 | 核心已提供 `BlockPorts`（自动四向旋转 + `nearest`），但 `ElectricGrid` / `CopperWireSpoolScript` / `PlacementGhostRenderer` / `KineticElectricHud` 仍在 4 处手写朝向旋转；后续脚本层重构时统一迁移到 `BlockPorts`。 |

---

### 二、核心架构建议：「跨脚本计算结果复用」的 2 个轻量底座

目前 `WorldCache` / `SpatialQuery` / `GraphNet` 均为**脚本私有实例**——脚本 A 扫了一遍区段，脚本 B 浑然不知又扫一遍。只需在核心 `api/script/` 补齐以下 **2 个轻量公共底座**，即可让全项目跨脚本自动复用计算结果：

#### 1. `WorldIndex`：跨脚本共享的区段方块索引（挂接 `WorldCache` 区段版本号）
- **解决场景**：`ElectricRuntime`、`KineticNetwork`、`IndustryRuntime`、`FallingTrees`、`AmbientScene` 等多个脚本都要扫描玩家周围特定方块/标签。
- **核心设计**：
  - 按 `(Level, SectionPos, key)` 懒缓存 `long[]`（打包好的 `BlockPos`），其中 `key` 为标准 `TagKey<Block>` 或核心/公共脚本注册的具名 `BlockMatcher`（如 `"lordera:conductive"`、`"lordera:kinetic"`、`"lordera:heat_sources"`）。
  - 缓存条目记录 `((GroundRows) section).gdynworld$revision()`：只要该 16×16×16 区段未发生方块修改，**任意多个脚本查询同一 key 均为 O(1) 缓存命中，零扫描、零 `BlockPos` 分配**。
  - **多键单趟合扫**：当某区段已有多个已注册 key 失效且 `section.maybeHas(...)` 命中多个 key 时，一次遍历 4096 格同时填满该区段所有命中 key 的索引桶，把 `K × 4096` 压成 `1 × 4096`。
  - 服务端和客户端共用同一套实现（客户端 `KineticRenderer`、`AmbientScene`、`PlacementGhostRenderer` 同样受益）。

#### 2. `SharedFrame` / `SharedCache`：同刻上下文与具名派生结果总线
- **场景 A · 同刻实体环境帧（`EntityEnv`）**：同一刻里温度、窒息、酸雨、照明、战斗、移动多个脚本都在反复查同一实体的「脚下方块、头顶是否露天、是否在水中/雨中、生物群系、天空/方块光照」。按 `(Entity, gameTime)` 懒算一次缓存，同刻后续脚本全 O(1) 复用。
- **场景 B · 具名派生缓存（`SharedCache.of(level, key, stamp, supplier)`）**：任何公共脚本（如 `ElectricGrid`、`KineticNetwork`、`Heat`）把算好的只读拓扑/求解结果挂在 `(Level, key)` 下并附带 `WorldCache.Stamp` 或版本号；其它脚本（如电表、锅炉、HUD、AI）直接按 key 读取共享结果，不再各自维护一套重复的 `Map<BlockPos, ...>`，维度卸载和脚本热重载时由引擎统一清理。
- **场景 C · 活体空间查询统一合流**：所有范围实体查询统一走 `ChunkCensus.visitAround(...)`（复用事件驱动的活体分桶），禁止业务脚本在 `@Update` 里直接扫 `level.getEntitiesOfClass(...)`。
- **场景 D · 客户端视野与光照缓存共享**：客户端将 `WorldIndex` 与低频刷新的区块光照采样合并为共享只读视图，供 `KineticRenderer`、`AmbientScene`、电缆渲染等复用，避免核显/弱 CPU 每帧重复查 `LevelRenderer.getLightColor`。

---

## S4 · 双端网络同步与客户端脚本核心（已完成逐字精读）

**精读范围**：`ClientScriptLoader`、`ClientScriptSync`、`ModelSync`、`ViewNet`、`ScriptNet`、`ClientScript`、`ClientInstances`、`ClientEvents`、`WorldDraw`。

### 精准缺陷与优化点

| # | 位置 | 现象与根因 | 建议修复 |
| :---: | :--- | :--- | :--- |
| **S4-1** | `ClientInstances.java:63, 129-142` (`Batch.origin` & `Handle.close`) | **坐标原点未重置导致远距离浮点抖动（P0）**：`add()` 仅在 `i == 0` 时设定 `origin`，若实例全部通过 `Handle.close()` 逐个删除（未调 `clear()`），`origin` 仍停留在旧坐标。玩家移动数万格后复用同一 `Batch`，相对坐标 `(float)(x - origin.x)` 精度塌陷。 | 在 `Handle.close()` 末尾加 `if (batch.rows.isEmpty()) batch.origin = null;`。 |
| **S4-2** | `ClientEvents.java:28, 43` | ① `ClientEvents.on(channel, handler)` 返回 `void` 而非 `Subscription`，导致模组客户端类（如 `KineticRenderer`）无法 `own()` 管理退订，只能每 500ms 发一次 `kinetic_ping` 自检存活；<br>② `emit()` 遍历 `ArrayList` 时若回调内注册新监听会触发 `ConcurrentModificationException`。 | ① 返回 `Subscription`（保留 `OWNERS.tag` 自动热重载清理）；<br>② 改用 `ActiveSet` 或快照数组迭代。 |
| **S4-3** | `ScriptNet.java` (1,126 行) | 单文件混合了翻译同步、技能栏状态轮询、技能施放指令、法杖脚本编辑器 4 套网络协议，难以维护与单独测试。 | 按协议拆分为 `LangSyncNet`、`SkillBarNet`、`ScriptEditorNet`。 |
| **S4-4** | `WorldDraw.java:155` (`glb`) | 单次 `glb(...)` 内部每次调 `WorldLight.at(level, at, 1)`，大批量非实例化回落时重复采样方块/天空光。 | 结合 S3 的客户端共享光照采样缓存复用。 |

---

## S5 · 230 个平铺 API 去冗余与规范统一（已完成全量盘点）

对 `api/script/` 根目录 **230 个公开类（20,483 行）** 做了全量体量与跨仓库（121 个正式脚本）引用审计，结论如下：

### 1. 目录平铺爆炸 & 微型文件过多
- **现状**：230 个类全部平铺在 `com.gaodynasty.gdynworld.api.script` 根包下，无领域子包；其中 **51 个文件 ≤ 25 行**（大量 6–20 行的微型接口/异常/薄壳）。
- **最典型的成对冗余（9 对 = 18 个文件）**：
  `ScriptArmor` + `ArmorMaterialScript`(18行)、`ScriptAttribute` + `AttributeScript`(33行)、`ScriptDamage` + `DamageTypeScript`(13行)、`ScriptDimension` + `DimensionScript`(10行)、`ScriptEnchant` + `EnchantScript`(20行)、`ScriptFluid` + `FluidScript`(52行)、`ScriptPotion` + `PotionScript`(25行)、`ScriptSounds` + `SoundScript`(15行)、`ScriptStats` + `StatScript`(25行)——其实只是给 `Script*` 声明器套了一层 10~25 行空壳基类。
- **微型值/容器类过度拆分**：`IntCell`(18)、`LongCell`(18)、`DoubleCell`(18) 完全可以作为 `Cell.OfInt` / `Cell.OfLong` / `Cell.OfDouble` 嵌套在 `Cell.java` 中；`CoCancelled`(9) / `CoFailed`(15) 嵌套在 `Co.java` 中。

### 2. 语义重叠的 API 对（建议收敛规范，明确“唯一推荐写法”）

| 重叠域 | 现状并存 | 建议统一规范 |
|---|---|---|
| **方块变更监听** | `WorldWatch.onChange` vs `SpatialSignal.blocks` | 删 `SpatialSignal.blocks`，统一用 `WorldWatch.onChange`。 |
| **脚本声明方式** | 继承 `ScriptBase` 类 vs `ScriptDef` 构建式 | 明确分工：常规玩法一律写类继承（IDE/热重载友好）；仅批量数据驱动生成时用 `ScriptDef`，避免文档两头摇摆。 |
| **按格网络同步** | 脚本手写 `ScriptEvents` + `int[] packed` vs `DeltaSync`/`ClientDelta` | 规范强制：凡按 `BlockPos` 同步数值（转速/电压/电流/温度/压力）一律走 `DeltaSync`，手写 `ScriptEvents` 仅用于非方块几何/一次性事件。 |
| **实体范围查询** | 原版 `level.getEntitiesOfClass` vs `ChunkCensus.around` vs `SpatialQuery.entities` | 规范强制：活体查询一律走 `ChunkCensus`（补零分配 `visitAround`）；非活体/物理刚体空间查询走 `SpatialQuery`。 |
| **方块端口/极性** | 脚本各自手写 `HORIZONTAL_FACING` 旋转 vs `BlockPorts` | 统一收口到 `BlockPorts`，删除附属内重复手写的四向旋转代码。 |

### 3. 给 GPT / Claude 的脚本核心总施工优先级（汇总 S1–S5）

1. **第一梯队（P0 止血，改动极小收益极大）**：
   - 修 `SparseSolver.solveGeneral` 奇异矩阵主元判定（上一轮验收发现）；
   - 修 `ScriptRuntime.OVERRIDES_MATCHES` 热重载类加载器泄漏 + `SKILL_OWNERS` 停服清理 + `ScriptType.anyThreat` 重算；
   - 修 `TimeWheel.Item.cancel()` O(N) 退化；
   - 修 `ClientInstances.Handle.close()` 最后一个实例删除时重置 `batch.origin = null`；
   - 修 `ScriptCompiler.compile()` 透传 `serverOnly` + `readClass()` 跳过非 JDK 的 boot modules 扫描。
2. **第二梯队（P1 性能与规范底座）**：
   - `UpdateScheduler.tick()` 懒建 `grouped` + 预筛住户更新类型；`ScriptHost.index()` 去 21 次 Stream；`CallbackProfiler` 加 `volatile boolean active` 短路；
   - `ClientEvents.on()` 返回 `Subscription` + 快照迭代；`Lod.byChunk` 换 `Long2ObjectOpenHashMap` + 配置变更失效；
   - 新增 Gradle `compileScriptsCheck` 门禁 + `ScriptCheck.warn` 静态泄漏检查。
3. **第三梯队（架构升级 · 跨脚本计算结果复用）**：
   - 落地 **`WorldIndex`**（跨脚本共享区段方块索引，绑定 `WorldCache` 版本号 + 多键单趟 4096 格合扫，双端共用）；
   - 落地 **`SharedFrame` / `SharedCache`**（同刻实体环境帧 `EntityEnv` + 具名派生缓存总线 + `ChunkCensus.visitAround` 零分配访客）。

## 实施交接（待编译、实机复测）

- S1 和 S2 已改动脚本类型索引、停服清理、时间轮、回调统计、服务端编译隔离、模块查找、缓存替换和离线警告。正式脚本先编译，测试目录单独编译。未绑定补丁的整方法和独立调用语句直接执行，嵌套表达式仍走原改写路径。
- S3 的 `WorldIndex` 只读已加载区段。多个脚本可按同一方块或标签复用结果，自定义匹配器须共享同一份 `Key`。已知多个查询时先调用 `prepare(level, section, keyA, keyB)`，再用 `visit` 读取打包坐标。匹配器须为纯函数，禁止在其中修改世界。创造附属的机器追踪已接入。
- `SharedCache.Key<T>` 使用命名空间和类型。生产者用 `publish` 发布不可变快照，读者用 `get` 读取，缺失时返回 null。派生结果用 `of`，版本号由生产者维护，可附加固定范围的 `WorldCache.Stamp`。缓存可被淘汰，禁止作为存档。仅限所属世界线程，双端隔离，无网络同步。
- `SharedFrame.environment` 返回当前游戏刻首次采样的环境，跨脚部格重采。光照可用 `light(level,pos,maxAge)` 指定最大复用刻数。需要同刻更新时调用 `invalidate(level)`。`ChunkCensus.visitAround` 遍历中不要改变实体索引，移除或传送请延后执行。
- S4 和 S5 的客户端事件支持独立关闭，传动渲染已移除自检事件。方块监听统一用 `WorldWatch.onChange`。重新编译依赖 `ClientEvents.on` 的 Java 附属。未大拆网络协议或迁移公开脚本基类。

建议依次验证同刻取消与重入、热重载和换档、混合脚本与独立服编译、订阅中增删、标签重载、区块重载、相同坐标跨维度、多人重叠机器扫描及远距离批次复用。性能对照应保持相同的脚本集和供电状态。
