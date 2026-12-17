# 领主纪元示例导航

这里是源码仓库中的独立示例，游戏不会自动扫描 examples。当前脚本包使用 gdynworld/packs/local/。按需合并示例的 assets、server_scripts、client_scripts 等目录，不要复制测试或覆盖自己的同名文件。使用其他包时需对应修改素材引用的 local: 前缀。

| 示例 | 文件 | 怎么看效果 |
| --- | --- | --- |
| 手掌与瞄准 | [扫描器与浮球](glb-tool/README.md) · [客户端控制](glb-tool/client_scripts/ToolPose.java) | 开启 SurveyTool，右手拿烈焰棒，检查举起、收回和第一人称工具。 |
| 肩肘腕联动 | [分段机械臂](glb-arm-rig/README.md) | 开启 AuxArm，右手拿烈焰棒，检查肩、肘和手腕的独立节点旋转。 |
| 手持物和披风 | [定位标架](glb-equipment/README.md) | 开启 GripRig，观察左右手物品与可见披风依次移动。 |
| 第一人称手臂 | [机械护臂](glb-first-person/README.md) | 空手挥击和切换物品。与扫描器分开体验，避免两个示例同时替换同一只手。 |
| 外置材质 | [五通道羽翼](glb-materials/README.md) | 开启 MaterialMaps，分别检查三档模型和贴图替换。 |
| 两骨 GLB 蒙皮 | [说明与生成器](glb-skin-minimal/README.md) · [模型](glb-skin-minimal/assets/models/two_bones.glb) | 开启 TwoBones，第三人称查看青色条带每两秒弯曲并回正。 |
| GLB 动画事件 | [安装和检查](glb-events/README.md) · [事件库](glb-events/client_scripts/visuals/ClipEvents.java) | 开启极光羽翼，第三人称在地面疾跑，观察交替出现的脚边微光和脚步声。 |
| GLB 整身控制 | [脚本与命名约定](glb-animation/README.md) · [调试命令](../docs/GLB-SKIN-AUDIT.md#客户端调试) | 按角色资产替换 ID、动作和节点名，检查变速和头颈跟随。 |
| 时域采样与分层深度 | [安装和检查](temporal/README.md) · [脚本](temporal/client_scripts/TemporalStudy.java) | 主手时钟按潜行切换。空副手为时域合成，紫水晶碎片启用子像素偏移，羽毛显示相机运动，望远镜显示 Hi-Z。 |
| 分阶段场景采样 | [安装和实机检查](scene-inputs/README.md) · [公共组件](surface-passes/client_scripts/visuals/SceneInputs.java) | 主手海晶砂粒，按潜行开关。副手切换轮廓、日照、定向投影、副视图或测光。 |
| 自适应柔光 | [安装与验收](adaptive-glow/README.md) · [脚本](adaptive-glow/client_scripts/AdaptiveGlow.java) · [离屏目标组件](surface-passes/README.md) | 主手拿荧石方块按一次潜行键，重复关闭。需要包含 TargetSpec 和 RenderMetrics 的新版客户端。 |
| 极光羽翼 | [玩家脚本](aurora-wings/server_scripts/AuroraWings.java) · [翼尖拖尾](aurora-wings/client_scripts/AuroraTrails.java) · [必需的 FxTrail.java](scene-sequence/client_scripts/visuals/FxTrail.java) · [三档模型](aurora-wings/assets/models/) | 先把共享文件放进 client_scripts/visuals/。脚本法杖潜行点自己，打开 AuroraWings，F5 后疾跑、潜行、滑翔 |
| 体积效果 | [VolumeField.java](volume-field/client_scripts/VolumeField.java) | 主手拿紫水晶碎片或雪球，按一下潜行键，分别生成能量场或雾，持续 12 秒。可走入内部观察 |
| 时间轴与后处理 | [SceneSequence.java](scene-sequence/client_scripts/SceneSequence.java) · [EffectTrack 组件及安装](scene-sequence/README.md) | 主手拿荧石粉按一下潜行键。5 秒内展示倾斜光环、球面扩散、粒子、点光、调色和景深，再按一次提前结束 |
| 跨帧 GPU 粒子 | [双向涡流](persistent-particles/README.md) · [子发射器](persistent-particles/client_scripts/visuals/FxEvents.java) · [GPU 光带](persistent-particles/client_scripts/visuals/FxRibbon.java) · [粒子材质](persistent-particles/client_scripts/visuals/FxMaterial.java) · [力场库](persistent-particles/client_scripts/visuals/FxFields.java) · [共享轨道](scene-sequence/client_scripts/visuals/EffectTrack.java) | 主手拿荧光墨囊按一下潜行键，副手拿羽毛切换为光带，拿紫水晶碎片切换为立体水晶。走进光点观察实体扰动，每两秒反转风向并扩散一圈，持续十秒 |
| 星辉喷泉 | [StarFountain.java](star-fountain/client_scripts/StarFountain.java) · [说明](star-fountain/README.md) | 一个文件即可运行：主手拿下界之星按一下潜行键，在瞄准处生成 1200 个 GPU 粒子的星尘喷泉，持续 12 秒。副手紫水晶碎片或烈焰粉切换色系；再按一次提前结束 |
| 金辉光影 | [GoldenHour.java](golden-hour/client_scripts/GoldenHour.java) · [说明](golden-hour/README.md) · [后处理着色器](golden-hour/shaders/) · [日月贴图](golden-hour/assets/sky/) | 主手拿铁锭并保持下蹲时才会绘制：昼夜自适应天空/云/雾、自定义太阳与满月、半分辨率泛光、径向神光、ACES 调色、镜头光晕和暗角；松开或切走铁锭立即撤掉。需要先放入三个公共组件、四个着色器和两张天空贴图 |
| 渲染自检 | [RenderSelfTest.java](render-selftest/client_scripts/RenderSelfTest.java) · [说明](render-selftest/README.md) · [三张贴图](render-selftest/assets/textures/fx/) | 主手拿回响碎片按一下潜行键。10 秒内依次展示地形第二视图、调色、景深、能量场、雾、点光、贴花、软粒子、上下粒子、MeshFx 和骨骼/挂点光斑，再按一次提前结束。贴图要一并复制到 `assets/textures/fx/` |
| 地形分层（光影第一批） | [TerrainDebug.java](terrain-layers/client_scripts/visuals/TerrainDebug.java) · [说明](terrain-layers/README.md) | 装好即生效：橡木和原木分色、草摆动；Esc → 领主纪元设置 → 客户端脚本里切 5 种显示 |
| 水面与透明层（光影第二批） | [WaterSurface.java](water-surface/client_scripts/visuals/WaterSurface.java) · [说明](water-surface/README.md) | 装好即生效：水按厚度变深、玻璃照原版；切显示看流向和液面，潜到水下看暗角，第一人称手持物有描边 |
| 对象号与动态速度（光影第三批） | [ObjectMotion.java](object-motion/client_scripts/visuals/ObjectMotion.java) · [说明](object-motion/README.md) | 装好即生效：没被记录的画面压暗，实体和方块实体按速度方向着色（新出现、瞬移洋红）；切显示看对象号、材质（盔甲单独一种）和绘制类型 |
| 多视图阴影与区段数据（光影第三批） | [ViewShadows.java](view-shadows/client_scripts/visuals/ViewShadows.java) | 装好即生效：三级太阳阴影压暗画面，左上角显示区段统计；切显示看级联着色和图集 |

时间轴示例需要 0.3.1 的 ClientPart，请同时复制 SceneSequence.java 和 visuals 下的六个 Java 文件。星辉喷泉只依赖 0.3.1 的 `GpuStream`，单文件即可。金辉光影需要 examples/surface-passes 的 SurfacePass、TargetSpec、PassGroup 三个公共组件，四个 golden_* 着色器和两张天空贴图；按 [说明](golden-hour/README.md) 合并。其余纯客户端示例要求客户端包含本轮着色器与 EffectTimeline。请先打开自定义渲染，关闭外部光影包。仅复制脚本不会为旧模组补上新版接口。联机时由服务器分发的客户端脚本需获客户端信任。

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
