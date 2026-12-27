# 核心封板前薄钩子总清单（Core Hooks Roadmap）

> 第一至五批已接入源码，尚未编译或运行验收。原始需求保留作对照，实际接口、限制及验收顺序见 [五批脚本接口和验收说明](CORE-HOOKS-QUICKSTART.md)。

> **创建日期**：2026-12-26  
> **目标**：对照 NeoForge 1.21.1 全量模组能力面与现有 `api/` 接口，盘点在**核心 Java 正式封板**前还需补齐的薄接口与轻量 Mixin。  
> **原则**：只补通用底层挂点，不在核心写死具体玩法；没人订阅时零开销；所有脚本侧订阅随脚本热重载自动清理。具体内容与表现一律归 `creation-expansion` / `combat-expansion` 或外部脚本包（详见 [`LAYERING-REFACTOR.md`](LAYERING-REFACTOR.md)）。

---

## 一、P0：卡住一大类模组的核心缺口（需薄核心接口 / 轻量 Mixin）

### 1. 伪装方块与斜坡凸包（对标 FramedBlocks）
- **缺口**：
  - `ScriptBlock.setCamo(level, pos, BlockState)`：零开销复用任意原版/模组方块的材质与着色，无需为每种外观单独注册贴图或模型。
  - `ScriptBlock.convex(vertices)`：支持斜坡、楔形、斜面等真实凸包碰撞（静态世界与 `BlockPiece` 载具空间一致），不再用楼梯台阶近似。
- **实现思路**：方块实体存储轻量 `BlockState` 伪装引用，客户端渲染管线直接转调原版 `BlockRenderDispatcher` 模型并保留本体网格/UV；物理与原版碰撞查询走凸多面体/斜坡体缓存。

### 2. 1/16 微缩雕刻方块（对标 Chisels & Bits / LittleTiles）
- **缺口**：
  - 目前 `FinePlace` 已支持 1/16 网格偏移放置，但尚不支持**单个方块内自由挖空/拼装 16×16×16 体素**，并自动完成贪心合批网格、合并碰撞箱与物理质量比计算（纯脚本渲染会严重掉帧）。
- **核心薄接口**：
  - `ChiseledBlock` + `Chisel.setBit(level, pos, x, y, z, BlockState)`（及批量区域读写）。
- **实现思路**：调色板压缩存储 `16³` 体素，区块重编/异步网格线程内做贪心合批（Greedy Meshing），碰撞箱按合并后的简化 AABB 列表缓存，物理质量按实心体素占比自动折算。

### 3. 世界生成与维度脚本钩子（对标 Terralith / Biomes O' Plenty / 暮色森林 / 天境）
- **缺口**：
  - `ScriptDimension` 目前仅支持 `.terrainLike(Level.OVERWORLD)` 照抄已有维度，尚未支持按句柄改维度参数（高度、海平面、天空/光照/天气）、自定义地形生成器与卸载。
  - 脚本无法直接参与区块生成（噪声高度、浮空岛、洞穴、自定义矿脉、自定义树种/地物与群系修饰）。
- **核心薄接口**：
  - 完善 `ScriptDimension`：开放维度参数配置与自定义 `ChunkGenerator` 委托接口。
  - 区块生成阶段回调（Chunk Populate / Decorate 钩子，Mixin `ChunkGenerator` / `NoiseBasedChunkGenerator`），向脚本暴露轻量 `ChunkAccess` 读写封装。
  - 虚拟 `BiomeModifier` 注入桥接，允许脚本包在不手写冗长数据包 JSON 的情况下向群系/群系标签追加矿脉、地物与刷怪规则。

