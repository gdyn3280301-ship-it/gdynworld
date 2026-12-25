package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import net.minecraft.server.level.ServerLevel;

import java.util.Map;

/** 几秒里最多断出来多少个小残骸，多了的不再当物体算。 */
final class Debris {
    private static final int MOST = 12, SPAN = 60;
    private static final Map<ServerLevel, int[]> RECENT = PerLevel.map();

    private Debris() {}

    static boolean room(ServerLevel level) {
        int now = level.getServer().getTickCount();
        int[] ring = RECENT.computeIfAbsent(level, l -> {
            int[] r = new int[MOST + 1];
            java.util.Arrays.fill(r, -SPAN - 1);
            return r;
        });
        int next = ring[MOST] < 0 ? 0 : ring[MOST];
        // 服务器吃紧时名额跟着少
        if (now - ring[Math.floorMod(next - com.gaodynasty.gdynworld.api.script.ServerLoad.share(MOST), MOST)] <= SPAN) return false;
        ring[next] = now;
        ring[MOST] = (next + 1) % MOST;
        return true;
    }
}
