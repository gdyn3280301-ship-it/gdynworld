package com.gaodynasty.gdynworld.internal.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.ScriptFluid;
import com.gaodynasty.gdynworld.internal.slot.fluid.FluidSlots;
import com.gaodynasty.gdynworld.internal.slot.attribute.AttributeSlots;
import com.gaodynasty.gdynworld.internal.slot.content.ArmorSlots;
import com.gaodynasty.gdynworld.internal.slot.content.StandaloneContent;
import com.gaodynasty.gdynworld.internal.slot.potion.PotionSlots;
import com.gaodynasty.gdynworld.internal.slot.sound.SoundSlots;
import com.gaodynasty.gdynworld.internal.slot.stat.StatSlots;
import com.gaodynasty.gdynworld.internal.slot.tab.TabSlots;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** 小型注册表空位共享收集和同步。各注册表保留自己的原版适配。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class AdditionalSlots {
    public enum Kind {
        ATTRIBUTE, POTION, TAB, STAT, SOUND, ARMOR, FLUID, CREATURE, MONSTER, MISC;

        SlotPool<?> pool() {
            return switch (this) {
                case ATTRIBUTE -> AttributeSlots.POOL;
                case POTION -> PotionSlots.POOL;
                case TAB -> TabSlots.POOL;
                case STAT -> StatSlots.POOL;
                case SOUND -> SoundSlots.POOL;
                case ARMOR -> ArmorSlots.POOL;
                case FLUID -> FluidSlots.POOL;
                case CREATURE, MONSTER, MISC -> EntitySlots.pool(this);
            };
        }
    }

    public interface Definition {
        String id();
        Kind kind();
        CompoundTag encode(MinecraftServer server);
    }

    private record Key(Kind kind, String id) {}
    private static final CompoundTag EMPTY = new CompoundTag();
    private record Snapshot(CompoundTag packet, Map<Key, Integer> indices, CompoundTag[][] rows) {}
    private static final Map<Key, Definition> pending = new LinkedHashMap<>();
    private static final Set<Kind> reported = java.util.EnumSet.noneOf(Kind.class);
    private static volatile Snapshot current = new Snapshot(EMPTY, Map.of(), new CompoundTag[0][]);

    private AdditionalSlots() {}

    public static String requireId(String id) {
        if (id.indexOf(':') <= 0 || ResourceLocation.tryParse(id) == null) {
            throw new IllegalArgumentException("Expected namespaced slot ID: " + id);
        }
        return id;
    }

    public static void register(IEventBus bus) {
        AttributeSlots.REGISTER.register(bus);
        bus.addListener(AttributeSlots::addToEntities);
        PotionSlots.REGISTER.register(bus);
        TabSlots.REGISTER.register(bus);
        StatSlots.REGISTER.register(bus);
        SoundSlots.REGISTER.register(bus);
        ArmorSlots.REGISTER.register(bus);
        FluidSlots.register(bus);
        EntitySlots.register(bus);
        SizeSync.REGISTRY.register(bus);
    }

    public static void beginCollect() {
        pending.clear();
    }

    public static void collect(Class<?> script) {
        var standalone = StandaloneContent.definition(script);
        if (standalone != null) pending.putIfAbsent(new Key(standalone.kind(), standalone.id()), standalone);
        for (var field : script.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) || !Definition.class.isAssignableFrom(field.getType())) {
                continue;
            }
            try {
                field.setAccessible(true);
                if (field.get(null) instanceof Definition d) {
                    pending.putIfAbsent(new Key(d.kind(), d.id()), d);
                }
            } catch (ReflectiveOperationException e) {
                throw new IllegalArgumentException("Could not read slot " + field, e);
            }
        }
        for (var nested : script.getDeclaredClasses()) {
            collect(nested);
        }
    }

    public static void finishCollect(MinecraftServer server) {
        var assignments = SlotAssignments.get(server);
        var bindings = new CompoundTag();
        var fluids = new ScriptFluid[FluidSlots.POOL.size()];
        for (var d : pending.values()) {
            SlotPool<?> pool = d.kind().pool();
            int i = assignments.assign(pool, d.id());
            if (i < 0) {
                if (reported.add(d.kind())) {
                    var message = Component.translatable("message.gdynworld.additional_slots_full",
                            pool.key, d.id(), pool.nextSize()).withStyle(net.minecraft.ChatFormatting.RED);
                    for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                        if (player.hasPermissions(2)) {
                            player.sendSystemMessage(message);
                        }
                    }
                }
                continue;
            }
            try {
                CompoundTag row = d.encode(server);
                row.putString("id", d.id());
                bindings.put(pool.prefix + i, row);
                if (d instanceof ScriptFluid fluid) fluids[i] = fluid;
            } catch (RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().error("Could not bind {} slot {}", pool.key, d.id(), e);
            }
        }
        pending.clear();
        FluidSlots.bindServer(server, fluids, () -> install(bindings));
        AttributeSlots.bindExisting(server);
        if (server.getPlayerCount() > 0) {
            PacketDistributor.sendToAllPlayers(new Sync(bindings));
        }
    }

    private static void install(CompoundTag bindings) {
        Map<Key, Integer> result = new LinkedHashMap<>();
        CompoundTag[][] rows = new CompoundTag[Kind.values().length][];
        for (Kind kind : Kind.values()) {
            SlotPool<?> pool = kind.pool();
            CompoundTag[] list = rows[kind.ordinal()] = new CompoundTag[pool.size()];
            for (int i = 0; i < pool.size(); i++) {
                String slot = pool.prefix + i;
                if (bindings.get(slot) instanceof CompoundTag row) {
                    list[i] = row;
                    result.put(new Key(kind, row.getString("id")), i);
                }
            }
        }
        current = new Snapshot(bindings, Map.copyOf(result), rows);
        ArmorSlots.refresh();
        PotionSlots.refresh();
        FluidSlots.refresh();
    }

    public static CompoundTag data(Kind kind, int slot) {
        var rows = current.rows();
        if (rows.length == 0) {
            return EMPTY;
        }
        var group = rows[kind.ordinal()];
        return slot >= 0 && slot < group.length && group[slot] != null ? group[slot] : EMPTY;
    }

    public static int index(Kind kind, String id) {
        return current.indices().getOrDefault(new Key(kind, id), -1);
    }

    public static java.util.List<String> ids(Kind kind) {
        return current.indices().keySet().stream().filter(k -> k.kind == kind).map(Key::id).sorted().toList();
    }

    @SubscribeEvent
    static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new Sync(current.packet()));
        }
    }

    @SubscribeEvent
    static void stopped(ServerStoppedEvent event) {
        install(new CompoundTag());
        reported.clear();
    }

    public static void clientLogout() {
        install(new CompoundTag());
    }

    public record Sync(CompoundTag bindings) implements CustomPacketPayload {
        public static final Type<Sync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "additional_slots"));
        public static final StreamCodec<FriendlyByteBuf, Sync> CODEC = StreamCodec.composite(
                net.minecraft.network.codec.ByteBufCodecs.COMPOUND_TAG, Sync::bindings, Sync::new);

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }

        public static void handle(Sync packet, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!context.connection().isMemoryConnection()) {
                    install(packet.bindings());
                }
                com.gaodynasty.gdynworld.internal.client.slot.AdditionalSlotClient.changed(context.player());
            });
        }
    }
}
