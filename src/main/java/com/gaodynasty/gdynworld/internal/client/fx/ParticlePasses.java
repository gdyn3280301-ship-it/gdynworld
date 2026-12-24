package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.ParticleLayers;
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.RenderSupport;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** 粒子 / 天气程序替换（原版接入：GameRendererMixin 的 getParticleShader、ParticleEngine 的类别、天气绘制期间）。 */
public final class ParticlePasses {
    private ParticlePasses() {}

    private record Rule(ResourceLocation shader, EnumSet<ParticleLayers.Sheet> sheets, Class<?> owner) implements RenderHooks.Binding {
        @Override public void close() { RULES.remove(this); }
    }

    private static final List<Rule> RULES = new ArrayList<>();
    private static ParticleLayers.Sheet current = ParticleLayers.Sheet.OTHER;
    private static boolean weather;

    public static RenderHooks.Binding program(String shader, Set<ParticleLayers.Sheet> sheets) {
        var rule = new Rule(ResourceLocation.parse(shader), sheets.isEmpty() ? EnumSet.allOf(ParticleLayers.Sheet.class) : EnumSet.copyOf(sheets),
                ScriptOwner.caller());
        RULES.add(rule);
        return rule;
    }

    /** ParticleEngine 每个类别开始画时。 */
    public static void sheet(ParticleRenderType type) {
        current = type == ParticleRenderType.TERRAIN_SHEET ? ParticleLayers.Sheet.TERRAIN
                : type == ParticleRenderType.PARTICLE_SHEET_OPAQUE ? ParticleLayers.Sheet.OPAQUE
                : type == ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT ? ParticleLayers.Sheet.TRANSLUCENT
                : type == ParticleRenderType.PARTICLE_SHEET_LIT ? ParticleLayers.Sheet.LIT
                : ParticleLayers.Sheet.OTHER;
    }

    public static void weather(boolean on) {
        weather = on;
    }

    /** GameRenderer.getParticleShader 的替换；null = 用原版。 */
    @Nullable
    public static ShaderInstance replace() {
        if (RULES.isEmpty() || ZoomPass.active() || RenderCapabilities.first(RenderSupport.Feature.PARTICLE_LAYERS) != null) return null;
        ParticleLayers.Sheet sheet = weather ? ParticleLayers.Sheet.WEATHER : current;
        for (int i = RULES.size() - 1; i >= 0; i--) {
            Rule r = RULES.get(i);
            if (!r.sheets.contains(sheet)) continue;
            ShaderInstance s = ShaderFx.particleShader(r.shader);
            if (s == null) return null;
            var u = s.getUniform("ParticleSheet");
            if (u != null) u.set(sheet.ordinal());
            GpuRes.bind(s);
            return s;
        }
        return null;
    }

    public static void purge(Predicate<Class<?>> stale) {
        RULES.removeIf(r -> ScriptOwner.stale(stale, r.owner));
    }

    public static void clear() {
        RULES.clear();
    }
}
