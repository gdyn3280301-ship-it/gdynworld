package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.fx.ZoomPass;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.function.DoubleSupplier;

/**
 * 镜片里的第二份画面：同一个机位、同一个朝向，用更窄的视野再把世界完整画一遍，存进一张方图。
 * 实体、方块实体、船、天空、水、粒子、天气都有；手、界面、描边和自己写的后处理不进去，也不会在画面里再套画面。
 *
 * <pre>{@code
 * ZoomView scope = ZoomView.open("mypack:scope", 512, () -> aiming ? 12 : 0);   // 竖直视野多少度，0 是现在不用
 * // 画手里的镜片时：
 * if (scope.ready()) RenderSystem.setShaderTexture(0, scope.texture());         // v 朝上是画面上方
 * }</pre>
 *
 * 不用的时候一点开销都没有，两秒不用就放掉显存。一帧只画一个：最后打开、视野不是 0 的那个。
 * 热重载、换世界自动收掉。光影效果不进镜片，里面是原版的光。
 */
public interface ZoomView extends RenderHooks.Binding {
    /** @param size 图的边长，64～2048；{@code fov} 每帧问一次，竖直视野（度），不大于 0 就不画 */
    static ZoomView open(String id, int size, DoubleSupplier fov) {
        return ZoomPass.open(id, size, fov);
    }

    /** 现在用不了的原因（代号见 {@link RenderSupport}，另有 {@code fabulous_graphics}），能用是 null。 */
    @Nullable
    static String unavailable() {
        return ZoomPass.unavailable();
    }

    /** 这一帧画好了没有。没好就画你自己的替代（比如普通镜片）。 */
    boolean ready();

    /** 图的 ID，原版的 {@code RenderType} 和 {@code setShaderTexture} 都能用。 */
    ResourceLocation texture();
}
