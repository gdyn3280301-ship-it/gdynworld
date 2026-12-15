# 定向体积光与吸光

安装 examples/volume-light 下的 client_scripts 和 shaders 到同一个 gdynworld 目录。该模块只提供 API，进入世界时不自动绘制。调用者保存返回值，重建前和 close 时释放。下面的客户端脚本在玩家前方 3 格创建由下向上扩张的光束，位置固定在生成时的世界坐标。

```java
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import visuals.VolumeLight;

public final class RisingLight extends ClientScript {
    private VolumeLight light;

    @Override public void tick() {
        var player = Minecraft.getInstance().player;
        if (player == null || light != null) return;
        Vec3 base = player.position().add(player.getForward().multiply(1, 0, 1).normalize().scale(3));
        light = VolumeLight.between(base, base.add(0, 6, 0), .15, 1.2, VolumeLight.DEFAULT);
    }

    @Override public void close() {
        if (light != null) light.close();
        light = null;
    }
}
```

between 的参数为起点、终点、起始半径、结束半径、样式。长度 0.01 到 128 格，半径 0 到 32 格，较大的半径至少 0.01 格。半径相同为圆柱，交换两端坐标可反转方向。渲染距离仍受客户端特效距离限制。

可将最后一项替换为 new VolumeLight.Style(0x80CCFF, .45, .55, -.3, .35, -1)。参数依次为 RGB、强度（-8 到 8）、边缘柔和度（0 到 1）、散射方向偏好（-0.9 到 0.9）、扰动量（0 到 1）、轴向流速（-16 到 16 格每秒）。正强度混入颜色，负强度按穿过的距离压暗，零强度不提交绘制。正的散射偏好沿传播方向更亮，负值反向更亮。负流速让纹理逆向运动。光束只计算相机到可见表面的区间，不计算光源到场景的投影阴影，也不修改原版亮度。

自定义算法可复用 gdynworld:effect_volume 顶点着色器和 effect_depth.glsl、effect_volume.glsl。通过 Shaders.billboard(包围球半径).uniform("VolumePass", 1) 加入体积预算。快速画质最多同时一个，其他画质四个。核心提供 StepLimit 和相机数据，着色器自行决定体积形状和颜色。自定义渲染关闭或光影包接管时跳过。

