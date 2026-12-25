package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.api.script.client.ClientPhysics;
import com.gaodynasty.gdynworld.internal.physics.heat.HeatPayload;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;

/** 热的格子，画成什么样归脚本（{@link ClientPhysics#heat}）。 */
public final class ClientHeat {
    private static final class Mark {
        /** 服务端说的，和画面上现在的：隔几刻才说一次，中间慢慢变过去，不一跳一跳。 */
        float t, charred, shownT, shownCharred;
        long seen;
    }

    /** 画面多快跟上，秒。 */
    private static final double EASE = 0.35;
    private static long drawn;

    private static final Long2ObjectOpenHashMap<Mark> MARKS = new Long2ObjectOpenHashMap<>();
    private static ClientLevel level;

    private ClientHeat() {}

    public static void receive(HeatPayload p) {
        check();
        for (int i = 0; i < p.at().length; i++) {
            int v = p.much()[i] & 0xFFFF;
            if (v == 0) MARKS.remove(p.at()[i]);
            else {
                Mark m = MARKS.get(p.at()[i]);
                boolean fresh = m == null;
                if (fresh) MARKS.put(p.at()[i], m = new Mark());
                m.t = (v >> 8) * 6;
                m.charred = (v & 15) / 15F;
                m.seen = level == null ? 0 : level.getGameTime();
                if (fresh) {
                    m.shownT = m.t;
                    m.shownCharred = m.charred;
                }
            }
        }
    }

    private static void check() {
        var now = Minecraft.getInstance().level;
        if (now == level) return;
        MARKS.clear();
        level = now;
    }

    public static float get(long at) {
        Mark m = MARKS.get(at);
        return m == null ? 0 : m.t;
    }

    public static void each(ClientPhysics.HeatVisitor out) {
        check();
        if (MARKS.isEmpty() || level == null) return;
        long now = level.getGameTime();
        MARKS.long2ObjectEntrySet().removeIf(e -> now - e.getValue().seen > 300);   // 服务端隔几秒整个说一遍，没再说就是走远了
        long nano = System.nanoTime();
        float step = (float) (1 - Math.exp(-(nano - drawn) / 1e9 / EASE));
        drawn = nano;
        var pos = new BlockPos.MutableBlockPos();
        for (var e : MARKS.long2ObjectEntrySet()) {
            Mark m = e.getValue();
            m.shownT += (m.t - m.shownT) * step;
            m.shownCharred += (m.charred - m.shownCharred) * step;
            pos.set(e.getLongKey());
            if (!FarZone.far(pos) && !level.hasChunkAt(pos)) continue;
            out.at(pos.immutable(), m.shownT, m.shownCharred);
        }
    }
}
