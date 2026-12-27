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
        HANDLERS.computeIfAbsent(channel, k -> new ArrayList<>()).add(OWNERS.tag(handler));
    }

    /** 交给这个频道的处理（服务端来的和客户端自己发的走同一条路）。 */
    public static void emit(ScriptEvents.Data data) {
        List<Consumer<ScriptEvents.Data>> list = HANDLERS.get(data.channel());
        if (list == null || Minecraft.getInstance().level == null) {
            return;
        }
        for (var it = list.iterator(); it.hasNext(); ) {
            var handler = it.next();
            try (var span = com.gaodynasty.gdynworld.internal.script.CallbackProfiler.enter(
                    handler.getClass(), "client_event", data.channel())) {
                handler.accept(data);
            } catch (Throwable t) {
                LogUtils.getLogger().error("Client event handler for {} failed; removed", data.channel(), t);
                it.remove();
            }
        }
    }

    /** 发给服务端（服务端脚本用 {@code ScriptEvents.client(频道).on(...)} 接）。 */
    public static void toServer(ScriptEvents.Data data) {
        if (Minecraft.getInstance().getConnection() == null) return;
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new ScriptEvents.ToServer(data.channel(), data.tag()));
    }

    /** 引擎用：重新加载客户端脚本前清空。 */
    public static void clear() {
        HANDLERS.clear();
        OWNERS.clear();
        ScriptEvents.clientSink = ClientEvents::emit;
    }

    /** 引擎用：热重载只换了几个脚本时，撤掉被换掉的脚本登记的。 */
    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        OWNERS.purge(stale, h -> HANDLERS.values().forEach(list -> list.removeIf(x -> x == h)));
        HANDLERS.values().removeIf(List::isEmpty);
    }

    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<Consumer<ScriptEvents.Data>> OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byIdentity();
}
