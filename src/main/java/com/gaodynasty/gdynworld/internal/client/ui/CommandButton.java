package com.gaodynasty.gdynworld.internal.client.ui;

import com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcon;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * 方形指令按钮，带较厚的凸起斜边，按住时呈下陷效果。图标随 GUI 缩放，快捷键显示在角落，点击播放原版音效。
 */
public class CommandButton extends AbstractButton {
    @org.jetbrains.annotations.Nullable
    private final PixelIcon icon;
    /** 没有像素图标时画这个物品（脚本登记的按钮）。 */
    private net.minecraft.world.item.ItemStack item = net.minecraft.world.item.ItemStack.EMPTY;
    private final Runnable onPress;
    private final BooleanSupplier selected;
    private final Supplier<Component> hotkey;

    public CommandButton(int x, int y, int size, PixelIcon icon, Component tooltip, Supplier<Component> hotkey,
                         Runnable onPress, BooleanSupplier selected) {
        super(x, y, size, size, tooltip);
        this.icon = icon;
        this.onPress = onPress;
        this.selected = selected;
        this.hotkey = hotkey;
        setTooltip(Tooltip.create(tooltip));
    }

    /** 用物品当图标（脚本登记的按钮）。 */
    public CommandButton withItem(net.minecraft.world.item.ItemStack stack) {
        this.item = stack;
        return this;
    }

    @Override
    public void onPress() {
        onPress.run();
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean on = selected.getAsBoolean();
        boolean held = isHovered() && GLFW.glfwGetMouseButton(Minecraft.getInstance().getWindow().getWindow(),
                GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        int body = on ? UiTheme.ACCENT : isHovered() ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON;
        UiDraw.button(g, getX(), getY(), getWidth(), getHeight(), body, held || on);

        boolean down = held || on;
        if (icon != null) {
            UiDraw.iconCentered(g, icon, UiDraw.faceCenter(getX(), getWidth(), down), UiDraw.faceCenter(getY(), getHeight(), down),
                    on ? UiTheme.TEXT_ON_ACCENT : 0);
        } else if (!item.isEmpty()) {
            g.renderItem(item, getX() + (getWidth() - 16) / 2, getY() + (getHeight() - 16) / 2);
        }

        Font font = Minecraft.getInstance().font;
        String key = hotkey.get().getString();
        if (!key.isEmpty() && key.length() <= 4 && com.gaodynasty.gdynworld.internal.config.GdynClientConfig.basicButtons()
                != com.gaodynasty.gdynworld.internal.config.GdynClientConfig.BasicButtons.COMPACT) {
            g.pose().pushPose();
            g.pose().translate(getX() + getWidth() - 2.5F, getY() + getHeight() - 2.5F, 0.0F);
            g.pose().scale(0.5F, 0.5F, 1.0F);
            g.drawString(font, key, -font.width(key), -font.lineHeight + 1, UiTheme.TEXT_SUBTLE, false);
            g.pose().popPose();
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
