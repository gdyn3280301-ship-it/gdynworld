package com.gaodynasty.gdynworld.internal.client.uikit;

import com.gaodynasty.gdynworld.api.ui.UiLink;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.internal.uikit.net.SessionPackets;
import com.gaodynasty.gdynworld.internal.uikit.net.SessionValues;
import com.mojang.logging.LogUtils;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/** 客户端手里的一个会话。动作先排队，每刻只发几个；能改的值只发最新的。不碰 Minecraft，能离线测。 */
public final class SessionLink implements UiLink {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int QUEUE = 64;

    private final int id;
    private final Consumer<CustomPacketPayload> out;
    private final Runnable refused;
    private final Map<String, UiState<Object>> values = new HashMap<>();
    private final List<Edit> edits = new ArrayList<>();
    private final ArrayDeque<SessionPackets.Action> queue = new ArrayDeque<>();
    private final Map<String, Integer> last = new HashMap<>();
    private final UiState<Integer> acked = new UiState<>(0);
    private int seq;
    private boolean open = true;
    Runnable closer = () -> {};

    private static final class Edit {
        final UiState<Object> server, mine = new UiState<>(null);
        final String action;
        Object told;
        int seq;

        Edit(UiState<Object> server, String action) {
            this.server = server;
            this.action = action;
            told = server.peek();
            mine.set(told);
        }
    }

    public SessionLink(SessionPackets.Open p, Consumer<CustomPacketPayload> out, Runnable refused) {
        id = p.id();
        this.out = out;
        this.refused = refused;
        p.fields().forEach((k, v) -> values.put(k, new UiState<>(v)));
    }

    public int id() { return id; }

    private UiState<Object> state(String field, Object fallback) {
        UiState<Object> s = values.get(field);
        if (s == null) {
            LOGGER.warn("UI session has no synced field {}", field);
            values.put(field, s = new UiState<>(fallback));
        } else if (fallback != null && !SessionValues.fits(SessionValues.kind(s.peek()), fallback)) {
            throw new IllegalArgumentException("Session field " + field + " is " + s.peek().getClass().getSimpleName() + ", not " + fallback.getClass().getSimpleName());
        }
        return s;
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T> UiState<T> value(String field, T fallback) { return (UiState<T>) state(field, fallback); }

    @SuppressWarnings("unchecked")
    @Override
    public <T> UiState<T> edit(String field, String action, T fallback) {
        UiState<Object> server = state(field, fallback);
        for (Edit e : edits) if (e.server == server && e.action.equals(action)) return (UiState<T>) e.mine;
        Edit e = new Edit(server, action);
        edits.add(e);
        return (UiState<T>) e.mine;
    }

    @Override
    public boolean send(String action, Object... args) {
        if (!open) return false;
        List<Object> list = new ArrayList<>(args.length);
        try {
            for (Object a : args) list.add(SessionValues.copy(a));
            SessionValues.actionSize(action, list);
        } catch (IllegalArgumentException tooBig) {
            LOGGER.debug("UI action {} not sent: {}", action, tooBig.getMessage());
            refused.run();
            return false;
        }
        if (queue.size() >= QUEUE) {
            refused.run();
            return false;
        }
        queue.add(new SessionPackets.Action(id, ++seq, action, list));
        last.put(action, seq);
        return true;
    }

    @Override
    public boolean busy(String action) { return last.getOrDefault(action, 0) > acked.get(); }

    @Override public boolean isOpen() { return open; }

    @Override public void close() { if (open) closer.run(); }

    /** 每刻一次，最多发 {@code budget} 个，返回还剩几个。编号要递增着发，所以排着的先走。 */
    public int tick(int budget) {
        while (budget > 0 && !queue.isEmpty()) {
            out.accept(queue.poll());
            budget--;
        }
        for (Edit e : edits) {
            if (budget <= 0) break;
            Object now = e.mine.peek();
            if (Objects.equals(now, e.told)) continue;
            e.told = now;
            try {
                Object v = SessionValues.copy(now);
                SessionValues.actionSize(e.action, List.of(v));
                out.accept(new SessionPackets.Action(id, e.seq = ++seq, e.action, List.of(v)));
                last.put(e.action, seq);
                budget--;
            } catch (IllegalArgumentException tooBig) {
                refused.run();
            }
        }
        return budget;
    }

    public void delta(SessionPackets.Delta p) {
        p.fields().forEach((k, v) -> {
            UiState<Object> s = values.get(k);
            if (s == null) values.put(k, new UiState<>(v)); else s.set(v);
        });
        acked.set(p.ack());
        for (Edit e : edits) {
            // 还有没回音的，或者刚又改了还没发，就先不动
            if (e.seq > p.ack() || !Objects.equals(e.mine.peek(), e.told)) continue;
            e.told = e.server.peek();
            e.mine.set(e.told);
        }
    }

    /** 会话没了。返回之前是不是开着。 */
    boolean end() {
        boolean was = open;
        open = false;
        queue.clear();
        edits.clear();
        return was;
    }
}
