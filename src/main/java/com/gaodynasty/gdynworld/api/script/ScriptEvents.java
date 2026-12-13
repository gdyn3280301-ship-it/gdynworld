package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

/**
 * 服务端脚本 → 客户端脚本的通用事件：一个频道 ID 加一包数据，客户端脚本用 {@code ClientEvents.on(频道, 处理)} 接。
 * 内核只负责送到，怎么表现（气泡、飘字、血条、镜头、氛围、音乐……）全在客户端脚本里，换掉内置的客户端脚本就换掉表现。
 * <pre>{@code
 * ScriptEvents.of("mymod:combo").entity("who", npc).num("hits", 5).text("label", Component.translatable("x")).tracking(npc);
 * }</pre>
 * 内置频道的现成写法见 {@link Hud}（内置客户端脚本 {@code core:BasicHud} 接）。数据最大 32 KB。
 */
public final class ScriptEvents {
    /** NPC 说话：{@code npc}（实体）、{@code text}（文本）。{@link Gdyn#say} 发的。 */
    public static final String SAY = "lordera:say";

    private ScriptEvents() {}

    public static Data of(String channel) {
        return new Data(channel, new CompoundTag());
    }

    /** 一包事件数据（服务端写，客户端读）。 */
    public static final class Data {
        private final String channel;
        private final CompoundTag tag;
        @Nullable
        private HolderLookup.Provider registries;

        Data(String channel, CompoundTag tag) {
            this.channel = channel;
            this.tag = tag;
        }

        public String channel() {
            return channel;
        }

        /** 原始数据（自己放复杂结构用）。 */
        public CompoundTag tag() {
            return tag;
        }

        // ---- 写 ----

        public Data num(String key, double v) {
            tag.putDouble(key, v);
            return this;
        }

        public Data integer(String key, int v) {
            tag.putInt(key, v);
            return this;
        }

        public Data bool(String key, boolean v) {
            tag.putBoolean(key, v);
            return this;
        }

        public Data str(String key, String v) {
            tag.putString(key, v);
            return this;
        }

        public Data vec(String key, Vec3 v) {
            ListTag l = new ListTag();
            l.add(net.minecraft.nbt.DoubleTag.valueOf(v.x));
            l.add(net.minecraft.nbt.DoubleTag.valueOf(v.y));
            l.add(net.minecraft.nbt.DoubleTag.valueOf(v.z));
            tag.put(key, l);
            return this;
        }

        /** 实体（按网络 ID，客户端看得见才拿得到）。 */
        public Data entity(String key, Entity e) {
            tag.putInt(key, e.getId());
            return this;
        }

        /** 文本（语言键、样式都保留，客户端按自己的语言显示）。 */
        public Data text(String key, Component c) {
            tag.put(key, StringTag.valueOf(Component.Serializer.toJson(c, registries())));
            return this;
        }

        private HolderLookup.Provider registries() {
            if (registries == null) {
                MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
                registries = server != null ? server.registryAccess() : net.minecraft.core.RegistryAccess.EMPTY;
            }
            return registries;
        }

        // ---- 发 ----

        public void to(ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, payload());
        }

        /** 这个点 {@code radius} 格内的玩家。 */
        public void near(ServerLevel level, Vec3 pos, double radius) {
            PacketDistributor.sendToPlayersNear(level, null, pos.x, pos.y, pos.z, radius, payload());
        }

        /** 看得见这个实体的玩家（是玩家的话也发给自己）。 */
        public void tracking(Entity entity) {
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, payload());
        }

        public void dimension(ServerLevel level) {
            PacketDistributor.sendToPlayersInDimension(level, payload());
        }

        public void all(MinecraftServer server) {
            PacketDistributor.sendToAllPlayers(payload());
        }

        private Payload payload() {
            return new Payload(channel, tag);
        }

        // ---- 读（客户端） ----

        public double num(String key) {
            return tag.getDouble(key);
        }

        public double numOr(String key, double fallback) {
            return tag.contains(key) ? tag.getDouble(key) : fallback;
        }

        public int integer(String key) {
            return tag.getInt(key);
        }

        public boolean bool(String key) {
            return tag.getBoolean(key);
        }

        public String str(String key) {
            return tag.getString(key);
        }

        public boolean has(String key) {
            return tag.contains(key);
        }

        @Nullable
        public Vec3 vec(String key) {
            ListTag l = tag.getList(key, net.minecraft.nbt.Tag.TAG_DOUBLE);
            return l.size() == 3 ? new Vec3(l.getDouble(0), l.getDouble(1), l.getDouble(2)) : null;
        }

        /** 实体（客户端这边，没同步过来是 null）。 */
        @Nullable
        public Entity entity(String key, net.minecraft.world.level.Level level) {
            return tag.contains(key) ? level.getEntity(tag.getInt(key)) : null;
        }

        public Component text(String key) {
            String json = tag.getString(key);
            if (json.isEmpty()) {
                return Component.empty();
            }
            Component c = Component.Serializer.fromJson(json, registries());
            return c != null ? c : Component.empty();
        }

        /** 客户端自己造一包（本地发给自己的客户端脚本：{@code ClientEvents.emit}）。 */
        public static Data local(String channel, HolderLookup.Provider registries) {
            Data d = new Data(channel, new CompoundTag());
            d.registries = registries;
            return d;
        }
    }

    // ---- 网络 ----

    /** 引擎用：客户端收到后交给 {@code ClientEvents}。 */
    public static java.util.function.Consumer<Data> clientSink = d -> {};

    public record Payload(String channel, CompoundTag tag) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "script_event"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUtf(p.channel);
                    buf.writeNbt(p.tag);
                },
                buf -> new Payload(buf.readUtf(), buf.readNbt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Payload p, IPayloadContext context) {
            context.enqueueWork(() -> {
                Data d = new Data(p.channel, p.tag == null ? new CompoundTag() : p.tag);
                d.registries = context.player().registryAccess();
                if (p.channel.equals("gdynworld:player_models")) {
                    com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels.receive(d.tag());
                } else clientSink.accept(d);
            });
        }
    }
}
