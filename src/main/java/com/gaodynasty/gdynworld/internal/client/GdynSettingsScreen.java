package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.bark.Barks;
import com.gaodynasty.gdynworld.internal.client.ui.TextButton;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.ui.UiWindow;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * GdynWorld settings (LDLib2-style window), from the pause menu or the mod list. One row per
 * setting: a label on the left, a button (cycles values) or a text field on the right; the hovered
 * row's description shows at the bottom. The LLM section has a "test connection" button.
 */
public class GdynSettingsScreen extends Screen {
    private static final int W = 320;
    private static final int ROW = 20;
    private static final String P = "config.gdynworld.";

    /** A setting row: its lang key and its control. */
    private record Row(String key, AbstractWidget widget, @Nullable Component header) {}

    @Nullable
    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private UiWindow window;
    private TextButton testButton;
    private TextButton doneButton;
    private Component testResult = Component.empty();
    private int testColor = UiTheme.TEXT_SUBTLE;

    public GdynSettingsScreen(@Nullable Screen parent) {
        super(Component.translatable("gui." + GdynWorld.MOD_ID + ".settings.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        rows.clear();
        cycle("basic_buttons", null, () -> Component.translatable(P + "basic_buttons." + lower(GdynClientConfig.basicButtons().name())),
                () -> GdynClientConfig.setBasicButtons(GdynClientConfig.basicButtons().next()));
        Component barks = Component.translatable(P + "section.barks");
        cycle("bark_bubbles", barks, () -> onOff(GdynClientConfig.barkBubbles()),
                () -> GdynClientConfig.setBarkBubbles(!GdynClientConfig.barkBubbles()));
        cycle("bark_chat", null, () -> onOff(GdynClientConfig.barkChat()), () -> GdynClientConfig.setBarkChat(!GdynClientConfig.barkChat()));
        cycle("bark_frequency", null, () -> Component.translatable(P + "bark_frequency." + lower(GdynClientConfig.barkFrequency().name())),
                () -> GdynClientConfig.setBarkFrequency(GdynClientConfig.barkFrequency().next()));
        Component llm = Component.translatable(P + "section.llm");
        cycle("llm_enabled", llm, () -> onOff(GdynClientConfig.llmEnabled()), () -> GdynClientConfig.setLlmEnabled(!GdynClientConfig.llmEnabled()));
        cycle("llm_api", null, () -> Component.translatable(P + "llm_api." + lower(GdynClientConfig.llmApi().name())),
                () -> GdynClientConfig.setLlmApi(GdynClientConfig.llmApi().next()));
        text("llm_url", GdynClientConfig.llmUrl(), GdynClientConfig::setLlmUrl, false);
        text("llm_model", GdynClientConfig.llmModel(), GdynClientConfig::setLlmModel, false);
        text("llm_key", GdynClientConfig.llmKey(), GdynClientConfig::setLlmKey, true);

        int headers = (int) rows.stream().filter(r -> r.header() != null).count();
        int contentH = rows.size() * ROW + headers * 14 + 64;
        window = new UiWindow("gdyn_settings", title, (width - W) / 2, Math.max(4, (height - contentH) / 2 - UiWindow.TITLE_HEIGHT),
                W, contentH, false, false, true, true);
        window.setVisible(true);
        window.clampTo(width, height);
        testButton = addRenderableWidget(new TextButton(0, 0, 90, 16, Component.translatable(P + "llm_test"), this::test));
        doneButton = addRenderableWidget(new TextButton(0, 0, 60, 16, Component.translatable("gui.done"), this::onClose));
    }

    private void cycle(String key, @Nullable Component header, Supplier<Component> value, Runnable onClick) {
        TextButton b = new TextButton(0, 0, 120, 16, value, onClick, () -> false);
        rows.add(new Row(key, addRenderableWidget(b), header));
    }

    private void text(String key, String value, Consumer<String> onChange, boolean secret) {
        EditBox box = new EditBox(font, 0, 0, 150, 14, Component.translatable(P + key));
        box.setMaxLength(512);
        box.setValue(value);
        if (secret) {
            box.setFormatter((s, start) -> FormattedCharSequence.forward("*".repeat(s.length()), net.minecraft.network.chat.Style.EMPTY));
        }
        box.setResponder(onChange);
        rows.add(new Row(key, addRenderableWidget(box), null));
    }

    private void test() {
        if (!com.gaodynasty.gdynworld.internal.client.bark.LlmClient.configured()) {
            testResult = Component.translatable(P + "llm_test.not_set");
            testColor = 0xFFFFB347;
            return;
        }
        testResult = Component.translatable(P + "llm_test.running");
        testColor = UiTheme.TEXT_SUBTLE;
        Barks.testConnection().whenComplete((reply, error) -> minecraft.execute(() -> {
            if (error != null) {
                Throwable cause = error.getCause() != null ? error.getCause() : error;
                testResult = Component.translatable(P + "llm_test.failed", String.valueOf(cause.getMessage()));
                testColor = 0xFFFF6A5F;
            } else {
                testResult = Component.translatable(P + "llm_test.ok", reply);
                testColor = 0xFF8BE08B;
            }
        }));
    }

    private static Component onOff(boolean on) {
        return Component.translatable(on ? "options.on" : "options.off");
    }

    private static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(g);
        window.render(g, font, mouseX, mouseY);
        if (!window.isVisible()) {
            onClose();
            return;
        }
        int x = window.contentX() + 8, right = window.contentX() + window.contentWidth() - 8;
        int y = window.contentY() + 6;
        Component hint = null;
        for (Row r : rows) {
            if (r.header() != null) {
                y += 4;
                g.drawString(font, r.header(), x, y, UiTheme.ACCENT_HOVER, false);
                g.fill(x, y + 10, right, y + 11, UiTheme.BEVEL_DARK);
                y += 10;
            }
            g.drawString(font, Component.translatable(P + r.key()), x, y + 4, UiTheme.TEXT, false);
            AbstractWidget w = r.widget();
            if (w instanceof EditBox box) {
                UiDraw.sunken(g, right - box.getWidth() - 2, y + 1, box.getWidth() + 2, 16, UiTheme.WELL_DARK, 1.0F);
                box.setPosition(right - box.getWidth() + 2, y + 5);
                box.setBordered(false);
            } else {
                w.setPosition(right - w.getWidth(), y);
            }
            if (mouseY >= y && mouseY < y + ROW && mouseX >= window.contentX() && mouseX < window.contentX() + window.contentWidth()) {
                hint = Component.translatable(P + r.key() + ".desc");
            }
            y += ROW;
        }
        testButton.setPosition(x, y + 2);
        g.drawString(font, font.plainSubstrByWidth(testResult.getString(), right - x - 96), x + 96, y + 6, testColor, false);
        doneButton.setPosition(right - 60, window.contentY() + window.contentHeight() - 20);
        if (hint != null) {
            g.drawWordWrap(font, hint, x, y + 22, right - x - 66, UiTheme.TEXT_SUBTLE);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // drawn in render()
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        return super.mouseClicked(mx, my, button) || window.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        return window.mouseDragged(mx, my) || super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        window.mouseReleased();
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
