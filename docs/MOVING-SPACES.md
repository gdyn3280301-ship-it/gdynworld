# Valkyrien Skies 接入调查

[文档索引](INDEX.md) · 历史任务与停用方案 · 停用

保留第三方后端调查，不作为当前接入计划。

相关文档　[内置物理引擎与后端边界](PHYSICS-ENGINE-PLAN.md)

原来的 `MovingSpaces` 接口和旧场景物品已删（2026-12-23）。换算船上方块的坐标用 `BlockPiece`，见 [物体、零件和方块空间](BLOCK-SPACE-DESIGN.md)。下面只留调研。

## 1　Valkyrien Skies 2 调研，暂不实现

查阅 [官方项目版本](https://modrinth.com/mod/valkyrien-skies/versions)、[1.21 议题](https://github.com/ValkyrienSkies/Valkyrien-Skies-2/issues/1049) 和 [VSGameUtils.kt](https://github.com/ValkyrienSkies/Valkyrien-Skies-2/blob/1.20.1/main/common/src/main/kotlin/org/valkyrienskies/mod/common/VSGameUtils.kt)。调查时官方 Modrinth 列到 1.20.1 Fabric / Forge。本项目使用 1.21.1 NeoForge，[非官方移植](https://www.curseforge.com/minecraft/mc-mods/valkyrien-skies-2-0-unofficial/files/8897059) 不作为正式支持依据。没有安装 VS，没有添加依赖或运行时分支。

将来选定支持的发行版后只扩展物理层。下表是候选映射，须按目标版本核实，不能直接拿 1.20.1 的签名做二进制绑定。

* 归属查询对照 getShipManagingPos / getLoadedShipManagingPos。区分普通地形、已加载船、暂时找不到的船。未加载不能被当成普通地形。
* 服务器用 shipToWorld 与其逆变换，客户端用 renderTransform。验证缩放、局部法向、枢轴和包含角速度的点速度。如果存在非单位缩放，当前刚性 SpatialNode 不能直接表示，先显式拒绝不支持的情况。
* 注册表应按位置或实体的真实归属选择后端。引入版本化的后端标识、维度和原生船 ID，不能把所有 ID 强转成 UUID。当前 Sable 的 UUID 编码只在本版本快照内使用。
* 同时安装两个物理模组的兼容性未知。若两个后端同时认领同一位置，停止该次操作并输出诊断，禁止串联投影、双重积分或重复生成碰撞体。
* 独立验证静止、旋转、跨区块、船上玩家与岸上玩家、遮挡、渲染帧插值、卸载重载、ID 变化和无后端运行。机械连接、动力与力矩单独按能力接入。通用脚本不得调用特定模组的类或直接判断模组名称。
