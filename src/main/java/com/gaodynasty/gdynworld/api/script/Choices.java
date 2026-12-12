package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntConsumer;

/**
 * 选择请求：服务端（脚本、行为树节点 {@code Tasks.ask}）向一个玩家抛出「选一个」的请求，客户端按请求的<b>种类</b>（{@code kind}）
 * 交给客户端脚本登记的渲染器（{@code ClientChoices.renderer}）画出来——弹窗、NPC 头顶的气泡、HUD 角落的提示都行，
 * 玩家选了以后回调在服务端执行，所以库存、扣费都在回调里按服务端的状态做。
 * <pre>{@code
 * // 购物：确认后再按服务端库存扣费（弹窗）
 * Choices.ask(player, Component.translatable("shop.mymod.title"), List.of(
 *         Choices.Option.of(Component.translatable("shop.mymod.tnt"), new ItemStack(Items.TNT)),
 *         Choices.Option.of(Component.translatable("shop.mymod.arrows"), new ItemStack(Items.ARROW, 16))),
 *     pick -> { if (pick == 0 && Res.take(...)) giveTnt(player); });
 *
 * // NPC 问主人（客户端按 "mymod:bubble" 画在它头顶，不打断玩家）
 * int id = Choices.request(player, "mymod:bubble", npc, title, options, 200, pick -> ...);
 * Choices.withdraw(id);   // 不用问了（NPC 自己解决了、任务撤了）
 *
 * // 只读看一个有权限的容器、NPC 背包
 * Choices.showItems(player, npc.getName(), Gdyn.items(npc.backpack()));
 * }</pre>
 * 内置种类：{@link #SCREEN}（弹窗）、{@link #ITEMS}（只读物品格）、{@link #NPC}（NPC 发起的问题），默认渲染器由内置客户端脚本
 * {@code core:BasicViews} 登记，可以换掉。没有渲染器的种类用默认弹窗。
 */
public final class Choices {
    public static final String SCREEN = "lordera:screen", ITEMS = "lordera:items", NPC = "lordera:npc";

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

    /** 一个没回答的请求。询问（{@link #select}）另外带选择树、所属者和收答案的回调。 */
    private record Pending(UUID player, IntConsumer onPick, @Nullable java.util.function.Consumer<SelectedArgs> onAnswer,
                           @Nullable SelectionSpec tree, @Nullable Entity owner, String ask, String kind, long expires) {}

    private static final Map<Integer, Pending> PENDING = new HashMap<>();
    private static final long DEFAULT_TIMEOUT_MS = 5 * 60_000L;
    private static int nextId = 1;

    private Choices() {}

    /** 弹窗问玩家选一个。选了以后 {@code onPick} 收到下标；关掉界面收到 -1。 */
    public static int ask(ServerPlayer player, Component title, List<Option> options, IntConsumer onPick) {
        return request(player, SCREEN, null, title, options, 0, onPick);
    }

    /**
     * 抛一个选择请求。{@code kind} 决定客户端怎么画；{@code source} 是发起的实体（NPC，渲染器可以画在它旁边，可空）；
     * {@code timeoutTicks > 0} 时客户端按它显示倒计时（到期由发起方 {@link #withdraw}，服务端最多保留 5 分钟）。
     * 返回请求 ID。玩家取消收到 -1。
     */
    public static int request(ServerPlayer player, String kind, @Nullable Entity source, Component title, List<Option> options,
                              int timeoutTicks, IntConsumer onPick) {
        long now = net.minecraft.Util.getMillis();
        PENDING.values().removeIf(p -> p.expires < now);
        int id = nextId++;
        PENDING.put(id, new Pending(player.getUUID(), onPick, null, null, null, "", kind, now + DEFAULT_TIMEOUT_MS));
        PacketDistributor.sendToPlayer(player, new Request(id, kind, source != null ? source.getId() : -1, title,
                List.copyOf(options), Math.max(0, timeoutTicks), "", new net.minecraft.nbt.CompoundTag()));
        return id;
    }

