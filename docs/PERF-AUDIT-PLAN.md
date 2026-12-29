# 性能排查与压测场景

[文档索引](INDEX.md) · 测试、性能与排查 · 参考

按负载选取对照组、采样手段和硬件条件，再决定是否调整代码。

相关文档　[自动化测试与性能采样记录](TEST-RESULTS.md)

> **定位**：给 Claude 的**全模组级性能体检与压测清单**。  
> 在决定「哪些模块值得上 C++/Rust、哪些改多核 CPU、哪些丢给 GPU」之前，先按本清单跑一轮**全场景压测 + 火焰图（JFR / 内置 `internal/profile`）**，用真实占比拍板，避免拍脑袋重构不占大头的模块。
>
> **关联文档**：
> - 内置性能剖析器：`docs/PROFILER-DESIGN.md`（及已落地的 `internal/profile/{Sampler,Report,Traffic,Leaks}`）
> - 物理求解核 C++/Rust FFM 单项对照：`docs/NATIVE-SOLVER-BENCH-PLAN.md`
> - 客户端渲染与区块加载优化总表：`docs/RENDER-OPTIMIZATION-ALL-IN-ONE.md`

## 1　先说结论：按 MC 与本项目架构，哪些地方大概率最耗时？（预判排行）

在真正看火焰图之前，按 MC 1.21.1 + GdynWorld 当前代码结构的经验预判，**最容易吃满 CPU / 造成尖峰卡顿的 Top 6** 往往不是已经 SIMD 化的求解器内层循环，而是下面这些：

1. **【服务端大头 #1】区块生成、原版光照与 `.mca` 压缩/反序列化**
   - 跑图、多玩家分散或 NPC 区块加载（`NpcChunkLoader`）时，原版 `NoiseBasedChunkGenerator`（多层 3D Perlin/Simplex 噪声 + DensityFunction 虚方法调用树）、`LevelLightEngine` 光照传播、以及区块 NBT 序列化 + zlib 压缩（发包 & 落盘）会吃掉 50%~80% 的突发算力。
   - GdynWorld 自带的远景生成 `internal/far/{FarGenerator,FarScan}` 在大范围扫描时也会争抢 CPU 和区块读取锁。
2. **【服务端大头 #2】物理窄相碰撞 + 从 MC 世界读方块状态（隐形杀手）**
   - 求解器 `WideKernel` 已经用了 Java Vector API（AVX2）+ `Crew` 多线程，单看求解本身已经很快；
   - 真正容易占大头的是**求解前的准备工作**：`Collide` / `BlockSweep` / `Terrain` / `Solid` 频繁去查 MC 世界的 `BlockState`、`VoxelShape`（海量对象访问、ChunkSection 查表、缓存不命中）以及大型物理船（数百上千方块片）的 `MeshIndex` / `Broad` 宽窄相检测。
3. **【服务端大头 #3】大规模 NPC 寻路、群体推挤与索敌**
   - 几十上百个 NPC 同时动起来时：`NpcNodeEvaluator` + `PathJob` 的 A* 网格搜索、每刻的 `NpcPush` 实体间两两推挤、以及未走 GPU 批处理的视线/索敌扫描（`TargetIndex` / `Fight`）很容易把服务端 tick 拉红。
   - 经济调度 `SupplyDemandBoard` / `Logistics` 在建筑和任务暴增时如果全表扫描也会抬头。
4. **【客户端大头 #1】区块网格重建（Chunk Meshing）与物理体动态网格**
   - 移动、放方块、爆炸、物理船变形（`Bender` / `PieceMesh` / `FormMesh`）时，CPU 逐方块拼顶点、算 AO/光照、剔除遮挡面（`internal/client/fx/terrain/{Regions,Slice,Unseen}`），在高速飞行或连环爆炸时极易造成帧时间尖峰。
5. **【客户端大头 #2】光影 GPU 管线 + CPU 侧体素 GI 打包**
   - GPU 侧：`celestial/light`、`celestial_gi`、阴影贴图（CSM）、体积云、全屏后处理；
   - CPU 侧：往 GPU 上传大量动态体素/光源数据、每帧大量小批次 GLB 蒙皮/模型提交与状态切换。
