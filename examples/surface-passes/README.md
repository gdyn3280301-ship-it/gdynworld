# 材质筛选与多层后处理

将 examples/surface-passes 中的 client_scripts 与 shaders 合并到 gdynworld 目录。模块只提供 API，默认不绘制。以下客户端脚本对光滑金属先叠加青光，经过景深和调色后再轻微压低红色分量。两次筛选都使用模型原始材质。

```java
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import visuals.SurfacePass;

public final class CoolMetal extends ClientScript {
    private SurfacePass glow, finish;

    @Override public void init() {
        var polished = SurfacePass.Material.ALL.metal(.7f, 1).roughness(0, .35f);
        glow = SurfacePass.mix(20, polished, SurfacePass.Blend.ADD, 0x00CFFF, .24f);
        finish = SurfacePass.mix(210, polished, SurfacePass.Blend.MULTIPLY, 0xAAFFFF, .35f);
    }

    @Override public void close() {
        if (finish != null) finish.close();
        if (glow != null) glow.close();
    }
}
```

- Material.ALL 指当前可见且写入 GPU 材质缓冲的 GLB 像素。无数据、被遮挡、透明混合或回退到 CPU 时跳过。原版方块与流体可用 WorldMask。材质筛选无法区分使用相同材质的不同实体。
- metal 和 roughness 接受 0 到 1 的闭区间，粗糙度解码下限 0.12。facing(direction, minDot) 按世界法线与指定方向的点积筛选。color(rgb, tolerance) 按归一化 RGB 距离筛选，基础色为 RGB565，建议留量化容差。多个条件取交集。
- mix 的混合方式有 TINT、ADD、MULTIPLY，强度 0 到 1。关闭用 close()。不要每帧重建。
- 自定义着色器可用 SurfacePass.open(order, shader, Shaders.screen().loop())。需要材质时用 filter.bind(look) 并导入同目录 surface_filter.glsl，JSON 声明见 surface_mix.json。贴图和参数仍可自行指定。
- 执行顺序由 .uniform("PostOrder", 数字) 控制，范围 -32768 到 32767，越小越早，同序按注册先后。表面合成在前，普通 WorldPost 默认 0，原有景深 100，调色 200，之后仍在 HUD 之前。每次需要 SceneSampler 的后续阶段会复制更新后的画面，深度继续复用。顺序只影响世界后处理。


## 离屏目标、历史帧与通道传图

安装 examples/surface-passes 的 client_scripts 与 shaders。以下 EchoFrame.java 实现屏幕空间残影。第 10 层混合当前画面和上一帧结果，只写入 demo:echo。第 11 层读取本帧结果显示到画面上。修改 .75 可以调节残影，值越接近 1，衰减越慢。默认不装这个调用脚本。

```java
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import visuals.SurfacePass;

public final class EchoFrame extends ClientScript {
    private SurfacePass accumulate, show;

    @Override public void init() {
        String id = "demo:echo";
        var look = Shaders.screen().loop().param(0, .75);
        SurfacePass.previous(look, "LayerSampler", id);
        SurfacePass.output(look, id);
        accumulate = SurfacePass.open(10, "server:surface_blend", look);
        show = SurfacePass.blend(11, id, false, 1);
    }

    @Override public void close() {
        if (show != null) show.close();
        if (accumulate != null) accumulate.close();
    }
}
```

