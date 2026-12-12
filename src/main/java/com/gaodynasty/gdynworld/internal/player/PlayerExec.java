package com.gaodynasty.gdynworld.internal.player;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.internal.exec.Branch;
import com.gaodynasty.gdynworld.internal.exec.Executor;
import com.gaodynasty.gdynworld.internal.exec.SharedResources;
import com.gaodynasty.gdynworld.internal.network.FailPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 玩家的执行器：和 NPC 同一个 {@link Executor}（命令区、常驻区、身体部位仲裁、守卫、计时……），行为树也一样写。
 * 部位占着时客户端那边断掉对应的键盘 / 鼠标输入（{@link PlayerControl}）：腿被占就不能自己走，有路线就按路线自动走；
 * 手被占就不能挖、放、攻击、用物品。玩家的移动和物理照原版在客户端算，服务端不改原版移动逻辑。
 * <p>
 * 第一次用时才建，没活了也留着（很轻）；退出时清掉，死亡时撤掉所有分支。只推进有活的玩家。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class PlayerExec {
    private static final Map<UUID, Executor<ServerPlayer>> EXECS = new HashMap<>();

    private PlayerExec() {}

    /** 这个玩家的执行器（服务端）。 */
    public static Executor<ServerPlayer> of(ServerPlayer player) {
        return EXECS.computeIfAbsent(player.getUUID(), id -> new Executor<>(new Host(id)));
    }

    @Nullable
    public static Executor<ServerPlayer> ifAny(ServerPlayer player) {
        return EXECS.get(player.getUUID());
    }

    /** 这个玩家现在被行为树占着的部位。 */
    public static long held(ServerPlayer player) {
        Executor<ServerPlayer> e = EXECS.get(player.getUUID());
        if (e == null) {
            return 0;
        }
        long m = 0;
        for (Branch<ServerPlayer> b : e.commands()) {
            m |= b.held();
        }
        for (Branch<ServerPlayer> b : e.residents()) {
            m |= b.held();
        }
        return m;
    }

    private record Host(UUID id) implements Executor.Host<ServerPlayer> {
        @Override
        public ServerPlayer actor() {
            var server = ServerLifecycleHooks.getCurrentServer();
            return server != null ? server.getPlayerList().getPlayer(id) : null;
        }

        @Override
        public long whole() {
            return BodyParts.whole();
        }

        @Override
        public SharedResources shared() {
            ServerPlayer p = actor();
            return p != null ? SharedResources.get(p.serverLevel()) : null;
        }

        @Override
        public void released(long mask) {
            ServerPlayer p = actor();
            if (p != null && (mask & BodyParts.LEGS.bit()) != 0) {
                PlayerControl.path(p, null, 1);   // 交出腿：停下自动走（恢复时节点重算路径）
            }
        }

        @Override
        public void failed(Branch<ServerPlayer> branch, String reason) {
            ServerPlayer p = actor();
            if (p != null) {
                FailPayload.toPlayer(p, reason);
            }
        }
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (EXECS.isEmpty()) {
            return;
        }
        for (var entry : new ArrayList<>(EXECS.entrySet())) {
            ServerPlayer p = event.getServer().getPlayerList().getPlayer(entry.getKey());
            if (p == null) {
                continue;
            }
            Executor<ServerPlayer> e = entry.getValue();
            if (e.hasWork() && p.isAlive()) {
                e.tick();
            }
            PlayerControl.lock(p, held(p));
        }
    }

    @SubscribeEvent
    static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            Executor<ServerPlayer> e = EXECS.get(p.getUUID());
            if (e != null) {
                e.clear();
            }
            PlayerControl.reset(p);
        }
    }

    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        Executor<ServerPlayer> e = EXECS.remove(event.getEntity().getUUID());
        if (e != null) {
            e.clear();
        }
        PlayerControl.forget(event.getEntity().getUUID());
    }
}
