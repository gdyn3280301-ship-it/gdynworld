package com.gaodynasty.gdynworld.api.script.client;

/**
 * 客户端脚本：可以继承别的客户端脚本里的抽象基类（回调照 Java 重写，参数句柄沿继承链读），也可以用字段放组件（{@link ClientPart}）。
 * <p>
 * 客户端脚本：写在内置脚本源文件里的静态内部类（{@code public static class Client extends ClientScript}），只在客户端注册、运行。
 * 服务端那部分照常在服务端跑；同一个文件，两端分开。首版只有随模组发布的内置脚本能这样写，外置的客户端脚本另外分发。
 * <p>
 * 画东西用 {@link WorldDraw}（世界里）和原版 {@code GuiGraphics}（屏幕上）；读客户端知道的东西用 {@link ClientView}
 * （同步来的工地、建筑、控制模式的输入状态）。所有显示文字用语言键。
 */
public abstract class ClientScript extends com.gaodynasty.gdynworld.api.script.ManagedScript {
    /** 加载后调一次：注册输入手势（{@link ClientInputs}）这类一次性的事。 */
    public void init() {}

    /** 卸载、禁用、热重载或退出世界前调一次：清理自己注册的外部监听器或资源。 */
    public void close() {}

    /** 世界里画东西，每帧一次（半透明方块之后）。 */
    public void renderWorld(WorldDraw draw) {}

    /** 屏幕上画东西（HUD），每帧一次。 */
    public void renderHud(net.minecraft.client.gui.GuiGraphics g, float partialTick) {}

    /** 在某个渲染阶段画（世界坐标，见 {@link WorldDraw.Stage}）。只重写要用的；没重写的脚本不会被每个阶段调。 */
    public void renderStage(WorldDraw.Stage stage, WorldDraw draw) {}

    /** 每客户端刻一次。 */
    public void tick() {}

    // ---- 组件 ----

    private java.util.List<Object> parts = java.util.List.of();
    private static final Class<?>[] NONE = {};
    private static final Class<?>[] WORLD = {WorldDraw.class};
    private static final Class<?>[] HUD = {net.minecraft.client.gui.GuiGraphics.class, float.class};
    private static final Class<?>[] STAGE = {WorldDraw.Stage.class, WorldDraw.class};

    /** 这个脚本里的组件（字段声明顺序，基类的在前；继承 {@link ClientPart} 的和没继承的都在）。 */
    public final java.util.List<Object> parts() {
        return parts;
    }

    /** 供脚本引擎内部使用：找出组件、接上脚本。 */
    public final void engineBindParts() {
        parts = java.util.List.copyOf(com.gaodynasty.gdynworld.internal.script.ScriptInherit.attachParts(getClass(), this));
    }

    /** 供脚本引擎内部使用：先脚本自己，再组件。 */
    public final void engineInit() {
        try {
            init();
            for (Object p : parts) {
                if (p instanceof ClientPart c) c.init();
                else com.gaodynasty.gdynworld.internal.script.Components.call(p, "init", NONE);
            }
        } catch (RuntimeException | Error failure) {
            engineCloseOwned();
            throw failure;
        }
    }

    public final void engineClose() {
        try {
            close();
            for (Object p : parts) {
                if (p instanceof ClientPart c) c.close();
                else com.gaodynasty.gdynworld.internal.script.Components.call(p, "close", NONE);
            }
        } finally {
            engineCloseOwned();
        }
    }

    public final void engineRenderWorld(WorldDraw draw) {
        renderWorld(draw);
        for (Object p : parts) {
            if (p instanceof ClientPart c) c.renderWorld(draw);
            else com.gaodynasty.gdynworld.internal.script.Components.call(p, "renderWorld", WORLD, draw);
        }
    }

    public final void engineRenderHud(net.minecraft.client.gui.GuiGraphics g, float partialTick) {
        renderHud(g, partialTick);
        for (Object p : parts) {
            if (p instanceof ClientPart c) c.renderHud(g, partialTick);
            else com.gaodynasty.gdynworld.internal.script.Components.call(p, "renderHud", HUD, g, partialTick);
        }
    }

    public final void engineRenderStage(WorldDraw.Stage stage, WorldDraw draw) {
        renderStage(stage, draw);
        for (Object p : parts) {
            if (p instanceof ClientPart c) c.renderStage(stage, draw);
            else com.gaodynasty.gdynworld.internal.script.Components.call(p, "renderStage", STAGE, stage, draw);
        }
    }

    public final void engineTick() {
        tick();
        for (Object p : parts) {
            if (p instanceof ClientPart c) c.tick();
            else com.gaodynasty.gdynworld.internal.script.Components.call(p, "tick", NONE);
        }
    }

    /** 供脚本引擎内部使用：有没有组件要在渲染阶段画。 */
    public final boolean engineStagesInParts() {
        for (Object p : parts) {
            if (com.gaodynasty.gdynworld.internal.script.Components.find(p.getClass(), "renderStage", STAGE) != null) return true;
        }
        return false;
    }
}
