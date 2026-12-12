package com.gaodynasty.gdynworld.internal.client.ui;

import com.gaodynasty.gdynworld.api.script.Choices;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * 脚本的选项界面 / 只读物品视图的默认实现（{@code Choices}）。选项一行一个，带图标；物品视图是 9 列的格子，悬停看说明。
 * 关掉界面算取消。客户端脚本可以按 ID {@code choices} 换掉它。
 */
public class ChoiceScreen extends Screen {
    private static final int ROW = 20, WIDTH = 200, SLOT = 18, COLS = 9;

    @Nullable
    private final Screen parent;
    private final Choices.Request data;
    private boolean answered;

    public ChoiceScreen(@Nullable Screen parent, Choices.Request data) {
        super(data.title());
        this.parent = parent;
        this.data = data;
    }

    private int panelW() {
        return data.items() ? COLS * SLOT + 12 : WIDTH;
    }

    private int panelH() {
        int n = data.options().size();
        return 22 + (data.items() ? Math.max(1, (n + COLS - 1) / COLS) * SLOT : n * ROW) + 6;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int w = panelW(), h = panelH();
        int x0 = (width - w) / 2, y0 = (height - h) / 2;
        g.fill(x0 - 1, y0 - 1, x0 + w + 1, y0 + h + 1, UiTheme.OUTLINE);
        g.fill(x0, y0, x0 + w, y0 + h, UiTheme.BODY);
        g.fill(x0, y0, x0 + w, y0 + 16, UiTheme.TITLE);
        g.drawString(font, title, x0 + 6, y0 + 4, UiTheme.TEXT, false);
        int top = y0 + 22;
        ItemStack tooltip = ItemStack.EMPTY;
        for (int i = 0; i < data.options().size(); i++) {
            Choices.Option o = data.options().get(i);
            if (data.items()) {
                int sx = x0 + 6 + (i % COLS) * SLOT, sy = top + (i / COLS) * SLOT;
                g.fill(sx, sy, sx + SLOT - 1, sy + SLOT - 1, UiTheme.SLOT);
                if (!o.icon().isEmpty()) {
                    g.renderItem(o.icon(), sx + 1, sy + 1);
                    g.renderItemDecorations(font, o.icon(), sx + 1, sy + 1);
                    if (mouseX >= sx && mouseX < sx + SLOT - 1 && mouseY >= sy && mouseY < sy + SLOT - 1) {
                        tooltip = o.icon();
                    }
                }
                continue;
            }
            int ry = top + i * ROW;
            boolean hot = o.enabled() && mouseX >= x0 + 4 && mouseX < x0 + w - 4 && mouseY >= ry && mouseY < ry + ROW - 2;
            g.fill(x0 + 4, ry, x0 + w - 4, ry + ROW - 2, !o.enabled() ? UiTheme.BUTTON_PRESSED : hot ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON);
            int tx = x0 + 8;
            if (!o.icon().isEmpty()) {
                g.renderItem(o.icon(), tx, ry + 1);
                g.renderItemDecorations(font, o.icon(), tx, ry + 1);
                tx += 20;
            }
            g.drawString(font, o.label(), tx, ry + 5, o.enabled() ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE, false);
        }
        if (!tooltip.isEmpty()) {
            g.renderTooltip(font, tooltip, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && !data.items()) {
            int w = panelW(), h = panelH();
            int x0 = (width - w) / 2, top = (height - h) / 2 + 22;
            for (int i = 0; i < data.options().size(); i++) {
                int ry = top + i * ROW;
                if (data.options().get(i).enabled() && mouseX >= x0 + 4 && mouseX < x0 + w - 4 && mouseY >= ry && mouseY < ry + ROW - 2) {
                    answer(i);
                    minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                            net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    onClose();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void answer(int index) {
        if (!answered) {
            answered = true;
            com.gaodynasty.gdynworld.api.script.client.ClientChoices.reply(data.id(), index);
        }
    }

    @Override
    public void onClose() {
        answer(-1);
        minecraft.setScreen(parent);
    }

    @Override
    public void removed() {
        answer(-1);   // 被别的界面顶掉也算取消
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 请求被撤回：不回答，直接关。 */
    public void closeSilently() {
        answered = true;
        minecraft.setScreen(parent);
    }

    /** 给替换界面用的数据。 */
    public Choices.Request data() {
        return data;
    }
}
