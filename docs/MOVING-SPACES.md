# 移动空间与场景物品

## 上层约定

脚本只引用 api.physics 和场景脚本库，不导入第三方模组类。普通世界、已装配的 Sable 子空间共享下列入口。现有建筑和蓝图不参与装配，禁止自动扫描、搬移、转换或添加刚体。点击一个方块只读取锚点。玩家事先用航空学创建的移动平台可以作为参照物。

| 需求 | 入口及坐标约定 |
|---|---|
| 玩家命中方块 | MovingSpaces.pickBlock(player, reach, partial) 返回方块参照、方块局部面、世界命中点。不可直接拿命中点的数值与眼睛相减 |
| 已知方块 | MovingSpaces.anchor(level, block) 传方块存储地址。Anchor.block 用于读取方块状态。不要先把地址转换到世界再查方块 |
| 服务器姿态 | Anchor.sample(level, root, -1) 把方块中心和旋转写入根节点。失败时暂停或回收，不能以存储地址代替世界坐标 |
| 客户端显示 | Anchor.sample(level, root, partialTick) 取渲染姿态，没收到对应平台时暂不画。场景只同步本地部件，禁止再给平台叠加第二层位置插值 |
| 局部点和朝向 | SpatialNode.toWorld / toLocal 变换点，worldRotation 变换方向。局部偏移与绝对地址分开 |
| 放置 | Anchor.canPlace 检查以支撑方块各轴为基准的局部盒。旋转平台对外界障碍采用保守包围盒，狭窄处可能拒放。模板另查自己的插槽和占用 |
| 距离与部件选中 | MovingSpaces.distanceSquared 用于世界点或绝对存储点。SceneObjects.pick 共用一条 PartRay，按最近命中处理 |

Anchor 的编码只用于已按维度分发的临时场景快照。平台移除、同一地块被不同身份复用、客户端还没收到平台时拒用旧锚点。重启存档、迁移、跨维度追踪另行设计。物理刚体可用性与坐标变换可用性分开。

## Valkyrien Skies 2 调研，暂不实现

查阅 [官方项目版本](https://modrinth.com/mod/valkyrien-skies/versions)、[1.21 议题](https://github.com/ValkyrienSkies/Valkyrien-Skies-2/issues/1049) 和 [VSGameUtils.kt](https://github.com/ValkyrienSkies/Valkyrien-Skies-2/blob/1.20.1/main/common/src/main/kotlin/org/valkyrienskies/mod/common/VSGameUtils.kt)。调查时官方 Modrinth 列到 1.20.1 Fabric / Forge。本项目使用 1.21.1 NeoForge，[非官方移植](https://www.curseforge.com/minecraft/mc-mods/valkyrien-skies-2-0-unofficial/files/8897059) 不作为正式支持依据。没有安装 VS，没有添加依赖或运行时分支。

将来选定支持的发行版后只扩展物理层。下表是候选映射，须按目标版本核实，不能直接拿 1.20.1 的签名做二进制绑定。

* 归属查询对照 getShipManagingPos / getLoadedShipManagingPos。区分普通地形、已加载船、暂时找不到的船。未加载不能被当成普通地形。
* 服务器用 shipToWorld 与其逆变换，客户端用 renderTransform。验证缩放、局部法向、枢轴和包含角速度的点速度。如果存在非单位缩放，当前刚性 SpatialNode 不能直接表示，先显式拒绝不支持的情况。
* 注册表应按位置或实体的真实归属选择后端。引入版本化的后端标识、维度和原生船 ID，不能把所有 ID 强转成 UUID。当前 Sable 的 UUID 编码只在本版本快照内使用。
* 同时安装两个物理模组的兼容性未知。若两个后端同时认领同一位置，停止该次操作并输出诊断，禁止串联投影、双重积分或重复生成碰撞体。
* 独立验证静止、旋转、跨区块、船上玩家与岸上玩家、遮挡、渲染帧插值、卸载重载、ID 变化和无后端运行。机械连接、动力与力矩单独按能力接入。通用脚本不得调用特定模组的类或直接判断模组名称。
