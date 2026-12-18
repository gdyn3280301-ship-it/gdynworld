# Sable 2.0.6 接口调查

核对了 [NeoForge 发布包](https://modrinth.com/mod/sable/version/fg9dTRz9) 的 SHA-512、公开 Java 签名、模组元数据和对应 [版本源码](https://github.com/ryanhcode/sable/tree/mc1.21.1-2.0.6-neoforge)。除下列实测项目外，接口结论来自静态调查。

## 机械动力航空学联调

场景脚本使用[移动空间 API](MOVING-SPACES.md) 处理方块锚点、位姿、命中和放置。自动测试只在隔离目录使用测试方块，不对日常世界或既有建筑做装配、转移或刚体转换。

Minecraft 1.21.1，NeoForge 21.1.267。使用 [Create 6.0.10](https://modrinth.com/mod/create/version/UjX6dr61)、[航空学整合包 1.3.3](https://modrinth.com/mod/create-aeronautics/version/demX2roU) 和 [Sable 2.0.6](https://modrinth.com/mod/sable/version/fg9dTRz9)。整合包包含 Aeronautics、Simulated、Offroad，无需再安装内部模块。仅用于开发联调，主模组不直接依赖 Create。

在项目根目录运行以下 PowerShell 命令。前两行准备校验过的依赖，第三行跑独立测试服，第四行启动独立客户端并在标题界面完成验证后退出。最后一行才将 Create 和航空学放入日常 run/mods，重启生效。

```powershell
./test/sable/install.ps1
./test/sable/aeronautics.ps1
./gradlew.bat -I test/sable/smoke.gradle -PwithAeronautics sceneCheck runServer
./gradlew.bat -I test/sable/smoke.gradle -PwithAeronautics runClient
./test/sable/aeronautics.ps1 -Install
```

无后端对照可运行 `./gradlew.bat -I test/sable/smoke.gradle -PwithoutSable runServer`。两种配置共用 crystalTest 编译输出，必须顺序运行，避免一种配置编译时替换另一实例正在加载的测试类。两边都会通过脚本加载器注册场景装配器，用测试玩家放底座、加装、拆除并检查支撑方块。航空学环境额外检查真实子空间的旋转、地块身份、放置和机体遮挡。客户端标题测试只验证加载和脚本初始化，不能代替在航行中的船上操作。

日常客户端用 `./gradlew.bat runClient`。建议用独立世界搭建载具。撤销联调时关游戏，移走 `create-1.21.1-6.0.10.jar` 和 `create-aeronautics-bundled-1.21.1-1.3.3.jar`，保留原来的 Sable。含新增方块的存档应保留对应模组。

### 开发客户端启动诊断

一次航空学隔离客户端启动停在 NeoForge 的并行初始化错误页。按发生顺序查看 latest.log，Create 使用的 Registrate 首先抛出 `Found unused register callbacks`，随后 RegistryManager.revertToVanilla 在回滚过程中触发 `neoforge:swim_speed` 未绑定错误。最外层 ExceptionInInitializerError 不能用于定位具体模组。这一轮失败出现在场景客户端脚本加载之前。

同样依赖和配置重新启动可进入标题页。[另一项目对同类问题的记录](https://github.com/StonyTark1117/MagnetizationMod/blob/main/docs/compatibility/create-registrate-investigation.md) 观察到注册阶段的并发访问，本项目尚未直接捕获失败时的并发写入。NeoForge 的 config/fml.toml 中 maxThreads = 1 可用于对照早期加载并行度，恢复默认值为 -1。此设置不改变游戏物理步长，也不代表所有模组内部的异步任务都会串行执行。

新建航空学隔离客户端时，测试脚本默认写入 maxThreads = 1，已有配置和日常 run/config 保持原样。要复测默认并行加载，在 build/sable-smoke/aero-client/config/fml.toml 里设为 -1。

客户端在错误界面正常关闭时，Gradle 仍可能输出 BUILD SUCCESSFUL。隔离验收每次启动先将 scene-test/ready.txt 写为 pending，到达标题界面并完成场景脚本的加载、初始化和关闭后才写入 ready。退出时缺少本轮信号会让任务失败。

### 螺旋桨与刚体的分工

检查上述版本的发布包可见，航空学的 `BasePropellerBlockEntity` 继承 Create 的 `KineticBlockEntity`，根据动力转速更新桨速并提供推力。Sable 的 `BlockEntitySubLevelPropellerActor.applyForces` 取缩放后的推力，按方向和作用点提交给 `PROPULSION` 力组的 `applyAndRecordPointForce`。物理管线处理刚体运动与约束，`RigidBodyHandle` 可取线速度和角速度。

场景物品示例采用独立盒体，未自动获得方块子世界的桨和机翼行为。脚本实现连续推进时按物理步长计算冲量 J = F Δt，统一到接口所需的坐标系。避免对同一份推力既调用物理接口又手动改速度。平均加速度可用同一参考系中两个速度样本之差除以实际模拟时间，包含碰撞和约束的影响。

## 开发环境

主模组将 Sable 声明为双端可选依赖，安装时最低版本 2.0.6。运行 [安装脚本](../test/sable/install.ps1) 将固定版本放入主项目的 run/mods。重复运行会校验 SHA-512。常规 runClient 和 runServer 共用该目录。移走这一个 jar 即可撤销安装。独立扩展目录和发布包不自动安装。

在项目根目录运行以下命令。后三项通过测试专用 Gradle 初始化脚本隔离游戏目录，使用 build/sable-smoke 下的临时环境。客户端加载示例场景脚本并在标题画面自动退出。

```powershell
.\test\sable\install.ps1
.\gradlew.bat -I test/sable/smoke.gradle sceneCheck
.\gradlew.bat -I test/sable/smoke.gradle runServer
.\gradlew.bat -I test/sable/smoke.gradle -PwithoutSable runServer
.\gradlew.bat -I test/sable/smoke.gradle runClient
```

sceneCheck 用脚本实际产生的事件数据检查增量、插值、拆分、重新挂载、迟到恢复和移除，无需打开游戏窗口。其余三项检查 GameTest 的通过数和 SABLE_SMOKE 日志。仅凭 Gradle 成功退出无法判断游戏是否正常启动。

脚本可调用 [MovingSpaces](../src/main/java/com/gaodynasty/gdynworld/api/physics/MovingSpaces.java) 的 available、worldPosition 和 distanceSquared。输入是世界位置或 Sable 存储区中的绝对位置，例如子空间方块中心。请勿传入 GLB 骨骼相对偏移。投影仅用于显示、测距等世界空间计算，原始方块坐标仍用于读取方块。

* 在 NeoForge 21.1.267 的 GameTest 专服中，质量 2 的独立盒体接受水平冲量 4，8 刻后 X 从 8.5 到 9.3，速度为 2，移除成功。实际组装一块石头后，子空间存储位置投影回 (40.5, 80.5, 8.5)。无 Sable 时世界坐标原样返回，距离测试通过。
* 初次随机远坐标的盒体位移断言失败，换为原点附近明确加载的区块后通过。坐标精度和加载状态尚未分开验证。无 Create 时 Sable 记录 Unknown block: create:flywheel，未阻止上述测试。尚未验证多人站立、自由行走、持久化或渲染模组联用。

* 隔离客户端已加载到标题画面，MovingSpaces.available() 返回 true。内嵌 Veil 4.3.2 的 veil:light/indirect_sphere 计算着色器报告 readonly 编译错误，尚未验证对应光照效果。此测试没有加载 Iris、Sodium、Distant Horizons，不代表组合兼容。

## 临时刚体接口

在 [铰链示例](../examples/sable/README.md) 中，hinge 使用 Sable 的 GenericConstraintConfiguration 锁住三个平移轴和两个旋转轴。两个局部坐标架共享同一个世界轴心，局部 X 轴对齐脚本指定的世界轴。脚本传入角度，适配器转换为弧度。servo 是位置伺服，尚未暴露恒速电机。专服测试沿世界 Y 轴驱动两个盒体，目标 65°、限位 ±30°，24 刻后角度约 30.0004°，两侧轴心间距约 0.0000034 格。

PartRay 的交互选区使用节点的局部盒，独立于 Rapier 求解器。客户端做准星预览，服务端按玩家的实际视线复算。演示脚本只提交玩家自身这一组。场景测试验证旋转、最近命中、距离截断、重复键拒绝，以及最大示例组的 NBT 大小。专服测试验证实体和方块遮挡。测试用生物必须处于实体查询已能找到它的区块。物品拾取仅有 [设计草案](COMPONENT-PICKUP.md)。

服务端 [RigidBodies](../src/main/java/com/gaodynasty/gdynworld/api/physics/RigidBodies.java) 提供盒体、姿态读取、局部冲量、偏心冲量和固定连接。用 RigidBodies.available(level) 检测当前维度的 Rapier 管线，不能只根据坐标投影可用性推断。资源由 ScriptBase 挂载管理，关闭时解除连接并撤销登记。固定部件优先用变换层级，只有要分离或参与独立碰撞的部件才值得创建刚体。

隔离专服加载了 [RigidPair](../examples/sable/README.md) 外部脚本。两个质量均为 2 的盒体间距 2 格，仅对第一个施加 8 的水平冲量，8 刻后两者 X 均增加约 0.8 格。测试覆盖连接所有者过期、单端关闭、宿主撤销、重复关闭和未加载区块回收。未进行多人视觉验收。

## 两种对象有不同的职责

| 能力 | 独立盒状刚体 | 方块子空间 |
|---|---|---|
| 入口 | [BoxPhysicsObject](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/api/physics/object/box/BoxPhysicsObject.java) 和 [addObject/removeObject](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem.java#L610) | [assembleBlocks](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/api/SubLevelAssemblyHelper.java) 或 [SubLevelContainer](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/api/sublevel/SubLevelContainer.java) |
| 运动 | 位姿、半尺寸、质量。Rapier [创建动态长方体](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/sable_rapier/src/main/rust/rapier/src/boxes.rs)，开启 CCD，摩擦系数写为 0.45 | 按已有方块计算质量、惯量和质心，有追踪、区块和加载票据 |
| 玩家站立和点击 | 未找到自动接入。由适配层处理，物理盒本身没有 MC 实体 ID | [玩家碰撞](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/sublevel/entity_collision/SubLevelEntityCollision.java#L99) 查询子空间及方块形状。[准星](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/mixin/clip_overwrite/BlockGetterMixin.java#L102) 走方块射线 |
| 生命周期 | 活动时调用 updatePose 再读取位姿。卸载会移除底层句柄，须另建稳定 ID、状态同步和恢复逻辑 | [序列化器](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/sublevel/storage/serialization/SubLevelSerializer.java#L82) 保存 user_data。存自定义标识、版本和配置引用，另行验证客户端同步、拆分和重组 |

### 已确认的边界

* [空子空间清理](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/api/sublevel/SubLevelContainer.java#L153) 依据 [MassData.isInvalid](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/api/physics/mass/MassData.java)。质量非正或缺少质心会触发清理。仅分配子空间再挂一个 GLB 无法保证存活。
* [Rapier 方块碰撞烘焙](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/sable_rapier/src/main/java/dev/ryanhcode/sable/physics/impl/rapier/collider/RapierVoxelColliderBakery.java#L69) 允许 BlockSubLevelCollisionShape 提供多盒 VoxelShape，按方块状态处理并裁至单格。不能靠一个方块伸出整片甲板。玩家碰撞还要提供普通 getCollisionShape，准星还要考虑 getShape 和遮挡。标签源码里仅找到 BlockSubLevelDynamicCollider.buildBoxes 声明，未发现调用点。
* [PhysicsPipeline](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/api/physics/PhysicsPipeline.java) 有 addBox、addRope、子空间和运动学结构入口。ArbitraryPhysicsObject 是生命周期接口，未发现通用凸包、任意三角网格或单刚体多盒上传入口。[KinematicContraption](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/api/sublevel/KinematicContraption.java) 也依赖 BlockGetter 和质量数据。多个刚体用固定约束连接仍会有多个刚体的成本。
* [RigidBodyHandle](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/api/physics/handle/RigidBodyHandle.java) 支持作用点冲量、角冲量、速度读取、速度增量和传送。持续力按 [物理子步](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/api/event/SablePrePhysicsTickEvent.java) 的秒数计算 J = F × dt，避免每子步重复施加整刻冲量。[约束](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/sable_rapier/src/main/java/dev/ryanhcode/sable/physics/impl/rapier/RapierPhysicsPipeline.java#L523) 包括固定、转轴、自由和通用类型。注意 [锚点校验](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/api/physics/constraint/PhysicsConstraintConfiguration.java)，子空间锚点使用 plot 坐标。
* [盒体质量数据](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/common/src/main/java/dev/ryanhcode/sable/api/physics/object/box/BoxPhysicsObject.java#L149) 的 Java 惯量矩阵没有使用半尺寸。长条物体的角响应要对照原生模拟验证，不要用这个矩阵预测精确转动。

## 建议的最小验证顺序

1. 单独测试环境使用 MC 1.21.1、NeoForge 21.1.267。发布包要求 NeoForge ≥21.1.228，声明与低于 0.8.12-alpha.2+mc1.21.1 的 Sodium 冲突。先测纯 NeoForge，再测 Sodium 0.8.15、兼容的 Iris 和项目渲染。Create 为可选依赖。
2. 创建一个独立盒体，施加偏心冲量，采集位姿驱动 GLB。测两客户端观察、跨区块卸载、恢复和脚本重载。单独记录准星和玩家碰撞，不能把刚体间碰撞视为角色站立成功。
3. 在专用测试世界组装一块有质量的 3×3 甲板。先用普通方块验证旋转时多人行走、放置、右键、离开重进和重启，再换通用不可见代理方块。严禁对正式地图直接试验组装或清空。
4. 由外部脚本定义 GLB 节点、拼装、交互体和设备行为。服务端用逻辑姿态验证距离、遮挡及命中。角色站立几何、刚体几何、准星几何分别验证。每个物体只有一个运动权威，脚本通过适配层施力，视觉插值不反写物理。
5. 若要求底层零方块且玩家自由行走，需另做角色与运动平台接触、参考系切换和网络校正，或向上游申请扩展。接入前核查 [许可证](https://github.com/ryanhcode/sable/blob/mc1.21.1-2.0.6-neoforge/LICENSE.md) 的用途与分发条款。