- SurfacePass.capture(order, name) 在该顺序位置保存画面。SurfacePass.blend(order, name, previous, weight) 以 0 到 1 的权重混入目标，previous 为 true 时取上一帧。返回的每个通道均应在 close 中释放。
- 自定义着色器用 SurfacePass.output(look, name) 指定输出，input(look, sampler, name) 读本帧，previous(look, sampler, name) 读上一帧。先绑定，再 open。JSON 必须声明自定义 sampler2D。可额外声明一个 float，名称为采样器名后接 Valid，如 LayerSamplerValid，读取历史时 0 表示首帧用当前场景代替，1 表示历史有效。
- 目标名用 namespace:path。每个目标每帧仅接受按绘制顺序最先声明的写入者。没有生产者或本帧读取早于写入时跳过该读者。反馈循环请用 previous。切换世界、尺寸、HDR 格式、更新脚本或生产者时会重置历史。
- 默认输出是和主画面同尺寸的颜色贴图，普通模式 RGBA8，HDR 模式 RGBA16F。深度仍来自原场景。每个普通目标一张贴图，读取历史时两张交替使用。命名目标的颜色贴图合计上限 128 MiB，超出时跳过分配。1080p 普通历史目标约 15.8 MiB。每个通道多一次目标范围绘制。此示例使用固定的每帧权重，没有运动矢量重投影，转动相机也会留下残影。

## 自定义离屏目标与通道计时

外部脚本 examples/surface-passes/client_scripts/visuals 下的 TargetSpec 负责输出布局，PassGroup 管理一组常驻通道。二者依赖 SurfacePass。按实例持有 PassGroup，替换时先释放旧组，装配异常时撤销已打开的通道。客户端脚本的 close 中调用 group.close()。客户端重载可复用未修改的编译结果，但类加载器会更新，不要跨代保留旧实例。

```java
var layout = TargetSpec.scale(.5f, TargetSpec.Format.RGBA16F);
var copy = layout.temporary(Shaders.screen().loop(), "sample:half");
group.open(30, "server:surface_copy", copy);
var mix = SurfacePass.input(Shaders.screen().loop(), "LayerSampler", "sample:half");
group.open(31, "server:surface_blend", mix.param(0,.25));
```

- scale 接受大于 0 且不超过 1 的比例，各轴向上取整。pixels(w,h,format) 指定 1～16384 的固定像素尺寸，实际受设备和总预算限制。SCENE 跟随主画面，另有 R8、RG8、RGBA8、R16F、RG16F、RGBA16F、R32F、RG32F。bytes(w,h,hdr,history) 估算单个目标的颜色存储字节数。
- layout.output 保留到目标不再声明。layout.temporary 允许最后一次本帧读取完成后复用同尺寸同格式纹理。previous 读取自动保护历史双缓冲。空闲池最多 8 张，计入 128 MiB 总预算，压力下优先淘汰，闲置超过 30 个路由帧后释放。停止整个路由、切世界、改变窗口尺寸或切换 HDR 会清空池。
- GLSL 和 JSON 声明 vec2 TargetSize，使用 gl_FragCoord.xy / TargetSize 得到归一化坐标。用 textureSize(输入采样器,0) 获取源尺寸。深度、原始场景和历史首帧回退可能与目标尺寸不同。具体采样与重建交给着色器。
- 在客户端线程调用 com.gaodynasty.gdynworld.api.render.RenderMetrics.current()。pressure() 为 0～3，targetFps() 为自动预算目标，停用时为 0。targetBytes() 含空闲纹理，idleBytes() 为其中空闲部分。读取只返回统计信息。
- 开启性能面板且设备支持时间戳时，gpuTiming() 为真。passes() 每约半秒更新，按目标名或主画面着色器 ID 汇总平均毫秒、峰值毫秒和采样次数。每帧最多计前 12 个已绑定的脚本世界后处理通道，异步查询未就绪时可能缺样。统计范围从绑定后到提交结束，包含离屏准备，不含之前的场景快照和脚本 CPU 时间。面板显示其中平均耗时最高的三项。
- 参见 examples/adaptive-glow。默认不安装，主手拿荧石方块按潜行切换。

## 分阶段后处理与场景输入

公共脚本 SceneInputs、PassGroup、TargetSpec、SurfacePass 位于 examples/surface-passes/client_scripts/visuals。调用端在 init 或效果触发时注册，close 时调用 group.close()。脚本方法 renderStage 仍适合即时绘制几何体。持续运行的屏幕通道只需注册一次。

