package com.gaodynasty.gdynworld.api.script;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

/**
 * 脚本的可调参数（像游戏引擎的属性面板），写成脚本类里的<b>静态常量句柄</b>。选中这个 NPC / 建筑时单位面板左边出现调它的控件，
 * 改了马上生效，并且存档（存在挂载实例里，多开的各是各的）。
 * <pre>{@code
 * static final Param.Int STOCK = Param.integer("stock_target", 32).range(0, 64).step(4);   // 滑动条
 * static final Param.Bool AUTO_SELL = Param.bool("auto_sell", false);                     // 开关
 * static final Param.Choice<Mode> MODE = Param.choice("mode", Mode.SAFE);                  // 选项（点一下换下一个）
 * static final Param.Dbl MARGIN = Param.decimal("margin", 0.2).range(0, 1).step(0.05)
 *         .when((Smith s, BuildingInstance b) -> AUTO_SELL.get(s) ? Usable.ready() : Usable.hidden());
 *
 * int target = STOCK.get(this);                     // 读：一次数组读
 * Smith.STOCK.forEach((smith, v) -> Smith.STOCK.set(smith, v * 2));   // 别的脚本批量改整列
 * }</pre>
 * <b>存储是 SoA</b>：一个句柄就是这一列，按挂载实例的槽位存（同一个脚本类的参数共用一张槽位表，空槽复用）。
 * 显示名是语言键 {@code param.<脚本名>.<id>}（或者 {@link #label}）。
 */
public abstract class Param<T> {
    final String id;
    private String label = "";
    double min = 0, max = 100, step = 1;
    private int order;
    @Nullable
    private BiFunction<Object, Object, Usable> when;
    /** 这个脚本类的槽位表（引擎解析脚本类时接上）。 */
    @Nullable
    Slots slots;
    boolean definitionOwned;

    public final boolean definitionOwned() { return definitionOwned; }

    Param(String id) {
        this.id = id;
    }

    // ---- 声明 ----

    public static Int integer(String id, int def) {
        return new Int(id, def);
    }

    public static Dbl decimal(String id, double def) {
        return new Dbl(id, def);
    }

    public static Bool bool(String id, boolean def) {
        return new Bool(id, def);
    }

    public static <E extends Enum<E>> Choice<E> choice(String id, E def) {
        return new Choice<>(id, def);
    }

    /** 范围（数值参数，限制在这里面）。 */
    public Param<T> range(double min, double max) {
        this.min = min;
        this.max = Math.max(min, max);
        return this;
    }

    /** 步长（滑动条每格多少；整数参数至少 1）。 */
    public Param<T> step(double step) {
        this.step = Math.max(1.0E-6, step);
        return this;
    }

    /** 显示名的语言键（不写用 {@code param.<脚本名>.<id>}）。 */
    public Param<T> label(String key) {
        this.label = key;
        return this;
    }

    /** 面板里的顺序（小的在上）。 */
    public Param<T> order(int order) {
        this.order = order;
        return this;
    }

    /**
     * 条件：{@code disabled} 变灰不能改，{@code hidden} 不显示。参数是这份脚本对象和所属者（GdynNpc / BuildingInstance；客户端脚本是 null）。
     */
    @SuppressWarnings("unchecked")
    public <S, O> Param<T> when(BiFunction<S, O, Usable> fn) {
        this.when = (BiFunction<Object, Object, Usable>) (Object) fn;
        return this;
    }

    // ---- 读写 ----

    /** 这份脚本的值。 */
    public abstract T get(Object script);

    /** 改这份脚本的值（数值按范围和步长修正），会存档。 */
    public abstract void set(Object script, T value);

    /** 整列：每份挂着的脚本和它的值。 */
    @SuppressWarnings("unchecked")
    public <S> void forEach(BiConsumer<S, T> action) {
        if (slots == null) {
            return;
        }
        for (int i = 0; i < slots.owners.length; i++) {
            Object s = slots.owners[i];
            if (s != null) {
                action.accept((S) s, valueAt(i));
            }
        }
    }

    /** 整列都改成这个值。 */
    public void setAll(T value) {
        if (slots == null) {
            return;
        }
        for (int i = 0; i < slots.owners.length; i++) {
            if (slots.owners[i] != null) {
                set(slots.owners[i], value);
            }
        }
    }

    // ---- 引擎用 ----

    /** 引擎用：这个脚本类的槽位表。 */
    @Nullable
    public final Slots slotTable() {
        return slots;
    }

    public final String id() {
        return id;
    }

