package com.gaodynasty.gdynworld.internal.client.ui;

/**
 * 所有GdynWorldUI(ARGB)的共享颜色和度量衡。外观模仿了 LDLib2 编辑器：深紫灰色面板，一个带有切角的近黑1px轮廓，坚固的light/dark贝子，沉积的内容井和粗糙的抬高按钮。在此更改外观，
 * 而不是每个部件。
 */
public final class UiTheme {
    // ---- LDLib2样式的调色板 ----
    /** 最外端的1px线环绕面板和按钮(corner像素被忽略)。 */
    public static final int OUTLINE = 0xFF100E14;
    /** 窗户/酒吧机身。 */
    public static final int BODY = 0xFF46424F;
    /** 灯光上左边。 */
    public static final int BEVEL_LIGHT = 0xFF6E697B;
    /** 黑色的右下边。 */
    public static final int BEVEL_DARK = 0xFF26232C;
    /** 标题条条。 */
    public static final int TITLE = 0xFF2E2B35;
    public static final int TITLE_HOT = 0xFF37333F;
    /** 沉积内容良好(LDLib2窗口中的大较轻区域)。 */
    public static final int WELL = 0xFF575362;
    public static final int WELL_DARK = 0xFF2A2730;
    public static final int WELL_LIGHT = 0xFF7C778A;
    /** 槽与小井。 */
    public static final int SLOT = 0xFF3A3742;

    // 按钮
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

    /** 悬停动画的缓动速度，以每秒为单位。 */
    public static final double ANIMATION_SPEED = 18.0;

    // ---- 旧代码仍引用的名称。 ----
    public static final int WINDOW_BG = BODY;
    public static final int RADIUS = 2;

    private UiTheme() {}
}
