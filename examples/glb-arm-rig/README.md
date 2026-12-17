# 随动机械副臂

把本例的 `server_scripts`、`client_scripts` 和 `assets` 三个目录合并到 `gdynworld/packs/local/`。运行环境需含 `GlbAnimation.Control.rotateNode`、`pitch` 和 `yaw`。如改装其他包，将 [AuxArm.java](server_scripts/AuxArm.java) 中的 `local:` 换成对应包 ID。

1. 重载并开启默认关闭的玩家脚本 AuxArm，切第三人称。右肩外侧多出一条白陶瓷、铜环和青色指示灯的机械副臂，保留原版手部。
2. 在角色的实体右手拿烈焰棒。惯用左手的玩家应放在副手。保持可见时副臂约 5 刻举起，跟随视线转动。收起烈焰棒，约 7 刻复位。中途切换可平滑反向。
3. 在两名玩家之间切换观察，确认姿态独立。关闭 AuxArm 撤下模型。该示例只驱动第三人称姿态，无射击逻辑。

## 节点与轴向

模型用四个刚性节点，尺寸单位为格。每段原点是自己的关节轴心。父子链为 `upper_r → fore_r → hand_r → muzzle_r`。从肩到肘、从肘到腕、从腕到枪口，分别沿父节点局部 −Y 偏移 0.36、0.33 和 0.21。枪口标记自带 −90° X 旋转，使插槽局部 −Z 沿枪管指向外侧。

[AuxArmPose.java](client_scripts/AuxArmPose.java) 每次采样按实体游戏时间平滑更新抬臂权重。各关节采用局部角度增量，复合顺序 Z·Y·X。模型下垂轴 −Y 绕 X 旋转 −90° 后指向 +Z，经渲染器的 Y/Z 翻转后朝向角色前方。肩部水平角取原版头部 yaw 的相反数，限制在 ±40°。举起时肩部 X 角为 −60° 加俯仰，肘部弯曲 −42°，腕部补偿 +12°，三者之和为 −90° 加俯仰。俯仰限制在 −45° 到 +55°。可用 `ClientBones.socket(player, "demo:aux_arm", "muzzle_r")` 读取枪口位置和方向，首次或未渲染时允许返回 null。

运行 `python examples/glb-arm-rig/generate.py` 可用 Python 3 标准库重建本例 GLB。无需外置贴图、蒙皮和预烘焙动画。
