package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.GdynWorld;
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
import java.util.function.Supplier;

/**
 * GdynWorld 设置 (LDLib2-style window),来自暂停菜单或mod列表。每设定一行：左侧的标签，右侧的按钮(循环值)或文本字段。盘旋的行描述显示在底部。LLM 部分有一个“测试连接”按钮。
 */
public class GdynSettingsScreen extends Screen {
    private static final int W = 320;
    private static final int ROW = 20;
    private static final String P = "config.gdynworld.";

    /** 设置行：其语言键及其控制。 */
    private record Row(String key, AbstractWidget widget, @Nullable Component header, @Nullable Component label, @Nullable Component hint) {
        Row(String key, AbstractWidget widget, @Nullable Component header) {
            this(key, widget, header, null, null);
        }
    }

    @Nullable
    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private UiWindow window;
    private TextButton doneButton;

    public GdynSettingsScreen(@Nullable Screen parent) {
        super(Component.translatable("gui." + GdynWorld.MOD_ID + ".settings.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        rows.clear();
        cycle("basic_buttons", null, () -> Component.translatable(P + "basic_buttons." + lower(GdynClientConfig.basicButtons().name())),
                () -> GdynClientConfig.setBasicButtons(GdynClientConfig.basicButtons().next()));
        cycle("show_fps", null, () -> onOff(GdynClientConfig.showFps()), () -> GdynClientConfig.setShowFps(!GdynClientConfig.showFps()));
        Component barks = Component.translatable(P + "section.barks");
        cycle("bark_bubbles", barks, () -> onOff(GdynClientConfig.barkBubbles()),
                () -> GdynClientConfig.setBarkBubbles(!GdynClientConfig.barkBubbles()));
        cycle("bark_chat", null, () -> onOff(GdynClientConfig.barkChat()), () -> GdynClientConfig.setBarkChat(!GdynClientConfig.barkChat()));
        // 客户端脚本管理（开关、参数）：打开管理界面
        cycle("client_scripts", null, () -> Component.translatable(P + "client_scripts.open"),
                () -> minecraft.setScreen(new com.gaodynasty.gdynworld.internal.client.script.ClientScriptsScreen(this)));
        // 客户端脚本的参数：按脚本分组（脚本 ID），名字走脚本语言表，值存在本机
        String lastScript = null;
        for (var d : com.gaodynasty.gdynworld.internal.client.script.ClientScriptParams.all()) {
            Component header = null;
            if (!d.scriptId().equals(lastScript)) {
                lastScript = d.scriptId();
                String simple = d.scriptId().substring(d.scriptId().lastIndexOf('/') + 1);
                String script = d.scriptId().contains(":") ? d.scriptId().substring(d.scriptId().indexOf(':') + 1, d.scriptId().indexOf('/')) : simple;
                header = Component.translatable(P + "section.client_scripts", com.gaodynasty.gdynworld.internal.client.script.ScriptText.scriptName(script));
            }
            String label = d.param().label().isEmpty() ? "param." + d.scriptId().replace('/', '.').replace(':', '.') + "." + d.id() : d.param().label();
            TextButton b = new TextButton(0, 0, 120, 16, () -> d.isBoolean() ? onOff(d.get() > 0) : Component.literal(number(d.get())),
                    () -> com.gaodynasty.gdynworld.internal.client.script.ClientScriptParams.step(d), () -> false);
            rows.add(new Row(d.id(), addRenderableWidget(b), header,
                    com.gaodynasty.gdynworld.internal.client.script.ScriptText.get(label, d.id()),
                    d.isBoolean() ? null : Component.translatable(P + "client_param.range", number(d.param().min()), number(d.param().max()), number(d.param().stepSize()))));
        }

        int headers = (int) rows.stream().filter(r -> r.header() != null).count();
        int contentH = rows.size() * ROW + headers * 14 + 64;
        window = new UiWindow("gdyn_settings", title, (width - W) / 2, Math.max(4, (height - contentH) / 2 - UiWindow.TITLE_HEIGHT),
                W, contentH, false, false, true, true);
        window.setVisible(true);
        window.clampTo(width, height);
        doneButton = addRenderableWidget(new TextButton(0, 0, 60, 16, Component.translatable("gui.done"), this::onClose));
    }

    private void cycle(String key, @Nullable Component header, Supplier<Component> value, Runnable onClick) {
        TextButton b = new TextButton(0, 0, 120, 16, value, onClick, () -> false);
        rows.add(new Row(key, addRenderableWidget(b), header));
    }

    private static String number(double v) {
        return v == Math.rint(v) ? Long.toString((long) v) : String.format(Locale.ROOT, "%.2f", v);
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
            g.drawString(font, r.label() != null ? r.label() : Component.translatable(P + r.key()), x, y + 4, UiTheme.TEXT, false);
            AbstractWidget w = r.widget();
            if (w instanceof EditBox box) {
                UiDraw.sunken(g, right - box.getWidth() - 2, y + 1, box.getWidth() + 2, 16, UiTheme.WELL_DARK, 1.0F);
                box.setPosition(right - box.getWidth() + 2, y + 5);
                box.setBordered(false);
            } else {
                w.setPosition(right - w.getWidth(), y);
            }
            if (mouseY >= y && mouseY < y + ROW && mouseX >= window.contentX() && mouseX < window.contentX() + window.contentWidth()) {
                hint = r.label() != null ? r.hint() : Component.translatable(P + r.key() + ".desc");
            }
            y += ROW;
        }
        doneButton.setPosition(right - 60, window.contentY() + window.contentHeight() - 20);
        if (hint != null) {
            g.drawWordWrap(font, hint, x, y + 22, right - x - 66, UiTheme.TEXT_SUBTLE);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // 引自render()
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
