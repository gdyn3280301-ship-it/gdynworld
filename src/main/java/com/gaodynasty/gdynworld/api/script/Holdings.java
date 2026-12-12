package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.economy.Stock;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 物资在持有者之间移动的统一入口。持有者是 NPC（背包，就是他的私人财产）或建筑（库存；私宅算房主的，别的算阵营的）。
 * 核心的存放、取出、搬运、交到人手上都经过这里：先过修改点 {@code lordera:economy/transfer}（附属可以改数量、否决，比如阵营的「法律」），
 * 真移动了再发 {@link #onTransfer} 事件（谁拿了谁的什么，在哪；有没有人看见、算不算偷由附属判断）。
 * <p>
 * <b>寄放</b>：{@link #store} 把东西放进别人的建筑但仍算自己的（登记引用，I 详情「财产」页按引用列出）；
 * {@link #retrieve} 取回自己寄放的。别人从同一个库存拿走了，引用不会自动减，显示时按实际库存封顶；要追究由附属在事件里处理。
 * <pre>{@code
 * @Around("tree:lordera:economy/transfer")
 * public Holdings.Transfer law(ServerLevel level, Orig<Holdings.Transfer> orig) {
 *     Holdings.Transfer t = orig.call();
 *     if (t.takesFromOther()) t.veto("fail.mymod.theft");
 *     return t;
 * }
 * }</pre>
 */
public final class Holdings {
    /** 持有者：NPC 背包或建筑库存。 */
    public sealed interface Holder permits Npc, Building {
        /** 这份东西算谁的：NPC 本人；私宅的房主；其余建筑是 null（归建筑所属阵营）。 */
        @Nullable
        UUID owner();
    }

    public record Npc(GdynNpc npc) implements Holder {
        @Override
        public UUID owner() {
            return npc.getUUID();
        }
    }

    public record Building(BuildingInstance building) implements Holder {
        @Override
        public UUID owner() {
            return building.propertyOwner();
        }
    }

    public static Holder of(GdynNpc npc) {
        return new Npc(npc);
    }

    public static Holder of(BuildingInstance b) {
        return new Building(b);
    }

    /** 一次移动（修改点拿到的对象）。 */
    public static final class Transfer {
        private final Holder from;
        private final Holder to;
        private final Res res;
        @Nullable
        private final GdynNpc actor;
        private final boolean keepOwner;
        private long amount;
        @Nullable
        private String veto;

        Transfer(Holder from, Holder to, Res res, long amount, @Nullable GdynNpc actor, boolean keepOwner) {
            this.from = from;
            this.to = to;
            this.res = res;
            this.amount = amount;
            this.actor = actor;
            this.keepOwner = keepOwner;
        }

        public Holder from() {
            return from;
        }

        public Holder to() {
            return to;
        }

        public Res res() {
            return res;
        }

        public long amount() {
            return amount;
        }

        /** 谁动的手（没人时 null）。 */
        @Nullable
        public GdynNpc actor() {
            return actor;
        }

        /** 寄放：放过去以后仍算原主人的。 */
        public boolean keepOwner() {
            return keepOwner;
        }

        /** 动手的人从不是自己的东西里拿（别人的背包、别人的私宅；阵营仓库不算）。 */
        public boolean takesFromOther() {
            UUID o = from.owner();
            return actor != null && o != null && !o.equals(actor.getUUID());
        }

        public Transfer amount(long n) {
            amount = Math.max(0, n);
            return this;
        }

        public Transfer veto(String reasonKey) {
            veto = reasonKey;
            return this;
        }

        @Nullable
        public String vetoed() {
            return veto;
        }
    }

    /** 真移动了的结果。 */
    public record Moved(Holder from, Holder to, Res res, long amount, @Nullable GdynNpc actor, boolean keepOwner) {}

    private static final Map<String, Consumer<Moved>> LISTENERS = new LinkedHashMap<>();

    private Holdings() {}

    // ---- 移动 ----

    /** 从 {@code from} 移到 {@code to} 最多 {@code amount}（按两边实际能拿能放的算），返回真移动了多少。 */
    public static long transfer(Holder from, Holder to, Res res, long amount, @Nullable GdynNpc actor) {
        return move(from, to, res, amount, actor, false);
    }

    /** 寄放：放进这座建筑，仍算自己的（登记引用）。 */
    public static long store(GdynNpc npc, BuildingInstance b, Res res, long amount) {
        return move(of(npc), of(b), res, amount, npc, true);
    }

    /** 取回自己寄放在这里的，最多寄放量。 */
    public static long retrieve(GdynNpc npc, BuildingInstance b, Res res, long amount) {
        long mine = b.deposits().getOrDefault(npc.getUUID(), Map.of()).getOrDefault(res.toString(), 0L);
        long moved = move(of(b), of(npc), res, Math.min(amount, mine), npc, false);
        if (moved > 0 && b.level() != null) {
            BuildingManager.get(b.level()).addDeposit(b, npc.getUUID(), res.toString(), -moved);
        }
        return moved;
    }

    private static long move(Holder from, Holder to, Res res, long amount, @Nullable GdynNpc actor, boolean keepOwner) {
        ServerLevel level = levelOf(from, to);
        if (level == null || amount <= 0) {
            return 0;
        }
        Transfer t = ask(level, from, to, res, amount, actor, keepOwner);
        if (t == null) {
            return 0;
        }
        long n = Math.min(t.amount(), Math.min(take(level, from, res, t.amount(), true), put(level, to, res, t.amount(), true)));
        if (n <= 0) {
            return 0;
        }
        long got = take(level, from, res, n, false);
        long put = put(level, to, res, got, false);
        if (put < got) {
            put(level, from, res, got - put, false);   // 正好放不下：剩下的退回去
        }
        done(t, put);
        return put;
    }

    // ---- 核心用：自己搬东西（保留物品组件）前问一下、搬完报一下 ----

    /** 问修改点。被否决或数量为 0 返回 null（否决原因已经告诉动手的人）。 */
    @Nullable
    public static Transfer ask(ServerLevel level, Holder from, Holder to, Res res, long amount, @Nullable GdynNpc actor, boolean keepOwner) {
        Transfer t = HookPoints.wrap(level, "lordera:economy/transfer", new Transfer(from, to, res, amount, actor, keepOwner));
        if (t.vetoed() != null) {
            if (actor != null) {
                actor.fail(t.vetoed());
            }
            return null;
        }
        return t.amount() > 0 ? t : null;
    }

    /** 真移动了 {@code n}：登记寄放、发事件。 */
    public static void done(Transfer t, long n) {
        if (n <= 0) {
            return;
        }
        if (t.keepOwner() && t.to() instanceof Building b && t.from().owner() != null && b.building().level() != null
                && !t.from().owner().equals(b.owner())) {
            BuildingManager.get(b.building().level()).addDeposit(b.building(), t.from().owner(), t.res().toString(), n);
        }
        Moved m = new Moved(t.from(), t.to(), t.res(), n, t.actor(), t.keepOwner());
        List<Consumer<Moved>> list;
        synchronized (Holdings.class) {
            list = List.copyOf(LISTENERS.values());
        }
        for (Consumer<Moved> l : list) {
            try {
                l.accept(m);
            } catch (RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().error("transfer listener failed", e);
            }
        }
    }

    // ---- 查 ----

    /** 一条寄放引用：在哪座建筑、什么、记的数量、按实际库存封顶后的数量。 */
    public record Deposit(BuildingInstance building, Res res, long recorded, long present) {}

    /** 这个 NPC 寄放在别处的东西（只看已加载的维度存档，不复制物品）。 */
    public static List<Deposit> deposits(GdynNpc npc) {
        List<Deposit> out = new ArrayList<>();
        if (npc.getServer() == null) {
            return out;
        }
        for (ServerLevel level : npc.getServer().getAllLevels()) {
            BuildingManager m = BuildingManager.get(level);
            for (UUID id : m.depositsBy(npc.getUUID())) {
                BuildingInstance b = m.get(id);
                if (b == null) {
                    continue;
                }
                b.deposits().getOrDefault(npc.getUUID(), Map.of()).forEach((r, n) -> {
                    Res res = Res.parse(r);
                    out.add(new Deposit(b, res, n, Math.min(n, Stock.amount(level, b, res))));
                });
            }
        }
        return out;
    }

    // ---- 事件 ----

    public static synchronized void onTransfer(String id, Consumer<Moved> listener) {
        LISTENERS.put(id, listener);
    }

    public static synchronized void remove(String id) {
        LISTENERS.remove(id);
    }

    // ---- 内部 ----

    @Nullable
    private static ServerLevel levelOf(Holder a, Holder b) {
        for (Holder h : new Holder[] {a, b}) {
            if (h instanceof Npc n && n.npc().level() instanceof ServerLevel l) {
                return l;
            }
            if (h instanceof Building bd && bd.building().level() != null) {
                return bd.building().level();
            }
        }
        return null;
    }

    private static long take(ServerLevel level, Holder h, Res res, long amount, boolean simulate) {
        return switch (h) {
            case Npc n -> res.kind() == Res.Kind.ITEM
                    ? Stock.takeItems(n.npc().backpack(), res.asItem(), (int) Math.min(amount, Integer.MAX_VALUE), simulate).getCount() : 0;
            case Building b -> Stock.extract(level, b.building(), res, amount, simulate);
        };
    }

    private static long put(ServerLevel level, Holder h, Res res, long amount, boolean simulate) {
        return switch (h) {
            case Npc n -> res.kind() == Res.Kind.ITEM ? Stock.insertItems(n.npc().backpack(), res.asItem(), amount, simulate) : 0;
            case Building b -> Stock.insert(level, b.building(), res, amount, simulate);
        };
    }

    /** 一组物品的资源 ID（核心按组搬时用）。 */
    public static Res res(ItemStack stack) {
        return Res.item(stack.getItem());
    }
}
