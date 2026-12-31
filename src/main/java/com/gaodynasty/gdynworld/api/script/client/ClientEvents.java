package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;

import com.gaodynasty.gdynworld.api.script.Subscription;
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
    private static final Map<String, List<Registration>> HANDLERS = new HashMap<>();

    static {
        ScriptEvents.clientSink = ClientEvents::emit;
    }

    private ClientEvents() {}

    /** Client thread. New listeners start on the next emission. Closed listeners are skipped immediately. */
    public static final class Registration implements Subscription {
        private final String channel;
        private Consumer<ScriptEvents.Data> handler;

        private Registration(String channel,Consumer<ScriptEvents.Data> handler) {
            this.channel=channel;
            this.handler=java.util.Objects.requireNonNull(handler);
        }
        public boolean active() { return handler!=null; }
        @Override public void close() {
            if (!active()) return;
            handler=null;
            OWNERS.forget(this);
            var list=HANDLERS.get(channel);
            if (list!=null && list.remove(this) && list.isEmpty()) HANDLERS.remove(channel);
        }
    }

    public static Registration on(String channel, Consumer<ScriptEvents.Data> handler) {
        Registration registration=OWNERS.tag(new Registration(channel,handler));
        HANDLERS.computeIfAbsent(channel, k -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(registration);
        return registration;
    }

    public static void emit(ScriptEvents.Data data) {
        if (com.gaodynasty.gdynworld.api.script.DeltaSync.CHANNEL.equals(data.channel())) {
            ClientDelta.receive(data);
            return;
        }
        List<Registration> list = HANDLERS.get(data.channel());
        if (list == null || Minecraft.getInstance().level == null) {
            return;
        }
        for (Registration entry : list) {
            var handler = entry.handler;
            if (handler == null) continue;
            try (var span = com.gaodynasty.gdynworld.internal.script.CallbackProfiler.enter(
                    handler.getClass(), "client_event", data.channel())) {
                handler.accept(data);
            } catch (Throwable t) {
                LogUtils.getLogger().error("Client event handler for {} failed; removed", data.channel(), t);
                entry.close();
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
        HANDLERS.values().forEach(list -> list.forEach(entry -> entry.handler=null));
        HANDLERS.clear();
        OWNERS.clear();
        ScriptEvents.clientSink = ClientEvents::emit;
    }

    /** 引擎用：热重载只换了几个脚本时，撤掉被换掉的脚本登记的。 */
    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        OWNERS.purge(stale,Registration::close);
    }

    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<Registration> OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byIdentity();
}