### 4. 原版全阶段 UI 钩子（对标 FancyMenu / CustomMainMenu / 暂停菜单魔改）
- **缺口**：
  - 游戏内自研 `Ui` 库已很完备，但 `ClientUi.replaceScreen` 仅覆盖本模组内部界面，未接入原版 `TitleScreen`（游戏开始前主菜单）、`PauseScreen`（暂停菜单）、`CreateWorldScreen`（创建世界页）、`InventoryScreen`（背包页）、`DeathScreen`（死亡界面）。
  - 当前客户端脚本在进入存档后才运行，导致主菜单期无法接管界面、3D 实时背景与启动音乐。
- **核心薄接口**：
  - 接 NeoForge `ScreenEvent.Opening`：允许脚本用 `Ui` 视图整页替换 `title`、`pause`、`select_world`、`create_world`、`inventory`、`death` 等原版界面。
  - 接 NeoForge `ScreenEvent.Init` / `ScreenEvent.Render`：允许在不整页重写的前提下，向原版界面局部插入按钮、公告栏或自定义着色器/3D 背景，兼容其他模组按钮。
  - **主菜单期全局客户端脚本生命周期**：允许标记为全局的内置/本地客户端脚本在客户端启动完成、进入主菜单前即初始化并运行 `tick` / `render`。

### 5. 机器容器菜单与跨模组管道能力（对标铁箱子 / 背包 / Mekanism / AE2 / Pipez / JEI）
- **缺口**：
  - `Ui` 可画纯自定义界面，但缺少原版 `AbstractContainerMenu` 槽位容器桥接（Shift 快移、热键拖拽、JEI 联动）。
  - `ScriptBlock` 尚未向 NeoForge 暴露标准 Capabilities（`IItemHandler`、`IFluidHandler`、`IEnergyStorage`），其他模组的管道/漏斗无法与脚本机器互通。
- **核心薄接口**：
  - 通用 `ScriptMenu` 容器桥接（服务端槽位声明 + 客户端 `Ui` 槽位锚点渲染）。
  - `ScriptBlock` 声明物品/流体/能量端口后，自动向 NeoForge `RegisterCapabilitiesEvent` 注册对应能力代理。

### 6. 玩家体态缩放、第一人称手部渲染 & 独立自定义生物空位池（对标 Pehkui / ParCool / TaCZ / Alex's Mobs）
- **缺口**：
  - 实体碰撞箱尺寸与眼高写死在原版，无法做变大变小、趴下钻 1 格洞、滑铲等动作。
  - 缺少第一人称左右手渲染接管，枪械持握/换弹动画与法杖施法手势受限。
  - 仅有 `GdynNpc`、`CustomProj`、`RigidBody`，缺少像 `ScriptBlock` 那样的独立 `EntityType` 空位池（带刷怪蛋与原版生物分类）。
- **核心薄接口**：
  - 轻量 Mixin `Entity.getDimensions` / `getEyeHeight`：允许脚本动态缩放实体尺寸与姿态碰撞箱。
  - 接 NeoForge `RenderHandEvent` 给 `ClientScript`：允许脚本接管或叠绘第一人称手部与手持 GLB 模型。
  - `ScriptEntity` 空位池：复用现有空位池机制，逻辑委托 `MobScript`，外观委托 `ClientModels`。

---

## 二、P1：统一薄事件桥（纯 NeoForge 原生事件，无 Mixin）

**已接入，待运行验收**。脚本可用 `listen`、`VanillaEvents.on/once/stream` 订阅 NeoForge 游戏总线的同步事件，支持优先级、已取消事件、客户端与服务端线程隔离、热重载清理及协程等待。内置倒树与创造附属 NPC 展示已采用此接口。见 [使用说明](COROUTINES-QUICKSTART.md) 和 [验收脚本](../examples/physics/tests/runtime/VanillaEventsTest.java)。

以下表格描述可用场景。注册期的模组总线事件（如 RegisterClientExtensionsEvent）、配方注册以及额外的 GUI 注入仍需独立接入，不能通过游戏总线补发。

