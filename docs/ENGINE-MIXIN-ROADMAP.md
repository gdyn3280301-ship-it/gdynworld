# 引擎优化与兼容性路线

[文档索引](INDEX.md) · 测试、性能与排查 · 需求对照

按模块查原版挂点和优化开关。旧候选列表同时包含已做与不采纳的项目。

相关文档　[核心封口与验收](CORE-CLOSURE.md)

**本页导航**

- [1　源码改动与待验项目](#sec-1)
- [2　2026-12-25 进度记录](#sec-2)
- [3　世界、物理与存储](#sec-3)
- [4　图形与渲染管线](#sec-4)
- [5　联机协议与战斗操作](#sec-5)
- [6　原实施顺序](#sec-6)
- [7　社区优化模组对照](#sec-7)

本页记录 NeoForge 1.21.1 的引擎优化。噪声、区块 IO、后台重载和地形 MDI 另有实现。

> **原则**：
> - 先配合 `docs/PERF-AUDIT-PLAN.md` 火焰图验证热点再按优先级落地；
> - 所有存在第三方模组兼容风险的项必须提供**服务端/客户端可选项**；
> - 保持原版默认体验与 Sodium / Iris 兼容边界。

<a id="sec-1"></a>

## 1　源码改动与待验项目

- **2 / A2**　`BlockCollisionsMixin` 直接处理原版碰撞形状返回值，复用迭代器当前位置，去掉每格的可变参数转发。传送门仍裁洞。原版查询形状的构造开销仍在。
- **A4 / B10**　`ClientLevelMixin` 缓存本世界本刻的天空群系原色，保留逐帧高斯插值和脚本调色。设置项 `cacheSkySamples` 可关闭。雾色未改。
- **6 / B10**　`Unseen` 扩展到原版箱子、告示牌、旗帜、潜影盒和饰纹陶罐。沿用 `cullHidden`，每客户端刻最多检查 48 个新位置，预算用尽照画。静态合批只有全批被挡才跳过。后续增加了 `OcclusionQueue` 快照路径。验收时检查后台读取范围、结果过期和回退绘制。
- **载具碰撞**　`World` 对地形做独立位置投影，法向接近速度达到 2.5 格/秒即加迭代。`Crash` 根据距离和负载调整取样、裂纹半径、穿透上限和掉落，集中刷新地形。穿刺按接触法线逐层扣能，尚未实现任意方向连续扫掠或残骸全链路降级。
- **串行复验**　编译后分别跑 `CrashTest`、`RideTest`、`TerrainTest --view` 和 `BatchTest.same --view`，使用 `--close`。检查低速贴墙、偏心碰撞、斜坡驻车、标量与 SIMD 一致性、墙角探头、双箱跨区段、传送门和移动船舱。对比开关前后的 B2 / B3 火焰图，现有基线不能当作本轮结果。

<a id="sec-2"></a>

## 2　2026-12-25 进度记录

800 只生物乱走的火焰图里，挡路检查和寻路查「烫不烫」各占约一成，两处已改，改后都降到 2% 左右。

| 项 | 状态 |
|---|---|
| 2 状态表压缩 | 已做，省 54 MB。没做相同形状去重和零分配碰撞，后者只占几个百分点 |
| 3 实体空间索引 | 没按 SoA 重做，只让每个 16 格段记住有没有会挡路的，占比已经很小 |
| 4 分帧存档 | 已做。1500 只猪时原来一次 38 毫秒，现在和平时没有差别 |
| 5 生物随压力降频 | 已做，只降「挑下一件事」，正在做的照常。红石改成整张网一次算完：900 根红石线的场地开关各一次，120 → 18 毫秒，结果逐格和原版一致 |
| 7 实体、名字、告示牌合着画 | 已做。240 多只生物同屏每帧 10.4 → 6.2 毫秒，画面和原版一致。界面和 HUD 没合批，只靠第 8 项 |
| 8 持久映射缓冲 | 已做，文字、界面、实体、粒子都走它。渲染线程省约 9%，每帧总耗时看不出差别 |
| 11 按大小算同步距离 | 物理物体已做；原版实体和压缩没动 |
| 12 延迟补偿 | 活物的即时射线已做，刚体和近战没做 |
| 13 高速不拉回 | 已做。独立无敌帧用伤害标签 `rapid`；自由俯仰以后和小星球行走一起做 |
| 14 声道扩容 | 长声音从最多 8 个提到最多 32 个。界面那半没做 |
| 1 方块只读镜像 | 量过，读方块状态只占几个百分点，没做 |
| 6 遮挡剔除 | 之前已有「墙后的不画」 |
| 9、10 | 按之前定的不做 |

<a id="sec-3"></a>

## 3　世界、物理与存储

### 1　区块无锁只读裸数组镜像（物理碰撞 & 寻路提速 5~10 倍）
- **Mixin 目标**：`LevelChunkSection`、`PalettedContainer`
- **原版痛点**：每次 `getBlockState(pos)` 都要走调色板查表、位解包与 `ThreadingDetector` 锁检查；物理窄相（`Collide` / `BlockSweep`）、弹道射线与百人寻路每刻查询数十万次，成为隐藏大头。
- **改造方案**：在 `setBlockState` 时顺手维护一份紧凑 `byte[]` / `short[]` 只读镜像（编码实心、半砖/楼梯、液体、摩擦/硬度材质分类），供物理、射线与寻路多线程无锁 $O(1)$ 直读，完全绕开 `BlockState` 对象与锁开销。

### 2　方块状态表压缩 & 碰撞零分配热路径（FerriteCore + Lithium 路线）
- **Mixin 目标**：`StateHolder`、`BlockState`、`VoxelShapes`、`Entity#collide`、`BlockCollisions`
- **原版痛点**：海量方块状态各自维护冗余邻接表吃掉数百 MB 内存；实体碰撞每刻高频 `new AABB` / `new Vec3` 制造巨量年轻代 GC 垃圾。
- **改造方案**：
  - 将 `ImmutableTable` 压缩为共享紧凑索引表，并去重相同 `VoxelShape`（内存降 **30%~45%**）；
  - 完整立方体碰撞走零分配快速路径（碰撞 CPU 降 **30%~50%**）。

### 3　扁平化 SOA 实体空间索引
- **Mixin 目标**：`EntitySectionStorage` / `ServerLevel` 实体生命周期
- **原版痛点**：百人团战或大规模爆炸时，`getEntities(AABB)` 反复遍历区块段并分配临时列表。
- **改造方案**：每刻同步一份连续内存的 SOA 数组（`float[] x, y, z, radius` + `int[] id, faction`），供爆炸、索敌、群体推挤、光环与弹道扫掠线性扫描，零分配且缓存极度友好。

### 4　分帧增量自动保存 + NBT 字符串池化
- **Mixin 目标**：`ServerLevel#save`、`ChunkMap#saveAllChunks`、`ChunkSerializer`
- **原版痛点**：自动保存时一口气序列化几百个脏区块，每隔数分钟导致全服卡死 1~2 秒。
- **改造方案**：将自动存盘拆成每刻仅刷 2~4 个脏区块的增量写盘；跳过未脏区块，并对高频 NBT 键名做池化。

### 5　原版生物 AI / 红石 / 兴趣点联动 `ServerLoad`
- **Mixin 目标**：`Brain`、`GoalSelector`、`NearestLivingEntitySensor`、`PoiManager`、`RedStoneWireBlock`
- **改造方案**：
  - 远处/视野外原版生物 AI 接入统一服务端压力接口 `ServerLoad.pressure()` 动态降频休眠；
  - 红石按拓扑顺序单次更新（Alternate Current 路线，提速 10~20 倍）；`PoiManager` 空间分桶缓存。

<a id="sec-4"></a>

## 4　图形与渲染管线

### 6　实体 & 方块实体遮挡剔除（EntityCulling 路线）
- **Mixin 目标**：`EntityRenderDispatcher#shouldRender`、`BlockEntityRenderDispatcher#render`、`ParticleEngine`
- **原版痛点**：隔着山体和厚墙背后的上百个箱子、盔甲架、NPC 依然每帧完整提交绘制。
- **改造方案**：接入 GdynWorld 现有 `Unseen` / 异步光线 / GPU Hi-Z 遮挡查询，大型基地与战舰内部帧率可提升 **30%~100%**。

### 7　HUD / 文字 / 名字牌 / 方块实体批处理（ImmediatelyFast 路线）
- **Mixin 目标**：`GuiGraphics`、`Font`、实体标签与箱子/旗帜渲染提交
- **改造方案**：将同材质文字、血条、名牌、图标、箱子合并进统一批处理缓冲，百人同屏 UI/实体提交耗时降 **50%~70%**。

### 8　持久映射环形缓冲（`GL_MAP_PERSISTENT_BIT`）替代 `BufferUploader`
- **Mixin 目标**：`BufferUploader`、`GlStateManager`
- **原版痛点**：每帧动态顶点反复 `glBufferData` 重分配显存，引发驱动隐式同步停顿（CPU-GPU Stall）及大量冗余 GL 状态切换。
- **改造方案**：改用持久映射环形缓冲 + Fence 同步，补全 `GlStateManager` 状态缓存过滤冗余绑定。

### 9　无序透明（Weighted Blended OIT）与纹理流式降采样（Texture Streaming）
- **Mixin 目标**：`SectionRenderDispatcher`、`MeshData#sortQuads`、`TextureManager`、`GlbTexture`
- **改造方案**：
  - 透明面（水、玻璃、爆炸烟雾）接入 OIT 无序透明，彻底免去 CPU 转视角重排且消除穿帮闪烁（客户端可选项）；
  - 高清材质与大量 GLB 贴图按距离/屏幕占比流式升降 Mipmap，防止爆显存掉帧。

### 10　局部气候与多光源解耦 + 无边框真全屏
- **Mixin 目标**：`ClientLevel`、`LightTexture`、`DimensionSpecialEffects`、`Window`
- **改造方案**：
  - 打破「全维度单一太阳/单一天气」限制，支持同维度区域气候（局部雷暴/沙尘暴）、多恒星/日食与真彩色动态聚光灯/探照灯；
  - 支持 0ms 无边框真全屏（切屏不黑屏）+ 切后台自动低帧节能。

<a id="sec-5"></a>

## 5　联机协议与战斗操作

### 11　按飞行速度/视线锥形优先发区块 + 原生压缩合包（Krypton 路线）
- **Mixin 目标**：`PlayerChunkSender`、`CompressionEncoder/Decoder`、`ServerEntity#sendChanges`、`ChunkMap.TrackedEntity`
- **改造方案**：
  - 玩家高速飞行（如战斗机 100 m/s）时优先发送机头正前方锥形区域区块，彻底告别高速撞虚空墙；
  - 用原生 LZ4 / Zstd / `libdeflate` 替换 JDK 单线程 zlib，并合并同刻实体同步包（发包 CPU & 带宽降 40%~70%）；
  - 按物理体尺寸与速度动态算实体追踪距离（大战舰 300 格可见，小碎石 24 格外不发包）。

### 12　服务端延迟补偿（Lag Compensation / 倒带命中判定）
- **Mixin 目标**：弹道/射击/近战命中入口 + 实体与物理体历史快照
- **改造方案**：服务端维护最近 10 刻（500ms）实体与物理体位姿环形历史；收到玩家开火请求时按其 RTT 延迟倒带碰撞箱做射线判定，联机枪战与高速空战狗斗手感跨进 FPS 级。

### 13　突破原版硬编码限制（自由视角、高速不拉回、独立无敌帧）
- **Mixin 目标**：`Entity#turn`、`Camera#setRotation`、`ServerGamePacketListenerImpl`、`LivingEntity#hurt`、`DeltaTracker`
- **改造方案**：
  - **四元数自由俯仰角**：解除原版 `±90°` 仰俯角锁死，解锁战斗机斤斗/倒飞与未来任意方向重力行走；
  - **解除高速移动拉回**：放行高速载具/弹射/击飞，不再触发原版 `moved too quickly!` 强行回弹；
  - **独立受击无敌帧**：按伤害源/脚本标签解除原版 0.5 秒无敌帧，让加特林、霰弹多弹丸、激光灼烧、爆炸破片正常结算；
  - **高刷全插值 + `timeScale` 挂点**：补全旋转 SLERP / 活塞 / 座椅高频插值（144Hz/240Hz 丝滑），并预留每实体 `timeScale` 支持局部慢动作。

### 14　OpenAL 声道扩容与无阻塞战术 UI
- **Mixin 目标**：`SoundEngine`、`Library`（OpenAL 声道池）、`Screen`、`KeyMapping`
- **改造方案**：
  - 突破原版 OpenAL 仅 8 条流式声道上限，按距离/音量/优先级（爆炸/警报 > 脚步）动态抢占，防止大混战突然静音；
  - 允许指定战术轮盘、指挥面板与全息沙盘保持移动按键透传，开菜单不打断奔跑与驾驶。

<a id="sec-6"></a>

## 6　原实施顺序

| 阶段 | 建议优先项 | 核心目标 |
| :---: | :--- | :--- |
| **Phase 1（稳帧 + 止血）** | #1 区块无锁镜像、#2 状态压缩/碰撞零分配、#4 分帧存盘、#6 实体遮挡剔除、#7 UI/箱子批处理、#14 OpenAL 扩容 | 显著拉高 FPS、1% Low 与百人/物理 TPS 下限 |
| **Phase 2（联机 + 手感质变）** | #5 原版 AI/红石接 `ServerLoad`、#11 锥形发区块+原生压缩+动态追踪距、#12 延迟补偿、#13 自由俯仰/高速不拉回/独立无敌帧 | 彻底解放空战、枪战、高速载具与多人联机体验 |
| **Phase 3（3A 图形进阶）** | #8 持久映射环形缓冲、#9 OIT 无序透明 + 纹理流式、#10 局部气候/多光源 + 无边框全屏、#14 无阻塞战术 UI | 向现代 3A 渲染与交互体验看齐 |

<a id="sec-7"></a>

## 7　社区优化模组对照

> 已剔除咱们已内置（Sodium/EMB MDI、DH 远景、Dynamic FPS、Entity Culling 实体版、Alternate Current 红石、C2ME 线程池、QuietReload、Spark）及重复马甲；以下为尚未落地、实测高性价比的增量项（均建议做成客户端/服务端可选项）：

### A. 服务端与联机响应
1. **Moonrise 精华（间隙收包 + 限追赶）**：
   - 在 tick 空闲间隙提前处理到达的玩家网络包，联机操作延迟直接砍半；
   - 限制卡顿后的暴力 TPS 追赶上限（防卡一下后连续快进回弹）。
2. **Lomka + Redirected（零分配与 NBT 批读，直击 B3 火焰图 380~440ms GC 尖峰）**：
   - ThreadLocal 复用高频临时向量/矩阵/AABB，消除 `Direction.values()` 等枚举数组拷贝；
   - NBT 改批量数组读取替代逐字节流读。
3. **Lithium 补全 + Afterburner + FastSuite（逻辑休眠与缓存）**：
   - **漏斗与闲置方块实体休眠**：空漏斗、未点燃的熔炉、篝火按库存版本号休眠（0 tick 消耗）；
   - **熔炉/工作台上次命中配方缓存**（FastFurnace / FastWorkbench），大幅降低高频制造扫描；
   - **原版生物 AI / `PoiManager`** 全面接入 `ServerLoad` 错峰降频（ServerCore / Immersive Optimization 路线）。
4. **Tpsum + Noisium 补全**：
   - 优化 `getNoiseBiome` 群系查表（B2 火焰图实测占 3.05%）与刷怪热路径；
   - 地形生成绕开 `ProtoChunk#setBlockState` 直接批量写 `LevelChunkSection` 调色板（直击 B3 `Heightmap.primeHeightmaps` 与 `ImposterProtoChunk.getBlockState`）。
5. **Clumps + Get It Together, Drops!（实体洪峰止血）**：
   - 自动合并相邻经验球与同类掉落物，百人团战/大爆炸不再堆积上千散落实体。
6. **Connectivity + Ksyxis + FastQuit + Chunky（进出与联机体验）**：
   - 放宽联机登录超时与自定义包体积上限、防鬼方块（保护大型物理船/资产包同步不断连）；
   - **Ksyxis**：进单人存档跳过原版强制加载出生点 441 区块（秒进世界）；
   - **FastQuit**：保存退出单人世界后台异步落盘（秒回主菜单）；
   - **Chunky**：内置 `/lordera pregen` 异步预生成命令。

### B. 客户端渲染、输入与显存
7. **GPUBooster 精华（直击 B2 火焰图前十）**：
   - **通用 VBO/EBO 显存缓冲池**（消灭 B2 中 `nglBufferData` 1.99% + `nglDeleteBuffers` 1.78%）；
   - **OpenGL 4.5 DSA（Direct State Access）** 跳过冗余缓冲/贴图绑定（老卡自动回退）；
   - **AVX2 SIMD 加速 `Frustum.cubeInFrustum`**（B2 火焰图上榜项）。
8. **Ixeris（高刷鼠标防掉帧）**：
   - 将 GLFW 输入/鼠标轮询移出渲染主线程，Windows 下采用 `GetRawInputBuffer` 批量读，彻底消除高回报率鼠标甩镜头卡顿。
9. **Gnetum（HUD 分帧缓存）**：
   - 将 HUD（快捷栏、血条、小地图、部队栏等）渲染到离屏缓存并分帧刷新（如 HUD 60Hz、世界 240Hz），每帧 1 次 Draw Call 贴图，肉眼无感但显著降低重 UI 帧耗。
10. **EntityCulling 补全 + More Culling + Better Block Entities + BadOptimizations + Model Gap Fix**：
    - `Unseen` 补上 `BlockEntity`（箱子/告示牌/旗帜）遮挡剔除，并移入后台异步射线线程；
    - 树叶内部面/展示框/告示牌背面剔除（More Culling）；箱子/床/牌子尽量转静态网格或合批；
    - 缓存天空/雾色/群系混合与调试文本（BadOptimizations）；修复物品模型边缘缝隙（Model Gap Fix）。
11. **LazyRAM 内存高压兜底**：
    - 在 FerriteCore 数据压缩基础上，增加堆内存吃紧时自动清理可重建缓存（不降视距防爆内存）。

### C. 明确跳过（避坑记录）
- **ThreatenGL**：仅强行把 F3 的 GL 版本号改成 4.6，无实际性能提升，不做。
- **Nvidium**：仅限 N 卡且与光影管线冲突（开天穹光影即失效），不做；坚持通用 MDI + GPU Hi-Z 剔除 + `FarTerrain`。
- **StarLight / ScalableLux**：MC 1.20+ 原版已官方吸收核心光照引擎，1.21.1 收益极小，不重写。
- **GPUBooster 的 RBO 深度优化**：会破坏光影读深度贴图，不做。