    /**
     * 询问：请一个玩家按一棵选择树选（节点和技能的选择树完全一样：{@code Select.units / point / building / mode / option ...}）。
     * 服务端只发树的结构（选项节点按 {@code owner} 展开好），怎么让玩家选全由客户端决定：客户端脚本按 {@code kind} 登记渲染器
     * （{@code ClientChoices.renderer}）自己画、用 {@code ClientChoices.answer} 交答案；没登记就用默认的控制模式瞄准。
     * 交回来的答案服务端按树复核（数量、种类、声明式规则、{@code where}、选项），过了 {@code onAnswer} 收到参数；
     * 不过就提示原因、重新问；玩家取消收到 null。{@code where} 规则的「所属者」是 {@code owner}（问话的 NPC）。
     * 语言键：标题 {@code ask.<askId>}，节点提示 {@code ask.<askId>.<节点>}，模式名 {@code ask.<askId>.mode.<值>}。
     */
    public static int select(ServerPlayer player, String kind, String askId, @Nullable Entity owner, SelectionSpec tree, int timeoutTicks,
                             java.util.function.Consumer<@Nullable SelectedArgs> onAnswer) {
        long now = net.minecraft.Util.getMillis();
        PENDING.values().removeIf(p -> p.expires < now);
        int id = nextId++;
        PENDING.put(id, new Pending(player.getUUID(), i -> onAnswer.accept(null), onAnswer, tree, owner, askId, kind, now + DEFAULT_TIMEOUT_MS));
        send(player, id, kind, owner, tree, askId, timeoutTicks);
        return id;
    }

    private static void send(ServerPlayer player, int id, String kind, @Nullable Entity owner, SelectionSpec tree, String askId, int timeoutTicks) {
        PacketDistributor.sendToPlayer(player, new Request(id, kind, owner != null ? owner.getId() : -1,
                Component.translatable("ask." + askId), List.of(), Math.max(0, timeoutTicks), askId,
                tree.save(owner != null ? owner : player)));
    }

    /** 引擎用：询问的选择树和所属者（只给问的那个玩家；没有返回 null）。 */
    @org.jetbrains.annotations.ApiStatus.Internal
    @Nullable
    public static Object[] asking(int id, ServerPlayer player) {
        Pending p = PENDING.get(id);
        if (p == null || p.tree == null || !p.player.equals(player.getUUID())) {
            return null;
        }
        return new Object[] {p.tree, p.owner != null ? p.owner : player};
    }

