package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** Server-thread scratch. Compare topology once per level, not once per viewer. No retained body references. */
final class SyncActivity {
    private static final class Entry {
        int id, moved, dressed;
        double radius, x, z;
        boolean visible;
    }
    static final class Viewer {
        double x, z, distance;
        boolean deferred = true, membership;
        boolean full(ServerPlayer p, double view, boolean reset) {
            boolean full = reset || deferred || x != p.getX() || z != p.getZ() || distance != view;
            x = p.getX();
            z = p.getZ();
            distance = view;
            deferred = membership = false;
            return full;
        }
    }
    final Map<ServerPlayer, Viewer> viewers = new IdentityHashMap<>();
    final List<Shown> active = new ArrayList<>();
    private final List<Entry> previous = new ArrayList<>();
    private int[] pieces = new int[0], owners = new int[0];
    private int count;
    private int tick;

    boolean prepare(Collection<? extends Shown> bodies, int now) {
        boolean reset = previous.size() != bodies.size() || now != tick + 1;
        tick = now;
        int i = 0;
        active.clear();
        for (Shown b : bodies) {
            if (i == previous.size()) previous.add(new Entry());
            Entry e = previous.get(i++);
            boolean visible = b.visible();
            if (e.id != b.net) reset = true;
            if (e.visible != visible || e.x != b.x || e.z != b.z || e.radius != b.radius
                    || e.moved != b.moved || e.dressed != b.dressed || b.dented == now
                    || b.dressed >= now || b.moved >= now) active.add(b);
            e.id = b.net; e.visible = visible; e.x = b.x; e.z = b.z; e.radius = b.radius;
            e.moved = b.moved; e.dressed = b.dressed;
        }
        if (i < previous.size()) previous.subList(i, previous.size()).clear();
        return reset;
    }

    boolean topology(List<Piece> all) {
        int n = all.size();
        boolean changed = count != n;
        count = n;
        if (pieces.length < n) {
            pieces = new int[n * 2];
            owners = new int[n * 2];
        }
        for (int i = 0; i < n; i++) {
            Piece p = all.get(i);
            int owner = p.body().net;
            if (pieces[i] != p.net || owners[i] != owner) changed = true;
            pieces[i] = p.net;
            owners[i] = owner;
        }
        return changed;
    }
}
