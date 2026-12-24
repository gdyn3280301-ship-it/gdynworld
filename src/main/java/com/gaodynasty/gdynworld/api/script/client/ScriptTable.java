package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;

import java.util.function.Consumer;

/**
 * 附属自己的客户端登记表用：记住每一项是哪个脚本登记的，那个脚本重载、关掉或删掉时自动撤。放在静态字段里，一张表建一个。
 * <pre>{@code
 * private static final Map<String, Page> PAGES = new HashMap<>();
 * private static final ScriptTable<String> OWNERS = new ScriptTable<>(PAGES::remove);
 * public static void page(String id, Page p) { PAGES.put(OWNERS.tag(id), p); }
 * }</pre>
 */
public final class ScriptTable<K> {
    private final ScriptOwner.Tags<K> tags = ScriptOwner.Tags.byKey();

    /** {@code remove} 把这一项从你的表里拿掉。 */
    public ScriptTable(Consumer<? super K> remove) { ScriptOwner.onPurge(stale -> tags.purge(stale, remove)); }

    /** 登记一项时调，要在脚本调进来的那条调用里。不是脚本登记的不会被撤。原样返回 {@code key}。 */
    public K tag(K key) { return tags.tag(key); }

    /** 自己先撤掉了。 */
    public void forget(K key) { tags.forget(key); }
}
