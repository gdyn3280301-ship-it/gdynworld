package com.gaodynasty.gdynworld.api.ui;

/** 鼠标在自绘控件上做的事。{@code x,y} 从控件左上角算起，按住拖出去会超出 {@code w,h}。{@code wheel} 是滚轮，往上为正。 */
public record Pointer(Phase phase, float x, float y, float w, float h, int button, int mods, float wheel) {
    /** 按下马上来一次 DOWN，按住移动是 MOVE，松开是 UP。 */
    public enum Phase { DOWN, MOVE, UP, WHEEL }

    public boolean held() { return phase == Phase.DOWN || phase == Phase.MOVE; }
    public boolean shift() { return (mods & 1) != 0; }
    public boolean ctrl() { return (mods & 2) != 0; }
}
