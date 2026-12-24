package com.gaodynasty.gdynworld.api.ui;

/** 界面输入事件（鼠标、滚轮、键盘、字符）。 */
public final class UiEvent {
    public enum Kind {
        MOUSE_DOWN, MOUSE_UP, CLICK, MOUSE_MOVE, SCROLL,
        KEY_DOWN, CHAR_TYPED,
        /** 输入框、数字框里的值改了。 */
        CHANGE, FOCUS_IN, FOCUS_OUT
    }

    public final Kind kind;
    public final double x, y;
    public final int button;
    public final int keyCode;
    public final int modifiers;
    public final char codePoint;
    public final double scrollX, scrollY;
    private boolean propagationStopped;
    private boolean defaultPrevented;

    public UiEvent(Kind kind, double x, double y, int button, int keyCode, int modifiers,
                   char codePoint, double scrollX, double scrollY) {
        this.kind = kind;
        this.x = x;
        this.y = y;
        this.button = button;
        this.keyCode = keyCode;
        this.modifiers = modifiers;
        this.codePoint = codePoint;
        this.scrollX = scrollX;
        this.scrollY = scrollY;
    }

    public static UiEvent mouse(Kind kind, double x, double y, int button, int modifiers) {
        return new UiEvent(kind, x, y, button, 0, modifiers, '\0', 0, 0);
    }

    public static UiEvent scroll(double x, double y, double dx, double dy, int modifiers) {
        return new UiEvent(Kind.SCROLL, x, y, 0, 0, modifiers, '\0', dx, dy);
    }

    public static UiEvent key(int keyCode, int modifiers) {
        return new UiEvent(Kind.KEY_DOWN, 0, 0, 0, keyCode, modifiers, '\0', 0, 0);
    }

    public static UiEvent typed(char ch, int modifiers) {
        return new UiEvent(Kind.CHAR_TYPED, 0, 0, 0, 0, modifiers, ch, 0, 0);
    }

    public void stopPropagation() { this.propagationStopped = true; }
    public boolean propagationStopped() { return propagationStopped; }

    public void preventDefault() { this.defaultPrevented = true; }
    public boolean defaultPrevented() { return defaultPrevented; }
}
