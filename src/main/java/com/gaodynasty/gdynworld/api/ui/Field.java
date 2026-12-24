package com.gaodynasty.gdynworld.api.ui;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 属性面板字段描述（纯 Java）：
 * <ul>
 *   <li>支持数字（滑块+数字框）、布尔（开关）、文本（输入框）、选项（下拉）；</li>
 *   <li>支持范围、步进、说明文字、条件显示 {@link #when(BooleanSupplier)}、校验报错 {@link #validate(Function)}；</li>
 *   <li>支持多选对象编辑（各对象值不同时 {@link #isMixed()} 为 true，显示「多个值」）；</li>
 *   <li>所有修改通过 {@link EditHistory} 进撤销栈，连续拖动自动合并为一次。</li>
 * </ul>
 */
public final class Field<T> {
    public enum Kind { NUMBER, BOOL, TEXT, CHOICE }

    private final String key;
    private final String label;
    private final Kind kind;
    private final Supplier<T> getter;
    private final Consumer<T> setter;
    private final BooleanSupplier mixedCheck;

    private String hint = "";
    private double min = 0.0;
    private double max = 100.0;
    private double step = 1.0;
    private List<T> choices = List.of();
    private Function<T, String> choiceLabel = String::valueOf;
    private BooleanSupplier visibleWhen = () -> true;
    private Function<T, String> validator = v -> null;
    private String lastError = "";

    private Field(String key, String label, Kind kind, Supplier<T> getter, Consumer<T> setter, BooleanSupplier mixedCheck) {
        this.key = key == null ? label : key;
        this.label = Objects.requireNonNull(label, "label");
        this.kind = kind;
        this.getter = Objects.requireNonNull(getter, "getter");
        this.setter = Objects.requireNonNull(setter, "setter");
        this.mixedCheck = mixedCheck == null ? () -> false : mixedCheck;
    }

    public static Field<Double> number(String label, Supplier<Double> get, Consumer<Double> set) {
        return new Field<>(label, label, Kind.NUMBER, get, set, null);
    }

    public static Field<Boolean> bool(String label, Supplier<Boolean> get, Consumer<Boolean> set) {
        return new Field<>(label, label, Kind.BOOL, get, set, null);
    }

    public static Field<String> text(String label, Supplier<String> get, Consumer<String> set) {
        return new Field<>(label, label, Kind.TEXT, get, set, null);
    }

    public static <E> Field<E> choice(String label, Supplier<E> get, Consumer<E> set, List<E> options) {
        Field<E> f = new Field<>(label, label, Kind.CHOICE, get, set, null);
        f.choices = List.copyOf(options);
        return f;
    }

    /** 多选对象共同编辑字段：读第一个对象的值，若存在不同值则标记为混合状态，写入同时应用到全部对象。 */
    public static <O, V> Field<V> multi(String label, Kind kind, List<O> targets,
                                        Function<O, V> read, java.util.function.BiConsumer<O, V> write) {
        Supplier<V> getter = () -> targets.isEmpty() ? null : read.apply(targets.get(0));
        Consumer<V> setter = v -> { for (O t : targets) write.accept(t, v); };
        BooleanSupplier mixed = () -> {
            if (targets.size() <= 1) return false;
            V first = read.apply(targets.get(0));
            for (int i = 1; i < targets.size(); i++) {
                if (!Objects.equals(first, read.apply(targets.get(i)))) return true;
            }
            return false;
        };
        return new Field<>(label, label, kind, getter, setter, mixed);
    }

    public Field<T> range(double min, double max) { this.min = min; this.max = max; return this; }
    public Field<T> step(double step) { this.step = step; return this; }
    public Field<T> hint(String hint) { this.hint = hint == null ? "" : hint; return this; }
    public Field<T> choices(List<T> options, Function<T, String> labelFn) {
        this.choices = List.copyOf(options);
        if (labelFn != null) this.choiceLabel = labelFn;
        return this;
    }
    public Field<T> when(BooleanSupplier cond) { this.visibleWhen = cond == null ? () -> true : cond; return this; }
    public Field<T> validate(Function<T, String> fn) { this.validator = fn == null ? v -> null : fn; return this; }

    public String key() { return key; }
    public String label() { return label; }
    public Kind kind() { return kind; }
    public String hint() { return hint; }
    public double min() { return min; }
    public double max() { return max; }
    public double step() { return step; }
    public List<T> choices() { return choices; }
    public Function<T, String> choiceLabel() { return choiceLabel; }
    public boolean isVisible() { return visibleWhen.getAsBoolean(); }
    public boolean isMixed() { return mixedCheck.getAsBoolean(); }
    public String lastError() { return lastError; }
    public T read() { return getter.get(); }

    /**
     * 尝试写入新值：先校验，不通过则记录红字错误并拒绝；通过后记录进撤销栈（如有）并写入。
     * @return true 表示写入成功，false 表示被校验拒绝。
     */
    public boolean write(T next, EditHistory history) {
        String err = validator.apply(next);
        if (err != null && !err.isEmpty()) {
            this.lastError = err;
            return false;
        }
        this.lastError = "";
        T prev = getter.get();
        if (Objects.equals(prev, next) && !isMixed()) {
            return true;
        }
        if (history != null) {
            history.execute(new EditHistory.ValueEdit<>(label, "field:" + key, prev, next, setter));
        } else {
            setter.accept(next);
        }
        return true;
    }
}
