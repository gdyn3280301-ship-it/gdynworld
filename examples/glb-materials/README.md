# 极光羽翼 · 五通道外置材质

本例包含完整的三档蒙皮模型和四张 64×64 PNG，直接用当前开发版即可。三档模型都保留了原羽翼骨骼、Soar 动画与节点。

## 体验与改色

1. 将本目录下的 `assets` 和 `server_scripts` 合并到游戏实例的 `gdynworld/packs/local/`。如果换包，将 [MaterialMaps.java](server_scripts/MaterialMaps.java) 里的 `local:` 一起换为对应包 ID。
2. 重载脚本，关闭原有的 AuroraWings 挂载，启用默认关闭的 MaterialMaps 玩家脚本，切第三人称。预期能看到蓝紫渐变羽片及亮青色条纹。
3. 替换 `assets/maps/crystal.png` 可以改基础色，亮纹颜色由 `crystal_glow.png` 决定。等资源同步完成再观察，模型不必重导。调整脚本中的三个发光强度可分别控制 Crystal、Aurora 和 LightStrip。
4. 用 `/glbdebug self` 观察实际渲染路径，用 `/glbdebug lod 0`、`/glbdebug lod 1`、`/glbdebug lod 2` 分别检查三档，最后 `/glbdebug off`。法线、金属粗糙度与遮蔽需 GPU 路径。移除效果时关闭 MaterialMaps。

## 贴图约定

| 文件 | 脚本方法 | 采样 |
|---|---|---|
| crystal.png | albedo | RGB 基础色 |
| crystal_normal.png | normal | RGB 切线空间法线 |
| crystal_orm.png | occlusion | R 环境遮蔽 |
| crystal_orm.png | metallicRoughness | G 粗糙度、B 金属度 |
| crystal_glow.png | emissionMap | RGB 自发光遮罩 |

同一张 ORM 在两个通道复用。其他材质保留原始外观。PNG 路径来自脚本材质名映射，GLB 内不引用外部 URI。

## 重建与检查

原始 [极光羽翼](../aurora-wings/) 没有 TEXCOORD_0，Crystal 的金属度乘数为 0。[生成器](generate.py) 在独立副本上补静止姿态平面 UV，给三个目标材质设置中性乘数，并生成四张程序化 PNG。运行 `python examples/glb-materials/generate.py` 会覆盖本例的模型和贴图，保留原羽翼。只用 Python 标准库。

[MaterialExampleCheck.java](MaterialExampleCheck.java) 与本例脚本一起编译，可用工程类路径在仓库根目录运行。检查覆盖三档 GLB 加载和采样、贴图引用、图像解码与 NBT 往返，未包含游戏内观感与热替换验证。
