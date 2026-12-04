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
 * 服务端：在控制模式中的玩家正在听。原版只发出声音给身体接近的玩家。{@code PlayerListMixin}也发送给控制模式的玩家。
 * 重点必须保持在玩家对身体的视距离 (客户可以看到相同的区域),因此不能用此来听到整个地图。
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

    /** 该播放器的控制模式听力点，或 null如果不是控制模式。 */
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