```java
// 字段为 private final PassGroup group = new PassGroup();
group.replace(g -> {
    SceneInputs.depth(g, SceneInputs.Stage.SOLID, 90, "sample:opaque");
    var layer = SceneInputs.at(SceneInputs.Stage.BLOCK_ENTITIES);
    SurfacePass.input(layer, "OpaqueDepth", "sample:opaque");
    g.open(-10, "server:study_rim", layer.param(0,.8));
});
```

这段示例还需要 surface-passes/shaders 下的 scene_depth.json、scene_depth.fsh、scene_surface.glsl 和 scene-inputs/shaders 下的 study_rim.json、study_rim.fsh。脚本库不自动安装。SceneInputs.depth 保存设备深度到全尺寸 R32F，读取时建议 texelFetch。scene_surface.glsl 提供考虑目标缩放的像素定位、相机相对坐标重建和屏幕空间法线估算，背景深度 1 应先跳过。

| 编号 | SceneInputs.Stage | 执行点 |
|---|---|---|
| 1 | SKY | 天空完成 |
| 2 | SOLID | 实心与镂空地形完成 |
| 3 | ENTITIES | 实体阶段事件末尾 |
| 4 | BLOCK_ENTITIES | 方块实体阶段事件末尾 |
| 10 | OPAQUE | 不透明边界：实体、方块实体、旗帜、盾牌、附魔光效和破坏裂纹都已提交，半透明地形、粒子、云和天气还没画。在这里写回画面就是半透明物体的背景（照明合成放这里），`DepthSampler` 是完整的不透明深度。编号 10 是后加的，执行顺序在 4 和 5 之间 |
| 11 | HAND | 手画完以后、GUI 之前，单独跑，不进帧内路由：读不到命名目标，`SceneSampler` 含手，`DepthSampler` 只有手（别处 1），`WorldDepthSampler` 是画手之前的世界深度。原版不画手（旁观等）时不跑。世界的抖动、景深、运动模糊放 FINAL 不会碰到手和准星 |
| 5 | TRANSLUCENT | 半透明地形阶段事件末尾 |
| 6 | PARTICLES | 粒子阶段事件末尾，GLB 材质和模型泛光已收尾 |
| 7 | WEATHER | 天气阶段事件末尾 |
| 8 | BEFORE_TONE | 世界绘制返回前，处于 HDR 映射之前，关闭 HDR 时也会运行 |
| 9 | FINAL | 世界 HDR 映射后，内置表面合成后，与景深和调色按顺序混排，手持物与 HUD 之前 |

先按阶段执行，再按 PostOrder 升序，同序保持注册顺序。不声明阶段默认 FINAL。有早期通道时在天空阶段建立本帧计划，之后新增的通道等下一帧，已停止的通道从待执行列表移除。只在安全的主画面执行，缺失阶段不会补画。本帧的命名目标可跨阶段读取，每帧只交换一次历史缓冲。SCENE 格式由写入阶段决定，开启 HDR 时映射前为 RGBA16F，FINAL 为 RGBA8。临时目标在跨阶段最后一个读者完成后才可复用。

### 脚本和着色器可读数据

Java 在客户端世界渲染回调内调用 com.gaodynasty.gdynworld.api.render.SceneFrame.current()，回调外可能返回 null。按需生成每帧共享快照，矩阵访问器返回副本。camera、sun、partialTick、day、rain、thunder、width、height、worldHdr 可直接读取。project(world) 返回左下角为原点的归一化 UV 和 0～1 设备深度，背后点返回 null，视锥外可越界。unproject(u,v,depth) 使用调用方提供的深度，非法输入可能返回 null。均不从 GPU 回读画面。

