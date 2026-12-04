package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * NPC 的时间（OP 用 Q+P 暂停 / 恢复，整个服务器一起）。暂停时 NPC 不走实体刻（不动、不想、不掉血回血），任务、调度、
 * 脚本的定时回调都停；技能冷却按 NPC 时钟算，也跟着停。暂停不存档，关服就恢复。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class NpcClock {
    private static boolean paused;
    /** 暂停过的总刻数（NPC 时钟 = 游戏刻 - 它）。 */
    private static long pausedTicks;

    private NpcClock() {}

    public static boolean paused() {
        return paused;
    }

    public static void setPaused(boolean p) {
        paused = p;
    }

    /** NPC 时钟：暂停期间不走。 */
    public static long now(ServerLevel level) {
        return level.getGameTime() - pausedTicks;
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        if (paused) {
            pausedTicks++;
        }
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        paused = false;
        pausedTicks = 0;
    }
}
