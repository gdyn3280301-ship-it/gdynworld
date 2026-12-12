package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 建筑归 NPC 所有（私宅、私人作坊）。和阵营归属分开：张三的房子可以同时是红方阵营的建筑；所有者和住户也分开（房主可以不住、租给别人）。
 * <ul>
 *   <li>双向表：建筑 → 所有者（存在建筑存档里）；NPC → 它拥有的建筑（读档时重建）。都经 {@link #give} / {@link #take} 改，发 {@link #onChanged} 事件。</li>
 *   <li>房子里的库存算房主的私人财产：阵营调度默认不从私宅搬东西；入住、存取默认只有房主（修改点 {@code lordera:property/access} 可改，比如租客、家人、搜查令）。</li>
 *   <li>房主死了：房子和东西原样留着，标成遗产（{@link #estate}），发 {@link #onOwnerDied}。继承、充公、变无主、被抢占都由附属处理；
 *       同一个 UUID 复活（墓档）时遗产标记自动撤掉，财产还在。</li>
 * </ul>
 * <pre>{@code
 * Properties.give(house, npc, "mymod:bought");
 * Properties.onOwnerDied("mymod:inherit", (level, dead, houses) -> houses.forEach(h -> Properties.give(h, heirOf(dead), "mymod:inherit")));
 * }</pre>
 */
public final class Properties {
    /** 归属变了。{@code reason} 是附属给的原因 ID（{@code lordera:death} 不会出现：死亡不改归属，只标遗产）。 */
    public record Changed(BuildingInstance building, @Nullable UUID from, @Nullable UUID to, String reason) {}

    @FunctionalInterface
    public interface OwnerDied {
        void died(ServerLevel level, UUID npc, List<BuildingInstance> buildings);
    }

    /** 谁要对私宅做什么（修改点 {@code lordera:property/access} 拿到的对象，改 {@link #allow}）。 */
    public static final class Access {
        public enum Kind { ENTER, DEPOSIT, WITHDRAW, HAUL }

        private final BuildingInstance building;
        @Nullable
        private final GdynNpc actor;
        private final Kind kind;
        private boolean allowed;

        Access(BuildingInstance building, @Nullable GdynNpc actor, Kind kind, boolean allowed) {
            this.building = building;
            this.actor = actor;
            this.kind = kind;
            this.allowed = allowed;
        }

        public BuildingInstance building() {
            return building;
        }

        /** 谁（阵营调度搬运时是 null）。 */
        @Nullable
        public GdynNpc actor() {
            return actor;
        }

        public Kind kind() {
            return kind;
        }

        /** 所有者 UUID（一定有：没所有者的建筑不问）。 */
        public UUID owner() {
            return building.propertyOwner();
        }

        public boolean allowed() {
            return allowed;
        }

        public Access allow(boolean on) {
            allowed = on;
            return this;
        }
    }

    private static final Map<String, Consumer<Changed>> CHANGED = new LinkedHashMap<>();
    private static final Map<String, OwnerDied> DIED = new LinkedHashMap<>();

    private Properties() {}

    // ---- 查 ----

    /** 这座建筑的 NPC 所有者（没有是 null）。 */
    @Nullable
    public static UUID owner(BuildingInstance b) {
        return b.propertyOwner();
    }

    /** 是私产（有 NPC 所有者）。 */
    public static boolean isPrivate(BuildingInstance b) {
        return b.propertyOwner() != null;
    }

    /** 所有者死了、还没人处理。 */
    public static boolean estate(BuildingInstance b) {
        return b.estate();
    }

    /** 这个 NPC 拥有的建筑（所有维度）。 */
    public static List<BuildingInstance> of(MinecraftServer server, UUID npc) {
        List<BuildingInstance> out = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            BuildingManager m = BuildingManager.get(level);
            for (UUID id : m.ownedBy(npc)) {
                BuildingInstance b = m.get(id);
                if (b != null) {
                    out.add(b);
                }
            }
        }
        return out;
    }

    public static List<BuildingInstance> of(GdynNpc npc) {
        return npc.getServer() == null ? List.of() : of(npc.getServer(), npc.getUUID());
    }

    // ---- 改 ----

    /** 给这个 NPC（转让、赠与、继承都是它）。{@code reason} 是原因 ID，事件里带着。 */
    public static void give(BuildingInstance b, GdynNpc npc, String reason) {
        give(b, npc.getUUID(), reason);
    }

    public static void give(BuildingInstance b, UUID npc, String reason) {
        set(b, npc, reason);
    }

    /** 收回（变成只归阵营；充公、没收）。 */
    public static void take(BuildingInstance b, String reason) {
        set(b, null, reason);
    }

    private static void set(BuildingInstance b, @Nullable UUID to, String reason) {
        ServerLevel level = b.level();
        if (level == null) {
            return;
        }
        UUID from = b.propertyOwner();
        if (java.util.Objects.equals(from, to) && !b.estate()) {
            return;
        }
        BuildingManager.get(level).setPropertyOwner(b, to, false);
        fire(new Changed(b, from, to, reason));
    }

    // ---- 权限 ----

    /** 这个 NPC（{@code null} 是阵营调度）能不能对这座建筑做这件事。不是私产都能；默认只有房主能。 */
    public static boolean allows(BuildingInstance b, @Nullable GdynNpc actor, Access.Kind kind) {
        UUID owner = b.propertyOwner();
        if (owner == null) {
            return true;
        }
        Access a = new Access(b, actor, kind, actor != null && owner.equals(actor.getUUID()));
        if (b.level() != null) {
            a = HookPoints.wrap(b.level(), "lordera:property/access", a);
        }
        return a.allowed();
    }

    /** 被拒的行为树（说「这是别人的房子」）。 */
    public static Node refused() {
        return Nodes.action("blocked", npc -> {
            npc.fail("fail.gdynworld.private_property");
            return Node.Status.FAILURE;
        });
    }

    // ---- 事件 ----

    public static synchronized void onChanged(String id, Consumer<Changed> listener) {
        CHANGED.put(id, listener);
    }

    public static synchronized void onOwnerDied(String id, OwnerDied listener) {
        DIED.put(id, listener);
    }

    public static synchronized void remove(String id) {
        CHANGED.remove(id);
        DIED.remove(id);
    }

    private static void fire(Changed c) {
        List<Consumer<Changed>> list;
        synchronized (Properties.class) {
            list = List.copyOf(CHANGED.values());
        }
        for (Consumer<Changed> l : list) {
            try {
                l.accept(c);
            } catch (RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().error("property listener failed", e);
            }
        }
    }

    /** 核心用：NPC 死了（标遗产、发事件）。 */
    public static void ownerDied(MinecraftServer server, UUID npc) {
        List<BuildingInstance> owned = of(server, npc);
        if (owned.isEmpty()) {
            return;
        }
        for (BuildingInstance b : owned) {
            BuildingManager.get(b.level()).setPropertyOwner(b, npc, true);
        }
        List<OwnerDied> list;
        synchronized (Properties.class) {
            list = List.copyOf(DIED.values());
        }
        ServerLevel level = owned.get(0).level();
        for (OwnerDied l : list) {
            try {
                l.died(level, npc, owned);
            } catch (RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().error("property listener failed", e);
            }
        }
    }

    /** 核心用：这个 UUID 的 NPC 回到世界（复活）：撤掉遗产标记。 */
    public static void ownerBack(MinecraftServer server, UUID npc) {
        for (BuildingInstance b : of(server, npc)) {
            if (b.estate()) {
                BuildingManager.get(b.level()).setPropertyOwner(b, npc, false);
            }
        }
    }
}
