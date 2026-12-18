# 领主纪元场景试玩

使用 Minecraft 1.21.1、NeoForge 21.1 和 Java 21。关闭游戏，先移出旧版核心 JAR，再把压缩包中的 mods 和 gdynworld 两个目录合并到游戏目录。联机时双方更新核心，服主安装 gdynworld 下的脚本包。无需创造附属、机械动力或 Sable。

已经在 local 安装过 examples/sable 的开发实例请直接使用原有脚本，避免重复注册。试玩包没有木棍触发的刚体示例。

开启命令并切换到创造模式。在开阔处选一块实心方块，右键顶面放置。潜行右键移除。

- `/lordera give @s demo:lock_tool` 取得三槽锁。退后两格正对锁面，瞄准青色滑块，按住右键上下移动视角，金色表示正在拖动。松开吸附。左中右从下往上数第 2、4、3 档开锁。
- `/lordera give @s demo:assembly_tool` 取得装配器。对准模块的青色标记右键拼接，潜行右键从末端依次拆除。

工具不改变已有建筑。场景临时存在，闲置五分钟或区块卸载后清理。退出游戏后移出 gdynworld/packs/scene_demo 即可卸下示例。
