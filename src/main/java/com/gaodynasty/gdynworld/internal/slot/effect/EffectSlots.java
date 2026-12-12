package com.gaodynasty.gdynworld.internal.slot.effect;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.slot.SlotAssignments;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import com.gaodynasty.gdynworld.internal.script.ScriptEffects;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 药水效果的空位池：增益、减益、中性三池（原版效果的好坏在注册时就定死，药水提示颜色、信标都看它），默认各 64 个，
 * 不够自动扩容（见 {@link SlotPool}）。注册名 {@code gdynworld:effect_buff_N} / {@code effect_debuff_N} / {@code effect_neutral_N}。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class EffectSlots {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final DeferredRegister<MobEffect> REGISTER = DeferredRegister.create(Registries.MOB_EFFECT, GdynWorld.MOD_ID);

    public enum Pool {
        BENEFICIAL("mob_effect.beneficial", "effect_buff_", MobEffectCategory.BENEFICIAL, 0x5FD35F),
        HARMFUL("mob_effect.harmful", "effect_debuff_", MobEffectCategory.HARMFUL, 0xC0392B),
        NEUTRAL("mob_effect.neutral", "effect_neutral_", MobEffectCategory.NEUTRAL, 0x9AA5B1);

        final MobEffectCategory category;
        final int color;
        public final SlotPool<MobEffect> slots;

        Pool(String key, String prefix, MobEffectCategory category, int color) {
            this.category = category;
            this.color = color;
            this.slots = SlotPool.create(REGISTER, key, prefix, 64, i -> new SlotEffect(this, i));
        }

        public Component label() {
            return Component.translatable("effect_pool.gdynworld." + name().toLowerCase(java.util.Locale.ROOT));
        }

        public SlotEffect effect(int index) {
            return (SlotEffect) slots.get(index);
        }

        @SuppressWarnings("unchecked")
        public Holder<MobEffect> holder(int index) {
            return slots.holder(index);
        }
    }

    static {
        Pool.values();   // 模组构造时登记全部空位
    }

    private EffectSlots() {}

    /** 全部空位效果（给客户端登记图标画法）。 */
    public static List<SlotEffect> all() {
        List<SlotEffect> out = new ArrayList<>();
        for (Pool p : Pool.values()) {
            for (int i = 0; i < p.slots.size(); i++) {
                out.add(p.effect(i));
            }
        }
        return out;
    }

    /** 这个 ID 已经占的位（任意池子），没有返回 null。 */
    @Nullable
    public static SlotEffect find(MinecraftServer server, String id) {
        SlotAssignments a = SlotAssignments.get(server);
        for (Pool p : Pool.values()) {
            int i = a.index(p.slots, id);
            if (i >= 0) {
                return p.effect(i);
            }
        }
        return null;
    }

    /** 给这个 ID 在这个池子里占一个位（占过就是原来那个）。用完返回 null，并提示 OP（同一池子这次运行只提示一次）。 */
    @Nullable
    public static SlotEffect claim(MinecraftServer server, String id, Pool pool) {
        SlotEffect have = find(server, id);
        if (have != null) {
            return have;
        }
        int i = SlotAssignments.get(server).assign(pool.slots, id);
        if (i < 0) {
            reportFull(server, pool, id);
            return null;
        }
        SlotEffect e = pool.effect(i);
        bindFromScript(e, id);
        broadcast(server);
        return e;
    }

    private static final Set<Pool> REPORTED = EnumSet.noneOf(Pool.class);

    private static void reportFull(MinecraftServer server, Pool pool, String id) {
        int next = pool.slots.nextSize();
        LOGGER.error("Effect slots {} are all used ({}): {} was not applied; {} slots on next start", pool, pool.slots.size(), id, next);
        if (!REPORTED.add(pool)) {
            return;
        }
        Component msg = Component.translatable("message.gdynworld.effect_slots_full", pool.label(), pool.slots.size(), id, next)
                .withStyle(ChatFormatting.RED);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.hasPermissions(2)) {
                p.sendSystemMessage(msg);
            }
        }
    }

    private static void bindFromScript(SlotEffect e, String id) {
        ScriptEffects.Look look = ScriptEffects.look(id);
        e.bind(id, look.name(), look.color(), look.icon());
    }

    /** 按存档填全部绑定（读档、脚本重载后：名字、颜色、图标可能变了），并发给所有人。 */
    public static void bindAll(MinecraftServer server) {
        SlotAssignments a = SlotAssignments.get(server);
        for (Pool p : Pool.values()) {
            for (int i = 0; i < p.slots.size(); i++) {
                String id = a.idAt(p.slots, i);
                if (id != null) {
                    bindFromScript(p.effect(i), id);
                } else {
                    p.effect(i).bind(null, null, 0, "");
                }
            }
        }
        broadcast(server);
    }

    private static void unbindAll() {
        for (SlotEffect e : all()) {
            e.bind(null, null, 0, "");
        }
        REPORTED.clear();
    }

    @SubscribeEvent
    static void onLevelLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD) {
            bindAll(level.getServer());   // 主世界一建好就绑：读档的实体身上的效果到期时要认得出是哪个脚本
        }
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        unbindAll();
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            PacketDistributor.sendToPlayer(p, payload());
        }
    }

    private static void broadcast(MinecraftServer server) {
        if (server.getPlayerCount() > 0) {
            PacketDistributor.sendToAllPlayers(payload());
        }
    }

    private static Sync payload() {
        List<Sync.Entry> list = new ArrayList<>();
        for (Pool p : Pool.values()) {
            for (int i = 0; i < p.slots.size(); i++) {
                SlotEffect e = p.effect(i);
                if (e.boundId != null) {
                    list.add(new Sync.Entry(p.ordinal(), i, e.boundId, e.boundName, e.boundColor, e.boundIcon));
                }
            }
        }
        return new Sync(list);
    }

    /** 服务端 → 客户端：全部绑定（每次都发完整的，客户端先清空再填）。 */
    public record Sync(List<Entry> entries) implements CustomPacketPayload {
        public record Entry(int pool, int index, String id, String name, int color, String icon) {}

        public static final Type<Sync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "effect_slots"));
        public static final StreamCodec<FriendlyByteBuf, Sync> STREAM_CODEC = StreamCodec.of((buf, s) -> {
            buf.writeVarInt(s.entries.size());
            for (Entry e : s.entries) {
                buf.writeByte(e.pool);
                buf.writeVarInt(e.index);
                buf.writeUtf(e.id);
                buf.writeUtf(e.name);
                buf.writeInt(e.color);
                buf.writeUtf(e.icon);
            }
        }, buf -> {
            int n = buf.readVarInt();
            List<Entry> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(new Entry(buf.readByte(), buf.readVarInt(), buf.readUtf(), buf.readUtf(), buf.readInt(), buf.readUtf()));
            }
            return new Sync(list);
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Sync s, IPayloadContext context) {
            if (context.connection().isMemoryConnection()) {
                return;   // 单人游戏：两端是同一批对象，服务端已经填好了
            }
            context.enqueueWork(() -> {
                unbindAll();
                Pool[] pools = Pool.values();
                for (Entry e : s.entries) {
                    if (e.pool >= 0 && e.pool < pools.length && e.index < pools[e.pool].slots.size()) {
                        pools[e.pool].effect(e.index).bind(e.id, e.name, e.color, e.icon);
                    }
                }
            });
        }
    }

    /** 客户端断开：清掉绑定（下一个服务器会重发）。 */
    public static void clientLoggedOut() {
        unbindAll();
    }
}
