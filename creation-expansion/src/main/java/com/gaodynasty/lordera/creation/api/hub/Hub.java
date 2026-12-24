package com.gaodynasty.lordera.creation.api.hub;

import com.gaodynasty.gdynworld.api.script.client.ScriptTable;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.lordera.creation.client.HubView;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 总界面：左边一列入口，右边是选中的那一页。附属在客户端初始化时登记，客户端脚本在 {@code init} 里登记：
 * <pre>{@code
 * Hub.page("mypack:shop", "folder", Component.translatable("hub.mypack.shop"), 50, ShopPage::new);
 * }</pre>
 * 同一个 ID 再登记就换成新的。脚本重载、关掉或删掉时，它登记的页自动撤。
 */
public final class Hub {
    /** {@code page} 和 {@code open} 只有一个不是 null：一个是嵌在右边的页，一个是点了去别处。 */
    public record Entry(String id, String icon, Component title, int order, @Nullable Supplier<? extends View> page, @Nullable Runnable open) {}

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();
    private static int version;
    private static final ScriptTable<String> OWNERS = new ScriptTable<>(Hub::drop);

    private Hub() {}

    /**
     * 登记一页。{@code icon} 是界面库的图标名，{@code order} 小的在上。
     * 页就是普通的 {@link View}，占满右边那一块，所以 {@code build} 里别再套 {@code ui.window}；样式表和快捷命令不生效。
     */
    public static void page(String id, String icon, Component title, int order, Supplier<? extends View> page) {
        put(new Entry(id, icon, title, order, Objects.requireNonNull(page), null));
    }

    /** 登记一个入口，点了打开别的界面。 */
    public static void link(String id, String icon, Component title, int order, Runnable open) {
        put(new Entry(id, icon, title, order, null, Objects.requireNonNull(open)));
    }

    private static void put(Entry e) {
        ENTRIES.put(OWNERS.tag(Objects.requireNonNull(e.id())), e);
        version++;
    }

    public static void remove(String id) {
        OWNERS.forget(id);
        drop(id);
    }

    private static void drop(String id) { if (ENTRIES.remove(id) != null) version++; }

    public static List<Entry> entries() { return ENTRIES.values().stream().sorted(Comparator.comparingInt(Entry::order).thenComparing(Entry::id)).toList(); }

    public static @Nullable Entry get(String id) { return ENTRIES.get(id); }

    /** 登记过或撤过东西就会变。 */
    public static int version() { return version; }

    /** 打开总界面，停在上次那一页。 */
    public static void open() { HubView.show(null); }

    public static void open(String page) { HubView.show(page); }

    /** 这一页正在眼前。 */
    public static boolean showing(String page) { return HubView.showing(page); }
}
