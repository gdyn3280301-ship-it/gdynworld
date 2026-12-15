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
- 输出是和主画面同尺寸的颜色贴图，普通模式 RGBA8，HDR 模式 RGBA16F。深度仍来自原场景。每个普通目标一张贴图，读取历史时两张交替使用。命名目标的颜色贴图合计上限 128 MiB，超出时跳过分配。1080p 普通历史目标约 15.8 MiB。每个通道多一次全屏绘制。此示例使用固定的每帧权重，没有运动矢量重投影，转动相机也会留下残影。

