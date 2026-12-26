# 给 GPT 的接力任务单（2026-12-25）

> **背景**：Claude 已触发 5 小时限额，最后一次改动在 `22:53:01`、`22:53:11` 已完整编译通过（工作区现有 ~588 个未提交改动均为 Claude 的最新成果）。本单汇总了全部实测未通过项、性能回退告警、用户实机反馈与下一步优化清单，按 **P0 → P1 → P2 → P3** 顺序接力即可。
>
> **完整数据与设计依据**：
> - 全部测试记录、火焰图前 10 与结果目录：[TEST-RESULTS.md](TEST-RESULTS.md)
> - 天穹光影 8 项修复 + 5080 4K 极致档规格：[CELESTIAL-ULTRA-AND-FIXES.md](CELESTIAL-ULTRA-AND-FIXES.md)
> - 引擎级 Mixin 大改与 68 模组增量精华：[ENGINE-MIXIN-ROADMAP.md](ENGINE-MIXIN-ROADMAP.md)
> - 物理化渲染与 6 条逻辑 LOD：[PHYSICS-RENDER-OPT.md](PHYSICS-RENDER-OPT.md)
> - Lord Era vs Sable 对比 & 自定义 NPC 长时压测报告：[SABLE-AND-NPC-BENCH.md](SABLE-AND-NPC-BENCH.md)
> - 真电流网络与电磁耦合（脚本公共层）：[CIRCUIT-AND-EM.md](CIRCUIT-AND-EM.md)
> - 服务器自动清理机器人（可配置 + 可见无人机彩蛋）：[AUTO-CLEANUP-BOT.md](AUTO-CLEANUP-BOT.md)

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

### P1-2. 火焰图已实证的 4 个高收益靶点
1. **【新增・用户实机反馈】物理方块撞击地面瞬间单刻尖峰（9800X3D 平时 2ms → 撞地 9ms；笔记本 `CrashTest.ground[1]` 预热后最慢单刻 21ms）**
   - **复现命令**：`python test/run.py CrashTest.ground --profile --close`
   - **实测火焰图根因（`CrashTest.ground[0]/[1]`）**：
     1. **`Crash.hit` → `DamageStore.smash` 同步批量碎方块（主线程最大头，冷态 36%、热态占物理热点 ~45%）**：前 10 格走完整 `level.destroyBlock`（`BlockDropsEvent` + LootTable + 粒子 + 光照 + 邻接更新），第 11 格起仍逐格 `setBlock(..., 3)` + `gameEvent(BLOCK_DESTROY)` + `Block.dropResources`；大量掉落物随后让 `ItemEntity.tick` 飙到 **10.9%～20.1%**。
        - *优化方向*：撞击批量碎方块分帧限额（或静默批量 `setBlock(pos, air, 2)` 延后统一刷新光照/邻接 + 合并同类掉落物成堆而非逐格生成 `ItemEntity` + 限制单刻 `gameEvent` 次数）。
     2. **`Crash.front` 高频体素扫描**：`deep` 最多 6 层 × `REACH=3.5`（343 格）× 4 角 × `deep` 步，单次撞击最多做数千次 `getBlockState` / `getCollisionShape`，且每格都新建 `BlockPos` / `Vec3` / `Side`。
        - *优化方向*：先用局部 AABB 裁剪到真正与碰撞点接触的薄层、复用 `MutableBlockPos`、缓存 `DamageStore.cost(BlockState)`（当前每次都算 `Math.pow`）。
     3. **断块与碰撞体同步重建（`Piece.sever` + `BuiltinWorld.end` → `PieceShape.refresh` + `Terrain.load`）**：撞断瞬间同步 `setBlock` 触发 `ChunkSkyLightSources.update`，撞地瞬间新进入的区块段在主线程现场跑 `Terrain.load`（4096 格遍历）。
        - *优化方向*：高速刚体沿速度方向提前 1~2 刻预热 `Terrain.load`（或每刻限加载 1~2 个段）；断块清理改用静默写块+延迟重算光照。
     4. **`Followers.update` / `BodyEvents.surfaces` 扫大量 `ItemEntity`（14.6%）+ 撞地瞬间多接触点求解**：撞地喷出几十个掉落物后，`EntitySectionStorage.getEntities` 被反复扫到。
        - *优化方向*：撞击掉落物合并减少实体数、`Followers`/`surfaces` 跳过刚生成的掉落物或限频查询。