GLSL 和 JSON 只声明实际使用的数据。vec2 SceneSize 是主画面尺寸，TargetSize 是当前输出尺寸。mat4 SceneViewMat 和 SceneViewProjMat 用相机相对世界坐标，配合 SceneProjMat、InvProjMat 和 InvViewMat。vec4 FrameInfo 依次给出阶段编号（上表的编号）、partialTick、预算压力和当前是否处于 HDR。vec4 EnvironmentInfo 给出原版 getTimeOfDay、雨强、雷强和本帧世界是否启用 HDR。SceneSampler 和 DepthSampler 根据着色器描述按需采样。跨阶段重新判定快照，单阶段内沿用未变化的附件。

| 请求 | 最早阶段 | 着色器输入与限制 |
|---|---|---|
| SceneInputs.Input.MATERIAL | PARTICLES | MaterialSampler、MaterialDepth、int UseMaterial。覆盖可用 GLB 材质，UseMaterial 为 0 时不要采样。 |
| SceneInputs.Input.SUN_SHADOW | PARTICLES | sampler2D ShadowMap、mat4 ShadowMatrix、vec3 ShadowDirection。复用本帧太阳投影，遵循客户端太阳阴影开关和日照条件。 |
| SceneInputs.Input.SECONDARY | FINAL | sampler2D ViewSampler、ViewDepth、mat4 ViewMatrix 和 vec3 ViewOffset。需另行注册 world_view。将相机相对位置减去副视点偏移后使用 ViewMatrix。 |
| SceneInputs.Input.EXPOSURE | FINAL | sampler2D ExposureSampler 的像素 (0,0) 红通道是当前 HDR 曝光倍率。无 HDR 时跳过。 |

用 SceneInputs.at(stage, input...) 请求以上数据。缺少阴影、曝光或副视图时跳过依赖通道。额外的独立方向用 SceneInputs.directional(stage, toward, extent) 注册，最早 PARTICLES，输入仍为 ShadowMap、ShadowMatrix、ShadowDirection。toward 指向光源，允许朝下和反向。正交图以主相机为中心，extent 为半边长 1～48 格，沿光轴正负各两倍半边长。ShadowMatrix 乘相机相对位置，结果从 [-1,1] 转换为 [0,1] 后与深度比较。偏移、过滤、颜色和衰减均由外部 GLSL 决定。

每帧第一份有效的独立投影请求占用唯一额外视图，同方向同范围复用，冲突请求跳过。普通档 1024，快速画质或压力 1 使用 512，压力 2 使用 256，压力 3 跳过。沿用地形缓存、模型预算和渲染器兼容限制，未使用两秒后回收。默认不申请，不改变内置太阳和地面反射开关。完整示例见 examples/scene-inputs。

## 时域历史、运动和 Hi-Z

以下公共组件均在 examples/surface-passes。基本安装和四种模式见 examples/temporal。没有注册时域通道或投影偏移时，核心不会为它创建历史纹理或改变原版投影。

```java
// 每份效果用独立的字段和命名空间。卸载或更换时调用 temporal.close()。
private final TemporalPass temporal = new TemporalPass();

// 在触发点调用一次，后三项是起始顺序、60 Hz 参考历史权重和是否开启子像素偏移。
temporal.open("sample:resolve", SceneInputs.Stage.FINAL, 300, .88f, false);
```

TemporalPass 依赖 SceneInputs、SurfacePass、PassGroup、TargetSpec 和 scene_depth、temporal_resolve、temporal_present、temporal_common.glsl。使用三个连续顺序，先存深度，再合成到独立颜色目标，最后写回场景。首帧、镜头历史无效、纹理历史无效、遮挡变化、越界和快速运动时降低历史权重或回退当前帧。算法与权重在外部 GLSL。若在较早阶段开启世界投影偏移，要考虑之后绘制的内容也会使用偏移投影。

### 相机历史契约

