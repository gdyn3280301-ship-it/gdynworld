package com.gaodynasty.gdynworld.api.ui;

import org.jetbrains.annotations.Nullable;

/**
 * 按住控件拖。坐标是界面坐标，拖出窗口时会超出界面大小。
 * {@code around} 是被拖控件的外层在哪；{@code target} 是鼠标下面最近一个带 {@code tag(...)} 的控件的标记，{@code over} 是它在哪，下面没有就都是 null。
 */
public record Drag(Phase phase, float x, float y, float startX, float startY, Area around, @Nullable Object target, @Nullable Area over) {
    public enum Phase { START, MOVE, END }

    public record Area(float x, float y, float w, float h) {}
}