6. **【双端隐形大头】网络包序列化/压缩 & 高频短命对象造成的 GC 抖动**
   - 几百个物理体 + 几十个 NPC 同时运动时，`PhysicsPayload` / `PosePayload` / `WearPayload` / `HeatPayload` 以及原版区块包的 Netty 编码与 zlib 压缩；
   - 如果热点路径（碰撞、寻路、网格重建、渲染提交）每刻分配大量临时对象，G1GC 的 Young GC 停顿会直接表现为「规律性掉帧/回弹」。

## 2　全系统高频计算清单 × 三维优化路线矩阵

> 说明：
> - **多核 CPU**：把纯计算从主线程拆到工作线程池（配合区块/世界只读快照，如已有 `SectionSnapshots`、`Crew`）。
> - **GPU 加速**：适合数千上万个高度一致的并行计算（Compute Shader / SSBO / Indirect Draw），**切忌每帧把结果同步回读给 CPU**（PCIe 延迟会反杀）。
> - **C++ / Rust（FFM）**：适合**无 MC 对象依赖、纯紧凑数值数组、高算术密度、每帧只需跨语言调用 1 次**的内核；**不适合**每查一个方块就跨一次边界的碎片逻辑。

| 领域 | 具体模块 / 类（GdynWorld & 原版） | 触发频率 | 多核 CPU | GPU 加速 | C++ / Rust (FFM) | 预判优先级与说明 |
| :--- | :--- | :--- | :---: | :---: | :---: | :--- |
| **1. 地形与区块** | 原版地形噪声 `NoiseBasedChunkGenerator` / `DensityFunction` | 跑图/新区块突发 | **强**（C2ME 路线） | 中（Compute 生成高度/噪声图，但挂接原版管线复杂） | **强**（纯数学噪声批量算整块 16×384×16，零 GC） | **高**：跑图卡顿首要元凶 |
| **1. 地形与区块** | 原版光照引擎 `LevelLightEngine` + 船体光照 `SpaceLight`/`PieceLight` | 跑图/大爆炸/船体移动 | **强**（按列/区块并行队列） | 弱（BFS 传播不规则） | **强**（纯 `byte[]` 位运算队列，极度缓存友好） | **高**：爆炸与新区块常见尖峰 |
| **1. 地形与区块** | 远景生成 `FarGenerator` / `FarScan` | 跑图后台持续 | **强**（后台线程池） | 弱 | 中（抽样压缩与合并） | **中**：确保不抢主线程锁 |
| **1. 地形与区块** | `.mca` 读写与网络区块 zlib/LZ4 压缩 | 区块加载/存盘/联机发包 | **强**（异步 I/O 池） | 无 | **强**（`libdeflate` / `zstd` / `lz4` 原生库比 JDK zlib 快 3~5 倍） | **高**：投入最小、收益最稳 |
| **2. 物理引擎** | 接触求解器 `Kernel` / `WideKernel` + `Crew` | 每刻 20Hz × 子步 | 已有（`Crew`） | 仅超大规模粒子/碎块（>5000 体）值得 | **待测**（见 `NATIVE-SOLVER-BENCH-PLAN.md`，因已有 AVX2 `WideKernel`，需实测对比） | **先测再定**：纯内层提速可能不如预期，看端到端占比 |
| **2. 物理引擎** | 宽相/窄相碰撞 `Broad` / `Collide` / `BlockSweep` / `MeshIndex` | 每刻（随刚体数 × 尺寸增长） | **强**（按岛屿/刚体并行） | 中（海量碎块/弹道射线可用 Compute） | **极强**（如果把周围体素位图增量同步到原生层，BVH + 体素碰撞一次批量算完） | **极高**：大概率比求解器本身更吃 CPU |
| **2. 物理引擎** | 软体 `Soft` / 结构应力 `Stress` / 热传导 `Thermal` | 每刻（开启拟真时） | **强**（按刚体/连通分量并行） | 中（超多节点软体 XPBD 适合 GPU） | **强**（稀疏矩阵/弹簧迭代/网格扩散，纯 `float[]` 运算） | **中**：默认关闭，但开启后是重算力大户 |
| **2. 物理引擎** | 空气力学 `Aero` / `AirMap` / `Climate` / `Buoyancy` | 每刻（飞行器/气室多时） | **强**（每艘船独立算气动合力） | 中（若做 3D 烟雾/流场网格则用 GPU） | 中（气室连通 BFS + 表面积分） | **中**：气室洪水填充要防大建筑卡顿 |
| **3. NPC 与 AI** | 异步寻路 `PathJob` / `NpcNodeEvaluator` / `SectionSnapshots` | 大量 NPC 移动/寻路重算 | 已有基础（可扩满并发池） | 无（A* 强分支不适合 GPU） | **强**（若百人以上同时长距离寻路，纯网格 HPA*/JPS 在原生层快 5~10 倍且零分配） | **高**：领主玩法百人军团必遇瓶颈 |
| **3. NPC 与 AI** | 群体推挤 `NpcPush` / 索敌 `TargetIndex` / 视线 `GpuSight` | 每刻 × NPC 数量 | **强**（空间哈希网格并行） | **强**（视线射线批量检测已有 `GpuSight`，可复用给爆炸遮挡） | 中（空间哈希/RVO 避障） | **高**：百人团战容易退化为 $O(N^2)$ |
| **3. NPC 与 AI** | 行为树 / 协程 `internal/co` / 经济调度 `SupplyDemandBoard` | 每刻 / 低频调度 | 中（经济撮合可异步） | 无 | **不建议**（重度耦合 Java 对象与脚本） | **低~中**：靠数据结构与分帧（`@Update`）解决，不靠换语言 |
| **4. 客户端渲染** | 区块网格构建 `Regions` / `Slice` / `Unseen` + 物理体网格 `PieceMesh` | 跑图/建造/爆炸/船体变形 | **强**（多线程网格工池） | **极强**（GPU Compute 视锥/遮挡剔除 + Multi-Draw Indirect） | **强**（贪心合并 Greedy Meshing + 顶点打包，纯字节流零 GC） | **极高**：客户端帧率波动头号来源 |
| **4. 客户端渲染** | Celestial 光影 / 体素 GI / 体积云 / 爆炸烟雾 | 每帧 60~144Hz | 弱（仅体素打包可异步） | **核心主场**（Compute Shader / 半分辨率 / Temporal 复用） | 弱（纯 GPU 瓶颈，换 C++ 救不了显卡） | **高**：看 GPU 通道计时表针对性降本 |
| **4. 客户端渲染** | GLB 骨骼动画与蒙皮（多 NPC/实体） | 每帧 × 可见实体数 | 中（动画骨骼矩阵多线程算） | **强**（GPU 顶点蒙皮 + Instancing 批量绘制） | 弱（收益不如直接上 GPU 蒙皮） | **中~高**：百人同屏时立竿见影 |
| **5. 3D 音频** | 声学射线 `Acoustics` / 颗粒合成 `GrainStream` / `Synth` | 声源移动 / 音频缓冲周期 | **强**（独立音频线程，绝不阻塞主线程） | 无 | 中（若声源极多且做真卷积混响，可用原生 SIMD DSP） | **低~中**：先确保全在独立线程即可 |
| **6. 网络与 GC** | 实体/物理/NPC 同步包编码 & 压缩 | 每刻 20Hz × 在线玩家数 | **强**（Netty IO 线程 + 分区域同步） | 无 | **强**（原生 LZ4/Zstd 替换 zlib） | **中~高**：多人联机百实体必备 |

