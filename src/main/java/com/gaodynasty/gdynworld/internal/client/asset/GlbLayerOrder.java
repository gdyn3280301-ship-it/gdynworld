package com.gaodynasty.gdynworld.internal.client.asset;

import java.util.ArrayList;
import java.util.List;

/** Per-renderer copy. Invalidate also when a mod replaces a layer without changing the list size. */
public final class GlbLayerOrder<T> {
    private List<T> snapshot, ordered;

    public List<T> beforeEquipment(List<T> layers, Class<?> body, Class<?> hands, Class<?> cape) {
        if (same(layers)) return ordered;
        snapshot = List.copyOf(layers);
        int insert = layers.size(), from = -1;
        for (int i = 0; i < layers.size(); i++) {
            var layer = layers.get(i);
            if (body.isInstance(layer)) { from = i; break; }
            if (insert == layers.size() && (hands.isInstance(layer) || cape.isInstance(layer))) insert = i;
        }
        if (from <= insert) return ordered = snapshot;
        var result = new ArrayList<>(layers);
        result.add(insert, result.remove(from));
        return ordered = List.copyOf(result);
    }

    private boolean same(List<T> layers) {
        if (snapshot == null || snapshot.size() != layers.size()) return false;
        for (int i = 0; i < layers.size(); i++) if (snapshot.get(i) != layers.get(i)) return false;
        return true;
    }
}
