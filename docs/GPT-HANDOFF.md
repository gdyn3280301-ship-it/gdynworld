# 给 GPT 的接力任务单（2026-12-25）

> **背景**：Claude 已触发 5 小时限额，最后一次改动在 `22:53:01`、`22:53:11` 已完整编译通过（工作区现有 ~588 个未提交改动均为 Claude 的最新成果）。本单汇总了全部实测未通过项、性能回退告警、用户实机反馈与下一步优化清单，按 **P0 → P1 → P2 → P3** 顺序接力即可。
>
> **完整数据与设计依据**：
> - 全部测试记录、火焰图前 10 与结果目录：[TEST-RESULTS.md](TEST-RESULTS.md)
> - 天穹光影 8 项修复 + 5080 4K 极致档规格：[CELESTIAL-ULTRA-AND-FIXES.md](CELESTIAL-ULTRA-AND-FIXES.md)
> - 引擎级 Mixin 大改与 68 模组增量精华：[ENGINE-MIXIN-ROADMAP.md](ENGINE-MIXIN-ROADMAP.md)
> - 物理化渲染与 6 条逻辑 LOD：[PHYSICS-RENDER-OPT.md](PHYSICS-RENDER-OPT.md)

---

## 零、开工前必守红线

1. **严禁 `git checkout` / `git reset` 回滚未提交文件**：工作区里的改动都是 Claude 刚做完的新特性。
2. **不要提交 git**，不要动用户的存档和正在开的游戏。
3. **不要为了过测试去放宽断言阈值**（除非确认是测试本身写错并写明理由）。
4. 16 GB 笔记本内存紧张，**一次只跑一条 `python test/run.py ... --close` 命令**，不要用 `--stop --force`。
5. 每修完一项，先跑对应测试（含 `--times 5` 验稳），再做下一项。

---

## 一、P0：立刻要修的 5 个失败测试（含精准线索）

### P0-1. `local/world/IdleTest.stutter` 超时失败（新引入）
- **现象**：`Still waiting (SLEEP) after 400 ticks`（Claude 22:49–22:50 刚写完 `ServerPaceMixin` 和 `IdleTest`，还没来得及跑测就撞限额）。
- **复现命令**：`python test/run.py IdleTest.stutter --close`
- **排查文件**：`internal/mixin/ServerPaceMixin.java`、`run/gdynworld/packs/local/tests/world/IdleTest.java`

### P0-2. `local/npc/VanillaLoadTest.autosave` 必现失败（0/5 过）
- **现象**：`block in the file = false, expected true`（5 次全不过；日志显示 `All chunks are saved`，但测试从落盘文件读回目标方块仍为 `false`）。
- **复现命令**：`python test/run.py VanillaLoadTest.autosave --times 5 --close`
- **排查文件**：`internal/mixin/ChunkSaveMixin.java`、`internal/mixin/EntitySaveMixin.java`、`internal/save/SaveSpread.java`、`run/gdynworld/packs/local/tests/npc/VanillaLoadTest.java`（重点查分帧保存是否未及时 flush 到 `.mca` 或跳过了目标脏区块）。

### P0-3. `local/bench/ChunkTest.flight` 压测 600s 超时卡死
- **现象**：启动后立刻报 `Can't keep up! Running 4904ms behind`，跑满 600 秒未完成且超时停服时未及时退出。
- **复现命令**：`python test/run.py ChunkTest.flight --bench --close`
- **排查文件**：`internal/chunk/ChunkSteps.java`、`ChunkFocus.java`、`ChunkMapMixin.java`、`run/gdynworld/packs/local/tests/bench/ChunkTest.java`。

### P0-4. `creation-ui/creationui/CreationUiTest.files` Windows 首次建 `rev_0` 失败（4/5 过）
- **现象**：首次同步创建 `.op_sync_history/rev_0` 时 `OpSyncNetwork` 抛出：
  `java.nio.file.AccessDeniedException: ...\.op_sync_history\.snapshot-... -> ...\.op_sync_history\rev_0`（`Files.move`）。
- **复现命令**：`python test/run.py CreationUiTest.files --view --addon --packs creation-expansion/test/packs --times 5 --close`
- **建议修复**：对 Windows 目录重命名 `Files.move` 增加短重试（5~10 次 × 30ms）及拷贝+删除回退。

### P0-5. `local/render/BatchTest.same` 像素差略超阈值
- **现象**：`fewer draws = 45 < 116` 已通过，但 `pixels that differ = 0.01154`（要求 `< 0.01032`）。
- **复现命令**：`python test/run.py BatchTest.same --view --close`
- **排查文件**：`internal/mixin/client/BufferSourceMixin.java`、`VertexBufferMixin.java`（检查批处理渲染状态/混合或透明排序差异）。

> **附带 2 个已知偶发项（顺手看一眼）**：
> - `MultiTest.builds`：偶发 `placed another = 66, expected = 67`（或 GC 尖峰下 `65/66`）；
> - `HeatTest.smothers`：10 次过 9 次，第 3 次 `flashed over = 1`（要 `> 1`）。

---

## 二、P1：性能回退核查 & 火焰图最高收益靶点

