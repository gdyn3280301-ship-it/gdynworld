# Movement · 可行走平台与 GLB 碰撞壳

把本目录的 `server_scripts`、`client_scripts`、`assets` 放在测试游戏的 `gdynworld/packs/local` 下，并把 `lang` 的键合并到同名语言文件。创造模式主手拿原版时钟，在空旷处按一下潜行，低头看蓝色平台和橙色护栏。飞行时也可触发。副手拿下界石英再生成则显示 GLB 斜坡。关闭飞行后可站上去，平台等待 50 刻后旋转和升降。松开潜行再按一次移除，离开 64 格、换维度或退出创造模式也会清理。F3+B 可额外查看绿色盒子和蓝色网格线框。

客户端脚本 `MovingDeckView.java` 在生成时收到平台 ID，用 `Colliders.sample(level, id, draw.partialTick())` 绘制。客户端在本地玩家移动前统一应用平台位姿，平台与相机共用同一刻的插值区间。渲染脚本无需再次平滑或额外移动玩家。该示例面向本地试玩，仅通知当时正在追踪创建者的玩家及创建者本人。新加入的观察者或重新加载客户端脚本后需要重新生成平台。示例不创建方块，不修改建筑。

## 第三阶段试玩

在开阔平地上，主手拿时钟，副手拿**红砖物品**（`minecraft:brick`），按一下潜行。蓝色平台在前方 3 格生成，等 50 刻后手持时钟即可沿视线的水平方向行驶。切走时钟暂停，拿回后继续，再按潜行移除。可以先切走时钟、走上平台，再拿回时钟驾驶。方块不会被拆除或转成物理结构。

可以对着墙斜行，或在路上放下半砖测试抬升。示例忽略树叶，悬浮行驶，没有重力和自动下台阶。自动上台阶需要当前底面有支撑。示例车体宽 4 格，右侧有护栏，低顶或侧墙都可能影响通行。示例控制器见 [BlockDrive.java](server_scripts/demo/BlockDrive.java)。

## 复查坡顶和潜行

用下界石英生成坡道，随后把主手时钟切换成空手，避免再次潜行时移除示例。走到护栏旁的平面，等平台开始旋转和升降，再转身连续走下坡。经过坡顶时观察是否退回上一步。按住潜行继续走到最低端，脚下还有支撑时应能前进，超出边缘前应停住。松开潜行后可以正常走出边缘。

## 服务器脚本

```java
var pose = new Colliders.Pose(center, new Quaterniond().rotationZ(Math.toRadians(15)));
var handle = Colliders.create(this, level, Colliders.box(6, .25, 3),
        pose, Colliders.Motion.KINEMATIC);
handle.moveTo(new Colliders.Pose(center.add(0, .05, 0), pose.rotation()));
```

- `this` 是已挂载的 ScriptBase。注册、读取、排队和释放在本维度的服务端游戏线程执行。句柄不可持久化，`close()` 可重复调用。卸下、热重载替换、维度卸载、关服都会释放。独立场景物品销毁时也要主动关闭，已有 SceneObject 可用 `track(handle)`。
- 位置和尺寸用格。Box 参数为全长、全高、全宽，原点在中心。父变换和子盒的局部变换都使用四元数 XYZW，构造时归一化。JOML 的旋转方法用弧度。一个 Shape 含 1 至 64 个盒，每条边至少 .001 格，每个盒的外接球必须落在根节点半径 64 格内。可复用不可变 Shape。
- `STATIC` 在创建时固定，`KINEMATIC` 接受 `moveTo`。同一刻只保留最后的目标，下一次 LevelTickEvent.Pre 尝试提交。用 `pose()` 读取实际位姿。单步平移长度加最大半径乘旋转角超过 32 格会拒绝。分步运动遇到无法挤出的实体会停在上次已提交位置，`blocked()` 为真。控制器应基于已提交位姿调整下一步，不要累计追赶远处目标。
- 玩家和活体可站在盒子、凸包和三角面上。斜面法线 Y 至少 .65 才可行走。平台按接触点的局部变换携带实体，玩家朝向不随平台强转。服务端按尚未确认的平台转动换算玩家步行方向。潜行探测会保留原版和 Sable 的支撑结果，另检查动态表面。旁观、乘坐、穿墙和 Sable 正在携带的实体跳过。载体本身不会自动避开地形。请在无交叠处创建，避免重复注册原版或 Sable 已有碰撞。
- 初次进入任一覆盖区块的追踪范围时发送完整定义，移动后发送新位姿，失去最后一个追踪区块或关闭时撤销。实例 ID 在当前进程内唯一。脚本显示模型时把 `handle.id()` 放入自己的场景描述，在客户端渲染线程调用 `Colliders.sample(level, id, partialTick)`，范围外返回 null。不要再启动另一套独立的平滑时钟或每刻手动传送玩家。
- 开发客户端和服务端须同时更新，网络注册版本为 12。此前已打包的 0.3.6.5 不含此 API。旧版飞船的高度表、手动禁用重力和位置修正不会自动迁移。

