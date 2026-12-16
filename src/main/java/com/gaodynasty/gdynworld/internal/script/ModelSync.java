package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.LivingScript;
import com.gaodynasty.gdynworld.api.script.PlayerScript;
import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import java.util.*;

/** 服务端仅为有模型的实体保留状态。快照不带脚本参数，晚进入跟踪范围的客户端也能收到。 */
@EventBusSubscriber(modid = "gdynworld")
public final class ModelSync {
    private ModelSync() {}
    private static final Map<LivingEntity, State> active = new WeakHashMap<>();
    private static final class State {
        final Set<String> callbacks = new LinkedHashSet<>();
        final Map<String, ScriptModel> mounted = new LinkedHashMap<>();
        final Map<String, ScriptModel> temporary = new LinkedHashMap<>();
        /** 上次发给跟踪者的快照，内容没变就不再发。 */
        CompoundTag sent;
        boolean empty() { return callbacks.isEmpty() && mounted.isEmpty() && temporary.isEmpty(); }
    }

    public static void change(LivingEntity entity, String id, ScriptModel model) {
        if (entity.level().isClientSide || entity.isRemoved()) return;
        var state = active.get(entity);
        if (model == null) {
            if (state == null || state.temporary.remove(id) == null) return;
        } else {
            if (state == null) state = new State();
            if (model.equals(state.temporary.put(id, model))) return;
        }
        publish(entity, state);
    }

    static void refresh(LivingEntity entity, ScriptHost host) {
        var state = active.get(entity);
        if (state == null && (host == null || !host.has(ScriptType.BODY_MODEL))) return;
        if (state == null) state = new State();
        state.mounted.clear();
        state.callbacks.clear();
        if (host != null) for (var a : host.attached) {
            if (!a.type().has(ScriptType.BODY_MODEL) || !(a.script() instanceof LivingScript<?> script)) continue;
            try {
                for (ScriptModel model : script.models()) state.mounted.put(model.id(), model);
                if (script instanceof PlayerScript player) {
                    String id = player.bodyModel();
                    if (id != null && id.length() <= 160 && id.contains(":") && ResourceLocation.tryParse(id) != null)
                        state.callbacks.add(id);
                }
            } catch (RuntimeException ex) {
                com.mojang.logging.LogUtils.getLogger().warn("Model declaration failed: {}", a.type().id, ex);
            }
        }
        publish(entity, state);
    }

    private static void publish(LivingEntity entity, State state) {
        if (state.empty()) active.remove(entity);
        else active.put(entity, state);
        var tag = snapshot(entity, state.empty() ? null : state);
        if (tag.equals(state.sent)) return;
        boolean first = state.sent == null;
        state.sent = tag;
        if (first && state.empty()) return;   // 从没发过、现在也没有：不用发撤销
        if (!entity.isRemoved() && (!(entity instanceof ServerPlayer p) || p.connection != null))
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, new Payload(tag));
    }

    private static CompoundTag snapshot(LivingEntity entity, State state) {
        var tag = new CompoundTag();
        tag.putUUID("player", entity.getUUID());
        if (state != null) {
            var all = new LinkedHashMap<>(state.mounted);
            all.putAll(state.temporary);
            var models = new ListTag();
            all.values().stream().limit(32).forEach(model -> models.add(model.save()));
            tag.put("geometry", models);
            tag.putString("models", String.join(",", state.callbacks.stream().limit(32).toList()));
        }
        return tag;
    }

    private static void send(ServerPlayer to, CompoundTag tag) {
        PacketDistributor.sendToPlayer(to, new Payload(tag));
    }

    /** 实体附加模型的快照（常驻 + 临时）。不走脚本事件频道，脚本看不到也占不了这个名字。 */
    public record Payload(CompoundTag tag) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "entity_models"));
        public static final StreamCodec<FriendlyByteBuf, Payload> CODEC = ByteBufCodecs.COMPOUND_TAG
                .<FriendlyByteBuf>cast().map(Payload::new, Payload::tag);

        @Override public Type<Payload> type() { return TYPE; }

        public static void handle(Payload p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels.receive(p.tag));
        }
    }

    @SubscribeEvent
    static void track(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof LivingEntity target && event.getEntity() instanceof ServerPlayer viewer) {
            var state = active.get(target);
            if (state != null) send(viewer, snapshot(target, state));
        }
    }

    @SubscribeEvent
    static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && active.containsKey(p)) send(p, snapshot(p, active.get(p)));
    }

    @SubscribeEvent
    static void untrack(PlayerEvent.StopTracking event) {
        if (event.getTarget() instanceof LivingEntity target && event.getEntity() instanceof ServerPlayer viewer
                && active.containsKey(target) && !viewer.hasDisconnected()) send(viewer, snapshot(target, null));
    }

    @SubscribeEvent
    static void death(LivingDeathEvent event) {
        var entity = event.getEntity();
        if (!entity.level().isClientSide && active.remove(entity) != null)
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, new Payload(snapshot(entity, null)));
    }

    @SubscribeEvent
    static void stopped(ServerStoppedEvent event) { active.clear(); }
}
