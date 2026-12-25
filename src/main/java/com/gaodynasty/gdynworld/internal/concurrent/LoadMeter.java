package com.gaodynasty.gdynworld.internal.concurrent;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.ServerLoad;
import com.gaodynasty.gdynworld.api.script.ServerLoad.Level;
import com.gaodynasty.gdynworld.internal.network.TickTimePayload;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** {@link ServerLoad} 的数据：读原版已经记着的每刻耗时，不自己计时。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class LoadMeter {
    private static final int EVERY = 5, WINDOW = 20, UP = 2, DOWN = 8;
    private static final double BACK = 0.85;
    private static final Level[] LEVELS = Level.values();

    private static volatile Level level = Level.IDLE;
    private static volatile float average, worst;
    private static int high, low;

    private LoadMeter() {}

    public static Level level() { return level; }
    public static float average() { return average; }
    public static float worst() { return worst; }

    @SubscribeEvent
    static void started(ServerStartedEvent event) {
        level = Level.IDLE;
        average = worst = 0;
        high = low = 0;
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        int tick = server.getTickCount();
        if (tick % EVERY != 0 || tick < WINDOW * 2) return;   // 刚开服那几刻是在加载，不算
        long[] times = server.getTickTimesNanos();
        long sum = 0, most = 0;
        for (int i = 1; i <= WINDOW; i++) {
            long t = times[Math.floorMod(tick - i, times.length)];
            sum += t;
            most = Math.max(most, t);
        }
        average = sum / (float) WINDOW / 1e6F;
        worst = most / 1e6F;
        settle(server);
        if (tick % 20 == 0 && server.getPlayerCount() > 0) PacketDistributor.sendToAllPlayers(new TickTimePayload(average, worst, (byte) level.ordinal()));
    }

    private static void settle(MinecraftServer server) {
        Level now = level, to = of(average);
        high = to.compareTo(now) > 0 ? high + 1 : 0;
        low = now != Level.IDLE && average < now.from * BACK ? low + 1 : 0;
        if (high >= UP) level = to;
        else if (low >= DOWN) level = LEVELS[now.ordinal() - 1];
        else return;
        high = low = 0;
        ServerLoad.CHANGED.emit(new ServerLoad.Change(now, level));
    }

    private static Level of(double ms) {
        Level out = Level.IDLE;
        for (Level l : LEVELS) if (ms >= l.from) out = l;
        return out;
    }

    /** 客户端收到的。服务器就在这个进程里时，数本来就是同一份。 */
    public static void received(TickTimePayload p) {
        if (ServerLifecycleHooks.getCurrentServer() != null) return;
        average = p.averageMs();
        worst = p.worstMs();
        level = LEVELS[Math.clamp(p.level(), 0, LEVELS.length - 1)];
    }
}
