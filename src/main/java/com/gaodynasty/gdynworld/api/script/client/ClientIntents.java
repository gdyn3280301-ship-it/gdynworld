package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.PartSet;
import com.gaodynasty.gdynworld.internal.script.IntentNet;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 客户端的预告（服务端 {@code Intents}）。核心只收、只按时间算进度，<b>怎么画全由客户端脚本登记</b>：
 * <ul>
 *   <li>{@link #shape(String, Drawer)}：某种形状默认怎么画（内置 {@code core:BasicTelegraph} 给圆、环、线、扇形各登记了一个地面预警）；</li>
 *   <li>{@link #look(String, Drawer)}：服务端声明 {@code IntentSpec.look("mymod:glyph")} 的用这个画（同一种形状各技能不同样子）；</li>
 *   <li>声明了着色器（{@code IntentSpec.look(shader, Shaders.Look)}）的核心直接交给着色器系统，{@code Progress} 就是预告进度；</li>
 *   <li>{@link #onShow} / {@link #onHide}：HUD 警告、屏幕边缘箭头、音效、落地时的特效；{@link #all()} 随时读全部。</li>
 * </ul>
 * 后登记的同一个 ID 替换前一个，所以重载客户端脚本不会叠。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientIntents {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 着色器外观的句柄（和脚本着色器的句柄错开）。 */
    private static final long SHADER_BIT = Long.MIN_VALUE;

    /** 每帧画一个预告。 */
    @FunctionalInterface
    public interface Drawer {
        void draw(ClientIntent intent, WorldDraw draw, float partial);
    }

    /** 声明（服务端每种发一次）。 */
    public record SpecDef(String id, String kind, float[] shape, PartSet tags, int color, String clientLook,
                          @Nullable ResourceLocation shader, @Nullable Shaders.Look look) {}

    private static final Map<Integer, SpecDef> SPECS = new HashMap<>();
    private static final Long2ObjectOpenHashMap<ClientIntent> ACTIVE = new Long2ObjectOpenHashMap<>();
    private static final Map<String, Drawer> SHAPES = new HashMap<>(), LOOKS = new HashMap<>();
    private static final Map<String, Consumer<ClientIntent>> SHOW = new LinkedHashMap<>();
    private static final Map<String, BiConsumer<ClientIntent, Boolean>> HIDE = new LinkedHashMap<>();

    private ClientIntents() {}

    /** 形状 {@code kind} 的默认画法。 */
    public static void shape(String kind, Drawer drawer) {
        SHAPES.put(kind, drawer);
    }

    /** 外观 {@code id} 的画法（服务端 {@code IntentSpec.look(id)}）。 */
    public static void look(String id, Drawer drawer) {
        LOOKS.put(id, drawer);
    }

    /** 新出现时（同一个句柄更新不再调）。{@code id} 是这条监听的名字。 */
    public static void onShow(String id, Consumer<ClientIntent> action) {
        SHOW.put(id, action);
    }

    /** 结束时：第二个参数 true 是落地，false 是撤回。 */
    public static void onHide(String id, BiConsumer<ClientIntent, Boolean> action) {
        HIDE.put(id, action);
    }

    public static void remove(String id) {
        SHOW.remove(id);
        HIDE.remove(id);
        SHAPES.remove(id);
        LOOKS.remove(id);
    }

    /** 正在进行的全部（只读）。 */
    public static Collection<ClientIntent> all() {
        return Collections.unmodifiableCollection(ACTIVE.values());
    }

    // ---- 引擎用 ----

    public static void engineSpec(IntentNet.Spec p) {
        SPECS.put(p.index(), new SpecDef(p.id(), p.kind(), p.shape(), PartSet.of(p.tags().toArray(String[]::new)), p.color(), p.clientLook(),
                p.shader(), p.look()));
    }

    public static void engineShow(IntentNet.Show p) {
        SpecDef def = SPECS.get(p.spec());
        if (def == null) {
            return;
        }
        ClientIntent i = ACTIVE.get(p.handle());
        boolean fresh = i == null;
        if (fresh) {
            i = new ClientIntent(p.handle());
            ACTIVE.put(p.handle(), i);
        }
        i.spec = def;
        i.x = p.x();
        i.y = p.y();
        i.z = p.z();
        i.dx = p.dx();
        i.dy = p.dy();
        i.dz = p.dz();
        i.anchor = p.anchor();
        i.target = p.target();
        i.caster = p.caster();
        i.start = p.start();
        i.impact = p.impact();
        i.params = p.params();
        if (def.shader() != null && def.look() != null) {
            Shaders.Look look = Shaders.copyOf(def.look()).ticks((int) Math.max(1, i.impact - i.start));
            for (int k = 0; k < 4; k++) {
                if (i.params[k] != 0) {
                    look.param(k, i.params[k]);
                }
            }
            com.gaodynasty.gdynworld.internal.client.fx.ShaderFx.playFrom(SHADER_BIT | p.handle(), def.shader(), look, i.pos(1), i.anchor,
                    i.end(1), -1, i.start);
        }
        if (fresh) {
            for (Consumer<ClientIntent> l : SHOW.values()) {
                try {
                    l.accept(i);
                } catch (RuntimeException e) {
                    LOGGER.error("ClientIntents onShow failed", e);
                }
            }
        }
    }

    public static void engineHide(long handle, boolean impacted) {
        ClientIntent i = ACTIVE.remove(handle);
        if (i == null) {
            return;
        }
        if (i.spec.shader() != null) {
            com.gaodynasty.gdynworld.internal.client.fx.ShaderFx.stop(SHADER_BIT | handle);
        }
        for (BiConsumer<ClientIntent, Boolean> l : HIDE.values()) {
            try {
                l.accept(i, impacted);
            } catch (RuntimeException e) {
                LOGGER.error("ClientIntents onHide failed", e);
            }
        }
    }

    public static void engineRender(WorldDraw draw) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        float partial = draw.partialTick();
        Minecraft mc = Minecraft.getInstance();
        long now = mc.level != null ? mc.level.getGameTime() : 0;
        var it = ACTIVE.values().iterator();
        while (it.hasNext()) {
            ClientIntent i = it.next();
            if (now > i.impact + 40) {
                it.remove();   // 收掉的包丢了：落地两秒后自己清
                continue;
            }
            if (i.spec.shader() != null) {
                continue;   // 着色器系统在画
            }
            Drawer d = !i.spec.clientLook().isEmpty() ? LOOKS.get(i.spec.clientLook()) : SHAPES.get(i.spec.kind());
            if (d == null) {
                continue;
            }
            try {
                d.draw(i, draw, partial);
            } catch (RuntimeException e) {
                LOGGER.error("Intent drawer for {} failed", i.spec.id(), e);
                if (!i.spec.clientLook().isEmpty()) {
                    LOOKS.remove(i.spec.clientLook());
                } else {
                    SHAPES.remove(i.spec.kind());
                }
            }
        }
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ACTIVE.clear();
        SPECS.clear();
    }
}