    public final String label() {
        return label;
    }

    public final double min() {
        return min;
    }

    public final double max() {
        return max;
    }

    public final double stepSize() {
        return step;
    }

    public final int sortOrder() {
        return order;
    }

    /** 0 数值，1 开关，2 选项。 */
    public abstract int kind();

    /** 引擎用：条件（没写就是能用）。 */
    public final Usable usable(Object script, @Nullable Object owner) {
        return when == null ? Usable.READY : when.apply(script, owner);
    }

    /** 引擎用：数值形式（面板、存档）。 */
    public final double number(Object script) {
        return numberAt(slot(script));
    }

    /** 引擎用：按数值改（面板拖动、读档），按范围和步长修正。 */
    public final void setNumber(Object script, double value) {
        int i = slot(script);
        writeNumber(i, value);
        slots.changed(i, this);
    }

    /** 引擎用：选项参数显示的文字（枚举名），别的是空。 */
    public String text(Object script) {
        return "";
    }

    abstract T valueAt(int slot);

    abstract double numberAt(int slot);

    abstract void writeNumber(int slot, double value);

    /** 槽位表扩容时，这一列跟着扩，新槽填默认值。 */
    abstract void grow(int size);

    /** 槽位刚分给一份脚本：填默认值。 */
    abstract void reset(int slot);

    final int slot(Object script) {
        if (!(script instanceof ParamHolder b) || b.paramSlot < 0 || slots == null) {
            throw new IllegalStateException("Param " + id + " is read from a script that is not attached");
        }
        return b.paramSlot;
    }

    double clamp(double v) {
        v = Math.max(min, Math.min(max, v));
        v = min + Math.round((v - min) / step) * step;   // 按步长取整
        return Math.min(max, v);
    }

    // ---- 四种参数 ----

    public static final class Int extends Param<Integer> {
        private final int def;
        private int[] values = new int[0];

        Int(String id, int def) {
            super(id);
            this.def = def;
        }

        @Override
        public Int range(double min, double max) {
            super.range(min, max);
            return this;
        }

        @Override
        public Int step(double step) {
            super.step(Math.max(1, Math.round(step)));
            return this;
        }

        /** 不装箱的读法。 */
        public int getInt(Object script) {
            return values[slot(script)];
        }

        @Override
        public Integer get(Object script) {
            return values[slot(script)];
        }

        @Override
        public void set(Object script, Integer value) {
            setNumber(script, value);
        }

        @Override
        public int kind() {
            return 0;
        }

        @Override
        Integer valueAt(int slot) {
            return values[slot];
        }

        @Override
        double numberAt(int slot) {
            return values[slot];
        }

        @Override
        void writeNumber(int slot, double value) {
            values[slot] = (int) Math.round(clamp(value));
        }

        @Override
        void grow(int size) {
            int old = values.length;
            values = Arrays.copyOf(values, size);
            Arrays.fill(values, old, size, def);
        }

        @Override
        void reset(int slot) {
            values[slot] = def;
        }
    }

    public static final class Dbl extends Param<Double> {
        private final double def;
        private double[] values = new double[0];

        Dbl(String id, double def) {
            super(id);
            this.def = def;
        }

        @Override
        public Dbl range(double min, double max) {
            super.range(min, max);
            return this;
        }

        @Override
        public Dbl step(double step) {
            super.step(step);
            return this;
        }

        /** 不装箱的读法。 */
        public double getDouble(Object script) {
            return values[slot(script)];
        }

        @Override
        public Double get(Object script) {
            return values[slot(script)];
        }

        @Override
        public void set(Object script, Double value) {
            setNumber(script, value);
        }

        @Override
        public int kind() {
            return 0;
        }

        @Override
        Double valueAt(int slot) {
            return values[slot];
        }

        @Override
        double numberAt(int slot) {
            return values[slot];
        }

        @Override
        void writeNumber(int slot, double value) {
            values[slot] = clamp(value);
        }

        @Override
        void grow(int size) {
            int old = values.length;
            values = Arrays.copyOf(values, size);
            Arrays.fill(values, old, size, def);
        }

        @Override
        void reset(int slot) {
            values[slot] = def;
        }
    }

    public static final class Bool extends Param<Boolean> {
        private final boolean def;
        private boolean[] values = new boolean[0];

        Bool(String id, boolean def) {
            super(id);
            this.def = def;
            range(0, 1);
        }

        /** 不装箱的读法。 */
        public boolean is(Object script) {
            return values[slot(script)];
        }

        @Override
        public Boolean get(Object script) {
            return values[slot(script)];
        }