## Sable 移动结构

安装 Sable 2.0.6 且当前维度使用 Rapier 时，示例会为甲板和护栏分别注册运动碰撞面。把一个单独用于测试的 Sable 方块放到甲板上方，释放后它应能落在甲板上并随平台升高，移除平台后应继续下落。不要拿现有建筑做组装测试。

在服务端用 `body.addRigidSurface(localOrigin, cells)` 显式声明供刚体求解器使用的形状。每个 `BlockPos` 是相对 `localOrigin` 的格子起点，`BlockState` 只提供形状模板。坐标、旋转跟随碰撞体实际提交的姿态。关闭碰撞体或卸载脚本时一并注销。未启用 Sable Rapier 时返回 false，原有玩家和生物碰撞仍保留。

```java
var cells = new java.util.HashMap<BlockPos, BlockState>();
var plate = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 3);
for (int x = -2; x < 2; x++) for (int z = -2; z < 2; z++)
    cells.put(new BlockPos(x, 0, z), plate);
body.addRigidSurface(new Pose(new Vec3(0, -.125, 0)), cells);
```

三层雪的碰撞高度是 0.25 格。此处只在内存里构造形状，不放置雪，也不改动世界方块。每个碰撞体最多 16 个刚体碰撞面，每面最多 4096 个非空气、无方块实体的格子，外包体积最多 16384 格。朝向可任意旋转。Sable 的移动结构使用这些形状，玩家仍使用精确的原始几何体。当前不会把任意 GLB 自动转成 Sable 形状。示例斜面使用倾斜的薄板，低端用一段共面的薄板补齐非整数长度，护栏厚度近似。平台由脚本驱动，碰撞不会让平台自身被撞飞。

## 世界方块查询

在服务端主线程调用 `com.gaodynasty.gdynworld.api.physics.BlockMotion`。已有碰撞体直接复用其已提交的几何体。尚未创建实例时可用静态方法，例如生成前用零位移检查初始重叠。

```java
var policy = new BlockMotion.Options(.6, (pos, state) ->
        state.is(BlockTags.LEAVES) ? 1 : state.is(Blocks.HONEY_BLOCK) ? .4 : 0);
var clearance = BlockMotion.sweep(level, shape, pose, Vec3.ZERO, policy);
var stop = body.sweep(requestedDelta, policy);
var route = body.slide(requestedDelta, policy);
if (route.ok() && !route.path().isEmpty()) {
    var start = body.pose();
    body.moveTo(new Pose(start.position().add(route.path().getFirst()), start.rotation()));
}
```

- `sweep` 截止到首次接触，`slide` 去除指向障碍的位移分量，最多迭代 6 次。自动抬升检查脚下支撑、上方净空、水平通路和落点，只有前进更远才采用。高度参数单位为格，取值 0 到 2，0 关闭。默认 `BlockMotion.SOLID` 阻挡所有有碰撞形状的方块。
- 过滤器是无副作用的查询，每个候选方块在一次查询中最多回调一次。返回 0 阻挡、1 忽略，中间值表示首次接触减速方块后保留的剩余位移比例。连续方块在同一条滑行路径上仅减速一次。空碰撞形状不参与计算。
- `contacts()` 提供方块坐标、朝外单位法线、当前分段内的命中比例和过滤结果。`path()` 是相对起点的累计位移列表，`delta()` 是最终位移。不要把台阶路线压成一次斜向穿越，也不要在同一刻连续调用 `moveTo`，后一次会覆盖前一次。示例将路线分刻执行，并复查新放置的障碍。
- `OK` 表示成功求解，可能被完全挡住。`OVERLAP`、`UNLOADED`、`LIMIT` 分别表示初始重叠、扫掠区域未加载和超过预算，返回空路径。每次查询最多扫描 262144 个带边缘余量的方块位置和 32768 个形状子盒。大模型应拆分碰撞壳。
- 单次平移不超过 32 格，朝向保持固定。支持以任意初始旋转查询盒子、组合体、凸包及三角壳，旋转过程的扫掠尚未实现。这里只查询当前世界的方块碰撞形状，不会强制加载区块，也不替代实体携带、Sable 子空间求解或世界边界约束。

