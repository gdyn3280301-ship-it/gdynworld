package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 客户端脚本接服务端发来的事件（{@link ScriptEvents}）。同一频道可以有几个处理，按登记顺序调；出错的那个关掉。
 * <pre>{@code
 * ClientEvents.on(Hud.POPUP, e -> { Entity who = e.entity("entity", level()); Component t = e.text("text"); ... });
 * ClientEvents.emit(ScriptEvents.Data.local("mymod:local", registries));   // 客户端自己发给客户端脚本
 * }</pre>
 */
public final class ClientEvents {
    private static final Map<String, List<Consumer<ScriptEvents.Data>>> HANDLERS = new HashMap<>();

    static {
        ScriptEvents.clientSink = ClientEvents::emit;
    }

    private ClientEvents() {}

    public static void on(String channel, Consumer<ScriptEvents.Data> handler) {
        HANDLERS.computeIfAbsent(channel, k -> new ArrayList<>()).add(handler);
    }

    /** 交给这个频道的处理（服务端来的和客户端自己发的走同一条路）。 */
    public static void emit(ScriptEvents.Data data) {
        List<Consumer<ScriptEvents.Data>> list = HANDLERS.get(data.channel());
        if (list == null || Minecraft.getInstance().level == null) {
            return;
        }
        for (var it = list.iterator(); it.hasNext(); ) {
            try {
                it.next().accept(data);
            } catch (Throwable t) {
                LogUtils.getLogger().error("Client event handler for {} failed; removed", data.channel(), t);
                it.remove();
            }
        }
    }

    /** 引擎用：重新加载客户端脚本前清空。 */
    public static void clear() {
        HANDLERS.clear();
        ScriptEvents.clientSink = ClientEvents::emit;
    }
}
