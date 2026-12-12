package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.control.ControlModeKeys;
import com.gaodynasty.gdynworld.internal.client.slot.ScriptKeys;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端脚本的按键：出现在「选项 → 按键 → 领主纪元 · 脚本」里，玩家可以改键。名字在脚本语言表 {@code key.命名空间.名字}。
 * <pre>{@code
 * static ClientKeys.Key DASH;
 * @Override public void init() {
 *     DASH = ClientKeys.define("mypack:dash", GLFW.GLFW_KEY_V).onPress(() -> ClientEvents.emit("mypack:dash", ...));
 * }
 * }</pre>
 * 同一个 ID 一直占同一个位（本机记住），所以玩家改过的键重载脚本、重启游戏都还在。
 */
public final class ClientKeys {
    public enum Where { GAME, CONTROL_MODE, ANYWHERE }

    private static final List<Key> KEYS = new ArrayList<>();

    private ClientKeys() {}

    /** 一个脚本按键。没空位时 {@link #mapping} 是 null，按了也没反应。 */
    public static final class Key {
        public final String id;
        @Nullable final KeyMapping mapping;
        @Nullable Runnable onPress;

        Key(String id, @Nullable KeyMapping mapping) {
            this.id = id;
            this.mapping = mapping;
        }

        public boolean isDown() {
            return mapping != null && mapping.isDown();
        }

        /** 按一下算一次（自己轮询时用；登记了 {@link #onPress} 就由引擎取走）。 */
        public boolean consumeClick() {
            return mapping != null && mapping.consumeClick();
        }

        public Key onPress(Runnable r) {
            onPress = r;
            return this;
        }
    }

    /** 默认键是 GLFW 键码（{@code GLFW.GLFW_KEY_V}；-1 = 默认不绑）；游戏里（没开界面）生效。 */
    public static Key define(String id, int defaultKey) {
        return define(id, defaultKey, Where.GAME);
    }

    public static Key define(String id, int defaultKey, Where where) {
        if (id.indexOf(':') < 0) {
            throw new IllegalArgumentException("Script key id needs a namespace: " + id);
        }
        var context = switch (where) {
            case GAME -> KeyConflictContext.IN_GAME;
            case CONTROL_MODE -> ControlModeKeys.CONTROL_MODE_CONTEXT;
            case ANYWHERE -> KeyConflictContext.UNIVERSAL;
        };
        Key k = new Key(id, ScriptKeys.claim(id, defaultKey, context));
        KEYS.removeIf(o -> o.id.equals(id));
        KEYS.add(k);
        return k;
    }

    /** 引擎用：每刻把登记了回调的按键的点击取走。 */
    public static void tick() {
        for (Key k : KEYS.toArray(Key[]::new)) {
            if (k.onPress != null && k.mapping != null) {
                while (k.mapping.consumeClick()) {
                    try {
                        k.onPress.run();
                    } catch (Throwable t) {
                        com.mojang.logging.LogUtils.getLogger().error("Script key {} failed", k.id, t);
                        k.onPress = null;
                        break;
                    }
                }
            }
        }
    }

    /** 引擎用：客户端脚本重载前清掉（空位和玩家改的键保留）。 */
    public static void clear() {
        KEYS.clear();
    }
}