## 精细碰撞壳

在 Blender 里保留可见模型，另建低面数碰撞节点，同一个 GLB 一起导出。按 **节点名** 识别前缀，大小写不敏感，仅隐藏标注了前缀的网格，未标记的孩子仍可显示。参考 `deck.glb` 的三个碰撞节点。

| 节点示例 | 作用 |
| --- | --- |
| COL_BOX_Landing | 节点局部包围盒，支持旋转、缩放和镜像。含剪切的矩阵改用凸包。 |
| COL_MESH_Deck | 双面三角壳，支持斜坡、舱内、多层甲板和镂空。单个面没有实体厚度。 |
| COL_CONVEX_End | 按顶点计算实体凸包。为凹槽或舱门拆分多个凸包，单个凸包会填平凹处。 |

```java
var shell = Colliders.fromGlb("local:models/deck");
var lift = Colliders.create(this, level, shell, new Colliders.Pose(center),
        Colliders.Motion.KINEMATIC);
lift.moveTo(rootNode);   // 每刻在脚本更新完 SpatialNode 父链后采样
```

- 读取活动场景的绑定姿态，glTF +Y 朝上。导入应用父子节点 TRS 或 matrix。只支持内嵌 BIN 的三角形图元，POSITION 为 FLOAT VEC3，可使用无符号 8/16/32 位索引。碰撞节点不能带蒙皮、稀疏访问器或变形目标。客户端单独播放的骨骼动画不会驱动物理。
- 需要独立控制舱门时可用 `Colliders.fromGlb(bytes,"COL_MESH_Door")` 单独提取。返回模型根空间几何，包含绑定姿态，传入根变换和相对于绑定姿态的增量，避免重复乘节点变换。不要再为同一舱门注册完整壳。将读文件与解析放在初始化阶段，资源变更后重新创建。
- 脚本也能直接创建 `Colliders.mesh(points, faces)`、`Colliders.convex(points)` 和 `Colliders.heightfield(origin, spacing, heights)`，用 `Colliders.combine(...)` 组合。高度样本按 [z][x] 排列，单位格。以双线性插值细分，三角面高度误差最多 1/128 格。超限请切块。
- 每组至多 64 个部件，总计 8192 个点、8192 个三角面，单凸包最多 128 个不同点。GLB 文件上限 16 MiB，导入预算按所选碰撞图元的原始点和三角面计。视觉网格、材质、贴图不会进入移动同步包。进入视野按实例发一次形状，之后仅更新变化的位姿。
- 共享同一份 Shape 可复用局部三角面 BVH。角色离开时继承最后一个有效携带刻的实际位移速度，含偏心旋转产生的切向速度。飞行、换支撑或主动卸下不会额外施加冲量。

## 验证

以下命令使用隔离目录。混装客户端先通过 `test/sable/mixed.ps1 -Install` 准备开发依赖。

```powershell
./gradlew.bat -I test/sable/smoke.gradle -PwithoutSable runServer
./gradlew.bat -I test/sable/smoke.gradle -PwithAeronautics movementCheck runServer
./gradlew.bat -I test/sable/smoke.gradle -PwithAeronautics -PmixedRender -PexpectedPipeline=ON -PplatformSmoke runClient
```

服务端检查 GLB 层级、双层斜坡、连续下坡、潜行上下坡与边缘停车、旋转坡面上的脚底高度与局部位置、接缝、侧面、顶面、底面、旋转、升降、离地惯性、墙边挤压、顶住天花板时停机和脚本解绑。客户端在 F3+B 下检查实际区块追踪、网格携带位置、被动移动时的走路计数、每刻起点／中点／终点的脚底与平台高度以及解绑清理。随后给本地玩家施加水平速度，在旋转升降的 GLB 上连续走 46 步，中段按住潜行，检查每步位移、脚底高度和最终两端局部坐标。服务端日志应出现 `PLATFORM_SNEAK`，客户端日志应出现 `PLATFORM_SMOKE` 和 `PLATFORM_DESCENT`。
