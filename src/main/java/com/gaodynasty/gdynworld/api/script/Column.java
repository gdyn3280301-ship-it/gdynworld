package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.data.NpcTable;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * NPC 数据表的一列（SoA：同一种数据所有 NPC 放在一个数组里）。用 {@link NpcData#floatColumn} 等注册，规则脚本里注册最合适。
 * 按 NPC（在场、住在建筑里都一样）或按行号读写；{@link #forEachRow} 按列批量处理，很快。
 * <p>
 * 同一个 ID 重复注册（比如脚本重载）返回原来那一列，数据不丢；类型不一样会报错。
 */
public abstract sealed class Column permits Column.Floats, Column.Ints, Column.Bools, Column.Strings, Column.Refs {
    public final String id;
    public final ColumnSpec spec;
    /** 列的下标（引擎用，客户端同步时也用它）。 */
    public int index = -1;

    Column(String id, ColumnSpec spec) {
        this.id = id;
        this.spec = spec;
    }

    /** 引擎用：容量变了。 */
    public abstract void grow(int capacity);

    /** 引擎用：这一行重新用了，回到默认值。 */
    public abstract void reset(int row);

    /** 引擎用：存档 / 同步。 */
    @Nullable
    public abstract Tag save(int row);

    public abstract void load(int row, Tag tag);

    /** 同步给客户端的数（布尔是 0 / 1；对象列不同步）。 */
    public abstract float syncValue(int row);

    protected final void changed(int row) {
        NpcTable.changed(this, row);
    }

    /** 小数列。 */
    public static final class Floats extends Column {
        private float[] data = new float[0];
        private final float def;

        public Floats(String id, ColumnSpec spec, float def) {
            super(id, spec);
            this.def = def;
        }

        public float get(int row) {
            return data[row];
        }

        public void set(int row, float v) {
            if (data[row] != v) {
                data[row] = v;
                changed(row);
            }
        }

        public float get(GdynNpc npc) {
            return data[NpcTable.row(npc)];
        }

        public void set(GdynNpc npc, float v) {
            set(NpcTable.row(npc), v);
        }

        public float get(UUID npc) {
            int r = NpcTable.rowOf(npc);
            return r >= 0 ? data[r] : def;
        }

        /** 每个活着的行（在场和住在建筑里的）都过一遍。 */
        public void forEachRow(RowFloat f) {
            NpcTable.forEachRow(r -> f.apply(r, data[r]));
        }

        @FunctionalInterface
        public interface RowFloat {
            void apply(int row, float value);
        }

        @Override public void grow(int capacity) { float[] n = java.util.Arrays.copyOf(data, capacity); java.util.Arrays.fill(n, data.length, capacity, def); data = n; }
        @Override public void reset(int row) { data[row] = def; }
        @Override public Tag save(int row) { return net.minecraft.nbt.FloatTag.valueOf(data[row]); }
        @Override public void load(int row, Tag tag) { if (tag instanceof net.minecraft.nbt.NumericTag n) data[row] = n.getAsFloat(); }
        @Override public float syncValue(int row) { return data[row]; }
    }

    /** 整数列。 */
    public static final class Ints extends Column {
        private int[] data = new int[0];
        private final int def;

        public Ints(String id, ColumnSpec spec, int def) {
            super(id, spec);
            this.def = def;
        }

        public int get(int row) { return data[row]; }
        public void set(int row, int v) { if (data[row] != v) { data[row] = v; changed(row); } }
        public int get(GdynNpc npc) { return data[NpcTable.row(npc)]; }
        public void set(GdynNpc npc, int v) { set(NpcTable.row(npc), v); }

        @Override public void grow(int capacity) { int[] n = java.util.Arrays.copyOf(data, capacity); java.util.Arrays.fill(n, data.length, capacity, def); data = n; }
        @Override public void reset(int row) { data[row] = def; }
        @Override public Tag save(int row) { return net.minecraft.nbt.IntTag.valueOf(data[row]); }
        @Override public void load(int row, Tag tag) { if (tag instanceof net.minecraft.nbt.NumericTag n) data[row] = n.getAsInt(); }
        @Override public float syncValue(int row) { return data[row]; }
    }

    /** 布尔列。 */
    public static final class Bools extends Column {
        private boolean[] data = new boolean[0];
        private final boolean def;

        public Bools(String id, ColumnSpec spec, boolean def) {
            super(id, spec);
            this.def = def;
        }

        public boolean get(int row) { return data[row]; }
        public void set(int row, boolean v) { if (data[row] != v) { data[row] = v; changed(row); } }
        public boolean get(GdynNpc npc) { return data[NpcTable.row(npc)]; }
        public void set(GdynNpc npc, boolean v) { set(NpcTable.row(npc), v); }

        @Override public void grow(int capacity) { boolean[] n = java.util.Arrays.copyOf(data, capacity); java.util.Arrays.fill(n, data.length, capacity, def); data = n; }
        @Override public void reset(int row) { data[row] = def; }
        @Override public Tag save(int row) { return net.minecraft.nbt.ByteTag.valueOf(data[row]); }
        @Override public void load(int row, Tag tag) { if (tag instanceof net.minecraft.nbt.NumericTag n) data[row] = n.getAsByte() != 0; }
        @Override public float syncValue(int row) { return data[row] ? 1 : 0; }
    }

    /** 字符串列（ID 这类：职业、派系里的身份）。存档，不同步数值（客户端要看走视图数据）。 */
    public static final class Strings extends Column {
        private String[] data = new String[0];
        private final String def;

        public Strings(String id, ColumnSpec spec, String def) {
            super(id, spec);
            this.def = def;
        }

        public String get(int row) { return data[row]; }
        public void set(int row, String v) { if (!data[row].equals(v)) { data[row] = v; changed(row); } }
        public String get(GdynNpc npc) { return data[NpcTable.row(npc)]; }
        public void set(GdynNpc npc, String v) { set(NpcTable.row(npc), v); }

        @Override public void grow(int capacity) { String[] n = java.util.Arrays.copyOf(data, capacity); java.util.Arrays.fill(n, data.length, capacity, def); data = n; }
        @Override public void reset(int row) { data[row] = def; }
        @Override public Tag save(int row) { return net.minecraft.nbt.StringTag.valueOf(data[row]); }
        @Override public void load(int row, Tag tag) { if (tag instanceof net.minecraft.nbt.StringTag s) data[row] = s.getAsString(); }
        @Override public float syncValue(int row) { return 0; }
    }

    /** 对象列（不存档、不同步；比如缓存、运行时状态）。 */
    public static final class Refs extends Column {
        private Object[] data = new Object[0];

        public Refs(String id, ColumnSpec spec) {
            super(id, spec);
        }

        @SuppressWarnings("unchecked")
        public <T> T get(int row) { return (T) data[row]; }
        public void set(int row, Object v) { data[row] = v; }
        public <T> T get(GdynNpc npc) { return get(NpcTable.row(npc)); }
        public void set(GdynNpc npc, Object v) { set(NpcTable.row(npc), v); }

        @Override public void grow(int capacity) { data = java.util.Arrays.copyOf(data, capacity); }
        @Override public void reset(int row) { data[row] = null; }
        @Override public Tag save(int row) { return null; }
        @Override public void load(int row, Tag tag) {}
        @Override public float syncValue(int row) { return 0; }
    }
}
