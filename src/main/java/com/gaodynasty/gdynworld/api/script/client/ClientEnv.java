package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 客户端脚本改氛围：雾色、天空色、雾的远近（只改显示，不动世界的时间、天气）。几个覆盖按登记 ID 共存，
 * 每个带强度 0～1（和原版按强度混合），强度最大的那个说了算的部分按强度混。脚本每刻按玩家位置改强度就是区域渐变。
 * <pre>{@code
 * ClientEnv.set("mymod:blood_moon", ClientEnv.Look.of().fog(0x5A0A12).sky(0x3A0508).fogRange(4, 48), 0.8);
 * ClientEnv.clear("mymod:blood_moon");
 * }</pre>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientEnv {
    /** 一份氛围：没设的项（-1）不改。 */
    public static final class Look {
        int fog = -1, sky = -1;
        float near = -1, far = -1;

        public static Look of() {
            return new Look();
        }

        public Look fog(int rgb) {
            this.fog = rgb < 0 ? -1 : rgb & 0xFFFFFF;
            return this;
        }

        public Look sky(int rgb) {
            this.sky = rgb < 0 ? -1 : rgb & 0xFFFFFF;
            return this;
        }

        public Look fogRange(double near, double far) {
            this.near = (float) near;
            this.far = (float) far;
            return this;
        }
    }

    private record Entry(Look look, double strength) {}

    private static final Map<String, Entry> ACTIVE = new LinkedHashMap<>();

    private ClientEnv() {}

    public static void set(String id, Look look, double strength) {
        if (strength <= 0) {
            ACTIVE.remove(id);
        } else {
            ACTIVE.put(OWNERS.tag(id), new Entry(look, Math.min(1, strength)));
        }
    }

    public static void clear(String id) {
        ACTIVE.remove(id);
    }

    public static void clearAll() {
        ACTIVE.clear();
        OWNERS.clear();
    }

    /** 引擎用：热重载只换了几个脚本时，撤掉被换掉的脚本登记的。 */
    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        OWNERS.purge(stale, ACTIVE::remove);
    }

    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<String> OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();

    @FunctionalInterface
    private interface Pick {
        boolean has(Look l);
    }

    /** 这一项最强的那个覆盖。 */
    private static Entry strongest(Pick pick) {
        Entry best = null;
        for (Entry e : ACTIVE.values()) {
            if (pick.has(e.look) && (best == null || e.strength > best.strength)) {
                best = e;
            }
        }
        return best;
    }

    private static float mix(float a, float b, double t) {
        return (float) (a + (b - a) * t);
    }

    @SubscribeEvent
    static void onFogColor(ViewportEvent.ComputeFogColor event) {
        Entry e = strongest(l -> l.fog >= 0);
        if (e != null) {
            int c = e.look.fog;
            event.setRed(mix(event.getRed(), ((c >> 16) & 0xFF) / 255F, e.strength));
            event.setGreen(mix(event.getGreen(), ((c >> 8) & 0xFF) / 255F, e.strength));
            event.setBlue(mix(event.getBlue(), (c & 0xFF) / 255F, e.strength));
        }
    }

    @SubscribeEvent
    static void onFog(ViewportEvent.RenderFog event) {
        Entry e = strongest(l -> l.far > 0);
        if (e != null) {
            event.setNearPlaneDistance(mix(event.getNearPlaneDistance(), e.look.near, e.strength));
            event.setFarPlaneDistance(mix(event.getFarPlaneDistance(), e.look.far, e.strength));
            event.setCanceled(true);   // 用改过的距离
        }
    }

    /** 引擎用（天空颜色的注入点调）：改过的天空色，没有覆盖就原样返回。 */
    public static Vec3 sky(Vec3 vanilla) {
        if (ACTIVE.isEmpty()) {
            return vanilla;
        }
        Entry e = strongest(l -> l.sky >= 0);
        if (e == null) {
            return vanilla;
        }
        int c = e.look.sky;
        return vanilla.lerp(new Vec3(((c >> 16) & 0xFF) / 255.0, ((c >> 8) & 0xFF) / 255.0, (c & 0xFF) / 255.0), e.strength);
    }
}
