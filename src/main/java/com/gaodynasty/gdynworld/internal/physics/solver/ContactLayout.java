package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.Arrays;

/** Greedy coloring in manifold order. A dynamic body can occur once per parallel
 * color. Excess constraints go to serial blocks, always in lane zero. */
final class ContactLayout {
    static final int COLORS = 60;
    final int[] starts = new int[COLORS + 2];
    private final int[] cursors = new int[COLORS + 1];
    private long[] masks = new long[64];
    // Temporary color until pack(), then the exact kernel offset for all downstream passes.
    private int[] slots = new int[256];

    int group(int bodies, float[] invMass, int count, int[] left, int[] right) {
        if (masks.length < bodies) masks = new long[invMass.length];
        else Arrays.fill(masks, 0, bodies, 0L);
        if (slots.length < count) slots = new int[left.length];
        Arrays.fill(cursors, 0);
        for (int k = 0; k < count; k++) {
            int a = left[k], b = right[k];
            boolean da = invMass[a] > 0, db = invMass[b] > 0;
            long used = (da ? masks[a] : 0L) | (db ? masks[b] : 0L);
            int c = Math.min(COLORS, Long.numberOfTrailingZeros(~used));
            if (c < COLORS) {
                if (da) masks[a] |= 1L << c;
                if (db) masks[b] |= 1L << c;
            }
            slots[k] = c;
            cursors[c]++;
        }
        int blocks = 0;
        for (int c = 0; c <= COLORS; c++) {
            starts[c] = blocks;
            blocks += c == COLORS ? cursors[c] : (cursors[c] + Kernel.W - 1) / Kernel.W;
            cursors[c] = 0;
        }
        starts[COLORS + 1] = blocks;
        return blocks;
    }

    void pack(int count, int[] blockManifold) {
        Arrays.fill(blockManifold, 0, starts[COLORS + 1] * Kernel.W, -1);
        for (int k = 0; k < count; k++) {
            int c = slots[k], index = cursors[c]++;
            int block = starts[c] + (c == COLORS ? index : index / Kernel.W);
            int lane = c == COLORS ? 0 : index % Kernel.W;
            blockManifold[block * Kernel.W + lane] = k;
            slots[k] = block * Kernel.SIZE + lane;
        }
    }

    int offset(int manifold) { return slots[manifold]; }
}
