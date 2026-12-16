package com.gaodynasty.gdynworld.api.script.client;

/**
 * 客户端组件的<b>可选</b>基类：不继承也行，类里写了参数句柄或 {@code init()} / {@code tick()} / {@code renderHud(...)} 这些方法，放进客户端脚本的字段就是组件。
 * <p>
 * 客户端组件：客户端脚本里的一个字段，自带参数（{@code Param} 静态句柄）和同一套回调，跟着脚本一起加载、卸载。
 * 回调在脚本自己的之后调，按字段声明顺序（基类的字段在前）。
 * <pre>{@code
 * public class Crosshair extends ClientPart {
 *     static final Param.Dbl SIZE = Param.decimal("size", 4).range(1, 16);
 *     @Override public void renderHud(GuiGraphics g, float pt) { ... }
 * }
 *
 * public class GunHud extends ClientScript {
 *     final Crosshair cross = new Crosshair();    // 字段名就是组件名：参数在设置页是 cross.size，本机按组件名分开存
 * }
 * }</pre>
 * 组件里可以再放组件；同一个组件类可以放好几份，各是各的参数。
 */
public abstract class ClientPart extends com.gaodynasty.gdynworld.api.script.ParamHolder {
    private ClientScript script;
    private String name = "";

    /** 所在的脚本。 */
    public final ClientScript script() {
        return script;
    }

    public final <S> S script(Class<S> type) {
        return type.cast(script);
    }

    /** 组件名：字段名，组件里的组件是 {@code 外层.里层}。 */
    public final String name() {
        return name;
    }

    public void init() {}

    public void close() {}

    public void renderWorld(WorldDraw draw) {}

    public void renderHud(net.minecraft.client.gui.GuiGraphics g, float partialTick) {}

    public void renderStage(WorldDraw.Stage stage, WorldDraw draw) {}

    public void tick() {}

    /** 供脚本引擎内部使用。 */
    public final void bindEngine(ClientScript script, String name) {
        this.script = script;
        this.name = name;
    }
}
