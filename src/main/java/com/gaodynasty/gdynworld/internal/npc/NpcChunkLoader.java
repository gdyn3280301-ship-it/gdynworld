package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.world.chunk.RegisterTicketControllersEvent;
import net.neoforged.neoforge.common.world.chunk.TicketController;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.Map;

/**
 * 让有活干的 NPC 所在的区块一直加载（NeoForge 区块加载票）：玩家走远了，在执行命令、施工、打仗、被派单的 NPC 照常干活。
 * <ul>
 *   <li>谁要：命令区有正在做的分支（玩家命令、上层派的活、战斗、自主的事），或脚本 {@code ChunkLoading.keep} 了的。闲下来 5 秒放掉，
 *       闲着的 NPC 照原版跟着区块卸载。</li>
 *   <li>要哪些：自己所在的区块；离区块边不到 {@code margin} 格时连旁边那块一起（要走过去之前那块已经在跑）。位置变了才改票。</li>
 *   <li>预算：每个主人（玩家 UUID，无主的算一家）最多持有 {@code budget} 张（几个 NPC 共用一块各算一张）。超了这个 NPC 就不加载，
 *       照原版卸载。</li>
 *   <li>同一块的多张票按引用计数，只向 NeoForge 登记一次。票跟着存档；重启后先全部留着 30 秒，等 NPC 跑起来重新登记，没人要的再放掉。</li>
 * </ul>
 * 加载的区块只做实体运算（和 {@code /forceload} 一样），默认不做随机刻（作物生长、刷怪那些），服务端设置可开。
 */
public final class NpcChunkLoader {
    private NpcChunkLoader() {}

    private static final BlockPos OWNER = BlockPos.ZERO;
    /** 闲下来多久放票（刻）。 */
    private static final int IDLE_GRACE = 100;
    /** 重启后旧票留多久（刻）。 */
    private static final int INHERIT_GRACE = 600;

