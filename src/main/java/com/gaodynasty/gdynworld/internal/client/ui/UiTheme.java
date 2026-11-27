package com.gaodynasty.gdynworld.internal.client.ui;

/**
 * Shared colors and metrics for all GdynWorld UI (ARGB). The look imitates LDLib2's editor:
 * dark purple-grey panels, a near-black 1px outline with cut corners, strong light/dark bevels,
 * sunken content wells and chunky raised buttons. Change the look here, not per widget.
 */
public final class UiTheme {
    // ---- LDLib2-style palette ----
    /** Outermost 1px line around panels and buttons (corner pixels are left out). */
    public static final int OUTLINE = 0xFF100E14;
    /** Window / bar body. */
    public static final int BODY = 0xFF46424F;
    /** Bevel: lit top-left edge. */
    public static final int BEVEL_LIGHT = 0xFF6E697B;
    /** Bevel: shaded bottom-right edge. */
    public static final int BEVEL_DARK = 0xFF26232C;
    /** Title bar strip. */
    public static final int TITLE = 0xFF2E2B35;
    public static final int TITLE_HOT = 0xFF37333F;
    /** Sunken content well (the big lighter areas in LDLib2 windows). */
    public static final int WELL = 0xFF575362;
    public static final int WELL_DARK = 0xFF2A2730;
    public static final int WELL_LIGHT = 0xFF7C778A;
    /** Slots and small wells. */
    public static final int SLOT = 0xFF3A3742;

    // Buttons
    public static final int BUTTON = 0xFF3D3946;
    public static final int BUTTON_HOVER = 0xFF524D5E;
    public static final int BUTTON_PRESSED = 0xFF2F2C36;
    public static final int BUTTON_LIGHT = 0xFF746F82;
    public static final int BUTTON_DARK = 0xFF1D1B22;

    public static final int ACCENT = 0xFF3F7BD9;
    public static final int ACCENT_HOVER = 0xFF5B95EE;
    public static final int TEXT = 0xFFE8E5EE;
    public static final int TEXT_SUBTLE = 0xFFA29DAE;
    public static final int TEXT_ON_ACCENT = 0xFFFFFFFF;

    public static final int SELECTION_FILL = 0x333F7BD9;
    public static final int SELECTION_BORDER = 0xCC7FB0FF;

    /** Easing speed for hover animations, 1/second. */
    public static final double ANIMATION_SPEED = 18.0;

    // ---- legacy names still used by older code ----
    public static final int WINDOW_BG = BODY;
    public static final int RADIUS = 2;

    private UiTheme() {}
}
