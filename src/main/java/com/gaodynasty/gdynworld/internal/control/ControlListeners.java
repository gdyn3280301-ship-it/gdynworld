package com.gaodynasty.gdynworld.internal.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.network.ControlListenerPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server side: where players in control mode are listening. Vanilla only sends a sound to players
 * whose body is near it; {@code PlayerListMixin} also sends it to players whose control-mode
 * focus is near it. The focus must stay within the player's view distance of their body (the
 * same area the client can see), so this can't be used to listen across the map.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ControlListeners {
    private static final Map<UUID, Vec3> FOCUS = new ConcurrentHashMap<>();

    private ControlListeners() {}

    public static void handle(ControlListenerPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        if (!payload.active()) {
            FOCUS.remove(player.getUUID());
            return;
        }
        double maxDistance = (player.server.getPlayerList().getViewDistance() + 1) * 16.0;
        Vec3 pos = payload.position();
        if (Double.isFinite(pos.x) && Double.isFinite(pos.y) && Double.isFinite(pos.z)
                && pos.distanceTo(player.position()) <= maxDistance) {
            FOCUS.put(player.getUUID(), pos);
        } else {
            FOCUS.remove(player.getUUID());
        }
    }

    /** The control-mode listening point of this player, or null if not in control mode. */
    @Nullable
    public static Vec3 focusOf(ServerPlayer player) {
        return FOCUS.isEmpty() ? null : FOCUS.get(player.getUUID());
    }

    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        FOCUS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        FOCUS.remove(event.getEntity().getUUID());
    }
}