| 事件分类 | 对应 NeoForge 事件 | 解锁的典型模组效果 |
| :--- | :--- | :--- |
| **物品动态 3D 渲染与 Tooltip** | `RegisterClientExtensionsEvent` (BEWLR)、`RenderTooltipEvent` | 3D 手持动态武器/魔杖、潜影盒/容器悬浮内容预览、自定义属性卡片 |
| **铁砧 / 酿造 / 村民交易 / 附魔** | `AnvilUpdateEvent`、`VillagerTradesEvent`、`BrewingRecipe` 等 | 铁砧合成魔改、自定义村民交易、自定义酿造配方 |
| **聊天与进度/成就** | `ServerChatEvent`、`ClientChatReceivedEvent`、`AdvancementEvent` | 聊天频道/聊天气泡、AI NPC 接管对话、FTB Quests 式任务与原版成就联动 |
| **高频生存与交互事件** | 右键交互取消、钓鱼、骨粉、作物生长、驯服、繁殖、睡觉、桶装液体、`PlayerEvent.Clone` | 农夫乐事类农业、钓鱼模组、宠物驯服、硬核生存魔改（口渴/体温/睡眠规则） |
| **饰品栏 / 额外装备槽** | 配合 P0-4 `InventoryScreen` 注入 + `PlayerScript` 数据 + 已有 `GlbEquipment` | 无需在核心重写大型 Curios 框架，脚本层即可组装完整饰品栏与外观挂点 |

---

## 三、P2：专属底座尾项与启动体验优化

### 1. 动态草木被载具/实体压弯 UBO
- **缺口**：核心需将玩家附近刚体与实体的位置/半径/速度打包为 UBO 传给 `terrain.vsh`，草木与甘蔗即可在着色器内实时朝外侧倒伏弯曲。

### 2. 生物高速擦地 / 撞墙统一事件钩子
- **缺口**：提供生物与地面/墙面高速切向碰撞的统一事件钩子（传出法向/切向速度、接触材质），供脚本层实现涌现式擦伤、摔伤与布娃娃瘫晕（不写死跳车特判）。

### 3. 脚本 `.class` 磁盘字节码缓存（启动体验）
- **已接入，待实测**。ScriptLibrary 完整编译批次使用 ScriptBytecode 磁盘缓存，增量重载保持原路径。冷启动目标 < 0.2 秒仍需分别记录缓存命中耗时和整体脚本启动耗时。

### 4. 物理结构变成建筑（移动建筑 / 船上工坊）
- **缺口**：`BuildingInstance` 增加可选刚体宿主 `@Nullable UUID bodyId` 与局部原点 `BlockPos localOrigin`，静态/物理双向转换保留库存、居民与 `BuildingScript`，完整度校验与工作点坐标走 `BlockPiece` / `body.toWorld(...)`，客户端蓝图框随刚体插值矩阵移动。

### 5. 刚体间有限屈服支持力 `j_max`（可选项：对撞塑性嵌入咬合）
- **缺口**：将现有「刚体 ↔ 静态地形」的有限屈服支持力 $0 \le j_n \le j_{\max}$ 与塑性压溃积分（`Pressure`）以**服务端可选项**形式推广到「刚体 ↔ 刚体」接触行上（$j_{\max} = \min(j_{\max,A}, j_{\max,B})$）；关闭时零开销，开启后高速对撞允许真实嵌入咬合凹陷，且物理化的沙/雪/树叶块与静态地形表现 100% 统一。

---

## 四、封板判定标准

当以上 **P0（6 项）+ P1（统一事件桥）+ P2（3 项）** 全部落地并通过自动化测试后，核心 Java 即可正式封板：
- 主模组核心仅维护：底层渲染/光影底座、自研物理引擎、区块/内存优化、通用脚本运行时与上述薄钩子；
- 后续几乎所有玩法（载具、电路、枪械、法术、殖民地、自定义世界与维度、主菜单与暂停菜单 UI、雕刻与伪装方块、跨模组机器联动）均可在脚本层热重载完成。