    private static final TicketController TICKETS = new TicketController(
            ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_work"), (level, helper) -> {
                var set = helper.getBlockTickets().get(OWNER);
                if (set != null) {
                    LongSet all = new LongOpenHashSet(set.nonTicking());
                    all.addAll(set.ticking());
                    state(level).inherited.addAll(all);   // 先留着，等 NPC 跑起来接手
                }
            });

    @EventBusSubscriber(modid = GdynWorld.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
    static final class Registration {
        @SubscribeEvent
        static void register(RegisterTicketControllersEvent event) {
            event.register(TICKETS);
        }
    }

    private static final class State {
        final Long2IntOpenHashMap refs = new Long2IntOpenHashMap();
        final Object2IntOpenHashMap<Object> perOwner = new Object2IntOpenHashMap<>();
        final LongOpenHashSet inherited = new LongOpenHashSet();
        long inheritUntil = -1;
    }

    private static final Map<ServerLevel, State> STATES = PerLevel.map();

    private static State state(ServerLevel level) {
        return STATES.computeIfAbsent(level, l -> new State());
    }

    /** 一个 NPC 拿着的票。 */
    static final class Held {
        long[] chunks = new long[0];
        long key = Long.MIN_VALUE;
        int idleSince = -1;
        Object owner;
    }

    /** 每刻（服务端）：看要不要、要哪些，变了才改。 */
    static void update(GdynNpc npc, ServerLevel level) {
        Held h = npc.chunkTickets;
        boolean busy = npc.keepLoaded() || npc.exec().current() != null;
        if (!GdynServerConfig.chunkLoading() || !npc.isAlive()) {
            release(npc, level);
            return;
        }
        if (!busy) {
            if (h == null) {
                return;
            }
            if (h.idleSince < 0) {
                h.idleSince = npc.tickCount;
            } else if (npc.tickCount - h.idleSince > IDLE_GRACE) {
                release(npc, level);
            }
            return;
        }
        if (h == null) {
            h = npc.chunkTickets = new Held();
        }
        h.idleSince = -1;
        BlockPos p = npc.blockPosition();
        int cx = p.getX() >> 4, cz = p.getZ() >> 4, lx = p.getX() & 15, lz = p.getZ() & 15, m = GdynServerConfig.chunkMargin();
        int dx = lx < m ? -1 : lx > 15 - m ? 1 : 0, dz = lz < m ? -1 : lz > 15 - m ? 1 : 0;
        long key = ChunkPos.asLong(cx, cz) * 9 + (dx + 1) * 3 + (dz + 1);
        if (key == h.key) {
            return;
        }
        long[] want = new long[(dx != 0 ? 2 : 1) * (dz != 0 ? 2 : 1)];
        int n = 0;
        for (int ix = Math.min(0, dx); ix <= Math.max(0, dx); ix++) {
            for (int iz = Math.min(0, dz); iz <= Math.max(0, dz); iz++) {
                want[n++] = ChunkPos.asLong(cx + ix, cz + iz);
            }
        }
        State s = state(level);
        Object owner = npc.owner() != null ? npc.owner() : "none";
        int already = h.owner == owner || owner.equals(h.owner) ? h.chunks.length : 0;
        if (s.perOwner.getInt(owner) - already + want.length > GdynServerConfig.chunkBudget()) {
            release(npc, level);   // 这家的预算用完了：不加载，照原版
            return;
        }
        for (long c : want) {
            acquire(level, s, c);
        }
        drop(level, s, h);
        h.chunks = want;
        h.key = key;
        h.owner = owner;
        s.perOwner.addTo(owner, want.length);
    }

    /** 放掉这个 NPC 的所有票（闲了、死了、离开世界）。 */
    static void release(GdynNpc npc, ServerLevel level) {
        Held h = npc.chunkTickets;
        if (h == null) {
            return;
        }
        drop(level, state(level), h);
        npc.chunkTickets = null;
    }

    private static void drop(ServerLevel level, State s, Held h) {
        for (long c : h.chunks) {
            int left = s.refs.addTo(c, -1) - 1;
            if (left <= 0) {
                s.refs.remove(c);
                if (!s.inherited.contains(c)) {
                    force(level, c, false);
                }
            }
        }
        if (h.owner != null && h.chunks.length > 0 && s.perOwner.addTo(h.owner, -h.chunks.length) - h.chunks.length <= 0) {
            s.perOwner.removeInt(h.owner);
        }
        h.chunks = new long[0];
        h.key = Long.MIN_VALUE;
    }

    private static void acquire(ServerLevel level, State s, long c) {
        if (s.refs.addTo(c, 1) == 0 && !s.inherited.contains(c)) {
            force(level, c, true);
        }
    }

    private static void force(ServerLevel level, long c, boolean add) {
        TICKETS.forceChunk(level, OWNER, ChunkPos.getX(c), ChunkPos.getZ(c), add, GdynServerConfig.chunkRandomTicks());
    }

    /** 重启时留下的旧票：过了宽限期，没有 NPC 接手的放掉。 */
    @EventBusSubscriber(modid = GdynWorld.MOD_ID)
    static final class Inherit {
        @SubscribeEvent
        static void onTick(LevelTickEvent.Post event) {
            if (!(event.getLevel() instanceof ServerLevel level)) {
                return;
            }
            State s = STATES.get(level);
            if (s == null || s.inherited.isEmpty()) {
                return;
            }
            long now = level.getGameTime();
            if (s.inheritUntil < 0) {
                s.inheritUntil = now + INHERIT_GRACE;
            } else if (now >= s.inheritUntil) {
                for (long c : s.inherited) {
                    if (!s.refs.containsKey(c)) {
                        force(level, c, false);
                    }
                }
                s.inherited.clear();
            }
        }
    }

    /** 这个维度现在加载着几块（给命令看）。 */
    public static int loaded(ServerLevel level) {
        State s = STATES.get(level);
        return s == null ? 0 : s.refs.size();
    }
}