    /** 撤回一个还没回答的请求（客户端关掉它，之后的回答作废）。 */
    public static void withdraw(int id) {
        Pending p = PENDING.remove(id);
        if (p != null && net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer() instanceof net.minecraft.server.MinecraftServer s
                && s.getPlayerList().getPlayer(p.player) instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new Withdraw(id));
        }
    }

    /** 还在等回答没有。 */
    public static boolean pending(int id) {
        return PENDING.containsKey(id);
    }

    /** 只读的物品格子（背包、容器）。 */
    public static void showItems(ServerPlayer player, Component title, List<ItemStack> items) {
        List<Option> slots = new ArrayList<>(items.size());
        for (ItemStack s : items) {
            slots.add(new Option(Component.empty(), s.copy(), false));
        }
        PacketDistributor.sendToPlayer(player, new Request(0, ITEMS, -1, title, slots, 0, "", new net.minecraft.nbt.CompoundTag()));
    }

    // ---- 网络 ----

    /** 服务端 → 客户端：一个选择请求。{@code id} 为 0 是不用回答的（只读物品视图）。{@code source} 是发起实体的网络 ID（-1 没有）。 */
    public record Request(int id, String kind, int source, Component title, List<Option> options, int timeoutTicks,
                          String ask, net.minecraft.nbt.CompoundTag selection)
            implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "choices_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.id);
                    buf.writeUtf(p.kind, 128);
                    buf.writeVarInt(p.source + 1);
                    ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, p.title);
                    buf.writeVarInt(p.timeoutTicks);
                    buf.writeVarInt(p.options.size());
                    for (Option o : p.options) {
                        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, o.label());
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, o.icon());
                        buf.writeBoolean(o.enabled());
                    }
                    buf.writeUtf(p.ask, 256);
                    buf.writeNbt(p.selection);
                },
                buf -> {
                    int id = buf.readVarInt();
                    String kind = buf.readUtf(128);
                    int source = buf.readVarInt() - 1;
                    Component title = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
                    int timeout = buf.readVarInt();
                    int n = Math.min(buf.readVarInt(), 256);
                    List<Option> options = new ArrayList<>(n);
                    for (int i = 0; i < n; i++) {
                        options.add(new Option(ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf),
                                ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readBoolean()));
                    }
                    String ask = buf.readUtf(256);
                    var sel = buf.readNbt();
                    return new Request(id, kind, source, title, options, timeout, ask, sel != null ? sel : new net.minecraft.nbt.CompoundTag());
                });

        /** 是询问（带选择树，答案用 {@code ClientChoices.answer} 交）。 */
        public boolean selecting() {
            return !selection.isEmpty();
        }

        /** 询问的选择树（客户端读结构用；不是询问时是空树）。 */
        public SelectionSpec tree() {
            return SelectionSpec.load(selection);
        }

        /** 换个标题（渲染器加前缀用）。 */
        public Request withTitle(Component t) {
            return new Request(id, kind, source, t, options, timeoutTicks, ask, selection);
        }

        /** 只读物品视图。 */
        public boolean items() {
            return ITEMS.equals(kind);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Request p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.ClientChoices.received(p));
        }
    }

    /** 服务端 → 客户端：撤回请求。 */
    public record Withdraw(int id) implements CustomPacketPayload {
        public static final Type<Withdraw> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "choices_withdraw"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Withdraw> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, Withdraw::id, Withdraw::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Withdraw p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.ClientChoices.withdrawn(p.id()));
        }
    }

    /** 客户端 → 服务端：选了哪个（-1 取消）。 */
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
                    return;   // 不是问这个玩家的，或者撤回、过期了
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

    /** 客户端 → 服务端：询问的答案（节点 ID → 值列表，格式和技能提交一样）。 */
    public record Answer(int id, net.minecraft.nbt.CompoundTag args) implements CustomPacketPayload {
        public static final Type<Answer> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "choices_answer"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Answer> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.id);
                    buf.writeNbt(p.args);
                },
                buf -> {
                    int id = buf.readVarInt();
                    var t = buf.readNbt();
                    return new Answer(id, t != null ? t : new net.minecraft.nbt.CompoundTag());
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Answer p, IPayloadContext context) {
            context.enqueueWork(() -> {
                Pending pending = PENDING.get(p.id());
                if (pending == null || pending.tree == null || !(context.player() instanceof ServerPlayer player)
                        || !pending.player.equals(player.getUUID())) {
                    return;
                }
                Entity owner = pending.owner;
                if (owner != null && (!owner.isAlive() || owner.level() != player.level())) {
                    PENDING.remove(p.id());
                    pending.onPick.accept(-1);   // 问话的 NPC 没了：当取消
                    return;
                }
                Object who = owner != null ? owner : player;
                var result = com.gaodynasty.gdynworld.internal.script.Asks.resolve(pending.tree, p.args(), player, who);
                if (result.reason() != null) {
                    player.displayClientMessage(Component.translatable(result.reason()), true);
                    send(player, p.id(), pending.kind, owner, pending.tree, pending.ask, 0);   // 不对：提示原因，重新问
                    return;
                }
                PENDING.remove(p.id());
                try {
                    pending.onAnswer.accept(result.args());
                } catch (Throwable t) {
                    com.mojang.logging.LogUtils.getLogger().warn("Answer callback failed", t);
                }
            });
        }
    }
}