2. **客户端渲染**：每帧 `glGetUniformLocation` 竟占渲染线程 **1.9%～2.5%**（缓存 uniform location）；`nglBufferData` + `nglDeleteBuffers` 占 **3.8%**（改缓冲池）；核查天穹首开 `glLinkProgram` 4118ms 尖峰是否已被 `ProgramLinkMixin` 压下来。
3. **服务端物理线程等待**：`Crew.help` + `Thread.yield0` 在 `bodies` 占 **29.2%**、在 `SoakTest` 最高占 **48.4%**，优化任务粒度/减少每步同步栅栏。
4. **碰撞零分配（直击 B3 第 3 名）**：`BlockCollisions.computeNext`（4.4%）+ `Movement.advance`（3.7%）+ `Solid.<init>`（3.6%~5.6%）+ 384~444ms GC 尖峰。

---

## 三、P2：用户实机视觉与音效需求（高体验价值）

1. **天穹光影 8 项瑕疵修复 + 新增 `3 极致（Ultra）` 档位（面向 5080 4K OLED）**
   - 完整规格见 **[CELESTIAL-ULTRA-AND-FIXES.md](CELESTIAL-ULTRA-AND-FIXES.md)**：
     - 8 项修复：走近才出光/阴影（Pop-in）、局部光抖动（Texel Snapping）、水方块近远硬切换、水反噪点、水面太蓝假塑料（改 Beer-Lambert 深浅吸收 + 高清菲涅尔镜面反射，对标 IterationRP）、近远交界突然变浅色、选择框变透明、方块间偶发白缝；
     - 4 项氛围/选项：水下阳光光柱 & 海底焦散与水下氛围、草木按实时 `Aero` 风向摆动、飘落树叶粒子（复用现有 `leaves` 预设）、动态模糊独立开关；
     - **`3 极致（Ultra）` 档位**：核心补齐 **Rethinking Voxels 风格亚体素（Sub-Voxel）方块光真阴影**（活版门围住海晶灯只从孔洞漏光投影）+ 100% 原生分辨率 + 4096 长距 PCSS 阴影 + 多弹射彩色 GI。
2. **核验 `Acoustics.java` 出水发闷修复**
   - Claude 在 `22:07` 已改过 `Acoustics.java`，请核对是否已彻底解决：出水瞬间声源在脚下水格被误判跨介质扣 `1.6F` 导致发闷、`wet` 翻转当刻立即刷滤波、以及强化「水下深闷 ↔ 出水清亮通透」的强烈听觉反差。
3. **无边框全屏（Borderless Fullscreen）选项（保住 Windows 杜比视界 / HDR）**
   - 现状：原版 Minecraft `F11` 全屏调用 `glfwSetWindowMonitor` 进入 OpenGL 独占全屏（8-bit SDR），会绕过 Windows DWM 导致 OLED 显示器的杜比视界 / Auto HDR 立即掉出。
   - 需求：在 `GdynClientConfig` 增加 `borderlessFullscreen` 选项（`WindowMixin`），开启后 `F11` / 全屏改为无边框铺满屏幕，保留 DWM 合成（杜比视界/HDR 不掉、Alt+Tab 秒切不黑屏）。