        @Override
        public void set(Object script, Boolean value) {
            setNumber(script, value ? 1 : 0);
        }

        @Override
        public int kind() {
            return 1;
        }

        @Override
        Boolean valueAt(int slot) {
            return values[slot];
        }

        @Override
        double numberAt(int slot) {
            return values[slot] ? 1 : 0;
        }

        @Override
        void writeNumber(int slot, double value) {
            values[slot] = value != 0;
        }

        @Override
        void grow(int size) {
            int old = values.length;
            values = Arrays.copyOf(values, size);
            Arrays.fill(values, old, size, def);
        }

        @Override
        void reset(int slot) {
            values[slot] = def;
        }
    }

    public static final class Choice<E extends Enum<E>> extends Param<E> {
        private final E def;
        private final E[] all;
        private int[] values = new int[0];

        Choice(String id, E def) {
            super(id);
            this.def = def;
            this.all = def.getDeclaringClass().getEnumConstants();
            range(0, all.length - 1);
        }

        @Override
        public E get(Object script) {
            return all[values[slot(script)]];
        }

        @Override
        public void set(Object script, E value) {
            setNumber(script, value.ordinal());
        }

        @Override
        public int kind() {
            return 2;
        }

        @Override
        public String text(Object script) {
            return get(script).name();
        }

        @Override
        E valueAt(int slot) {
            return all[values[slot]];
        }

        @Override
        double numberAt(int slot) {
            return values[slot];
        }

        @Override
        void writeNumber(int slot, double value) {
            values[slot] = Math.floorMod((int) Math.round(value), all.length);   // 点一下换下一个，超了回到第一个
        }

        @Override
        void grow(int size) {
            int old = values.length;
            values = Arrays.copyOf(values, size);
            Arrays.fill(values, old, size, def.ordinal());
        }

        @Override
        void reset(int slot) {
            values[slot] = def.ordinal();
        }
    }

    // ---- 槽位表：一个脚本类一张，这个类的所有参数共用 ----

    /** 引擎用：一个脚本类的槽位表。 */
    public static final class Slots {
        private final Param<?>[] params;
        Object[] owners = new Object[0];
        /** 每个槽位的存档（挂载实例的 params），值变了写回去；客户端脚本是 null。 */
        @Nullable
        private CompoundTag[] saves = new CompoundTag[0];
        @Nullable
        private Runnable[] dirty = new Runnable[0];
        private int[] free = new int[0];
        private int freeCount;

        public Slots(Param<?>[] params) {
            this.params = params;
            for (Param<?> p : params) {
                p.slots = this;
            }
        }

        public Param<?>[] params() {
            return params;
        }

        /** 给一份脚本分一个槽（填默认值，再用存档里的值覆盖）。{@code onChange}：值变了以后（比如标记存档要写）。 */
        public void attach(ParamHolder script, @Nullable CompoundTag save, @Nullable Runnable onChange) {
            release(script);   // 同一份脚本再挂一次（客户端重新 init）：先放掉旧槽
            int slot;
            if (freeCount > 0) {
                slot = free[--freeCount];
            } else {
                slot = owners.length;
                int size = Math.max(4, owners.length * 2);
                owners = Arrays.copyOf(owners, size);
                saves = Arrays.copyOf(saves, size);
                dirty = Arrays.copyOf(dirty, size);
                for (Param<?> p : params) {
                    p.grow(size);
                }
                free = Arrays.copyOf(free, size);
                for (int i = size - 1; i > slot; i--) {
                    free[freeCount++] = i;
                }
            }
            owners[slot] = script;
            saves[slot] = save;
            dirty[slot] = onChange;
            script.paramSlot = slot;
            for (Param<?> p : params) {
                p.reset(slot);
                if (save != null && save.contains(p.id)) {
                    p.writeNumber(slot, save.getDouble(p.id));
                }
            }
        }

        /** 这份脚本摘掉了：槽位空出来给别人用。 */
        public void release(ParamHolder script) {
            int slot = script.paramSlot;
            if (slot < 0 || slot >= owners.length || owners[slot] != script) {
                return;
            }
            owners[slot] = null;
            saves[slot] = null;
            dirty[slot] = null;
            script.paramSlot = -1;
            free[freeCount++] = slot;
        }

        void changed(int slot, Param<?> p) {
            if (saves[slot] != null) {
                saves[slot].putDouble(p.id, p.numberAt(slot));
            }
            if (dirty[slot] != null) {
                dirty[slot].run();
            }
        }
    }
}
