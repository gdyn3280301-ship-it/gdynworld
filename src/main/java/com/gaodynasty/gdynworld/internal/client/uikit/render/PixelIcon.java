package com.gaodynasty.gdynworld.internal.client.uikit.render;

import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;

import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 像素艺术图标直接定义在代码中：每行一个字符串，每像素一个字符，'.' 是透明的，其他字符都会在调色板中查看。
 * <p>
 * 除了平面外观之外，还预计了阴影的3D变体：上边的像素被点亮，下边的像素被暗色，{@link #drawShaded}增加了1px的落影。
 */
public final class PixelIcon {
    private static final int SHADOW = 0x99000000;

    private final int width;
    private final int height;
    /** 同颜色的像素的水平行程：{x, y,长度，颜色}. */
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

    /** 所有颜色的绘图被{@code alpha}(0.1)淡出。 */
    public void draw(GuiGraphics g, int x, int y, float alpha) {
        fillRuns(g, runs, x, y, alpha, 0);
    }

    /** 立体样式：1 像素投影，上边缘提亮，下边缘加阴影。 */
    public void drawShaded(GuiGraphics g, int x, int y, float alpha) {
        fillRuns(g, runs, x + 1, y + 1, alpha, SHADOW);
        fillRuns(g, shadedRuns, x, y, alpha, 0);
    }

    /** 将每个不透明的像素以一个颜色绘制(e.g. 白色在重音背景上)。 */
    public void drawTinted(GuiGraphics g, int x, int y, int color) {
        fillRuns(g, runs, x, y, 1.0F, color);
    }

    private static void fillRuns(GuiGraphics g, List<int[]> runs, int x, int y, float alpha, int overrideColor) {
        com.gaodynasty.gdynworld.internal.client.ui.UiDraw.batch(g, () -> fillRuns0(g, runs, x, y, alpha, overrideColor));
    }

    private static void fillRuns0(GuiGraphics g, List<int[]> runs, int x, int y, float alpha, int overrideColor) {
        for (int[] run : runs) {
            int color = overrideColor != 0 ? overrideColor : run[3];
            g.fill(x + run[0], y + run[1], x + run[0] + run[2], y + run[1] + 1, alpha >= 1.0F ? color : UiDraw.withAlpha(color, alpha));
        }
    }
}