在世界渲染回调每帧调用 SceneFrame.previous() 以订阅上一帧。首次、漏帧和切镜头时返回 null。SceneFrame.current() 是当前快照。只有完整结束的帧可作为下次历史。脚本的普通 tick 不适合采集渲染帧。分辨率、维度、HDR、视角、相机实体改变，帧间隔超过 500 ms，单帧位移超过 16 格，朝向变化达到约 60 度，或投影比例明显突变时，核心使相机历史失效。渲染线程可在切镜头时调用 SceneFrame.cut() 主动作废全局相机历史。单个效果只需关闭并重新注册自己的生产者。命名目标的历史有效性与相机有效性分开，采样前同时检查。

脚本用 SceneInputs.at(stage, SceneInputs.Input.TEMPORAL) 或给世界着色器的 Look 设置 uniform("TemporalInput",1)。GLSL 与 JSON 声明实际使用的 uniform。核心只在请求时绑定，上一帧不可用时矩阵为单位矩阵。

| 变量 | 内容 |
|---|---|
| vec4 TemporalInfo | x 为相机历史有效位，y 为帧间秒数，z 为连续帧号对 4096 取余，w 为连续帧龄 |
| vec4 FrameJitter | xy 为本帧世界投影偏移，zw 为上帧偏移，单位是物理像素，正 Y 向上 |
| mat4 ClipToPrevious | 当前裁剪坐标到上帧裁剪坐标，含相机平移和两帧实际投影，使用后除以 w |
| vec3 PrevCameraDelta | 当前相机减上一帧相机，先用双精度相减，再转 float |
| mat4 PrevProjMat、PrevViewMat、PrevViewProjMat | 上一帧投影、视图和组合矩阵，世界坐标须相对上一帧相机 |
| mat4 PrevInvProjMat、PrevInvViewMat | 以上投影、视图的逆矩阵 |

RenderHooks.PROJECTION_OFFSET 接受 PixelShift(x,y,requireOutput)，两轴各限正负 1 像素。第三项可为 null，或指定上一帧成功写入且尺寸和世界仍匹配的命名目标。只影响主世界，在手持物和 HUD 之前恢复。裁剪视锥仍使用原始投影。关闭时释放返回的 Binding。RenderMetrics.pressureLevel() 可无分配读取压力。WorldPost 的 MaxPressure 标记限制通道参与的最高档位。CaptureColor 让同阶段深度生产者提前一起复制颜色，供后续消费者复用。

### 运动与分层深度

- temporal_common.glsl 提供 previousSurface(uv,depth,out previous)。归一化坐标以左下角为原点。已有投影偏移体现在实际矩阵中，不要重复叠加。
- TemporalPass.motion(group,stage,order,name,scale) 需要 temporal_motion 与 temporal_common.glsl，输出可共享 RG16F 当前 UV 减上一帧 UV，(2,2) 表示无效。仅按静态表面推算。合成本身直接计算，无需额外速度目标。
- 每个移动物体或骨骼挂点各持有一个 MotionTrack。在渲染回调调用 sample(worldPoint,maxDistance)，返回 Sample 或 null。deltaUvDepth 是两帧位置分别投影后的差值。切换跟踪对象或卸载时 reset()。WorldDraw.shaderMesh 可传 track.bind(look)，GLSL 导入 temporal_object.glsl，声明对应 JSON 的 PreviousOrigin、PrevViewProjMat 和 TemporalInfo。previousObject(oldLocal,out uvDepth) 接受以旧原点为基准、已按旧姿态变换到世界轴的顶点。脚本需自己提供旧姿态与局部形变。
- DepthPyramid(prefix,levels) 逐级以 2×2 归约最小与最大设备深度，使用 RG32F，奇数边界向上取整。需要 hiz_first、hiz_reduce、hiz_common.glsl。build(group,stage,order) 注册 1～12 级，首级为半宽半高。消费者用 input(look,sampler,index) 指定层级，索引从 1 开始，原始像素坐标除以 2 的 index 次方后向下取整。先注册所有通道，未继续使用的层级在末次读取后可复用。通过 group.close() 撤销。
