# 自动化测试与性能采样记录

[文档索引](INDEX.md) · 测试、性能与排查 · 实测

按场景查历史通过率、硬件和火焰图。保留失败样本，禁止把历史数字当作当前版本的验收结果。

相关文档　[自动化测试与调试](AI-TESTING.md)

原始记录　2026-12-25

**本页导航**

- [0　总览表](#sec-1)
- [1　稳定必现失败项（优先修）](#sec-2)
- [2　偶发 / 条件触发失败项](#sec-3)
- [3　截图人工实看发现（共性坏图 + 细节记录）](#sec-4)
- [4　附：测试工具本身发现的 2 个小问题（供 Claude 顺手修）](#sec-5)
- [5　第二轮：跑分对比与火焰图（B1–B3，独占机器执行，Claude 冷却中无编译干扰）](#sec-6)
- [6　用户实测补充问题（待 Claude 排查）](#sec-7)
- [7　补充测试（C1–C4，填补跑图/联机火焰图与传送门/爆炸视觉）](#sec-8)
- [8　深度视觉与泄漏补充测试（D1–D2 已完成，D3–D4 待构建空闲后补跑）](#sec-9)
- [9　Claude 22:53 新批次专项验收（E1–E4）](#sec-10)

> 执行环境：Windows 11（插电充电中 `PowerOnline = True`），全程 `$env:LORDERA_NO_COMPILE = "1"`，单条串行并带 `--close`，未改动任何 `src/main/java` 代码。

<a id="sec-1"></a>

## 0　总览表

| 编号 | 结果 | 说明 |
|---|---|---|
| A1 | **398/399** | 单次全量跑 340 条后触及 `run.py` 600 秒硬超时（未卡死），拆上下半场跑完（上半场 194/195，下半场 204/204）。仅 `VanillaLoadTest.autosave` 没过（复测 **0/5 过**，稳定必现） |
| A2 | **7/9** | `MultiTest.drives` 复测 **4/5 过**（偶发）；`MultiTest.session` 复测 **0/5 过**（稳定必现） |
| A3 | **16/16** | 全部通过；实看截图均无未翻译键、无字叠、无按钮出界（仅记录 2 处轻微提示框/长标签截断细节） |
| A4 | **9/12** | 实看所有界面截图排版干净；`CreationUiTest.files` 复测 **4/5 过**（仅首次建 `rev_0` 时 `OpSyncNetwork` 报 Windows `AccessDeniedException`）；`CreationUiTest.hub` 复测 **5/5 过**；`CreationUiTest.vfxEditor` 复测 **5/5 过** |
| A5 | **28/28（1 张坏图）** | 逻辑全过，天穹云层/阴影/夜景船灯/大船截图均正常；`LightTest.torch` 的 `wait for the chunks.png` 整张为夜空星星 `#090B13`（未见地形与火把） |
| A6 | **11/12（1 张坏图）** | `FarTest.views` 首次未加载完测试地皮，复测 **5/5 过**；`DropTest.land` 的 `ground.png` 整张纯天空 `#B3CFFF`（紧接着的 `lying.png` 正常）；远景/批量掉落物/批量油桶/细手臂截图均正常 |
| A7 | **41/42（1 张坏图）** | `RealPlayerTest.slimes` 首次 `never flung = 30.11`（略超 `< 30`），复测 **5/5 过**；`CrashTest.ground[0]` 的 `before.png` 整张纯天空 `#B3CFFF`；双船相撞/穿砖墙/1/16 错位/裂纹/爆炸烟雾截图均正常 |
| A8 | **9/10** | `HeatTest.smothers` 10 次过 9 次，第 3 次 `flashed over = 1`（要求 `> 1`） |
| B1 | **3/3** | `BenchTest --bench --view` vs `base`：`bodies` 每帧 **-19% 变快**（1.54→1.25ms）、渲染线程 **-24% 变快**，但 `bodies` 显卡世界 **+71% 变慢**（0.32→0.54ms）；`scene` 显卡世界 **-18% 变快**、每刻 P99 **-77%**（19.96→4.61ms） |
| B2 | **3/3** | `BenchTest --bench --profile --view` 火焰图已采集（单跑 `--profile` 跳过压测为 0 刻，故加 `--bench` 采集）；抓到天穹首开 `glLinkProgram` 4118ms 尖峰、每帧 `glGetUniformLocation` / `glBufferData` 热点 |
| B3 | **4/4** | `SoakTest --profile` 乱撞 4 组种子全过；服务端主热点为 `Crew.help` + `Thread.yield0`（合计 18%～48%）、`BlockCollisions.computeNext`、`Movement.advance`、`Solid.<init>`、`Heightmap.primeHeightmaps` |
| 第三轮 1–7 | 没跑 | 按测试单要求，开真游戏手动验收前需先征得用户同意 |

<a id="sec-2"></a>

## 1　稳定必现失败项（优先修）

### 1　`local/npc/VanillaLoadTest.autosave`
- **命令**：`$env:LORDERA_NO_COMPILE = "1"; python test/run.py VanillaLoadTest.autosave --times 5 --close`
- **哪一项没过，实际是多少，要求是多少**：
  - `block in the file = false, expected true`
  - 参考耗时：`all at once ms = 34.51 ~ 37.08`，`ticks while spread, p50 p95 worst = 7.6~8.5 / 9.5~12.5 / 44.0~46.9`
- **5 次过几次**：**0 / 5**（每次必现）
- **结果目录**：`build/test-slots/server-1/results/1225-061158-e437/local_npc_VanillaLoadTest.autosave#1`
- **图上看到什么**：无截图
- **日志里相关的报错**：无 ERROR/WARN；`log.txt` 末尾显示服务端保存了区块，但测试从文件读回的方块检查仍为 `false`（猜测：分帧保存未在测试读盘前把目标脏区块落盘，或读的 region 文件尚未 flush）。

### 2　`local/multi/MultiTest.session`
- **命令**：`$env:LORDERA_NO_COMPILE = "1"; python test/run.py MultiTest.drives,MultiTest.session --guest --times 5 --close`
- **哪一项没过，实际是多少，要求是多少**：
  - `opened = true`（要 true）
  - `still open = false, expected true`
- **5 次过几次**：**0 / 5**（每次必现）
- **结果目录**：`build/test-slots/server-guest/results/1225-061452-0fb1/local_multi_MultiTest.session#1`
- **图上看到什么**：无截图
- **日志里相关的报错**：`log.txt` 无 ERROR/WARN（猜测：联机客端打开界面后在 40 刻内被服务端或客端意外关闭）。

<a id="sec-3"></a>

## 2　偶发 / 条件触发失败项

### 3　`creation-ui/creationui/CreationUiTest.files`
- **命令**：`$env:LORDERA_NO_COMPILE = "1"; python test/run.py CreationUiTest.files,CreationUiTest.hub,CreationUiTest.vfxEditor --view --addon --packs creation-expansion/test/packs --times 5 --close`
- **哪一项没过，实际是多少，要求是多少**：
  - `found/opens/content/asks/nothing yet/push = true`
  - `pushed = false, expected true`
- **5 次过几次**：**4 / 5**（仅 `#1` 首次创建 `.op_sync_history/rev_0` 时失败，`#2`~`#5` 全过）
- **结果目录**：`build/test-slots/client-addon-1/results/1225-061828-7e03/creation-ui_creationui_CreationUiTest.files#1`
- **图上看到什么**：`files new.png` 和 `files confirm.png` 界面清晰、Diff 高亮与确认弹窗均正常、无遮挡无未翻译键。
- **日志里相关的报错**：
  ```text
  [Server thread/WARN] [com.gaodynasty.lordera.creation.sync.OpSyncNetwork/]: Failed to commit prepared scripts
  java.nio.file.AccessDeniedException: ...\build\test-slots\client-addon-1\run\gdynworld\.op_sync_history\.snapshot-17061593301967853718 -> ...\build\test-slots\client-addon-1\run\gdynworld\.op_sync_history\rev_0
      at java.base/sun.nio.fs.WindowsFileCopy.move(WindowsFileCopy.java:328)
      at java.base/java.nio.file.Files.move(Files.java:1431)
  ```
  （Windows 下目录重命名偶发被文件句柄/杀毒索引短暂占用报 `AccessDeniedException`，建议 `Files.move` 加短重试或拷贝回退。）

### 4　`local/multi/MultiTest.drives`
- **命令**：`$env:LORDERA_NO_COMPILE = "1"; python test/run.py MultiTest.drives,MultiTest.session --guest --times 5 --close`
- **哪一项没过，实际是多少，要求是多少**：
  - `sits = true`，`speed = 26.75`（要 `> 12`），`I sit in the car = 0.5670`（要 `< 1.600`）
  - `got out = false, expected true`（失败时 `car speed = 23.05`，通过时多为 `1.25 ~ 2.02` 或 `23.07`）
- **5 次过几次**：**4 / 5**（偶发）
- **结果目录**：`build/test-slots/server-guest/results/1225-061452-0fb1/local_multi_MultiTest.drives#4`
- **图上看到什么**：无截图
- **日志里相关的报错**：`log.txt` 无 ERROR/WARN。

### 5　`local/heat/HeatTest.smothers`（A8 专项 10 次）
- **命令**：`$env:LORDERA_NO_COMPILE = "1"; python test/run.py HeatTest.smothers --times 10 --close`
- **哪一项没过，实际是多少，要求是多少**：
  - 第 3 次：`flashed over = 1, expected > 1`（其余均过：`sealed = true`，`fresh = 1`，`used the oxygen = 0.2917`，`got hot = 355.6`，`smoke gathered = 1`，`bales left = 2`，`opened = 1`，`fuel = 1`）
- **10 次过几次**：**9 / 10**
- **结果目录**：`build/test-slots/server-1/results/1225-061107-6683/local_heat_HeatTest.smothers#3`

### 6　首轮偶发失败、复测 5/5 全过的 4 项
- `creation-ui/creationui/CreationUiTest.hub`：A4 首次 `replaced = false, expected true`；复测 **5/5 过**；`hub.png` 显示左侧选中 `Test page`、右侧文字 `first page`，排版正常。
- `creation-ui/creationui/CreationUiTest.vfxEditor`：A4 首次 `unsaved = false, expected true`；复测 **5/5 过**；`vfx sparks.png` 粒子编辑器画面与时间轴正常。
- `local/render/FarTest.views`：A6 首次 `The test ground never finished loading`；复测 **5/5 过**。
- `local/machines/RealPlayerTest.slimes`：A7 首次 `never flung = 30.11, expected < 30`（`never in the ground = 0` 通过，仅超阈值 `0.11`）；复测 **5/5 过**。

<a id="sec-4"></a>

## 3　截图人工实看发现（共性坏图 + 细节记录）

### 1　共性坏图（A5 / A6 / A7 各出现 1 张，同一根因模式）
三张被自动检出「整张纯色」的图我都实际打开核验了，**现象完全一致**：
- **A5 `LightTest.torch/wait for the chunks.png`**（`build/test-slots/client-1/results/1225-054900-58e8/local_render_LightTest.torch/wait for the chunks.png`）：整张只有夜空与零星几点星星（`#090B13`），完全看不见地面和火把。
- **A6 `DropTest.land/ground.png`**（`build/test-slots/client-1/results/1225-060042-ed9a/local_render_DropTest.land/ground.png`）：整张纯浅蓝天空（`#B3CFFF`），无地面和掉落物（但紧接着拍的 `lying.png` 地面和所有躺地物品渲染完全正常）。
- **A7 `CrashTest.ground[0]/before.png`**（`build/test-slots/client-1/results/1225-060715-dace/local_space_CrashTest.ground[0]/before.png`）：整张纯浅蓝天空（`#B3CFFF`），无地面和物体（后续碰撞帧均正常）。
- **（猜测）原因**：刚切到新测试场地后，测试在客户端首帧区块网格完成上传前就拍了第一张图（或首帧镜头未等区块就绪）。

### 2　A3 设置页极细微 UI 细节（非阻塞）
- `SettingsTest.pages/client 0.png`（常规页）：悬停提示框换行把单独一个句号 `。` 折到了最末行。
- `SettingsTest.pages/client 5.png`（光影页）：左侧标签 `光线追踪：灯有影子、墙会染色（...` 末尾略微截断。
- `SettingsTest.pages/client 6.png`（外置脚本页）：悬停提示框 `点一下按步长往上调，范围 0 ~ 1（步长 0.10）` 右边缘紧贴/略裁于窗口右界。

<a id="sec-5"></a>

## 4　附：测试工具本身发现的 2 个小问题（供 Claude 顺手修）

1. **`test/run.py` 600 秒硬超时不够跑全量 A1**：目前服务端全套已增长到 399 条，16GB 笔记本上跑满需约 670 秒，单次 `python test/run.py --close` 会在第 340 条被 600 秒超时掐断（拆成两半才完整跑完）。建议按测试数量动态放大超时，或默认 900~1200 秒。
2. **槽位清理 `debug.log` 偶发 `WinError 32`**：前一个 `server-1` 刚退出后立刻重启时，`test/run.py` 的 `clear()` 删 `build/test-slots/server-1/run/logs/debug.log` 报 `PermissionError: [WinError 32]`（猜测为旧进程句柄尚未完全释放或另一进程占用）。
3. **`test/run.py` `alone(pick.lock)` 并发释放偶发 `WinError 32`**：多 Agent 同时排队抢槽时，一个进程刚读 `pick.lock` 检查属主 PID，另一进程同时 `path.unlink(missing_ok=True)`（`test/run.py` L91）会在 Windows 下抛出 `PermissionError: [WinError 32]` 导致排队直接异常退出。建议给 `alone()` 的 `unlink` 加短重试循环。

<a id="sec-6"></a>

## 5　第二轮：跑分对比与火焰图（B1–B3，独占机器执行，Claude 冷却中无编译干扰）

### B1. `BenchTest --bench --view --close`（对比基准 `base` `3d92a88`，单位 ms）

| 场景 | 指标 | 基准 (`base`) | 现在 | 变化 | 结论 |
|---|---|---:|---:|---:|---|
| `BenchTest.bodies` | 每帧 中位 | 1.54 | **1.25** | -19% | **变快** |
| `BenchTest.bodies` | 每帧 最慢 1% | 5.32 | 4.83 | -9% | 供参考 |
| `BenchTest.bodies` | 渲染线程 中位 | 1.34 | **1.01** | -24% | **变快** |
| `BenchTest.bodies` | 显卡 整个世界 | 0.32 | **0.54** | +71% | **变慢（需关注）** |
| `BenchTest.bodies` | 每刻 中位 / P99 | 1.60 / 6.36 | 1.68 / **3.12** | +5% / -51% | 看不出差别 / 尖峰减半 |
| `BenchTest.celestial` | 关 → 开 每帧中位 | 1.97 | 10.52 | +435% | 显卡世界 0.68 → 9.81 ms |
| `BenchTest.scene` | 每帧 中位 / 最慢 1% | 1.61 / 8.08 | 1.59 / **5.97** | -1% / -26% | 看不出差别 |
| `BenchTest.scene` | 显卡 整个世界 | 0.91 | **0.74** | -18% | **变快** |
| `BenchTest.scene` | 显卡 `stage:effects` | 0.35 | **0.28** | -20% | **变快** |
| `BenchTest.scene` | 每刻 中位 / P99 | 1.87 / 19.96 | 1.83 / **4.61** | -2% / -77% | 看不出差别 / 尖峰大降 |

### B2. `BenchTest --bench --profile --view --close` 火焰图前 10 方法

> 火焰图目录：`build/test-slots/client-1/results/1225-062947-b13f/`

#### 1) `BenchTest.bodies`（渲染忙 54.8% / 服务端忙 13.3%）
- **客户端渲染线程 Top 10（self%）**：
  1. `org.lwjgl.system.JNI.invokePV` — **8.82%**
  2. `org.lwjgl.opengl.GL11C.nglDrawElements` — **6.57%**
  3. `org.lwjgl.opengl.GL11C.nglTexSubImage2D` — **5.60%**
  4. `org.lwjgl.opengl.GL20C.glUseProgram` — **3.52%**
  5. `org.lwjgl.opengl.GL20C.glLinkProgram` — **3.19%**
  6. `LevelRenderer.handler$zeh000$gdynworld$terrainBegin` — **3.12%**
  7. `LevelReader.getNoiseBiome` — **3.05%**
  8. `EventBus.post` — **2.99%**
  9. `LevelRenderer.compileSections` — **2.65%**
  10. `org.lwjgl.opengl.GL20C.nglGetUniformLocation` — **1.91%**（紧随其后 `nglBufferData` 1.71%）
- **服务端线程 Top 10（self%）**：
  1. `java.lang.Thread.yield0` — **18.44%**
  2. `internal.physics.solver.Crew.help` — **10.75%**
  3. `EventBus.post` — **4.47%**
  4. `MinecraftServer.runServer` — **3.35%**
  5. `ChunkMap.processUnloads` — **2.79%**
  6. `Unsafe.allocateInstance` — **2.24%**
  7. `ServerChunkCache.tickChunks` — **1.96%**
  8. `sun.nio.ch.IOUtil.write1` — **1.96%**
  9. `ChunkMap.saveChunkIfNeeded` — **1.40%**
  10. `BuiltinWorld.begin` / `JNI.invokeD` — **1.40%**
- **尖峰**：单帧 584ms（`glLinkProgram` 50%）；单刻 556ms（GC 56ms，`Thread.yield0` 72%）；单帧 302ms（`Particle.move` 35%）。

#### 2) `BenchTest.celestial`（渲染忙 95.0% / 服务端忙 11.2%）
- **客户端渲染线程 Top 10（self%）**：
  1. `org.lwjgl.opengl.GL20C.glLinkProgram` — **16.82%**（切天穹首次链接着色器引发 **4118 ms** 单帧卡死！）
  2. `org.lwjgl.opengl.GL11C.nglDrawElements` — **8.13%**
  3. `internal.client.fx.VanillaTerrain.drawOpaque` — **4.49%**
  4. `org.lwjgl.opengl.GL11C.nglTexSubImage2D` — **4.24%**
  5. `org.lwjgl.system.JNI.invokePV` — **3.95%**
  6. `jdk.internal.misc.Unsafe.park` — **2.57%**
  7. `org.lwjgl.opengl.GL20C.glUseProgram` — **2.46%**
  8. `org.lwjgl.system.JNI.callPV` — **2.44%**
  9. `org.lwjgl.opengl.GL15C.nglBufferData` — **1.99%**
  10. `org.lwjgl.opengl.GL15C.nglDeleteBuffers` — **1.78%**
- **服务端线程 Top 10（self%）**：`JNI.invokeD` 6.15%、`MinecraftServer.runServer` 5.80%、`Thread.yield0` 4.04%、`ChunkMap.saveChunkIfNeeded` 3.52%、`ServerChunkCache.tickChunks` 3.16%、`ChunkMap.processUnloads` 2.99%、`ClassLoader.defineClass1` 2.64%、`Unsafe.allocateInstance` 2.64%、`EventBus.post` 2.11%、`DistanceManager.runAllUpdates` 1.76%。

#### 3) `BenchTest.scene`（渲染忙 83.2% / 服务端忙 8.7%）
- **客户端渲染线程 Top 10（self%）**：`nglDrawElements` 11.21%、`JNI.invokePV` 7.21%、`glUseProgram` 5.23%、`nglTexSubImage2D` 3.96%、`nglBufferData` 3.17%、`Level.getChunk` 2.86%、`nglGetUniformLocation` 2.46%、`glBindFramebuffer` 2.42%、`nglMultiDrawElementsBaseVertex` 2.37%、`EventBus.post` 2.24%。
- **服务端线程 Top 10（self%）**：`ChunkMap.processUnloads` 5.02%、`Unsafe.allocateInstance` 4.60%、`EventBus.post` 4.60%、`MinecraftServer.runServer` 4.18%、`JNI.invokeD` 4.18%、`LevelReader.getMinBuildHeight` 3.77%、`IOUtil.write1` 3.35%、`ChunkMap.saveChunkIfNeeded` 2.51%、`SelectedSelectionKeySetSelector.wakeup` 1.67%、`ChunkSerializer.write` 1.67%。

### B3. `SoakTest --profile --close` 乱撞长测火焰图（4/4 全过，34.0 s）

> 火焰图目录：`build/test-slots/server-1/results/1225-063137-b1e7/`

- **服务端线程 Top 10（以最吃物理的 `chaos[13]` 为代表，忙 100%，其余 3 组种子结构一致）**：
  1. `internal.physics.solver.Crew.help` — **31.64%**（4 组种子范围 13.2%～31.6%）
  2. `java.lang.Thread.yield0` — **16.72%**（4 组范围 5.0%～16.7%，主线程在等物理工作线程）
  3. `net.minecraft.world.level.BlockCollisions.computeNext` — **4.36%**
  4. `internal.physics.movement.Movement.advance` — **3.70%**
  5. `internal.physics.movement.Solid.<init>` — **3.60%**（`chaos[12]/[14]` 达 5.2%～5.6%）
  6. `net.minecraft.server.level.ServerChunkCache.tickChunks` — **1.80%**
  7. `net.minecraft.world.level.Level.getChunk` — **1.23%**
  8. `net.neoforged.bus.EventBus.post` — **1.14%**
  9. `net.minecraft.server.level.ChunkMap.processUnloads` — **1.04%**
  10. `net.minecraft.server.level.ChunkMap.saveChunkIfNeeded` — **0.85%**
  *(注：`chaos[12]/[14]` 中 `Heightmap.primeHeightmaps` 也占到 4.9%～5.3%，并引发 63～307 ms 单刻尖峰。)*
- **后台线程主要热点**：`FileDispatcherImpl.pwrite0`（7.8%～44.5%）、`Thread.setNativeName`（9.0%～11.2%）、`ImposterProtoChunk.getBlockState`（7.1%～7.5%）、`FloatVector.fromArray0Template`（6.7%）、`Deflater.deflateBytesBytes`（6.8%）。
- **明显 GC 尖峰**：`chaos[11]` 单刻 460ms（其中 GC **444ms**）；`chaos[13]` 单刻 422ms（其中 GC **384ms**）。

### 下一步最值得优先优化的 4 个实证靶点（由 B1–B3 火焰图直接指明）
1. **客户端 `glGetUniformLocation` 缓存 & `glLinkProgram` 异步/预编译**：`scene`/`bodies` 每帧都在高频调 `glGetUniformLocation`（占渲染线程 1.9%～2.5%）；天穹光影首次开启同步 `glLinkProgram` 直接冻住主线程 **4.1 秒**。
2. **服务端物理 `Crew` 同步等待开销**：`Crew.help` + `Thread.yield0` 在 `bodies` 占 29%、在 `SoakTest` 最高占到 **48.4%**，说明主线程大量时间花在自旋/让出等工作线程，优化任务粒度或减少每步同步栅栏收益极大。
3. **碰撞与移动热点**：`BlockCollisions.computeNext` + `Movement.advance` + `Solid.<init>` 合计占乱撞服务端 **12%～15%**，且伴随 380～440ms 的 GC 尖峰，正好对应 `ENGINE-MIXIN-ROADMAP.md` 里的区块无锁镜像与零分配碰撞。
4. **`BenchTest.bodies` 显卡世界通道回退（0.32 → 0.54ms，+71%）**：建议 Claude 核查近期对刚体渲染或光影通道的改动。

<a id="sec-7"></a>

## 6　用户实测补充问题（待 Claude 排查）

### 天穹光影开启时，方块之间偶发出现「白缝」
- **现象**：用户实机反馈，开启天穹光影后，有时相邻方块接缝处会出现细白缝。
- **代码排查方向（供 Claude 快速定位）**：
  1. **区段接缝 / TAA 抖动漏天空（最常见）**：`shaders/core/celestial/terrain.vsh` 对不同 16 格区段分别做 `Position + ChunkOffset` 再乘 `ProjMat * ModelViewMat`，叠加 TAA 亚像素抖动或动态缩放分辨率时，相邻区段/方块公共边易产生 1 像素微缝并漏出背后 `depth = 1.0` 的高亮天空色。
  2. **阴影偏移漏光（Peter-Panning）**：`shaders/include/celestial/shadow.glsl` 法线偏移（normal bias）偏大时，室内墙角或方块接缝会把室外太阳光漏进缝里发白。
  3. **图集各向异性过滤 / Mipmap 渗色**：开启 `Anisotropic 8x` 后若图集瓦片 UV 边缘未内缩或 padding 不足，斜视角接缝处会采到相邻亮色/透明格像素。

### 出水音效发闷 & 水上/水下切换音效对比不够强烈
- **现象**：用户实机反馈，浮出水面时的出水音效听起来像在水下播的、很闷；且入水/出水那一瞬间的听觉反差不够强烈。
- **已定位根因（[Acoustics.java](../src/main/java/com/gaodynasty/gdynworld/internal/client/sound/Acoustics.java)）**：
  1. **出水音效被误判跨水气界面（L240）**：`float water = level.getFluidState(BlockPos.containing(to)).is(FluidTags.WATER) != wet ? 1.6F : wet ? 0.5F : 0;`。玩家头部刚浮出水面时 `wet = false`，但原版出水/溅水音效的播放位置 `to` 仍在脚下/水面水格里（`isWater == true`），触发了 `1.6F` 的跨介质重度低通惩罚（高频砍掉 80%），导致出水声比在水下还闷。
  2. **水下低通偏弱 + 切换反应慢**：水下本身仅给 `0.5F`（高频还剩 ~61%），且 `v.due = tick + 4`（每 4 刻才重算一次）+ `0.35F` 慢插值，导致入水/出水瞬间缺乏强烈反差。
- **建议修复**：
  1. 水面交界处的入水/出水/溅水音效（`underwater.exit`/`enter`、`splash`、`swim` 或声源距耳朵 < 2.5 格且紧贴水面）免除 `1.6F` 跨介质闷声惩罚；
  2. `wet` 状态翻转那一刻立即刷新所有活跃声源滤波，不再等 `due` 4 刻周期；
  3. 强化水上 ↔ 水下反差：水下时将高频大幅压低（如 `high ≈ 0.15~0.25`）并叠加浑厚水下混响；出水瞬间（~80ms 内）迅速拉回 `1.0` 全通透高频，配合清亮水花声做出强烈「闷住 ↔ 豁然开朗」对比。

<a id="sec-8"></a>

## 7　补充测试（C1–C4，填补跑图/联机火焰图与传送门/爆炸视觉）

| 编号 | 命令 | 结果 | 说明 |
|---|---|---|---|
| C1 | `python test/run.py ChunkTest.flight --bench --profile --close` | **超时失败（600s）** | 启动即报 `Can't keep up! Running 4904ms behind`，跑满 600 秒未完成且超时停服时未及时退出（`PID 120424`，随后自行退出）。日志：`build/test-slots/server-1/console.log` |
| C2 | `python test/run.py MultiTest --guest --profile --close` | **5/8** | `MultiTest.builds` 在 485ms GC 尖峰下偶发少放 1 格（`65/66`）；`drives` 与 `session` 复现同前；服务端单刻多被 `Unsafe.park` 同步等待和 485ms GC 尖峰拉长，后台写盘 `pwrite0` 占 27%~48% |
| C3 | `python test/run.py PortalTest,ReloadTest --view --close` | **20/20（1 张坏图）** | 实看传送门透视走廊、铁梁半身穿门、天穹光影下传送门与热重载图集截图均干净无闪屏；仅 `PortalTest.fallThrough/fall00.png` 复现同款首帧纯天空 `#B3CFFF` |
| C4 | `python test/run.py BlastTest,EmitterTest --view --close` | **15/15（0 坏图）** | 实看天穹光影爆炸火球烟柱、战损持续冒烟、256 发射器/4920 粒子压力测试（核显 9.9ms）与火焰/落叶等全部 11 套粒子预设截图均清晰正常 |

<a id="sec-9"></a>

## 8　深度视觉与泄漏补充测试（D1–D2 已完成，D3–D4 待构建空闲后补跑）

| 编号 | 命令 | 结果 | 说明 |
|---|---|---|---|
| D1 | `python test/run.py DecorTest,FlightFxTest,HeatTest.looksHot,DownTest,SoftTest --view --close` | **14/14（1 张坏图）** | 实看多生物 3A 布娃娃瘫倒、铁条冷→高温烧红发光渐变、软体红旗随风飘动、软体蹦床与 NPC 炸倒起身连拍截图效果极佳；仅 `DecorTest.aboard/deck.png` 复现同款首帧纯天空 `#B3CFFF` |
| D2 | `python test/run.py SteadyTest,HotContentTest,ZoomTest,CameraTest,LampTest --view --close` | **9/9（0 坏图）** | 实看双翼机视角、船底蓝/暖双色动态夜灯、后台无红屏重载时右上角消息小窗（`quiet reload 4.2s` vs 原版 `12.3s`）、狙击倍镜放大与天穹阴影稳定（`0.0296%/tick`）截图均干净无瑕 |
| D3–D4 | 暂缓（槽位满载） | `client-1`、`server-1`、`server-2` 当前均有其他 Agent 正在活跃编译与跑测，且 D3 排队时触发了上述 `pick.lock` `WinError 32` 异常；为避免 16GB 笔记本争抢内存，暂先让出槽位，空闲后随时补跑 |

<a id="sec-10"></a>

## 9　Claude 22:53 新批次专项验收（E1–E4）

> 验收范围：Claude 在 21:24–22:53 新实现的漏斗/容器休眠、NBT 批读、经验球/掉落物合并、红石加速、`ServerPaceMixin`、联机防超时、自然环境音效/视效（极光/萤火虫/雨声）、无缝连接材质、实体批处理、OpenAL 声道扩容与中文输入法/拼音搜索。

| 编号 | 命令 | 结果 | 说明 |
|---|---|---|---|
| E1 | `python test/run.py IdleTest,RedstoneTest,VanillaLoadTest.autosave,HeatTest.smothers --close` | **18/20** | 新项大捷：`IdleTest.arrays`（0.054/0.039ms）、`heaps`（1200→25 经验/79 掉落）、`idleHoppers`（900 空漏斗 0.63ms）、`RedstoneTest.speed`（**48.32→6.66ms，快 7.2 倍**）、`HeatTest.smothers` 全过；**新失败**：`IdleTest.stutter`（`Still waiting (SLEEP) after 400 ticks`，`ServerPaceMixin` 相关）；旧项 `VanillaLoadTest.autosave` 仍未过 |
| E2 | `python test/run.py MultiTest --guest --close` | **7/8** | **好消息**：之前 0/5 必现的 `MultiTest.session` 与偶发 `MultiTest.drives` **均已修好通过**；仅 `MultiTest.builds` 偶发 `placed another = 66`（要 67） |
| E3 | `python test/run.py AmbientTest,BatchTest,JoinedTest,SoundTest,TypingTest --view --close` | **20/21（0 坏图）** | 实看极光夜空、森林萤火虫与篝火、无缝连接材质（玻璃+彩色玻璃彩色阴影+书架）、OpenAL 流式声道 28 条、拼音首字母搜索 `hshb`（0.32ms）、中文输入法与 `SoundTest` 全过；仅 `BatchTest.same` 的 `pixels that differ = 0.01154` 略超 `< 0.01032`（Draw Call 已成功压到 45 < 116） |
| E4 | `python test/run.py BenchTest --bench --view --close` | **3/3（发现明显性能回退告警）** | 对比 2 小时前 B1：`scene` 每帧中位 **`1.59 → 3.08 ms`（+91%）**、渲染线程 **`1.36 → 2.62 ms`（+91%）**、显卡世界 **`0.74 → 1.29 ms`**、每刻中位 **`1.83 → 4.05 ms`（+117%）**；`bodies` 每刻 **`1.68 → 2.67 ms`（+66%）**；`celestial` 开光影 **`10.52 → 23.82 ms`**。需让 Claude 用 `--profile` 核查是否为新上的 `AmbientScene`/`AmbientSounds`/`BufferSourceMixin`/连接材质导致（亦需排除笔记本连续跑测过热降频干扰） |
