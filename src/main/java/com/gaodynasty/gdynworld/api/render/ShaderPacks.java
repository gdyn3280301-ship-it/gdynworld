package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.fx.ShaderPackManager;
import java.util.List;

/**
 * 光影包生命周期（客户端脚本用）。一个光影包就是一个客户端脚本：在 {@link Pack#setup} 里登记它的全部渲染内容
 * （RenderHooks、TerrainLayers、ObjectLayers、RenderViews、GpuResources、SceneLights、世界后处理……）。核心负责：
 * <ul>
 *   <li>依赖（{@code needs}：别的包必须已启用）和顺序（{@code after}：在这些包之后装）；</li>
 *   <li>能力声明（{@code requires}）：要的功能不可用时（光影包开着、自定义渲染关了、地形后端不支持）先撤下，恢复后自动重装；</li>
 *   <li>预设：切预设时撤下重装，{@link Context#preset()} 读当前预设；</li>
 *   <li>失败回滚：setup 抛异常就撤掉这个脚本登记的全部渲染内容，依赖它的包一起撤下；</li>
 *   <li>撤下时释放通道、GPU 资源、监听，并作废上一帧历史。</li>
 * </ul>
 * 启停和预设选择记在本机 {@code config/gdynworld-shaderpacks.json}。每个脚本只定义一个包（撤下时按脚本整体撤）。
 */
public final class ShaderPacks {
    private ShaderPacks() {}

    public enum State { DISABLED, WAITING, ACTIVE, FAILED }

    @FunctionalInterface
    public interface Pack {
        void setup(Context context) throws Exception;
    }

    public interface Context {
        String id();
        String preset();
        /** 撤下时调（登记的渲染内容核心会自动撤，这里只放脚本自己的状态）。 */
        void onTeardown(Runnable r);
    }

    public interface Builder {
        Builder requires(RenderSupport.Feature... features);
        Builder needs(String... packs);
        Builder after(String... packs);
        /** 可选预设，第一个是默认。 */
        Builder presets(String... names);
        Builder setup(Pack pack);
        /** 登记并按条件马上装上。 */
        void register();
    }

    public static Builder define(String id) { return ShaderPackManager.define(id); }

    public static void enable(String id, boolean on) { ShaderPackManager.enable(id, on); }

    public static void preset(String id, String preset) { ShaderPackManager.preset(id, preset); }

    public static State state(String id) { return ShaderPackManager.state(id); }

    /** 没装上的原因：{@code disabled}、{@code needs:<包>}、能力原因代号（见 {@link RenderSupport}）、{@code failed:<消息>}；装上了返回 null。 */
    public static String reason(String id) { return ShaderPackManager.reason(id); }

    public static List<String> ids() { return ShaderPackManager.ids(); }
}
