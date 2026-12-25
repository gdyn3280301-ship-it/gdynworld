package com.gaodynasty.gdynworld.internal.combat;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.script.ScriptCarrier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** 活物最近十六刻在哪。每刻记一次，每个只写四个数；没人在的维度不记。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Trails {
    /** 一刻挪这么远（格）的是传送，不能往回接。 */
    private static final double JUMP = 8;
    public static final int KEPT = 16;

    private Trails() {}

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (!GdynServerConfig.lagCompensation()) return;
        int now = event.getServer().getTickCount();
        for (ServerLevel level : event.getServer().getAllLevels()) {
            if (level.players().isEmpty()) continue;
            for (Entity e : level.getAllEntities()) {
                if (!(e instanceof LivingEntity)) continue;
                var c = (ScriptCarrier) e;
                double[] t = c.lordera$trail();
                if (t == null) c.lordera$setTrail(t = new double[KEPT * 4]);
                int i = (now & KEPT - 1) * 4;
                t[i] = now;
                t[i + 1] = e.getX();
                t[i + 2] = e.getY();
                t[i + 3] = e.getZ();
            }
        }
    }

    /** {@code ticks} 刻以前在哪。没记那么久的给能找到的最早那一刻。 */
    public static Vec3 at(LivingEntity e, double ticks) {
        Vec3 here = e.position();
        double[] t = ((ScriptCarrier) e).lordera$trail();
        if (t == null || !(ticks > 0) || e.getServer() == null) return here;
        int now = e.getServer().getTickCount();
        double back = Math.min(ticks, KEPT - 1);
        Vec3 last = here;
        // 这一刻还没记，最近的一份是上一刻的
        for (int k = 1; k <= KEPT; k++) {
            int tick = now - k, i = (tick & KEPT - 1) * 4;
            if (t[i] != tick) return last;
            Vec3 p = new Vec3(t[i + 1], t[i + 2], t[i + 3]);
            if (p.distanceToSqr(last) > JUMP * JUMP) return last;
            if (k >= back) return last.lerp(p, Math.clamp(back - (k - 1), 0, 1));
            last = p;
        }
        return last;
    }
}
