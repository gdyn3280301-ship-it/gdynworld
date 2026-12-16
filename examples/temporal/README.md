# 时域采样与分层深度

需要第三阶段渲染核心。示例默认关闭，不更改全局画质设置。使用主相机视图，保持自定义渲染开启，测试时关闭外部光影包。

## 安装、切换与撤销

1. 从 examples/surface-passes/client_scripts/visuals 合并 SurfacePass、SceneInputs、TargetSpec、PassGroup、TemporalPass 和 DepthPyramid 六个 Java 文件到 gdynworld/client_scripts/visuals。独立的 MotionTrack 可按需添加。
2. 从 examples/surface-passes/shaders 合并 scene_depth、temporal_motion、temporal_resolve、temporal_present、hiz_first、hiz_reduce 的 .json 和 .fsh，以及 temporal_common.glsl、hiz_common.glsl 到 gdynworld/shaders。
3. 将本目录的 client_scripts 和 shaders 合并到实例的 gdynworld 目录，保留相对路径并重载。遇到同名文件请先核对本地改动。
4. 主手拿时钟，按一次潜行键开启，再按一次关闭。关闭后更换副手再开启。切世界或卸载脚本会解除投影绑定并关闭通道。
5. 移除时删除 TemporalStudy.java 和 study_motion、study_hiz 对应的 .json、.fsh 文件并重载。保留其他效果依赖的公共组件。

| 副手 | 观察内容 |
|---|---|
| 空手 | 使用当前画面和相机重投影的历史颜色。沿斜边缓慢平移，再从墙角探头，观察新露出的背景是否残留前景。 |
| 紫水晶碎片 | 加入八点偏移序列，测试细栅栏、树叶和远处建筑的闪烁。仅对世界投影生效，关闭后必须恢复，暂停时停止施加新偏移。 |
| 羽毛 | 半分辨率 RG16F 速度图。平移和转动镜头，观察不同方向与速度的着色。静止镜头下移动的生物不会自动得到独立速度。 |
| 望远镜 | 五级 RG32F 深度范围，显示最后一级。蓝色表示块内深度接近，橙色表示跨度较大。每块对应 32×32 个主画面像素。 |

## 预算与局限

默认合成在 FINAL 的 300～302 顺序执行，颜色 RGBA8 和深度 R32F 各两张。1080p 合计约 31.64 MiB，4K 约 126.56 MiB。128 MiB 是所有命名目标的共享预算，主画面、引擎快照和驱动占用另计。4K 联合其他效果时可能分配失败，缺少输入时跳过。不要同时为多个全屏效果打开投影偏移。最高自动压力档关闭本例的三道合成通道和偏移。

合成使用静态世界重投影、上一帧深度拒绝、五点 YCoCg 邻域裁剪、帧间隔及运动权重。快速移动的实体、骨骼变形、透明粒子和水面仍可能残影。没有写入深度的像素无法独立重建。天空直接使用当前帧。程序化动画若需要独立速度，请在相关脚本中用 MotionTrack 或传入上一帧顶点数据。

实机检查包括 F5、传送、切维度、暂停、窗口缩放、HDR 切换、脚本与着色器热重载、压力降档和多模组环境。对比开关前后的 GPU 通道时间、画面复制次数和显存。独立离屏测试不能代替游戏中的视觉与帧耗验收。
