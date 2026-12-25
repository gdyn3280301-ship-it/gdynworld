# 地面反射（SSR）与 GLB 金属反射

这是可移除的外部模块。将 examples/ground-reflections 下的 client_scripts 和 shaders 合并到当前实例的 gdynworld 下，保留目录结构。单人开发实例已安装。客户端打开自定义渲染，再在设置的「光影」页开启「地面反射（SSR）」。开关默认关闭，光影包接管时停用。单开开关不会自动安装模块。

其他 ClientScript 可直接 import visuals.GroundReflections，在客户端线程使用这组脚本 API。调用者和模块要一起安装、一起编译。示例只保留金属反射，并在调用者关闭时还原。

```java
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import visuals.GroundReflections;

public final class DryGround extends ClientScript {
    @Override public void init() {
        GroundReflections.set("weather:dry", new GroundReflections.Settings(0, 1, 8, .94f));
    }
    @Override public void close() {
        GroundReflections.remove("weather:dry");
    }
}
```

Settings 依次为地面强度、金属强度、追踪距离（1 到 10 格）、地面法线向上分量下限。其余三项范围均为 0 到 1。current() 读当前参数，默认值为 1、1、10、0.94。每个调用者使用独立 ID，最后一次 set 生效，remove 后恢复上一份参数。两项强度均为零时停止绘制。脚本不能通过这个 API 打开玩家关闭的总开关。

改 client_scripts/visuals/GroundReflections.java 调整默认值或触发条件，改 shaders/reflections.fsh 调整追踪、粗糙度过滤和边缘淡出，shaders/reflections.json 声明输入。保存后走脚本和着色器热重载。只反射屏幕内可见信息，普通地形按朝向筛选，草地也可能反光。GLB 金属依赖 GPU 材质缓冲。快速和其他画质最多追踪 12 和 24 步。

通用世界后处理使用 ClientShaders.screen 配合 Shaders.screen()。以下标记通过 .uniform("WorldPost", 1) 一类调用传入，按键是否存在判断，关闭时省略该键。WorldPost 在世界表面合成后、景深和调色前执行，跳过 HUD 阶段。MaterialInput 请求材质缓冲。RequiresReflections 遵守客户端反射开关。着色器 JSON 可用稳定的 server:资源名引用自己的阶段，热重载由核心处理版本。TapCount 是核心按画质和预算提供的 int 采样数。

## 只让选中的表面反射

需要完整安装 examples/ground-reflections 的两个脚本和三个着色器文件，包括 visuals/WorldMask.java 和 world_cells.glsl。客户端脚本在 init 中任选一种调用，在 close 中调用 GroundReflections.remove("pond:surface")。

```java
// 原版水、脚本流体逻辑 ID 或模组流体注册 ID。包含同类流动态，排除含水方块。
GroundReflections.onlyFluid("pond:surface", "minecraft:water", GroundReflections.DEFAULT);

// 自定义选择规则。这里选取海平面以上的冰。
GroundReflections.set("pond:surface", GroundReflections.DEFAULT,
    (world, pos, state) -> pos.getY() >= world.getSeaLevel()
        && state.is(net.minecraft.world.level.block.Blocks.ICE));
```

两种选择模式都只使用地面强度，不给其他金属模型额外加反射。普通 set(owner, settings) 可恢复无筛选模式。选择器只读，位置对象会复用，不要保存它或在里面加载区块。

WorldMask 是独立脚本库。它用客户端已经加载的方块状态生成选择贴图，可给任意屏幕效果复用。创建时给独立的非 server 命名空间 .png ID 和选择函数，通过 mask.bind(look) 添加 CellSampler 和 UseCells，每个客户端 tick 调 mask.tick()，卸载时 mask.close()。着色器导入 #moj_import "world_cells.glsl"，JSON 声明 CellSampler、UseCells 和 CameraLocal，再用 selectedCell(相对相机的世界坐标) 查询。CameraLocal 是核心将相机各轴按 256 格取正余数的 vec3，避免远离出生点时丢失小数精度。

窗口为相机周围 32×16×32 格。贴图被请求后才扫描，通常四个游戏刻刷新一次，相机移动四格提前刷新。首帧可能尚无选择。通过可见深度估计像素所属方格，未写深度的透明面、同格内多个物体和遮挡边缘无法保证逐像素区分。反射仍需通过朝向和距离筛选。
