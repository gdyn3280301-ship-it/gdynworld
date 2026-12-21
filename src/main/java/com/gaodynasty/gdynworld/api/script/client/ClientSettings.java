package com.gaodynasty.gdynworld.api.script.client;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

/**
 * 客户端设置页注册入口：附属模组或客户端脚本只需声明设置项数据，由本体设置界面统一按 {@code UiTheme} 渲染，
 * 在左侧边栏自动出现对应标签页，保证所有附属的设置界面风格完全一致。
 *
 * <pre>{@code
 * ClientSettings.register("lordera_creation", Component.translatable("settings.lordera_creation.title"), 20, page -> {
 *     page.section(Component.translatable("settings.lordera_creation.general"));
 *     page.toggle("enabled", label, hint, () -> cfg.enabled, v -> cfg.enabled = v);
 *     page.action("open_workbench", label, hint, Component.translatable("gui.open"), parent -> openWorkbench());
 * });
 * }</pre>
 */
public final class ClientSettings {
    private static final Map<String, PageDef> PAGES = new LinkedHashMap<>();

    private ClientSettings() {}

    /** 已注册的一个侧边栏设置页。 */
    public record PageDef(String id, Component title, int order, Consumer<Page> builder) {}

    /** 统一声明式控件条目（由本体设置界面统一渲染）。 */
    public sealed interface Entry permits Section, Toggle, Cycle, NumberOpt, TextOpt, Action, WithHelp {}

    public record WithHelp(Entry entry, Component help) implements Entry {}

    public record Section(Component title) implements Entry {}

    public record Toggle(String id, Component label, @Nullable Component hint,
                         BooleanSupplier get, Consumer<Boolean> set) implements Entry {}

    public record Cycle(String id, Component label, @Nullable Component hint,
                        Supplier<Component> value, Runnable next) implements Entry {}

    public record NumberOpt(String id, Component label, @Nullable Component hint,
                            double min, double max, double step,
                            DoubleSupplier get, DoubleConsumer set) implements Entry {}

    public record TextOpt(String id, Component label, @Nullable Component hint,
                          Supplier<String> get, Consumer<String> set, int maxLength) implements Entry {}

    public record Action(String id, Component label, @Nullable Component hint,
                         Component buttonText, Consumer<Screen> onClick) implements Entry {}

    /** 供附属填充设置项的构建器。 */
    public static final class Page {
        private final List<Entry> entries = new ArrayList<>();

        public Page section(Component title) {
            entries.add(new Section(title));
            return this;
        }

        public Page toggle(String id, Component label, @Nullable Component hint,
                           BooleanSupplier get, Consumer<Boolean> set) {
            entries.add(new Toggle(id, label, hint, get, set));
            return this;
        }

        public Page cycle(String id, Component label, @Nullable Component hint,
                          Supplier<Component> value, Runnable next) {
            entries.add(new Cycle(id, label, hint, value, next));
            return this;
        }

        public Page number(String id, Component label, @Nullable Component hint,
                           double min, double max, double step,
                           DoubleSupplier get, DoubleConsumer set) {
            entries.add(new NumberOpt(id, label, hint, min, max, Math.max(1e-6, step), get, set));
            return this;
        }

        public Page text(String id, Component label, @Nullable Component hint,
                         Supplier<String> get, Consumer<String> set, int maxLength) {
            entries.add(new TextOpt(id, label, hint, get, set, Math.max(1, maxLength)));
            return this;
        }

        public Page action(String id, Component label, @Nullable Component hint,
                           Component buttonText, Runnable onClick) {
            entries.add(new Action(id, label, hint, buttonText, parent -> onClick.run()));
            return this;
        }

        public Page action(String id, Component label, @Nullable Component hint,
                           Component buttonText, Consumer<Screen> onClick) {
            entries.add(new Action(id, label, hint, buttonText, onClick));
            return this;
        }

        /** 为刚添加的设置项在右侧显示「?」帮助按钮（悬停弹出多行说明；按需显式调用，不是所有项都显示）。 */
        public Page withHelp(@Nullable Component help) {
            if (help != null && !entries.isEmpty()) {
                int last = entries.size() - 1;
                Entry e = entries.get(last);
                if (!(e instanceof Section)) {
                    entries.set(last, new WithHelp(e instanceof WithHelp w ? w.entry() : e, help));
                }
            }
            return this;
        }

        public List<Entry> build() {
            return List.copyOf(entries);
        }
    }

    /** 注册或更新一个侧边栏设置页（{@code order} 越小越靠上，本体核心为 0，客户端脚本为 5）。 */
    public static synchronized void register(String id, Component title, int order, Consumer<Page> builder) {
        PAGES.put(id, new PageDef(id, title, order, builder));
    }

    /** 注销指定设置页（例如客户端脚本卸载时调用）。 */
    public static synchronized void unregister(String id) {
        PAGES.remove(id);
    }

    /** 按顺序返回所有已注册的扩展设置页。 */
    public static synchronized List<PageDef> pages() {
        List<PageDef> list = new ArrayList<>(PAGES.values());
        list.sort(Comparator.comparingInt(PageDef::order).thenComparing(PageDef::id));
        return List.copyOf(list);
    }

    /** 在设置界面底部唤起一条短时提示文字（如「✓ 已复制」），附属和客户端脚本的按钮回调可直接调用。 */
    public static void toast(Component message) {
        toast(message, false);
    }

    /** 在设置界面底部唤起一条短时提示文字；{@code error} 为 true 时以红色警示显示。 */
    public static void toast(Component message, boolean error) {
        com.gaodynasty.gdynworld.internal.client.GdynSettingsScreen.showToast(message, error);
    }
}