## 3　切忌踩坑：哪些地方「不要」强行上 C++ 或 GPU？

1. **不要把「高频读取原版 `Level.getBlockState()`」留在 C++ 回调里**：跨一次 FFM 回调 Java 读方块比纯 Java 还慢；必须先在 Java 侧做成紧凑字节/位图快照（增量同步），再整块交给原生层。
2. **不要把「每帧都要回读给服务端物理/AI 用」的逻辑硬塞进 GPU**：`glGetBufferSubData` 会导致 CPU-GPU 管线同步卡死（掉帧 5~15ms）；GPU 算完只适合**留在 GPU 直接渲染**，或做成**异步延迟 1~2 帧回读**（如非关键的视线预筛、爆炸碎片视觉）。
3. **不要重写重度交互 MC API / 外置脚本的业务逻辑**（如任务系统、协程、物品栏、阵营权限）：这些不吃纯算力，换语言只会引入维护噩梦。

## 4　给 Claude 的「整体压测 + 火焰图」执行方案

请 Claude 在内置性能剖析器（`internal/profile`）就绪后，按以下 **6 个标准压测场景** 各抓 30~60 秒火焰图（CPU 耗时 + 内存分配 `alloc` 两张图，客户端额外记录 GPU 通道表与帧时间 P95/P99）：

