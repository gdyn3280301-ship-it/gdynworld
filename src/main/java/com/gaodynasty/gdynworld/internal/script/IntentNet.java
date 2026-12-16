package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.IntentSpec;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Parts;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** 预告的网络包：声明（每人每个版本一次）、显示 / 更新、收掉；进服时同步标签的登记表。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class IntentNet {
    private IntentNet() {}

    static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, path);
    }

    /** 一种预告的声明。 */
    public record Spec(int index, int version, String id, String kind, float[] shape, List<String> tags, int color, String clientLook,
                       @Nullable ResourceLocation shader, @Nullable Shaders.Look look) implements CustomPacketPayload {
        public static final Type<Spec> TYPE = new Type<>(IntentNet.rl("intent_spec"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Spec> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.index);
                    buf.writeVarInt(p.version);
                    buf.writeUtf(p.id, 256);
                    buf.writeUtf(p.kind, 256);
                    buf.writeVarInt(p.shape.length);
                    for (float f : p.shape) {
                        buf.writeFloat(f);
                    }
                    buf.writeVarInt(p.tags.size());
                    p.tags.forEach(t -> buf.writeUtf(t, 128));
                    buf.writeInt(p.color);
                    buf.writeUtf(p.clientLook, 256);
                    buf.writeBoolean(p.shader != null && p.look != null);
                    if (p.shader != null && p.look != null) {
                        buf.writeResourceLocation(p.shader);
                        Shaders.writeLook(buf, p.look);
                    }
                },
                buf -> {
                    int index = buf.readVarInt(), version = buf.readVarInt();
                    String id = buf.readUtf(256), kind = buf.readUtf(256);
                    float[] shape = new float[Math.min(32, buf.readVarInt())];
                    for (int i = 0; i < shape.length; i++) {
                        shape[i] = buf.readFloat();
                    }
                    int nt = Math.min(32, buf.readVarInt());
                    List<String> tags = new ArrayList<>(nt);
                    for (int i = 0; i < nt; i++) {
                        tags.add(buf.readUtf(128));
                    }
                    int color = buf.readInt();
                    String clientLook = buf.readUtf(256);
                    boolean hasShader = buf.readBoolean();
                    ResourceLocation shader = hasShader ? buf.readResourceLocation() : null;
                    Shaders.Look look = hasShader ? Shaders.readLook(buf) : null;
                    return new Spec(index, version, id, kind, shape, tags, color, clientLook, shader, look);
                });

        static Spec of(IntentSpec s) {
            return new Spec(s.index(), s.version(), s.id(), s.shape().kind(), s.shape().params(), List.of(s.tags().names()), s.color(),
                    s.clientLook(), s.shader() != null ? ResourceLocation.parse(s.shader()) : null, s.look());
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Spec p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.ClientIntents.engineSpec(p));
        }
    }

    /** 显示或更新一个（同一个句柄再发就是更新）。 */
    public record Show(long handle, int spec, double x, double y, double z, float dx, float dy, float dz, int anchor, int target, int caster,
                       long start, long impact, float[] params) implements CustomPacketPayload {
        public static final Type<Show> TYPE = new Type<>(IntentNet.rl("intent_show"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Show> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeLong(p.handle);
                    buf.writeVarInt(p.spec);
                    buf.writeDouble(p.x);
                    buf.writeDouble(p.y);
                    buf.writeDouble(p.z);
                    buf.writeFloat(p.dx);
                    buf.writeFloat(p.dy);
                    buf.writeFloat(p.dz);
                    buf.writeVarInt(p.anchor + 1);
                    buf.writeVarInt(p.target + 1);
                    buf.writeVarInt(p.caster + 1);
                    buf.writeLong(p.start);
                    buf.writeLong(p.impact);
                    for (int i = 0; i < 4; i++) {
                        buf.writeFloat(p.params[i]);
                    }
                },
                buf -> new Show(buf.readLong(), buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(),
                        buf.readFloat(), buf.readFloat(), buf.readVarInt() - 1, buf.readVarInt() - 1, buf.readVarInt() - 1, buf.readLong(),
                        buf.readLong(), new float[]{buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat()}));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Show p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.ClientIntents.engineShow(p));
        }
    }

    /** 收掉（落地了还是撤回了）。 */
    public record Hide(long handle, boolean impacted) implements CustomPacketPayload {
        public static final Type<Hide> TYPE = new Type<>(IntentNet.rl("intent_hide"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Hide> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeLong(p.handle);
                    buf.writeBoolean(p.impacted);
                },
                buf -> new Hide(buf.readLong(), buf.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Hide p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.ClientIntents.engineHide(p.handle, p.impacted));
        }
    }

    /** 组件 ID 的登记表（显示名、上级）和物品身上的组件 ID，进服和重载脚本时发。 */
    public record Tags(List<Parts.Def> defs, java.util.Map<String, java.util.Set<String>> items, java.util.Map<String, java.util.Set<String>> actions)
            implements CustomPacketPayload {
        public static final Type<Tags> TYPE = new Type<>(IntentNet.rl("parts"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Tags> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.defs.size());
                    for (Parts.Def d : p.defs) {
                        buf.writeUtf(d.id(), 128);
                        buf.writeUtf(d.langKey(), 256);
                        buf.writeVarInt(d.parents().size());
                        d.parents().forEach(x -> buf.writeUtf(x, 128));
                    }
                    writeMap(buf, p.items);
                    writeMap(buf, p.actions);
                },
                buf -> {
                    int n = Math.min(4096, buf.readVarInt());
                    List<Parts.Def> defs = new ArrayList<>(n);
                    for (int i = 0; i < n; i++) {
                        String id = buf.readUtf(128), key = buf.readUtf(256);
                        int np = Math.min(32, buf.readVarInt());
                        List<String> parents = new ArrayList<>(np);
                        for (int k = 0; k < np; k++) {
                            parents.add(buf.readUtf(128));
                        }
                        defs.add(new Parts.Def(id, key, List.copyOf(parents)));
                    }
                    return new Tags(defs, readMap(buf), readMap(buf));
                });

        private static void writeMap(RegistryFriendlyByteBuf buf, java.util.Map<String, java.util.Set<String>> map) {
            buf.writeVarInt(map.size());
            map.forEach((item, ids) -> {
                buf.writeUtf(item, 256);
                buf.writeVarInt(ids.size());
                ids.forEach(x -> buf.writeUtf(x, 128));
            });
        }

        private static java.util.Map<String, java.util.Set<String>> readMap(RegistryFriendlyByteBuf buf) {
            int n = Math.min(65536, buf.readVarInt());
            java.util.Map<String, java.util.Set<String>> out = new java.util.HashMap<>();
            for (int i = 0; i < n; i++) {
                String item = buf.readUtf(256);
                int nk = Math.min(64, buf.readVarInt());
                java.util.Set<String> ids = new java.util.LinkedHashSet<>();
                for (int k = 0; k < nk; k++) ids.add(buf.readUtf(128));
                out.put(item, ids);
            }
            return out;
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Tags p, IPayloadContext context) {
            context.enqueueWork(() -> {
                p.defs.forEach(d -> Parts.register(d.id(), d.langKey(), d.parents().toArray(String[]::new)));
                if (net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer() == null) {   // 单人和服务端共用一份
                    Parts.engineItems(p.items, null);
                    Parts.engineActions(p.actions, null);
                }
            });
        }
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer p) {
            PacketDistributor.sendToPlayer(p, new Tags(Parts.defs(), Parts.engineItemIds(), Parts.engineActionNames()));
        }
    }

    /** 重载脚本以后：组件 ID 的登记和物品身上的组件可能变了，发给所有人。 */
    public static void broadcastParts(net.minecraft.server.MinecraftServer server) {
        PacketDistributor.sendToAllPlayers(new Tags(Parts.defs(), Parts.engineItemIds(), Parts.engineActionNames()));
    }
}
