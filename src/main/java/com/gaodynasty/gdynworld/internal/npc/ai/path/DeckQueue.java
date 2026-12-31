package com.gaodynasty.gdynworld.internal.npc.ai.path;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import java.util.*;

/** FIFO tickets hold no NPC or script references. An interrupted tree returns its
 * ticket on stop; a short lease also covers suspension without a stop callback. */
public final class DeckQueue {
    private record End(int ship, BlockPos floor) {}
    private static final Map<Level,Map<Object,Gate>> WORLDS = new WeakHashMap<>();
    private static final class Gate {
        final LinkedHashSet<DeckQueue> line=new LinkedHashSet<>();
        final Set<DeckQueue> active=new HashSet<>();
        long checked=Long.MIN_VALUE;
    }

    private final Map<Object,Gate> gates;
    private final Object key;
    private final Gate gate;
    private final int capacity;
    private long expires;

    DeckQueue(Level level, Object cabin, int capacity) {
        gates=WORLDS.computeIfAbsent(level,k->new HashMap<>());
        this.capacity=capacity;
        key=cabin;
        gate=gates.computeIfAbsent(key,k->new Gate());
        gate.line.add(this);
        expires=level.getGameTime()+3;
    }

    public DeckQueue(Level level, DeckLink link, DeckBoard board, DeckPassage passage) {
        gates=WORLDS.computeIfAbsent(level,k->new HashMap<>());
        capacity=passage!=null ? passage.capacity : 1;
        if (passage!=null) key=passage.queueKey;
        else if (board!=null) key=new End(board.ship().net,board.bottom());
        else key=Set.of(new End(link.from()==null ? 0 : link.from().net,link.entry()),
                        new End(link.to()==null ? 0 : link.to().net,link.exit()));
        gate=gates.computeIfAbsent(key,k->new Gate());
        gate.line.add(this);
        expires=level.getGameTime()+3;
    }

    static void sweep(Level level,boolean unload) {
        if (unload) { WORLDS.remove(level); return; }
        var map=WORLDS.get(level);
        if (map==null || map.isEmpty()) return;
        long now=level.getGameTime();
        map.values().removeIf(g -> {
            g.line.removeIf(t->t.expires<now);
            g.active.removeIf(t->t.expires<now);
            return g.line.isEmpty() && g.active.isEmpty();
        });
    }

    public boolean expired(long now) { return expires<now; }

    public boolean enter(long now) {
        if (gate.checked!=now) {
            gate.checked=now;
            gate.active.removeIf(t->t.expires<now);
            gate.line.removeIf(t->t.expires<now);
        }
        expires=now+3;
        if (gate.active.contains(this)) return true;
        if (gate.active.size()>=capacity || gate.line.isEmpty() || gate.line.iterator().next()!=this)
            return false;
        gate.line.remove(this);
        gate.active.add(this);
        return true;
    }

    public void close() {
        gate.line.remove(this);
        gate.active.remove(this);
        if (gate.line.isEmpty() && gate.active.isEmpty()) gates.remove(key,gate);
    }
}
