# 物理后端对比与 NPC 压测

[文档索引](INDEX.md) · 测试、性能与排查 · 实测

查同场景下的物理后端差异、寻路和渲染热点。复测须对齐硬件、实体数和采样区间。

相关文档　[性能排查与压测场景](PERF-AUDIT-PLAN.md)

> **测试日期**：2026-12-26 00:40–00:52  
> **测试环境**：Windows 11 笔记本（AC 供电），NeoForge 1.21.1，模组版本 `0.5.0`，Sable 版本 `2.0.6`（内置 Rust Rapier 原生引擎），每项测试均独立串行运行并带 `--profile` 采样火焰图。  
> **测试脚本**：[SableCompareTest.java](../run/gdynworld/packs/local/tests/bench/SableCompareTest.java)、[NpcStressTest.java](../run/gdynworld/packs/local/tests/bench/NpcStressTest.java)

## 1　Lord Era (`builtin`) vs Sable (`sable`, Rust Rapier) 同场景性能对比

只使用双后端 100% 共同支持的原语（居中盒体 + 体对体铰链 + 冲量），消除特性差异干扰。每项均先预热再连续测 200～260 刻。

| 测试场景 | **Lord Era (`builtin`，纯 Java + SIMD)** | **Sable (`sable`，Rust Rapier)** | 对比结论 |
|---|---:|---:|---|
| **`chains_30x4`**<br>120 刚体 + 90 铰链链条摆动 | **avg 2.26 ms / med 2.71 ms**<br>p95 4.08 / p99 4.97 / max 6.96 | avg 4.31 ms / med 4.15 ms<br>p95 6.42 / p99 7.04 / max 7.50 | **Lord Era 快 1.91×**（`Rapier3D.step` 占 Sable 81.6%） |
| **`tower_20`**<br>20 层叠箱高塔（稳定性+耗时） | **avg 0.26 ms / med 0.23 ms**<br>topY=19.26, drift=0.02 | avg 0.45 ms / med 0.41 ms<br>topY=19.48, drift=0.00 | **Lord Era 快 1.78×**；Sable 堆叠压缩略紧 0.22 格 |
| **`rain_200`**<br>200 箱分波高空砸地 | avg 2.73 ms / med 2.82 ms<br>p95 4.20 / p99 4.99 / max 5.03 | **avg 2.61 ms / med 2.41 ms**<br>p95 4.45 / p99 5.12 / max 5.55 | **基本打平**（差 0.12 ms） |
| **`boxes[50]`**<br>50 箱围栏持续碰撞（首项含 JIT） | avg 2.15 ms / med 1.56 ms<br>awake **23/50**（含 37ms GC） | **avg 1.16 ms / med 1.06 ms**<br>awake 17/50 | Sable 略快（无 Java JIT/GC 冷启） |
| **`boxes[150]`**<br>150 箱围栏持续碰撞 | avg 2.35 ms / med 2.09 ms<br>awake **76/150** | **avg 1.99 ms / med 1.91 ms**<br>awake 50/150 | 耗时接近，**Builtin 活跃体多 52%**（折算单活跃体 Builtin 更省） |
| **`boxes[300]`**<br>300 箱围栏持续碰撞 | avg 3.55 ms / med 3.06 ms<br>awake **243/300**（max 72ms GC） | **avg 2.10 ms / med 2.01 ms**<br>awake **100/300**（max 3.76ms） | Sable 总耗时更低因休眠更激进（睡死 2/3）；**按单活跃刚体折算：Builtin 14.6 µs/体 vs Sable 21.0 µs/体** |

### 核心洞察
1. **我们的纯 Java + SIMD 引擎在关节/铰链、高塔与单活跃刚体效率上已经追平甚至反超 Rust Rapier**：`chains_30x4` 快近 2 倍，`tower_20` 快 1.78 倍；且 Sable 即使空载也有 ~0.3 ms/刻的 `Rapier3D.step` 常驻税。
2. **Sable 真正的优势在 2 点**：
   - **原生内存零 GC 尖峰**：`boxes[300]` 下 Sable `max = 3.76 ms` 极其平稳，而 Builtin 在测试服 `SerialGC` 下出现 1 次 `72 ms` GC 停顿；
   - **更激进的休眠策略**：300 箱里 Sable 睡掉 200 个，而 Builtin 保持 243 个活跃（且 `Unsafe.park` 同步等待占主线程 42.9%）。
3. **功能维度**：Sable 2.0.6 仅支持居中盒体与简单铰链，**不支持**方块空间、断块破坏、马达、气动、软体、热力、车轮、声学。

## 2　自定义 NPC 性能专项压测（巡逻 / 大混战 / 2400 刻耐力 / 100 NPC 渲染）

### 1　服务端规模扩展与混战数据

