# 两骨蒙皮最小示例

直接使用 [two_bones.glb](assets/models/two_bones.glb)。这是一个 2352 字节的独立 GLB 2.0 文件，包含 10 个顶点、8 个三角形、一个青绿色材质、一个 skin 和一个两秒循环动画 Bend。无需额外贴图或 Blender 插件。

## 查看效果

将本目录的 assets 与 server_scripts 分别合并到游戏实例的 gdynworld/packs/local/ 同名目录，启用默认关闭的玩家脚本 [TwoBones](server_scripts/TwoBones.java)，切换第三人称。模型绑在 BODY 旁边。第一秒下端固定，上半段绕中点弯曲 60°，第二秒回到直立。关闭挂载即可撤掉。也可直接把 GLB 导入 Blender 检查骨架。

## 对齐导出参数

| 项目 | 约定 |
|---|---|
| 节点 | 0 为网格 Ribbon，1 为 Root，2 为 Root 下的 Hinge |
| 关节表 | skin.joints = [1, 2]，顶点索引 0 指 Root，索引 1 指 Hinge。这里填关节表槽位，不能直接填场景节点编号。 |
| 绑定 | 网格在原点，Hinge 沿局部 Y 平移 0.5，两个逆绑定矩阵为单位阵和沿 Y 平移 −0.5 的矩阵。按列存储。 |
| 顶点 | JOINTS_0 为非归一化 UNSIGNED_BYTE VEC4，WEIGHTS_0 为 FLOAT VEC4。Hinge 的五排权重依次是 0、0.125、0.5、0.875、1，剩余权重由 Root 承担。 |
| 调色板 | 每个槽的矩阵等于对应关节世界矩阵乘逆绑定矩阵。渲染器已做 Y、Z 轴翻转。每顶点最多使用四个权重，权重和必须为有限正数。 |
| 动画 | 在 0、1、2 秒分别绕 Hinge 局部 Z 轴旋转 0°、60°、0°。旋转四元数按 x、y、z、w 存储。 |

项目的 [三档羽翼](../aurora-wings) 也是蒙皮资产，可用于对照复杂骨架。0.3.2 已支持整数 JOINTS_0，包括 UNSIGNED_SHORT。请保留 Blender 的整数输出，转为 FLOAT 会被拒绝。

## 重建和验证

在仓库根目录执行 `python examples/glb-skin-minimal/generate.py`，只依赖 Python 3 标准库，会重新生成同名 GLB。[GlbSkinCheck](../../test/model/GlbSkinCheck.java) 使用实际解析器验证绑定、混合权重、弯曲和回正的顶点位置，并检查两种整数关节类型与无效资源的报错。
