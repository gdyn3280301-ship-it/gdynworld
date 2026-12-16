# 可组合的特效轨道

需要领主纪元 0.3.1。将本例的 `client_scripts/` 合并到当前实例的 `gdynworld/client_scripts/`，保留 `visuals/` 子目录。已装旧版示例时，更新原来的 `SceneSequence.java`，避免加载两份。单人重新进入世界后，打开自定义渲染，主手拿荧石粉按一下潜行键。前方五格的带有丝带拖尾的青色光环先展开、旋转并转紫，金色光点向球面扩散。粒子群、点光、调色和景深依次加入。五秒后结束，再按一次可以提前停止。

## 在自己的脚本里复用

只使用计时和回收功能时，只需要 [EffectTrack.java](client_scripts/visuals/EffectTrack.java)。导入 `visuals.EffectTrack`，在 `ClientScript` 或 `ClientPart` 里声明字段。引擎负责推进和卸载，不用手动调用轨道的 tick。

```java
private final EffectTrack lighting = new EffectTrack();
private final EffectTrack grading = new EffectTrack();

void flash(net.minecraft.world.phys.Vec3 center) {
    lighting.play(2, clip -> clip.shader(0, () ->
        com.gaodynasty.gdynworld.api.script.client.ClientShaders.at(center, "gdynworld:point_light",
            com.gaodynasty.gdynworld.api.script.Shaders.billboard(3).color(0x80E8FF).seconds(2))));
    grading.play(1, clip -> clip.shader(.2, () ->
        com.gaodynasty.gdynworld.api.script.client.ClientShaders.screen("gdynworld:color_grade",
            com.gaodynasty.gdynworld.api.script.Shaders.screen().param(0, .1).seconds(.8))));
}
```

- 每个字段独立播放。同一轨道再次 play 会先回收旧效果。调用 `lighting.close()` 不影响 `grading`。
- `clip.shader(秒数, 创建函数)` 只在触发时创建效果，自动登记非零句柄。其他资源在创建后用 `clip.onStop(resource::close)` 登记清理，按登记的逆序执行。
- `clip.timeline.at` 和 `clip.timeline.during` 沿用核心时间轴。时间从 0 开始，按客户端世界游戏刻推进。最后一个事件触发后，轨道仍持有资源直到指定时长结束。
- 世界更换、游戏时间倒退、脚本卸载或回调异常都会回收资源。若时间直接跳过整段的结束点，直接回收，避免过期特效突然闪现。需要必定执行的收尾逻辑放在 onStop。

## 组合空间特效

完整示例共七个文件。脚本入口为 [SceneSequence.java](client_scripts/SceneSequence.java)，其余六个文件位于 [visuals](client_scripts/visuals/) 下。复用发射器时保留这六个文件，可以换掉入口。所有坐标都是相对中心的方块偏移量。

| 接口 | 参数与行为 |
|---|---|
| FxCurve.linear / smooth | 依次传入时间、数值对。时间在 0 到 1 之间且严格递增。区间外保持端点值。也可直接传入函数。 |
| FxCurve.argb | 逐通道插值，包括透明度。 |
| FxPattern.ring | 法线决定平面，半径和旋转圈数可随时间变化。负圈数反向旋转。 |
| FxPattern.sphere / bezier | 球面分布或四控制点三次贝塞尔路径。 |
| FxPreset.emitter | 起止秒数、预算、网格模板、分布、大小曲线、颜色函数。每层每帧合成一批 MeshFx，模板创建后不要再修改。 |
| clip.layer | 需要自定义绘制时接收 WorldDraw 和区间进度。起点包含，终点不包含。一次性事件仍交给 timeline。 |

例如在 SceneSequence 中加入沿竖轴上升的螺旋，复用已有的 SPARK、FADE 和 HALO。把原先的 SCENE.install 调用换成 SPIRAL_SCENE.install 即可。

```java
private static final FxPattern SPIRAL = (index, u, t) -> {
    double angle = Math.TAU * (2 * u - t);
    return new Vec3(Math.cos(angle), 2 * u - 1 + t, Math.sin(angle));
};
private static final FxPreset SPIRAL_SCENE = HALO.and(FxPreset.emitter(
        0, 5, new FxPreset.Budget(64, 40, 60), SPARK, SPIRAL, FADE, t -> 0xff68eaff));
```

自定义分布的 index 是稳定编号，u 为按位反转得到的空间采样值，t 是当前图层的时间进度。u 的顺序是 0、0.5、0.25、0.75……，适合独立点。绘制连续线段时请按路径顺序采样。

预算按发射器独立计算。以 64 个点、40 格、目标 60 FPS 为例，镜头距离达到 20 格、30 格、40 格时，依次保留 32、16、0 个点。低于 42 FPS 再减半，回到 54 FPS 恢复，未取得帧率时仅按距离计算。每批最多 16384 个三角形。该限制只作用于发射器，原有的屏幕着色器和点光仍走引擎自己的预算。

## GPU 粒子和拖尾怎么选

- 大量循环光点用 [FxSwarm](client_scripts/visuals/FxSwarm.java)。一个发射器只登记一个句柄，每次绘制由核心提交一批实例，顶点着色器根据编号和时间求位置。核心继续负责画质、数量上限和外部光影兼容。
- 自定义任意路径和网格用 FxPreset.emitter。CPU 算采样位置并合并网格，GPU 绘制。它的 Budget 只控制该层。
- 需要记住移动历史的丝带用 [FxTrail](client_scripts/visuals/FxTrail.java)。同一刻只存一个点，渲染时可以附加当前帧头部，瞬移、丢点、跳刻会断开。每条轨迹最多 256 个历史点。

在已有 scene 轨道和 center 坐标的脚本里，可以将两组 GPU 粒子放在同一段演出里。

```java
FxPreset rising = FxSwarm.spiral(480, 1.6, .035, 0x80e8ff, .42, 5).at(0, 5);
FxPreset rain = FxSwarm.falling(160, 2, .025, 0xffc070, .7, .45).at(1, 4);
scene.play(5, clip -> rising.and(rain).install(clip, center));
```

前五项依次为粒子数、半径、粒子半尺寸、颜色、每秒循环数。最后一项为螺旋旋转弧度（0 使用核心默认 3）或下落反弹系数（0 到 0.95）。下落半径最多 3 格，只检测附近完整碰撞方块的顶面，最多反弹三次。at 的两个参数是起止秒数。

把 `.at(0, 5)` 换成 `.follow(0, player, 1.2)`，整群粒子就会跟随玩家，持续到轨道结束或实体消失。它不会留下独立运动的旧粒子。需要沿途留下痕迹时可组合下面的拖尾预设。GLB 节点暂不可见时返回空，下一次采样自动恢复。模型 ID 传 null 时读取人形骨骼。

```java
FxPreset wing = FxPreset.trail(0, 5, 10, 4, .065f, 0xb44df4ff,
        (origin, t) -> FxTrail.anchor(player, "demo:aurora_wings", "wing_tip_l"));
```

[极光羽翼](../aurora-wings/client_scripts/AuroraTrails.java) 直接复用 FxTrail，按玩家分别采样，把多条丝带合到一批。单独安装羽翼只需额外复制 FxTrail.java 到 client_scripts/visuals/。与本例同时安装时共享同一份文件。
