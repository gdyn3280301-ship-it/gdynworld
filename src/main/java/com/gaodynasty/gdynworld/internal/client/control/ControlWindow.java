package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.client.uikit.window.FloatingPanel;
import net.minecraft.client.gui.GuiGraphics;

/**
 * 一个工具窗口在控制模式内。屏幕将它们保存在前到后堆：点击一个窗口将其带到前，只有鼠标下的最前窗口看到鼠标的真实位置(其他人得到一个屏幕外的位置，所以没有突出显示后面)。
 */
interface ControlWindow {
    /** 鼠标的位置转移到窗口，在线索器覆盖。 */
    int NO_MOUSE = -10000;

    FloatingPanel window();

    /** 绘制框架和内容。 */
    void render(GuiGraphics g, int mouseX, int mouseY, float partialTick);

    /** 在此窗口 (框架和内容) 上进行压力处理。仅需要在线索下最前面的窗口。 */
    boolean mouseClicked(double mouseX, double mouseY, int button);

    boolean mouseDragged(double mouseX, double mouseY);

    boolean mouseReleased(double mouseX, double mouseY, int button);

    /** 处理窗口上的滚轮输入。窗口消费滚轮时返回 true，摄像机此时不会缩放。 */
    default boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        return contains(mouseX, mouseY);
    }

    default boolean contains(double mouseX, double mouseY) {
        return window().contains(mouseX, mouseY);
    }
}
