package com.gaodynasty.gdynworld.internal.uikit.net;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.ui.UiSession;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.function.Predicate;

/** 把 {@link SessionTable} 接到游戏：刻末发、死亡 / 换维度 / 断线 / 重载时关。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class UiSessions {
    private static SessionTable table = new SessionTable(System::nanoTime);

    private UiSessions() {}

    public static boolean open(ServerPlayer who, UiSession session) {
        if (!who.server.isSameThread()) throw new IllegalStateException("UI sessions open on the server thread");
        if (who.hasDisconnected() || who.isDeadOrDying()) return false;
        return table.open(who.getUUID(), who, session, p -> PacketDistributor.sendToPlayer(who, p));
    }

    static void action(ServerPlayer who, SessionPackets.Action p) { table.action(who.getUUID(), p); }
    static void closed(ServerPlayer who, SessionPackets.Close p) { table.closed(who.getUUID(), p); }
    public static void purge(Predicate<Class<?>> stale) { table.purge(stale); }
    public static int count() { return table.count(); }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onTick(ServerTickEvent.Post event) { table.tick(); }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) table.closeAll(p.getUUID(), UiSession.Reason.GONE);
    }

    @SubscribeEvent
    static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) { table.closeAll(event.getEntity().getUUID(), UiSession.Reason.GONE); }

    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) { table.left(event.getEntity().getUUID()); }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) { table = new SessionTable(System::nanoTime); }
}
