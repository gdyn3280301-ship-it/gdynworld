# 领主纪元示例导航

这里是源码仓库中的独立示例，游戏不会自动扫描 examples。每个示例的子目录与游戏实例的 gdynworld 目录一一对应。按需合并对应目录，不要把整个 examples 放进脚本目录，也不要覆盖已有同名文件。

| 示例 | 文件 | 怎么看效果 |
| --- | --- | --- |
| 时域采样与分层深度 | [安装和检查](temporal/README.md) · [脚本](temporal/client_scripts/TemporalStudy.java) | 主手时钟按潜行切换。空副手为时域合成，紫水晶碎片启用子像素偏移，羽毛显示相机运动，望远镜显示 Hi-Z。 |
| 分阶段场景采样 | [安装和实机检查](scene-inputs/README.md) · [公共组件](surface-passes/client_scripts/visuals/SceneInputs.java) | 主手海晶砂粒，按潜行开关。副手切换轮廓、日照、定向投影、副视图或测光。 |
| 自适应柔光 | [安装与验收](adaptive-glow/README.md) · [脚本](adaptive-glow/client_scripts/AdaptiveGlow.java) · [离屏目标组件](surface-passes/README.md) | 主手拿荧石方块按一次潜行键，重复关闭。需要包含 TargetSpec 和 RenderMetrics 的新版客户端。 |
| 极光羽翼 | [玩家脚本](aurora-wings/server_scripts/AuroraWings.java) · [翼尖拖尾](aurora-wings/client_scripts/AuroraTrails.java) · [必需的 FxTrail.java](scene-sequence/client_scripts/visuals/FxTrail.java) · [三档模型](aurora-wings/assets/models/) | 先把共享文件放进 client_scripts/visuals/。脚本法杖潜行点自己，打开 AuroraWings，F5 后疾跑、潜行、滑翔 |
| 体积效果 | [VolumeField.java](volume-field/client_scripts/VolumeField.java) | 主手拿紫水晶碎片或雪球，按一下潜行键，分别生成能量场或雾，持续 12 秒。可走入内部观察 |
| 时间轴与后处理 | [SceneSequence.java](scene-sequence/client_scripts/SceneSequence.java) · [EffectTrack 组件及安装](scene-sequence/README.md) | 主手拿荧石粉按一下潜行键。5 秒内展示倾斜光环、球面扩散、粒子、点光、调色和景深，再按一次提前结束 |
| 跨帧 GPU 粒子 | [双向涡流](persistent-particles/README.md) · [子发射器](persistent-particles/client_scripts/visuals/FxEvents.java) · [GPU 光带](persistent-particles/client_scripts/visuals/FxRibbon.java) · [粒子材质](persistent-particles/client_scripts/visuals/FxMaterial.java) · [力场库](persistent-particles/client_scripts/visuals/FxFields.java) · [共享轨道](scene-sequence/client_scripts/visuals/EffectTrack.java) | 主手拿荧光墨囊按一下潜行键，副手拿羽毛切换为光带，拿紫水晶碎片切换为立体水晶。走进光点观察实体扰动，每两秒反转风向并扩散一圈，持续十秒 |
| 渲染自检 | [RenderSelfTest.java](render-selftest/client_scripts/RenderSelfTest.java) · [说明](render-selftest/README.md) · [三张贴图](render-selftest/assets/textures/fx/) | 主手拿回响碎片按一下潜行键。10 秒内依次展示地形第二视图、调色、景深、能量场、雾、点光、贴花、软粒子、上下粒子、MeshFx 和骨骼/挂点光斑，再按一次提前结束。贴图要一并复制到 `assets/textures/fx/` |

时间轴示例需要 0.3.1 的 ClientPart，请同时复制 SceneSequence.java 和 visuals 下的六个 Java 文件。后四份是纯客户端示例，要求客户端包含本轮着色器与 EffectTimeline。请先打开自定义渲染，关闭外部光影包。仅复制脚本不会为旧模组补上新版接口。联机时由服务器分发的客户端脚本需获客户端信任。

## 其他示例在哪

- [本体服务端运行目录的 demo](../run/gdynworld/server_scripts/demo/) 和 [空位池示例](../run/gdynworld/server_scripts/demo/slots/)
- [客户端按键示例](../run/gdynworld/client_scripts/demo/KeyDemo.java)
- [本体内置脚本](../src/main/resources/lordera_scripts/) 与 [创造附属内置脚本](../creation-expansion/src/main/resources/lordera_scripts/)
- [创造附属开发实例的客户端脚本](../creation-expansion/run/client/gdynworld/client_scripts/) 和 [服务端脚本](../creation-expansion/run/client/gdynworld/server_scripts/)
- [脚本完整手册](../run/gdynworld/server_scripts/README.md) 含其他 API 的短例子。可搜“局部体积雾”“世界调色”“实例化粒子”或“模型泛光”。

开发实例和独立服各自使用自己的 gdynworld 目录。以上部分运行目录仅在本机存在。

- [地面与金属反射](ground-reflections/README.md) 提供可热重载的着色器和跨脚本参数 API，默认关闭。

- [定向体积光与吸光](volume-light/README.md) 支持任意方向、变宽或收束、独立流速和正反散射。安装后按脚本调用绘制。

- [材质筛选与多层后处理](surface-passes/README.md) 按可见 GLB 材质、颜色与法线选择像素，自定义效果顺序。
