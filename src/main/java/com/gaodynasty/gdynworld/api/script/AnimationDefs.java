package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashMap;
import java.util.Map;

/**
 * 服务端声明的关键帧动画（按版本）：脚本运行中可以 {@link #define} 新动画或者改已有的，内容变了版本号 +1。
 * {@code NpcAnimation.play} 放的时候带上当前版本；客户端缓存里没有这个版本才要一次定义（同一版本只要一次，多个 NPC 共用），
 * 组装好以后按原来的开始刻接着放。正在放的实例继续用它开始时的版本，下次再放才用新版。
 * 客户端自己注册的动画（{@code ClientAnimations.register}）版本是 0，不走这里。
 */
public final class AnimationDefs {
    private record Def(int version, CompoundTag data) {}

    /** 当前版本。 */
    private static final Map<ResourceLocation, Def> CURRENT = new HashMap<>();
    /** 所有版本（还在放的旧实例的客户端可能还要老版本）。 */
    private static final Map<String, CompoundTag> ALL = new HashMap<>();

    private AnimationDefs() {}

    /** 声明或更新一个动画（内容没变就不升版本）。返回当前版本。 */
    public static synchronized int define(ResourceLocation id, KeyframeAnim anim) {
        CompoundTag data = anim.tag();
        Def old = CURRENT.get(id);
        if (old != null && old.data().equals(data)) {
            return old.version();
        }
        int version = old != null ? old.version() + 1 : 1;
        CURRENT.put(id, new Def(version, data));
        ALL.put(id + "#" + version, data);
        return version;
    }

    /** 当前版本（没在服务端声明过就是 0：客户端本地的动画）。 */
    public static synchronized int version(ResourceLocation id) {
        Def d = CURRENT.get(id);
        return d != null ? d.version() : 0;
    }

    // ---- 网络：客户端按版本要定义 ----

    /** 客户端 → 服务端：要这个动画这个版本的定义。 */
    public record Request(ResourceLocation id, int version) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "anim_def_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeResourceLocation(p.id);
                    buf.writeVarInt(p.version);
                },
                buf -> new Request(buf.readResourceLocation(), buf.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Request r, IPayloadContext context) {
            context.enqueueWork(() -> {
                CompoundTag data;
                synchronized (AnimationDefs.class) {
                    data = ALL.get(r.id() + "#" + r.version());
                }
                if (data != null && context.player() instanceof ServerPlayer player) {
                    PacketDistributor.sendToPlayer(player, new Reply(r.id(), r.version(), data));
                }
            });
        }
    }

    /** 服务端 → 客户端：定义（长度、循环、优先级、骨骼、关键帧、插值）。 */
    public record Reply(ResourceLocation id, int version, CompoundTag data) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "anim_def_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeResourceLocation(p.id);
                    buf.writeVarInt(p.version);
                    buf.writeNbt(p.data);
                },
                buf -> new Reply(buf.readResourceLocation(), buf.readVarInt(),
                        java.util.Objects.requireNonNullElseGet(buf.readNbt(), CompoundTag::new)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Reply r, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.ClientAnimations.receiveDefinition(r.id(), r.version(), r.data()));
        }
    }
}
