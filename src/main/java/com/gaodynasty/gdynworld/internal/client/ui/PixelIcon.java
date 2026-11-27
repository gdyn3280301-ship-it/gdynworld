package com.gaodynasty.gdynworld.internal.client.ui;

import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pixel-art icon defined directly in code: one string per row, one character per pixel,
 * '.' is transparent, every other character is looked up in the palette.
 * <p>
 * Besides the flat look, a shaded "3D" variant is precomputed: pixels on a top edge are lit,
 * pixels on a bottom edge are darkened, and {@link #drawShaded} adds a 1px drop shadow.
 */
public final class PixelIcon {
    private static final int SHADOW = 0x99000000;

    private final int width;
    private final int height;
    /** Horizontal runs of same-colored pixels: {x, y, length, color}. */
    private final List<int[]> runs;
    private final List<int[]> shadedRuns;

    public PixelIcon(Map<Character, Integer> palette, String... rows) {
        this.height = rows.length;
        int w = 0;
        for (String row : rows) {
            w = Math.max(w, row.length());
        }
        this.width = w;

        int[][] base = new int[height][width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < rows[y].length(); x++) {
                char c = rows[y].charAt(x);
                if (c != '.') {
                    Integer color = palette.get(c);
                    if (color == null) {
                        throw new IllegalArgumentException("No palette color for '" + c + "'");
                    }
                    base[y][x] = color;
                }
            }
        }
        int[][] shaded = new int[height][width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int c = base[y][x];
                if (c == 0) {
                    continue;
                }
                boolean topEdge = y == 0 || base[y - 1][x] == 0;
                boolean bottomEdge = y == height - 1 || base[y + 1][x] == 0;
                if (topEdge && !bottomEdge) {
                    c = UiDraw.lerpColor(0.30F, c, 0xFFFFFFFF);
                } else if (bottomEdge && !topEdge) {
                    c = UiDraw.lerpColor(0.35F, c, 0xFF000000);
                }
                shaded[y][x] = c;
            }
        }
        this.runs = toRuns(base);
        this.shadedRuns = toRuns(shaded);
    }

    private static List<int[]> toRuns(int[][] grid) {
        List<int[]> out = new ArrayList<>();
        for (int y = 0; y < grid.length; y++) {
            int x = 0;
            while (x < grid[y].length) {
                int c = grid[y][x];
                int start = x;
                while (x < grid[y].length && grid[y][x] == c) {
                    x++;
                }
                if (c != 0) {
                    out.add(new int[] {start, y, x - start, c});
                }
            }
        }
        return out;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public void draw(GuiGraphics g, int x, int y) {
        fillRuns(g, runs, x, y, 1.0F, 0);
    }

    /** Draws with all colors faded by {@code alpha} (0..1). */
    public void draw(GuiGraphics g, int x, int y, float alpha) {
        fillRuns(g, runs, x, y, alpha, 0);
    }

    /** "3D" version: 1px drop shadow, lit top edges, shaded bottom edges. */
    public void drawShaded(GuiGraphics g, int x, int y, float alpha) {
        fillRuns(g, runs, x + 1, y + 1, alpha, SHADOW);
        fillRuns(g, shadedRuns, x, y, alpha, 0);
    }

    /** Draws every opaque pixel in one color (e.g. white on an accent background). */
    public void drawTinted(GuiGraphics g, int x, int y, int color) {
        fillRuns(g, runs, x, y, 1.0F, color);
    }

    private static void fillRuns(GuiGraphics g, List<int[]> runs, int x, int y, float alpha, int overrideColor) {
        for (int[] run : runs) {
            int color = overrideColor != 0 ? overrideColor : run[3];
            g.fill(x + run[0], y + run[1], x + run[0] + run[2], y + run[1] + 1, alpha >= 1.0F ? color : UiDraw.withAlpha(color, alpha));
        }
    }
}
