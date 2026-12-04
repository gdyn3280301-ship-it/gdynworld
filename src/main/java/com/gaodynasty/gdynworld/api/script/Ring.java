package com.gaodynasty.gdynworld.api.script;

/**
 * 建筑窗口里住户头像外的一圈进度环（比如升级台：每个人各自的升级进度）。{@code progress} 是 0～1。
 */
public record Ring(float progress, int color) {
    public static final int DEFAULT_COLOR = 0xFF3F7BD9;

    /** 蓝色的环。 */
    public static Ring of(float progress) {
        return new Ring(progress, DEFAULT_COLOR);
    }

    public static Ring of(float progress, int color) {
        return new Ring(progress, color);
    }
}
