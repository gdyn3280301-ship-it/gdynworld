package com.gaodynasty.gdynworld.api.ui;

import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个声明式界面。客户端脚本继承此类，在 {@link #build(Build)} 中用 {@link Build} 搭出界面。
 * <p>热重载时同名视图实例会被原地替换，已有的 {@link UiState} 值、滚动位置和焦点会自动保留。
 */
public abstract class View {
    private final List<UiState<?>> states = new ArrayList<>();
    private Runnable closer;

    protected abstract void build(Build ui);

    /** 可选的界面内嵌样式文本（USS 语法，优先级高于主题、低于内联样式）。 */
    protected String stylesheet() {
        return null;
    }

    /** 可选：提供给命令面板（Ctrl+P）和快捷键的命令列表。 */
    protected List<UiCommand> commands() {
        return List.of();
    }

    /** 可选：提供给 Ctrl+Z / Ctrl+Y 的统一撤销栈。 */
    protected EditHistory history() {
        return null;
    }

    /** 界面后面的世界要不要原样看见。默认压暗一点。 */
    protected boolean seesWorld() { return false; }
    public final boolean internalSeesWorld() { return seesWorld(); }

    protected void onMount() {}

    protected void onTick() {}

    /** 有文件拖进来，鼠标下面的控件没用 {@code onFiles} 接走。 */
    protected void onFilesDrop(List<DroppedFile> files) {}

    protected void onUnmount() {}

    /** 按了鼠标侧键「后退」。返回 true 表示自己退了一级。 */
    protected boolean onBack() { return false; }

    protected final <T> UiState<T> state(T initial) {
        UiState<T> s = new UiState<>(initial);
        states.add(s);
        return s;
    }

    protected final Component tr(String key, Object... args) {
        return Component.translatable(key, args);
    }

    protected final void close() {
        if (closer != null) {
            closer.run();
        }
    }

    // ---- Internal hooks for UiRuntime ----

    public final void internalBuild(Build ui) {
        build(ui);
    }

    public final String internalStylesheet() {
        return stylesheet();
    }

    public final List<UiCommand> internalCommands() {
        return commands();
    }

    public final EditHistory internalHistory() {
        return history();
    }

    public final void internalMount(Runnable closer) {
        this.closer = closer;
        onMount();
    }

    public final void internalTick() {
        onTick();
    }

    public final void internalFilesDrop(List<DroppedFile> files) {
        onFilesDrop(files);
    }

    public final boolean internalBack() { return onBack(); }

    private Runnable gone;

    public final void internalClose() { close(); }

    /** 界面没了时调一次（会话跟着关）。 */
    public final void internalOnGone(Runnable run) { gone = run; }

    public final void internalUnmount() {
        try {
            onUnmount();
        } finally {
            closer = null;
            Runnable run = gone;
            gone = null;
            if (run != null) run.run();
        }
    }

    public final List<UiState<?>> internalStates() {
        return states;
    }

    /** 热重载时按声明顺序把旧视图的同类型状态值迁到新视图里。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public final void internalMigrateStatesFrom(View previous) {
        if (previous == null) return;
        int n = Math.min(this.states.size(), previous.states.size());
        for (int i = 0; i < n; i++) {
            Object oldVal = previous.states.get(i).peek();
            Object curVal = this.states.get(i).peek();
            if (oldVal != null && curVal != null && oldVal.getClass() == curVal.getClass()) {
                ((UiState) this.states.get(i)).set(oldVal);
            } else if (oldVal == null && curVal == null) {
                // both null
            }
        }
    }
}
