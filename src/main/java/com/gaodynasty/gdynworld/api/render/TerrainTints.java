package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.fx.WorldPass;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Client-thread registrations. Mesh builders only read immutable snapshots, never script code. */
@EventBusSubscriber(modid = "gdynworld", value = Dist.CLIENT)
public final class TerrainTints {
    private TerrainTints() {}
    private static final ArrayList<Rule> rules = new ArrayList<>();
    private static volatile Map<Object,Integer> published = Map.of();
    private static boolean dirty;

    private static final class Rule implements RenderHooks.Binding {
        final Object key;
        final int rgb;
        final Class<?> owner = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.caller();
        Rule(Object key, int rgb) {
            this.key = Objects.requireNonNull(key);
            this.rgb = rgb & 0xffffff;
            rules.add(this);
            dirty = true;
        }
        @Override public void close() {
            if (rules.remove(this)) dirty = true;
        }
    }

    /** Applies to quads with a tint index, not arbitrary uncolored textures. */
    public static RenderHooks.Binding block(Block block, int rgb) { return new Rule(block, rgb); }
    public static RenderHooks.Binding fluid(Fluid fluid, int rgb) { return new Rule(fluid, rgb); }

    static void purge(java.util.function.Predicate<Class<?>> stale) {
        if (rules.removeIf(r -> com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.stale(stale, r.owner))) dirty = true;
    }

    static void clear() {
        rules.clear();
        dirty = true;
    }

    static boolean publish(boolean enabled) {
        if (!enabled && published.isEmpty()) return false;
        if (enabled && !dirty) return false;
        var map = new HashMap<Object,Integer>();
        if (enabled) for (Rule rule : rules) {
            if (rule.key instanceof FlowingFluid fluid) {
                map.put(fluid.getSource(), rule.rgb);
                map.put(fluid.getFlowing(), rule.rgb);
            } else map.put(rule.key, rule.rgb);
        }
        dirty = !enabled;
        if (published.equals(map)) return false;
        published = Map.copyOf(map);
        return true;
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        if (rules.isEmpty() && published.isEmpty()) return;
        var mc = Minecraft.getInstance();
        if (!publish(mc.level != null && RenderMode.custom()) || mc.level == null) return;
        if ((Object)mc.levelRenderer instanceof WorldPass.TerrainSource source) {
            var area = source.gdynworld$area();
            if (area != null && area.sections != null)
                for (var section : area.sections) if (section != null) section.setDirty(false);
        }
    }

    public static int apply(Object key, int original) {
        var snapshot = published;
        if (snapshot.isEmpty()) return original;
        Integer rgb = snapshot.get(key);
        return rgb == null ? original : (original & 0xff000000) | rgb;
    }
}
