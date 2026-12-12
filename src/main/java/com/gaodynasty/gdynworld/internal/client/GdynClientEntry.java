package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.client.ClientUi;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

import java.util.List;

/**
 * 客户端入口：
 * <ul>
 *   <li>Mods 列表原生配置入口（{@link IConfigScreenFactory}）；</li>
 *   <li>暂停菜单中紧贴「选项」按钮右侧的 20×20 徽章小按钮（自动避让其他模组按钮，可在设置里关闭）。</li>
 * </ul>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class GdynClientEntry {
    private static final int BTN_SIZE = 20;

    private GdynClientEntry() {}

    public static void register(ModContainer container) {
        com.gaodynasty.gdynworld.internal.gpu.Gpu.install(new com.gaodynasty.gdynworld.internal.client.gpu.GlComputeBackend());
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (c, parent) -> ClientUi.screen("settings", parent, () -> new GdynSettingsScreen(parent)));
    }

    @SubscribeEvent
    static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen pause) || !pause.showsPauseMenu()) {
            return;
        }
        if (!GdynClientConfig.showPauseButton()) {
            return;
        }
        List<GuiEventListener> existing = event.getListenersList();
        int bx = pause.width / 2 + 106;
        int by = pause.height / 4 + 96;
        for (GuiEventListener l : existing) {
            if (l instanceof AbstractWidget w
                    && w.getMessage().getContents() instanceof TranslatableContents tc
                    && "menu.options".equals(tc.getKey())) {
                bx = w.getX() + w.getWidth() + 4;
                by = w.getY();
                break;
            }
        }
        // 防碰撞：若目标位置已被其他模组（如 Create）占用，自动向右顺延
        for (int tries = 0; tries < 6 && overlapsAny(existing, bx, by, BTN_SIZE, BTN_SIZE); tries++) {
            bx += BTN_SIZE + 4;
        }
        Component tip = Component.translatable("gui." + GdynWorld.MOD_ID + ".settings.button");
        event.addListener(new EmblemButton(bx, by, tip, () -> {
            Minecraft mc = pause.getMinecraft();
            mc.setScreen(ClientUi.screen("settings", pause, () -> new GdynSettingsScreen(pause)));
        }));
    }

    private static boolean overlapsAny(List<GuiEventListener> list, int x, int y, int w, int h) {
        for (GuiEventListener l : list) {
            if (l instanceof AbstractWidget other && other.visible) {
                if (x < other.getX() + other.getWidth() && x + w > other.getX()
                        && y < other.getY() + other.getHeight() && y + h > other.getY()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 20×20 领主纪元菱冠徽章按钮（完全贴合 UiTheme 风格，带原版悬停提示）。 */
    private static final class EmblemButton extends AbstractButton {
        private final Runnable onPress;

        EmblemButton(int x, int y, Component title, Runnable onPress) {
            super(x, y, BTN_SIZE, BTN_SIZE, title);
            this.onPress = onPress;
            setTooltip(Tooltip.create(title));
        }

        @Override
        public void onPress() {
            onPress.run();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hot = isHoveredOrFocused();
            int bg = hot ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON;
            int topLight = hot ? UiTheme.ACCENT_HOVER : UiTheme.BUTTON_LIGHT;

            // 外框与立体倒角
            g.fill(x + 1, y, x + w - 1, y + 1, UiTheme.OUTLINE);
            g.fill(x + 1, y + h - 1, x + w - 1, y + h, UiTheme.OUTLINE);
            g.fill(x, y + 1, x + 1, y + h - 1, UiTheme.OUTLINE);
            g.fill(x + w - 1, y + 1, x + w, y + h - 1, UiTheme.OUTLINE);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
            g.fill(x + 1, y + 1, x + w - 1, y + 2, topLight);
            g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, UiTheme.BUTTON_DARK);

            // 精致像素徽章：金色王冠 + 蓝色核心晶钻
            int gold = hot ? 0xFFFFE57F : 0xFFE5C158;
            int gem = hot ? 0xFF7BE8FF : UiTheme.ACCENT_HOVER;
            int cx = x + w / 2;
            int cy = y + h / 2;
            // 王冠三尖与底座
            g.fill(cx - 5, cy - 4, cx - 3, cy + 2, gold);
            g.fill(cx - 1, cy - 5, cx + 1, cy + 2, gold);
            g.fill(cx + 3, cy - 4, cx + 5, cy + 2, gold);
            g.fill(cx - 5, cy + 1, cx + 5, cy + 4, gold);
            // 中央晶钻亮点
            g.fill(cx - 1, cy - 1, cx + 1, cy + 1, gem);
            g.fill(cx - 4, cy + 2, cx - 3, cy + 3, gem);
            g.fill(cx + 3, cy + 2, cx + 4, cy + 3, gem);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narration) {
            defaultButtonNarrationText(narration);
        }
    }
}
