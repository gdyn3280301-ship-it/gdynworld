package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntConsumer;

/**
 * 可复用的选项界面和只读物品视图，服务端脚本调用。玩家选了之后回调在服务端执行，所以库存、扣费都在回调里按服务端的状态做。
 * <pre>{@code
 * // 购物：确认后再按服务端库存扣费
 * Choices.ask(player, Component.translatable("shop.mymod.title"), List.of(
 *         Choices.Option.of(Component.translatable("shop.mymod.tnt"), new ItemStack(Items.TNT)),
 *         Choices.Option.of(Component.translatable("shop.mymod.arrows"), new ItemStack(Items.ARROW, 16))),
 *     pick -> { if (pick == 0 && Res.take(...)) giveTnt(player); });
 *
 * // 只读看一个有权限的容器、NPC 背包
 * Choices.showItems(player, npc.getName(), Gdyn.items(npc.backpack()));
 * }</pre>
 * 选项和物品都不能被玩家在界面里改；能不能看、看哪些格子由调用的脚本先用 {@code Use} / {@code Relation} 判断。
 * 界面按 ID {@code choices} 可以被客户端脚本用 {@code ClientUi.replaceScreen} 换掉，数据从 {@link #current()} 读。
 */
public final class Choices {
    /** 一个选项：文字、图标（可空）、能不能选（不能选的灰掉，比如钱不够）。 */
    public record Option(Component label, ItemStack icon, boolean enabled) {
        public static Option of(Component label) {
            return new Option(label, ItemStack.EMPTY, true);
        }

        public static Option of(Component label, ItemStack icon) {
            return new Option(label, icon, true);
        }

        public Option disabled() {
            return new Option(label, icon, false);
        }
    }

    private record Pending(UUID player, IntConsumer onPick, long expires) {}

    private static final Map<Integer, Pending> PENDING = new HashMap<>();
    private static final long TIMEOUT_MS = 5 * 60_000L;
    private static int nextId = 1;

    private Choices() {}

    /** 问玩家选一个。选了以后 {@code onPick} 收到下标；关掉界面收到 -1。 */
    public static void ask(ServerPlayer player, Component title, List<Option> options, IntConsumer onPick) {
        long now = net.minecraft.Util.getMillis();
        PENDING.values().removeIf(p -> p.expires < now);
        int id = nextId++;
        PENDING.put(id, new Pending(player.getUUID(), onPick, now + TIMEOUT_MS));
        PacketDistributor.sendToPlayer(player, new OpenPayload(id, title, List.copyOf(options), false));
    }

    /** 只读的物品格子（背包、容器）。 */
    public static void showItems(ServerPlayer player, Component title, List<ItemStack> items) {
        List<Option> slots = new ArrayList<>(items.size());
        for (ItemStack s : items) {
            slots.add(new Option(Component.empty(), s.copy(), false));
        }
        PacketDistributor.sendToPlayer(player, new OpenPayload(0, title, slots, true));
    }

    // ---- 网络 ----

    /** 服务端 → 客户端：打开界面。{@code id} 为 0 是只读物品视图。 */
    public record OpenPayload(int id, Component title, List<Option> options, boolean items) implements CustomPacketPayload {
        public static final Type<OpenPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "choices_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.id);
                    ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, p.title);
                    buf.writeBoolean(p.items);
                    buf.writeVarInt(p.options.size());
                    for (Option o : p.options) {
                        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, o.label());
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, o.icon());
                        buf.writeBoolean(o.enabled());
                    }
                },
                buf -> {
                    int id = buf.readVarInt();
                    Component title = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
                    boolean items = buf.readBoolean();
                    int n = Math.min(buf.readVarInt(), 256);
                    List<Option> options = new ArrayList<>(n);
                    for (int i = 0; i < n; i++) {
                        options.add(new Option(ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf),
                                ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readBoolean()));
                    }
                    return new OpenPayload(id, title, options, items);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(OpenPayload p, IPayloadContext context) {
            context.enqueueWork(() -> {
                current = p;
                var mc = net.minecraft.client.Minecraft.getInstance();
                mc.setScreen(com.gaodynasty.gdynworld.api.script.client.ClientUi.screen("choices", mc.screen,
                        () -> new com.gaodynasty.gdynworld.internal.client.ui.ChoiceScreen(mc.screen, p)));
            });
        }
    }

    private static OpenPayload current;

    /** 客户端：正在显示的选项（给替换的界面读）。 */
    public static OpenPayload current() {
        return current;
    }

    /** 客户端：回复选了哪个（-1 取消）。只读视图（id 0）不用回复。 */
    public static void reply(int id, int index) {
        if (id != 0) {
            PacketDistributor.sendToServer(new PickPayload(id, index));
        }
    }

    /** 客户端 → 服务端：选了哪个。 */
    public record PickPayload(int id, int index) implements CustomPacketPayload {
        public static final Type<PickPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "choices_pick"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PickPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.id);
                    buf.writeVarInt(p.index + 1);
                },
                buf -> new PickPayload(buf.readVarInt(), buf.readVarInt() - 1));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(PickPayload p, IPayloadContext context) {
            context.enqueueWork(() -> {
                Pending pending = PENDING.get(p.id());
                if (pending == null || !(context.player() instanceof ServerPlayer player)
                        || !pending.player.equals(player.getUUID())) {
                    return;   // 不是问这个玩家的，或者过期了
                }
                PENDING.remove(p.id());
                try {
                    pending.onPick.accept(p.index());
                } catch (Throwable t) {
                    com.mojang.logging.LogUtils.getLogger().warn("Choice callback failed", t);
                }
            });
        }
    }
}
