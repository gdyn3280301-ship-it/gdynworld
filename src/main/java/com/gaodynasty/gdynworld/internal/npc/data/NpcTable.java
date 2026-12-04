package com.gaodynasty.gdynworld.internal.npc.data;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Column;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntConsumer;

/**
 * NPC 数据表（SoA）：每个 NPC 一行，按 UUID 定位，在场、住在建筑里、未加载都是同一行。每种数据一列（数组）。
 * <ul>
 *   <li>核心列：UUID、实体（在场时）、维度、坐标、生命值、原版属性表（{@link AttributeMap}，和实体用的是同一个对象）、所住建筑。</li>
 *   <li>脚本列：规则脚本注册的（饱食度、士气、法力……都在附属里），见 {@link Column}。</li>
 *   <li>坐标、生命值每刻从实体抄一次；住在建筑里时这些列照样在，脚本照样能按列批量算（比如室内也掉饥饿）。</li>
 *   <li>存档：可存档的列跟着实体 NBT（{@code LorderaData}）或住户数据走；不认识的列（附属被卸了）原样保留。</li>
 *   <li>同步：要同步的列变了，只发给正在追踪这个 NPC 的玩家，每刻合并成一个包。</li>
 * </ul>
 * 只在服务端。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class NpcTable {
    private static final int INITIAL = 64;

    private static final Object2IntOpenHashMap<UUID> ROW_OF = new Object2IntOpenHashMap<>();
    private static int capacity;
    private static int size;               // 用过的最大行号 + 1
    private static final List<Integer> FREE = new ArrayList<>();

    private static UUID[] uuid = new UUID[0];
    private static boolean[] alive = new boolean[0];
    @Nullable
    private static GdynNpc[] entity = new GdynNpc[0];
    @SuppressWarnings("unchecked")
    private static ResourceKey<Level>[] dim = new ResourceKey[0];
    private static double[] x = new double[0], y = new double[0], z = new double[0];
    private static float[] health = new float[0];
    @Nullable
    private static AttributeMap[] attrs = new AttributeMap[0];
    @Nullable
    private static UUID[] home = new UUID[0];
    /** 不认识的存档列，原样保留。 */
    private static CompoundTag[] unknown = new CompoundTag[0];
    /** 每行哪些要同步的列变了。 */
    private static BitSet[] dirty = new BitSet[0];
    private static final BitSet DIRTY_ROWS = new BitSet();

    private static final List<Column> COLUMNS = new ArrayList<>();
    private static final Map<String, Column> BY_ID = new HashMap<>();

    static {
        ROW_OF.defaultReturnValue(-1);
    }

    private NpcTable() {}

    // ---- 列 ----

    /** 注册一列（同 ID 重复注册返回原来那列；类型不同报错）。 */
    @SuppressWarnings("unchecked")
    public static synchronized <C extends Column> C register(C column) {
        Column old = BY_ID.get(column.id);
        if (old != null) {
            if (old.getClass() != column.getClass()) {
                throw new IllegalArgumentException("column " + column.id + " already registered as " + old.getClass().getSimpleName());
            }
            return (C) old;
        }
        column.index = COLUMNS.size();
        column.grow(capacity);
        COLUMNS.add(column);
        BY_ID.put(column.id, column);
        NpcDataSync.columnsChanged();
        return column;
    }

    @Nullable
    public static Column column(String id) {
        return BY_ID.get(id);
    }

    public static List<Column> columns() {
        return COLUMNS;
    }

    // ---- 行 ----

    public static int rowOf(UUID id) {
        return ROW_OF.getInt(id);
    }

    /** 这个 NPC 的行（没有就建一行）。 */
    public static int row(GdynNpc npc) {
        int r = ROW_OF.getInt(npc.getUUID());
        return r >= 0 ? r : create(npc.getUUID());
    }

    public static boolean exists(UUID id) {
        return ROW_OF.containsKey(id);
    }

    @Nullable
    public static GdynNpc entity(int row) {
        return entity[row];
    }

    @Nullable
    public static UUID home(int row) {
        return home[row];
    }

    public static UUID uuid(int row) {
        return uuid[row];
    }

    public static float health(int row) {
        return health[row];
    }

    public static void setHealth(int row, float v) {
        health[row] = v;
        GdynNpc e = entity[row];
        if (e != null && e.getHealth() != v) {
            e.setHealth(v);
        }
    }

    @Nullable
    public static ResourceKey<Level> dimension(int row) {
        return dim[row];
    }

    public static double x(int row) { return x[row]; }
    public static double y(int row) { return y[row]; }
    public static double z(int row) { return z[row]; }

    @Nullable
    public static AttributeMap attributes(int row) {
        return attrs[row];
    }

    /** 每个活着的行。 */
    public static void forEachRow(IntConsumer f) {
        for (int r = 0; r < size; r++) {
            if (alive[r]) {
                f.accept(r);
            }
        }
    }

    private static int create(UUID id) {
        int r;
        if (!FREE.isEmpty()) {
            r = FREE.remove(FREE.size() - 1);
        } else {
            if (size == capacity) {
                grow(Math.max(INITIAL, capacity * 2));
            }
            r = size++;
        }
        uuid[r] = id;
        alive[r] = true;
        entity[r] = null;
        dim[r] = null;
        health[r] = 0;
        attrs[r] = null;
        home[r] = null;
        unknown[r] = new CompoundTag();
        dirty[r] = new BitSet();
        for (Column c : COLUMNS) {
            c.reset(r);
        }
        ROW_OF.put(id, r);
        return r;
    }

    private static void grow(int cap) {
        uuid = Arrays.copyOf(uuid, cap);
        alive = Arrays.copyOf(alive, cap);
        entity = Arrays.copyOf(entity, cap);
        dim = Arrays.copyOf(dim, cap);
        x = Arrays.copyOf(x, cap);
        y = Arrays.copyOf(y, cap);
        z = Arrays.copyOf(z, cap);
        health = Arrays.copyOf(health, cap);
        attrs = Arrays.copyOf(attrs, cap);
        home = Arrays.copyOf(home, cap);
        unknown = Arrays.copyOf(unknown, cap);
        dirty = Arrays.copyOf(dirty, cap);
        for (Column c : COLUMNS) {
            c.grow(cap);
        }
        capacity = cap;
    }

    /** 删一行（NPC 真的没了：死了）。 */
    public static void remove(UUID id) {
        int r = ROW_OF.removeInt(id);
        if (r < 0) {
            return;
        }
        alive[r] = false;
        entity[r] = null;
        attrs[r] = null;
        DIRTY_ROWS.clear(r);
        FREE.add(r);
    }

    // ---- 实体进出 ----

    /**
     * 实体加入世界时（新生成、读档、从建筑里出来）：已有这一行就把行里的数据交给实体（行是权威，室内期间可能变过），
     * 新行就从实体读档的数据填。属性表：行里留着的属性值抄到实体自己的属性表上，之后这一行就引用实体的属性表（同一个对象）。
     */
    public static void entityAdded(GdynNpc npc, @Nullable CompoundTag saved) {
        boolean existed = exists(npc.getUUID());
        int r = row(npc);
        entity[r] = npc;
        home[r] = null;
        if (existed) {
            if (attrs[r] != null && attrs[r] != npc.getAttributes()) {
                npc.getAttributes().assignAllValues(attrs[r]);
            }
            if (health[r] > 0) {
                npc.setHealth(health[r]);
            }
        } else if (saved != null) {
            loadColumns(r, saved);
        }
        attrs[r] = npc.getAttributes();
        health[r] = npc.getHealth();
        dim[r] = npc.level().dimension();
        x[r] = npc.getX();
        y[r] = npc.getY();
        z[r] = npc.getZ();
        dirty[r].set(0, COLUMNS.size());       // 新来的追踪者要整行
        DIRTY_ROWS.set(r);
    }

    /** 实体离开世界：死了删行；入住、卸载、换维度只是没有实体了，行留着。 */
    public static void entityRemoved(GdynNpc npc, Entity.RemovalReason reason) {
        int r = rowOf(npc.getUUID());
        if (r < 0) {
            return;
        }
        if (reason == Entity.RemovalReason.KILLED) {
            remove(npc.getUUID());
            return;
        }
        if (entity[r] == npc) {
            entity[r] = null;
        }
    }

    /** 入住：记下住在哪座建筑。 */
    public static void setHome(UUID id, UUID building) {
        int r = rowOf(id);
        if (r >= 0) {
            home[r] = building;
        }
    }

    /** 服务器启动后，建筑里的住户也建好行（没有实体），室内也能按列算。 */
    public static void ensureResident(CompoundTag tag, UUID building, ResourceKey<Level> dimension, double cx, double cy, double cz) {
        if (!tag.hasUUID("UUID")) {
            return;
        }
        UUID id = tag.getUUID("UUID");
        int r = rowOf(id);
        if (r < 0) {
            r = create(id);
            loadColumns(r, tag.getCompound(SAVE_KEY));
            health[r] = tag.getFloat("Health");
            AttributeMap map = new AttributeMap(GdynNpc.createAttributes().build());
            map.load(tag.getList("attributes", Tag.TAG_COMPOUND));
            attrs[r] = map;
        }
        home[r] = building;
        dim[r] = dimension;
        x[r] = cx;
        y[r] = cy;
        z[r] = cz;
    }

    /** 存住户数据前：把行里的列、生命值、属性写回住户数据。 */
    public static void writeResident(CompoundTag tag) {
        if (!tag.hasUUID("UUID")) {
            return;
        }
        int r = rowOf(tag.getUUID("UUID"));
        if (r < 0) {
            return;
        }
        tag.put(SAVE_KEY, saveColumns(r));
        tag.putFloat("Health", health[r]);
        if (attrs[r] != null) {
            tag.put("attributes", attrs[r].save());
        }
    }

    // ---- 存档 ----

    public static final String SAVE_KEY = "LorderaData";

    public static CompoundTag saveColumns(int r) {
        CompoundTag out = unknown[r].copy();
        for (Column c : COLUMNS) {
            if (c.spec.isPersistent()) {
                Tag t = c.save(r);
                if (t != null) {
                    out.put(c.id, t);
                }
            }
        }
        return out;
    }

    private static void loadColumns(int r, CompoundTag tag) {
        CompoundTag rest = new CompoundTag();
        for (String key : tag.getAllKeys()) {
            Column c = BY_ID.get(key);
            if (c != null) {
                c.load(r, tag.get(key));
            } else {
                rest.put(key, tag.get(key).copy());   // 附属没装：原样留着
            }
        }
        unknown[r] = rest;
    }

    // ---- 同步 ----

    /** 列变了（Column 调）。 */
    public static void changed(Column c, int row) {
        if (c.spec.isSynced() && row < dirty.length && dirty[row] != null) {
            dirty[row].set(c.index);
            DIRTY_ROWS.set(row);
        }
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        // 坐标、生命值从实体抄过来
        for (int r = 0; r < size; r++) {
            GdynNpc e = entity[r];
            if (e != null && alive[r]) {
                x[r] = e.getX();
                y[r] = e.getY();
                z[r] = e.getZ();
                dim[r] = e.level().dimension();
                health[r] = e.getHealth();
            }
        }
        // 变了的同步列：每行一个包，只发给追踪它的玩家
        for (int r = DIRTY_ROWS.nextSetBit(0); r >= 0; r = DIRTY_ROWS.nextSetBit(r + 1)) {
            GdynNpc e = entity[r];
            BitSet bits = dirty[r];
            if (e != null && bits != null && !bits.isEmpty()) {
                int n = bits.cardinality();
                int[] idx = new int[n];
                float[] vals = new float[n];
                int i = 0;
                for (int c = bits.nextSetBit(0); c >= 0; c = bits.nextSetBit(c + 1)) {
                    if (c < COLUMNS.size() && COLUMNS.get(c).spec.isSynced()) {
                        idx[i] = c;
                        vals[i++] = COLUMNS.get(c).syncValue(r);
                    }
                }
                if (i > 0) {
                    PacketDistributor.sendToPlayersTrackingEntity(e,
                            new NpcDataSync.ValuesPayload(e.getId(), Arrays.copyOf(idx, i), Arrays.copyOf(vals, i)));
                }
            }
            if (bits != null) {
                bits.clear();
            }
        }
        DIRTY_ROWS.clear();
    }

    /** 新追踪一个 NPC 的玩家要整行。 */
    public static void sendAll(ServerPlayer player, GdynNpc npc) {
        int r = rowOf(npc.getUUID());
        if (r < 0) {
            return;
        }
        List<Integer> idx = new ArrayList<>();
        List<Float> vals = new ArrayList<>();
        for (Column c : COLUMNS) {
            if (c.spec.isSynced()) {
                idx.add(c.index);
                vals.add(c.syncValue(r));
            }
        }
        if (!idx.isEmpty()) {
            float[] v = new float[vals.size()];
            for (int i = 0; i < v.length; i++) {
                v[i] = vals.get(i);
            }
            PacketDistributor.sendToPlayer(player, new NpcDataSync.ValuesPayload(npc.getId(), idx.stream().mapToInt(Integer::intValue).toArray(), v));
        }
    }

    @SubscribeEvent
    static void onServerStopped(ServerStoppedEvent event) {
        ROW_OF.clear();
        FREE.clear();
        for (int r = 0; r < size; r++) {
            alive[r] = false;
            entity[r] = null;
            attrs[r] = null;
        }
        size = 0;
        DIRTY_ROWS.clear();
    }

}