4. **【用户实机手感反馈】载具撞方块总是回弹，体感很不舒服（即使 `Surfaces.bounce = 0`）**
   - **已查明 3 个精确代码根因**：
     1. **`World.java:1765` `hard()` 多遍迭代阈值太高（`12 格/秒`）**：汽车/小飞机平时撞墙/擦地多在 `2~11 格/秒`，此时 `extra = 0`，每个子步只跑 **1 遍**接触求解；载具底部/车头同时产生 4~20 个接触流形，1 遍遍历冲量叠加过冲，直接把车弹开。
     2. **`World.java:1623` + `Kernel.java:18` 穿透修正向速度注入高达 `PUSH = 3.0 格/秒` 的弹射速度**：对静态地形用 `stiff(60Hz)` 强推穿透，只要前几个流形或车身转动把接触点推出表面（`s > 0`），后面的 `bias=false` 松弛遍因为接触约束是单向的（`j >= 0`，只能推不能拉），**完全消不掉已注入的向外反弹速度**。
     3. **缺少非弹性贴壁吸收**：`restitution == 0` 的碰撞没有在 `finish()` 阶段对残留的虚假向外法向速度做抑制/阻尼（或使用真正的 Split-Impulse 位置修正，把穿透修正与速度彻底解耦）。
   - **建议修复**：
     - 对有多个地形接触流形的刚体降低 `hard()` 阈值（如 `2~3 格/秒` 或接触流形数 `>= 3` 即启用额外 2~3 遍迭代）；
     - 降低 `Kernel.PUSH`（如 `3.0 → 1.0~1.5`）或将静态地形穿透修正改用 **Split-Impulse（伪速度只改 `dlt` 位置，不污染 `vel` 速度）**——这是从根源彻底消灭「0 弹性刚体撞墙回弹」的工业标准做法；
     - 顺便检查 `Wheel.java` 悬挂阻尼比（目前 `stiffness=20, damping=2` 欠阻尼，撞台阶/着陆容易弹跳），调高到接近临界阻尼（`damping` 随质量/刚度自适应或提高默认阻尼）。
5. **【用户实机手感反馈】撞地不是顺滑「陷进去」，而是「卡着卡着一步步进去」+ 碰撞破坏必须加 LOD**
   - **和回弹是连环问题，核心根因（`BuiltinWorld.java` + `Crash.java` + `Terrain.java`）**：
     1. **「先完全刹死 → 下一刻才碎块 → 再还速度」的 1~2 刻延迟循环**：第 $N$ 刻后台求解器把地面当绝对刚体把载具**直接刹停（甚至弹回）**；第 $N+1$ 刻主线程 `Crash.hit` 才碎掉表层并调用 `pushAt` 把剩余速度还回去；`Terrain.apply()` 到第 $N+1$ 刻末尾才从求解器里挖掉这些格子。结果每钻一层都要经历「撞墙卡死 1 刻 → 碎块 → 猛抽一下进一格 → 又撞下一层卡死」，叠加每次碎块 9~21ms 卡顿，手感极其顿挫。
     2. **单刻钻深上限偏浅且缺少连续穿刺**：高速砸地时 `deep` 在单刻内被卡在浅层，没一次性按总动能挖出完整冲击坑深度，导致分多刻反复“啃”地面。
   - **建议修复**：
     - **一次按总动能沿速度方向挖穿/砸出连续凹坑 + 立即同步更新 `Terrain` 位图 + 当刻平滑衰减剩余速度**（不是刹死→下刻突兀反推，而是像陷入泥沙/砸穿土层一样按阻力连续减速进入，配合车头 `Dents` 凹陷和碎块飞溅）；
     - **碰撞破坏与撞击 LOD（按最近玩家距离 + `ServerLoad` 分 3 档）**：
       - **近距（< 32 格）**：完整精准破坏 + `Dents` 凹陷 + 火花/装饰碎块 + 声学。
       - **中距（32～96 格）**：`Crash.front` 从 4 角降为 1 中心采样、禁用装饰小碎片、批量静默写块 + 掉落物合并。
       - **远距（> 96 格）或高负载**：按冲击能量做粗粒度一次性坑洞/折损结算，不逐格 `destroyBlock`、不生掉落物、不裂小残骸、不做精细应力。