| 编号 | 压测场景 | 压测规模建议 | 重点盯防的火焰图热点 |
| :---: | :--- | :--- | :--- |
| **S1** | **高速跑图 & 区块生成** | 玩家（或假人）鞘翅/高速飞行 60 秒，穿越未生成新区块，视距 12~16 | 地形噪声、光照引擎、`FarGenerator`、`.mca` IO/zlib、客户端网格重建 |
| **S2** | **物理大混战（刚体 + 方块碰撞）** | 500~1000 个活跃刚体 + 2~4 艘百格级物理船/载具碰撞与爆炸 | `Collide`/`BlockSweep` vs `WideKernel` 各自占比、读世界方块开销、GC 分配 |
| **S3** | **拟真物理全开极限** | 开启 `Stress`（受力折断）+ `Thermal`（冷热燃烧）+ `Aero`/`AirRoom` + 软体，模拟双机相撞与连环爆炸 | `Stress` 求解、`HeatStore`、`AirMap`、`BlockDamage`、`Soft` 各自 ms/tick |
| **S4** | **百人军团 NPC 寻路与团战** | 150~200 个 NPC 跨建筑长距离集结 + 复杂地形交战 + 经济搬运同时运行 | `PathJob`/`NpcNodeEvaluator`、`NpcPush`、索敌/视线、`SupplyDemandBoard`、AI 协程 |
| **S5** | **客户端重载渲染（光影 + 同屏实体）** | 开启 Celestial 光影（含 GI/阴影/体积云）+ 同屏 100 NPC + 多个动态物理载具 | CPU 渲染提交/剔除/网格更新 vs GPU 各 Pass（`light`/`gi`/`shadow`/`tone`）与 1% Low FPS |
| **S6** | **多人联机网络压测** | 专服 + 4~8 个假人客户端在 S2+S4 场景下同步 60 秒 | Netty 编码/zlib 压缩、`PhysicsPayload`/`PosePayload` 带宽与主线程发包耗时 |

### 压测产出与决策门槛（写回报告后由用户拍板）

每次压测输出一份简表，记录每个子系统的 **占总 Tick/帧耗时百分比**、**P99 尖峰 ms**、**内存分配速率（MB/s）**：

- **占比 < 3%**：不折腾，保持纯 Java。
- **占比 3%~15% 且主要是分配/锁/算法问题**：先在 Java 内修数据结构、零分配复用、加多核线程池。
- **占比 > 15% 且是纯数值/体素/网格/压缩密集型**（且 Java SIMD 已吃满）：**正式立项 C++/Rust（FFM）**，优先从收益最稳的「压缩（LZ4/Zstd）→ 物理宽窄相+求解批处理 → 区块噪声/光照/网格构建 → 大规模寻路」中挑火焰图排第一的先做。
- **客户端帧时间主要卡在像素/顶点/大批次绘制**：走 **GPU Compute 剔除 / Indirect Draw / GPU 蒙皮 / 降分辨率渲染**，不碰 C++。
