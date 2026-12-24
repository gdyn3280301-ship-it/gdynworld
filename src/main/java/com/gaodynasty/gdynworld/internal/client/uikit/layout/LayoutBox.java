package com.gaodynasty.gdynworld.internal.client.uikit.layout;

/** 节点布局结果（逻辑像素，边缘已对齐到物理像素，保证 GUI 缩放 1~6 下 1px 线条清晰无抖动）。 */
public final class LayoutBox {
    public float x, y, w, h;
    public float contentW, contentH;

    public boolean contains(double px, double py) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }

    /** 将逻辑坐标对齐到物理像素网格。 */
    public static float snap(float logical, float guiScale) {
        float scale = guiScale > 0f ? guiScale : 1f;
        return Math.round(logical * scale) / scale;
    }

    @Override
    public String toString() {
        return String.format("Box(%.2f, %.2f, %.2f x %.2f)", x, y, w, h);
    }
}
