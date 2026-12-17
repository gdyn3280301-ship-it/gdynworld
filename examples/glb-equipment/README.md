# GLB 左右手与披风定位

[测试标架](assets/models/grip_rig.glb) 有三个独立动画节点。每四秒循环一次，橙色右手先抬起，蓝色左手随后抬起，金色披风根部向背后移动，最后全部复位。标架显示在原版身体旁，便于看清装备跟随哪个节点。

## 安装和检查

1. 把此目录中的 assets、server_scripts、client_scripts 合并到游戏实例的 gdynworld/packs/local/，保留子目录结构。脚本使用 local:models/grip_rig。换包时同步修改 [GripRig.java](server_scripts/GripRig.java) 的资源前缀。
2. 重载后用脚本法杖潜行右键自己，开启默认关闭的 GripRig。切第三人称，双手各拿不同物品，观察物品是否随对应色标一起移动。切换惯用手后两件物品应交换位置。查看披风需账号本身有可见披风，并卸下鞘翅。
3. 将 [BodyEquipment.java](client_scripts/BodyEquipment.java) 里的 Grip_R 暂改成不存在的节点并重载。右手应回到原版位置，左手和披风仍跟随标架。恢复节点名后关闭 GripRig，标架消失，手持与披风恢复原版。

## 接自己的角色

关闭 GripRig 后，将 BodyEquipment 里的 demo:body 对齐角色的 ScriptModel ID。使用自己的节点名，每档 LOD 保留同名且唯一的节点。示例中 Grip_R、Grip_L、CapeRoot 均为单位缩放。绑定参数依次为槽位、节点、局部偏移（三轴，单位格）、旋转（三轴，单位度，组合顺序 Z·Y·X）、统一缩放。RIGHT_HAND 和 LEFT_HAND 指角色自身左右，主副手由原版分配。示例偏转角适用于本标架，其他骨架导出轴向不同时需要调整。

运行 `python examples/glb-equipment/generate.py` 可重建标架。[GripRigCheck](test/GripRigCheck.java) 检查五个关键时刻的节点位置。[GlbEquipmentCheck](test/GlbEquipmentCheck.java) 检查图层顺序、三个注入点、脚本注册、回退和清理，独立 JVM 需启用 `-ea`。
