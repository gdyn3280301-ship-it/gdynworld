package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.asset.GlbLights;
import com.gaodynasty.gdynworld.internal.client.fx.BlockTones;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * 船上的灯照亮周围的地面和生物：当成会动的点光画，每帧跟着船走，不改世界的光照，也不用重建区块。
 * 只是画面，不影响刷怪。最近的几盏才画，和模型发光共用名额和开关。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
final class ShipLights {
    /** 位置按格子坐标，亮度 0～15。 */
    record Lamp(Vec3 at, int glow, int color) {}

    /** 每这么多格合成一盏。 */
    private static final int GROUP = 5, SIGHT = 64;

    private ShipLights() {}

    static List<Lamp> find(ClientPieces.Piece p) {
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<double[]> groups = null;
        var at = new BlockPos.MutableBlockPos();
        for (long c : p.cells) {
            at.set(c);
            int x = at.getX(), y = at.getY(), z = at.getZ();
            at.move(p.base);
            BlockState s = p.space().getBlockState(at);
            int glow = s.getLightEmission(p.space(), at);
            if (glow < 4) continue;
            if (groups == null) groups = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
            double[] g = groups.computeIfAbsent(BlockPos.asLong(Math.floorDiv(x, GROUP), Math.floorDiv(y, GROUP), Math.floorDiv(z, GROUP)), k -> new double[8]);
            int tint = BlockTones.glow(s);
            g[0] += glow * (x + 0.5); g[1] += glow * (y + 0.5); g[2] += glow * (z + 0.5); g[3] += glow;
            g[4] = Math.max(g[4], glow);
            g[5] += glow * (tint >> 16 & 255); g[6] += glow * (tint >> 8 & 255); g[7] += glow * (tint & 255);
        }
        if (groups == null) return List.of();
        var out = new ArrayList<Lamp>(groups.size());
        for (double[] g : groups.values())
            out.add(new Lamp(new Vec3(g[0] / g[3], g[1] / g[3], g[2] / g[3]), (int) g[4], 0xFF000000 | (int) (g[5] / g[3]) << 16 | (int) (g[6] / g[3]) << 8 | (int) (g[7] / g[3])));
        return List.copyOf(out);
    }

    @SubscribeEvent
    static void onRender(RenderLevelStageEvent event) {
        if (com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.active()) return;
        var level = Minecraft.getInstance().level;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || level == null || !GdynClientConfig.modelLights()) return;
        Vec3 eye = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (var e : ClientBodies.BODIES.values()) for (var p : ClientPieces.of(e.id)) {
            if (p.lamps.isEmpty()) continue;
            var pose = p.shown(partial);
            if (pose == null || pose.position().distanceToSqr(eye) > (SIGHT + e.radius) * (SIGHT + e.radius)) continue;
            for (int i = 0; i < p.lamps.size(); i++) {
                Lamp l = p.lamps.get(i);
                Vec3 at = pose.world(l.at);
                double d = at.distanceToSqr(eye);
                if (d > SIGHT * SIGHT) continue;
                double power = l.glow / 15.0 * GlbLights.dark(level, at, partial) * Math.clamp((SIGHT - Math.sqrt(d)) / 12, 0, 1);
                if (power < 0.03) continue;
                GlbLights.offer(new GlbLights.Light(~((long) p.id << 20 | i), at, l.color, (float) power, 3 + l.glow * 0.5F, d));
            }
        }
    }
}