6. **核心原生支持高速旋转体气动（让螺旋桨 / 直升机旋翼 / 风车 / 明轮全部涌现）**
   - 现状：`Aero.model()` 把 `Colliders.Box` 压成 6 个轴对齐面会丢掉斜桨叶攻角，且 `Aero` 不沿径向切段积分，导致 `PropellerPart` 不得不关掉 `rotor.drag(0)` 自己手写叶素法。
   - 需求：
     1. `Aero.model()` 识别薄板形 `Colliders.Box`，保留其真实旋转法线直接走 `surface()` + `foil()`；
     2. 当刚体叶尖速度 $|\omega| R$ 显著高于平动速度时，自动沿径向切 3～4 段积分（通用叶素法）并做好 20 Hz 隐式角阻尼防抖；
     3. 旋转体产生持续强轴向气动力时，自动在反方向生成滑流风场（复用 `Aero.WAKES`），使手搭旋翼、风力发电机、明轮全部零专用代码涌现。
7. **【用户实机反馈・统一涌现原则】车内过载伤 & 通用「生物高速擦地摩擦伤」（不写死跳车特判）**
   - **核心设计原则**：不单独写「跳车惩罚」特判——空中跳车本身只继承速度不伤人；真正伤人的是**生物与固体表面的高速相对摩擦/撞击**，所有同类场景（跳车落地、爆炸甩飞擦地、大炮/传送门横飞贴地）共用同一条物理规则：
     - **通用生物切向擦地摩擦（`BasicImpacts` + 极薄触地钩子，可开关）**：任何生物触地/擦过固体表面时，若切向相对速度 $v_t$ 超过阈值（如 > `10 格/秒`），按**方块表面摩擦系数 $\mu$ × 超出速度**结算擦伤并触发**瘫晕状态**（滚地瘫倒几秒爬起）。由此自然涌现：高速跳车落石头/草地会滚地摔伤瘫晕，落**冰面**只滑行几乎不伤，落**水/空中开伞**无事；被爆炸或投石机横着甩出去也会自动生效。
     - **座位过载传递（唯一需要座位逻辑的部分）**：`Bodies.IMPACT` 中载具瞬时骤减速度 $\Delta v$ 超过阈值（如 `8 格/秒`）时，将过载传递给座位上的乘客（`Seats.of(e) == b`）扣血 + `Hud.shake`；极大过载（如 > `15~18 格/秒`）直接甩出座位并进入**瘫晕状态**。
     - **布娃娃按真实受力部位牵动（非罐头动画）**：触发瘫晕生成多关节布娃娃（头/躯干/四肢用 `Joints` 连接，继承角色当前姿态与速度）时，把撞击冲量或切向摩擦力**精准施加在最先接触/摩擦的那条肢体上**（例如手臂高速擦墙/擦地时，先给手臂施加反向摩擦冲量，躯干和双腿仍保留原惯性），通过肩/髋关节自然呈现「手臂先被拽住 → 带动肩膀拧转 → 整个人被牵倒翻滚」的真实物理连锁效果。
8. **【用户实机反馈】物理刚体高速撞水产生「水击冲击」+「表面张力」可选项（保留玩家跳水特色）**
   - **原则**：玩家和生物保留 MC 经典的「落水无伤」特色，只对**物理刚体（飞机、载具、船、方块体、轻小物体）**生效，并在服务端设置提供**「表面张力 / 水击强度」可选项**（支持开关与倍率调节）。
   - **机制（`Buoyancy` / `Aero` / `Crash`）**：
     - **高速水击**：刚体首次入水且竖直入水速度超过阈值（如 $> 10\text{～}12\text{ 格/秒}$）时，按不可压缩流体水击公式（$F_{\text{slam}} \propto \rho_{\text{water}} A v_n^2$）施加瞬时强反向冲量，触发 `Bodies.IMPACT`（拍水巨响 + 巨大水花）、外壳凹陷 `Dents` 与机身/船体结构破坏；小入射角高速掠水时自然涌现**打水漂 / 水上迫降滑行**。
     - **表面张力**：开启后轻小物体（按接触周长 $\gamma L$ 抗重力）可浮于水面不沉，入水破膜时增加表面阻力，与水击协同增强水面真实感。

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
