package com.gaodynasty.gdynworld.api.script.client;

/**
 * 客户端脚本：写在内置脚本源文件里的静态内部类（{@code public static class Client extends ClientScript}），只在客户端注册、运行。
 * 服务端那部分照常在服务端跑；同一个文件，两端分开。首版只有随模组发布的内置脚本能这样写，外置的客户端脚本另外分发。
 * <p>
 * 画东西用 {@link WorldDraw}（世界里）和原版 {@code GuiGraphics}（屏幕上）；读客户端知道的东西用 {@link ClientView}
 * （同步来的工地、建筑、控制模式的输入状态）。所有显示文字用语言键。
 */
public abstract class ClientScript extends com.gaodynasty.gdynworld.api.script.ParamHolder {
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
}
