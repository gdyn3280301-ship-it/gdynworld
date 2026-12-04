package com.gaodynasty.gdynworld.api.script.client;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 面板排版（{@link ClientUi#panel}）：从上往下一行行放，宽度由引擎给。每帧调一次，直接画。
 * 颜色是 ARGB，给 0 用默认颜色。图标是内置像素图标 ID（{@code lordera:heart} 这种），空字符串不画。
 */
public interface Layout {
    /** 可用宽度（GUI 像素）。 */
    int width();

    /** 小标题。 */
    void section(Component title, int color);

    /** 一行两列：左边（键、名字），右边（说明、数值）。 */
    void row(Component left, Component right, int leftColor, int rightColor);

    /** 一段文字（太长截断）。 */
    void text(Component text, int color);

    /** 数值条：图标、条、「值/最大」。 */
    void bar(String icon, float value, float max, int color);

    /** 一排物品格子（悬停看说明）。 */
    void items(List<ItemStack> stacks);

    /** 一个按钮。 */
    void button(Component label, Runnable onClick);

    /** 空几个像素。 */
    void space(int pixels);
}