| 压测项 | 规模与内容 | avg | med | p95 | p99 | max | 堆内存 | 备注 |
|---|---|---:|---:|---:|---:|---:|---:|---|
| **`patrol[50]`** | 50 NPC 带障碍物同时寻路（400 刻） | 2.80 ms | 2.51 ms | 4.50 ms | 19.43 ms | 25.19 ms | 368 MB | 50/50 存活 |
| **`patrol[100]`** | 100 NPC 带障碍物同时寻路（400 刻） | 2.05 ms | 1.59 ms | 2.90 ms | 8.42 ms | 61.83 ms | 467 MB | JIT 热后单 NPC 仅 **15.9 µs** |
| **`patrol[200]`** | 200 NPC 带障碍物同时寻路（400 刻） | 3.27 ms | 2.73 ms | 5.18 ms | 14.16 ms | 58.49 ms | 467 MB | 单 NPC 仅 **13.6 µs**，远低于 50ms |
| **`battle[60]`** | 30v30 红蓝全甲混战 + 补员（500 刻） | 5.88 ms | 4.98 ms | 11.12 ms | 17.61 ms | 48.48 ms | 376 MB | 阵亡补员 46 次 |
| **`battle[120]`** | 60v60 红蓝全甲混战 + 补员（500 刻） | 6.28 ms | 4.90 ms | 9.41 ms | 14.19 ms | 403.61 ms* | 368 MB | 阵亡补员 71 次（*含 1 次 397ms GC） |

### 2　长时耐力跑（`NpcStressTest.soak`：100 混合 NPC × 2,400 刻，共 145 次阵亡补员）

| 时间段（每段 400 刻） | avg | med | p95 | p99 | max | 累计补员 | 堆内存 |
|---|---:|---:|---:|---:|---:|---:|---:|
| 第 1 段（0–400 刻，含冷启） | 5.21 ms | 4.26 ms | 10.66 ms | 14.34 ms | 36.43 ms | 1 | 369 MB |
| 第 2 段（400–800 刻） | 3.73 ms | 3.41 ms | 6.08 ms | 9.38 ms | 14.60 ms | 19 | 319 MB |
| 第 3 段（800–1200 刻） | 2.36 ms | 2.17 ms | 3.80 ms | 6.88 ms | 10.41 ms | 44 | 424 MB |
| 第 4 段（1200–1600 刻） | 3.40 ms | 2.18 ms | 4.15 ms | 5.69 ms | 383.69 ms* | 80 | 319 MB |
| 第 5 段（1600–2000 刻） | 1.97 ms | 1.81 ms | 3.04 ms | 3.78 ms | 6.63 ms | 112 | 313 MB |
| 第 6 段（2000–2400 刻） | 2.54 ms | 2.37 ms | 3.84 ms | 4.85 ms | 8.92 ms | 145 | 419 MB |

> **耐力结论**：**无内存泄漏、无性能衰减**。历经 2,400 刻高强度混战与 145 次死亡/补员循环，堆内存稳定在 `313～424 MB` 区间锯齿震荡，中位耗时稳定在 **`1.8～2.4 ms/刻`**。唯一毛刺是第 4 段的 1 次 `377 ms` Full GC（测试服使用 `-XX:+UseSerialGC`）。

### 3　客户端 100 名活动 NPC 同屏渲染压测（`NpcStressTest.render100 --bench --profile --view`）

| 指标 | 实测数值 | 说明 |
|---|---:|---|
| **每帧中位** | **8.24 ms**（~121 FPS） | 100 名全甲红蓝混战 NPC 全部在镜头内 |
| **每帧最慢 1%** | 37.42 ms | 受开战首刻与偶发同步波动影响 |
| **渲染线程中位** | **7.22 ms** | **主要瓶颈在 CPU 渲染线程** |
| **显卡（整个世界）** | **0.88 ms** | GPU 几乎空闲 |
| **服务端每刻中位 / P99** | 16.18 ms / 62.80 ms | 含客户端同机集成服开销 |

## 3　火焰图精准热点与优化靶点（给 Claude / GPT）

1. **服务端 NPC 热点（占全服 55%～71%）**
   - **`BlockCollisions.computeNext`（5.5%～10.7%）+ `Level.getChunk`（3.9%～4.4%）+ `updateFluidHeightAndDoFluidPushing`（2.6%）**：原版碰撞/区块查询是 NPC 移动最大头（推进零分配碰撞体缓存可直砍 30%+）。
   - **行为树执行器（`NpcBrainGoal.tick` 23.7% / `Executor.tick` 22.8%）**：混战时 `Behaviors$Live.body`、`Node$1.body`、`Reference2ObjectArrayMap.get` 占比较高；首刻开战 `TargetWatch.tick` 出现 183 ms 尖峰（建议错峰分帧扫描目标）。
   - **补员挂载脚本与 GC**：`ScriptRuntime.attachOne`（53 ms 尖峰）与 `NpcVanillaHooks.equipmentHasChanged` / `PatchedDataComponentMap.equals` 触发的短命对象分配（生产服换 G1GC/ZGC + 减少每刻装备对比分配可消灭 380~400ms GC 停顿）。
2. **客户端 100 NPC 渲染热点（CPU 7.22 ms vs GPU 0.88 ms）**
   - **`NpcRenderer.render`（34.2%，其中 `LodLayer.render` 20.1%）**：`IVertexConsumerExtension.putBulkData`（**10.4%**）+ `ModelPart.compile`（**7.4%**）表明每帧 CPU 在重复把 100 个 NPC 的骨骼与盔甲逐顶点写入缓冲；
   - **`GL11C.nglTexSubImage2D`（5.3%）**：检查为何渲染 100 NPC 时每帧高频触发子纹理上传；
   - **优化收益最大方向**：把重复盔甲/人形骨架网格搬入 GPU 实例化 / 静态 VBO 蒙皮，同屏 100+ NPC 帧时间可从 `8.24 ms` 压到 **`< 3 ms`**。
