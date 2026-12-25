package com.gaodynasty.gdynworld.internal.chunk;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 移动得快的玩家（飞机、鞘翅、船）过一会儿会在哪。区块按离那里的远近排先后，前面的就先到。
 * 用位置差算速度，坐在什么上面都一样。没人走得快就是空的，照原版排。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ChunkFocus {
    /** 格每刻。走路、疾跑、骑马都不到。 */
    private static final double FAST = 0.8, JUMP = 16, LEAD = 30;

    private static final class Track {
        double x, z, vx, vz;
        long seen;
    }

    private final Map<ServerPlayer, Track> tracks = new IdentityHashMap<>();
    /** 每人两个数：预计位置，按区块算。 */
    private volatile double @Nullable [] points;

    /** {@code ChunkMap} 上挂着的那一个。 */
    public interface Holder {
        ChunkFocus gdynworld$focus();
    }

    /** 区块排队的队列，只有玩家进场那一条会给。 */
    public interface Queue {
        void gdynworld$focus(ChunkFocus focus);
    }

    @SubscribeEvent
    static void tick(LevelTickEvent.Pre event) {
        if (event.getLevel() instanceof ServerLevel level && level.getChunkSource().chunkMap instanceof Holder h) h.gdynworld$focus().update(level);
    }

    private void update(ServerLevel level) {
        if (!ChunkConfig.ahead || level.players().isEmpty()) {
            tracks.clear();
            points = null;
            return;
        }
        long now = level.getGameTime();
        boolean fast = false;
        var out = new double[level.players().size() * 2];
        int n = 0;
        for (ServerPlayer p : level.players()) {
            Track t = tracks.get(p);
            if (t == null) {
                tracks.put(p, t = new Track());
                t.x = p.getX();
                t.z = p.getZ();
            }
            double dx = p.getX() - t.x, dz = p.getZ() - t.z;
            if (Math.abs(dx) + Math.abs(dz) > JUMP) dx = dz = t.vx = t.vz = 0;   // 传送
            t.vx += (dx - t.vx) * 0.2;
            t.vz += (dz - t.vz) * 0.2;
            t.x = p.getX();
            t.z = p.getZ();
            t.seen = now;
            double speed = Math.hypot(t.vx, t.vz);
            // 最远看到视野一半的地方，身边的才不会一直排不上
            double lead = speed < FAST ? 0 : Math.min(LEAD, view(p) * 8 / speed);
            fast |= lead > 0;
            out[n++] = (t.x + t.vx * lead) / 16 - 0.5;
            out[n++] = (t.z + t.vz * lead) / 16 - 0.5;
        }
        if (tracks.size() > level.players().size()) tracks.values().removeIf(t -> t.seen != now);
        points = fast ? out : null;
    }

    private static int view(ServerPlayer p) {
        return p.getChunkTrackingView() instanceof ChunkTrackingView.Positioned v ? v.viewDistance() : 2;
    }

    public boolean active() {
        return points != null;
    }

    /** 离最近一个预计位置多远，平方。 */
    public double distance(long chunk) {
        double[] p = points;
        if (p == null) return 0;
        int x = ChunkPos.getX(chunk), z = ChunkPos.getZ(chunk);
        double best = Double.MAX_VALUE;
        for (int i = 0; i < p.length; i += 2) best = Math.min(best, (p[i] - x) * (p[i] - x) + (p[i + 1] - z) * (p[i + 1] - z));
        return best;
    }

    /** 发区块时以哪里为中心。 */
    public static ChunkPos center(ServerPlayer player, ChunkPos usual) {
        if (!ChunkConfig.ahead || !(player.serverLevel().getChunkSource().chunkMap instanceof Holder h)) return usual;
        Track t = h.gdynworld$focus().tracks.get(player);
        double speed = t == null ? 0 : Math.hypot(t.vx, t.vz);
        if (speed < FAST) return usual;
        double lead = Math.min(LEAD, view(player) * 8 / speed);
        return new ChunkPos((int) Math.floor((t.x + t.vx * lead) / 16), (int) Math.floor((t.z + t.vz * lead) / 16));
    }
}