### P1-1. 【优先核查】E4 跑分相比 2 小时前 B1 出现明显回退
- **实测对比（`BenchTest --bench --view --close`）**：
  - `BenchTest.scene`：每帧中位 **`1.59 → 3.08 ms`（+91%）**、渲染线程 **`1.36 → 2.62 ms`（+91%）**、显卡世界 **`0.74 → 1.29 ms`（+43%）**、每刻中位 **`1.83 → 4.05 ms`（+117%）**；
  - `BenchTest.bodies`：每刻中位 **`1.68 → 2.67 ms`（+66%）**，显卡世界通道较 `base` 仍 `+75%`（`0.32 → 0.55 ms`）；
  - `BenchTest.celestial`：开光影每帧 **`10.52 → 23.82 ms`**。
- **动作**：在机器空闲不发烫时跑 `python test/run.py BenchTest --bench --profile --view --close`，确认是 Claude 21:24–22:53 新增的 `AmbientScene`/`AmbientSounds`/`BufferSourceMixin`/连接材质引入的常驻开销，还是笔记本过热降频；若是真实回退，立刻压回 B1 水平（`scene` ≤ 1.6ms/帧、≤ 1.9ms/刻）。

### P1-2. 火焰图已实证的 3 个高收益靶点
1. **客户端渲染**：每帧 `glGetUniformLocation` 竟占渲染线程 **1.9%～2.5%**（缓存 uniform location）；`nglBufferData` + `nglDeleteBuffers` 占 **3.8%**（改缓冲池）；核查天穹首开 `glLinkProgram` 4118ms 尖峰是否已被 `ProgramLinkMixin` 压下来。
2. **服务端物理线程等待**：`Crew.help` + `Thread.yield0` 在 `bodies` 占 **29.2%**、在 `SoakTest` 最高占 **48.4%**，优化任务粒度/减少每步同步栅栏。
3. **碰撞零分配（直击 B3 第 3 名）**：`BlockCollisions.computeNext`（4.4%）+ `Movement.advance`（3.7%）+ `Solid.<init>`（3.6%~5.6%）+ 384~444ms GC 尖峰。

---

## 三、P2：用户实机视觉与音效需求（高体验价值）

1. **天穹光影 8 项瑕疵修复 + 新增 `3 极致（Ultra）` 档位（面向 5080 4K OLED）**
   - 完整规格见 **[CELESTIAL-ULTRA-AND-FIXES.md](CELESTIAL-ULTRA-AND-FIXES.md)**：
     - 8 项修复：走近才出光/阴影（Pop-in）、局部光抖动（Texel Snapping）、水方块近远硬切换、水反噪点、水面太蓝假塑料（改 Beer-Lambert 深浅吸收 + 高清菲涅尔镜面反射，对标 IterationRP）、近远交界突然变浅色、选择框变透明、方块间偶发白缝；
     - 4 项氛围/选项：水下阳光光柱 & 海底焦散与水下氛围、草木按实时 `Aero` 风向摆动、飘落树叶粒子（复用现有 `leaves` 预设）、动态模糊独立开关；
     - **`3 极致（Ultra）` 档位**：核心补齐 **Rethinking Voxels 风格亚体素（Sub-Voxel）方块光真阴影**（活版门围住海晶灯只从孔洞漏光投影）+ 100% 原生分辨率 + 4096 长距 PCSS 阴影 + 多弹射彩色 GI。
2. **核验 `Acoustics.java` 出水发闷修复**
   - Claude 在 `22:07` 已改过 `Acoustics.java`，请核对是否已彻底解决：出水瞬间声源在脚下水格被误判跨介质扣 `1.6F` 导致发闷、`wet` 翻转当刻立即刷滤波、以及强化「水下深闷 ↔ 出水清亮通透」的强烈听觉反差。

---

## 四、P3：测试工具修补 & 剩余引擎优化路线

### 1. 测试工具 3 个小修补（`test/run.py` 与 `--view` 测试夹具）
1. **`test/run.py` 600 秒硬超时**：全量服务端已 399 条（需 ~670s），建议按条数动态放大超时或默认 1200s；
2. **Windows `WinError 32` 重试**：`alone(pick.lock)` 的 `path.unlink`（L91）和 `clear()` 删 `debug.log` 在多 Agent 并发下偶发 `PermissionError`，加短重试循环；
3. **5 处 `--view` 首帧纯天空坏图**：`LightTest.torch`、`DropTest.land`、`CrashTest.ground[0]`、`PortalTest.fallThrough`、`DecorTest.aboard` 刚切新场地拍的第 1 张图都是纯天空（后续帧全正常），需在拍第一张图前等客户端区块网格真正就绪。

### 2. 剩余引擎优化（按 [ENGINE-MIXIN-ROADMAP.md](ENGINE-MIXIN-ROADMAP.md) & [PHYSICS-RENDER-OPT.md](PHYSICS-RENDER-OPT.md) 推进）
- **FerriteCore 路线**：`StateHolder` / `BlockState` 邻接表与 `BakedQuad` / `VoxelShape` 去重（省 30%~45% 内存与 GC）；
- **EntityCulling 补全**：`Unseen` 补 `BlockEntity`（箱子/告示牌）遮挡剔除并移后台异步线程；
- **物理化渲染瘦身**：`PieceMesh` 光照插值搬进 GPU 并释放 Java 侧 `byte[]` 副本、休眠物理片自动并入 `StillMeshes` 合批；
- **GPUBooster / Ixeris / Gnetum / Krypton / Ksyxis / FastQuit**：按火焰图收益逐项推进。
