package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.uikit.window.FloatingPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * 客户端脚本管理：本机的客户端脚本按「内置（按模组）/ 本机外置（按文件夹）」分开列，每个可以开关（记在本机），
 * 下面列出它的 {@code @Param} 参数，点一下改值。开关只重新 init，不重编。
 * 在控制界面里作为子界面打开（工具栏按钮），也可以从 Esc → 领主纪元设置打开。
 */
public class ClientScriptsScreen extends Screen {
    private static final int W = 300;
    private static final int H = 220;
    private static final int ROW = 12;
    private static final int PAD = 4;

    @Nullable
    private final Screen parent;
    @Nullable
    private Runnable closer;
    private FloatingPanel window;
    private boolean showBuiltin = true;
    @Nullable
    private String group;
    private String sub;
    private List<String> subs = List.of();
    private int scroll;
    /** 上一帧的点击区域：x0, y0, x1, y1, 种类（0 内置 1 外置 2 分组 3 开关 4 参数）, 下标。 */
    private final List<int[]> hits = new ArrayList<>();
    private List<String> groups = List.of();
    private List<ClientScripts.Info> rows = List.of();
    private List<ClientScriptParams.Def> params = List.of();
    private int contentHeight;

    public ClientScriptsScreen(@Nullable Screen parent) {
        super(Component.translatable("gui." + GdynWorld.MOD_ID + ".client_scripts.title"));
        this.parent = parent;
    }

    /** 嵌在控制界面里时：关的时候回到控制界面。 */
    public void closeWith(Runnable onClose) {
        this.closer = onClose;
    }

    @Override
    protected void init() {
        window = new FloatingPanel("client_scripts", title, (width - W) / 2, (height - H) / 2 - FloatingPanel.TITLE_HEIGHT, W, H,
                false, false, true, true);
        window.setVisible(true);
        window.clampTo(width, height);
    }

    @Override
    public void onClose() {
        if (closer != null) {
            closer.run();
        } else {
            Minecraft.getInstance().setScreen(parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    }

    private Component groupName(String g) {
        if (showBuiltin) {
            if (g.equals("core")) {
                return Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.group_core");
            }
            return net.neoforged.fml.ModList.get().getModContainerById(g).map(c -> Component.literal(c.getModInfo().getDisplayName()))
                    .orElse(Component.literal(g));
        }
        return Component.literal(g);   // 外置第一级：包 ID
    }

    private int chip(GuiGraphics g, Component label, int x, int y, boolean on, int mouseX, int mouseY, int kind, int index, int maxX) {
        int w = Math.min(font.width(label) + 8, Math.max(0, maxX - x));
        if (w < 12) {
            return x;
        }
        boolean hot = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 12;
        UiDraw.button(g, x, y, w, 12, on ? UiTheme.ACCENT : hot ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON, on);
        g.drawString(font, font.plainSubstrByWidth(label.getString(), w - 6), x + 4, y + 2, on ? UiTheme.TEXT_ON_ACCENT : UiTheme.TEXT, false);
        hits.add(new int[] {x, y, x + w, y + 12, kind, index});
        return x + w + 2;
    }

    /** 脚本的显示名：脚本名走脚本语言表，类名不是 Client 的时候写在后面。 */
    private Component scriptName(String id) {
        String rel = id.substring(id.indexOf(':') + 1);
        String cls = rel.substring(rel.lastIndexOf('/') + 1);
        String path = rel.contains("/") ? rel.substring(0, rel.lastIndexOf('/')) : rel;
        String script = path.substring(path.lastIndexOf('/') + 1);
        Component name = ScriptText.scriptName(script);
        return cls.equals("Client") || cls.equals(script) ? name : name.copy().append(" · " + cls);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(g);
        window.render(g, font, mouseX, mouseY);
        if (!window.isVisible()) {
            onClose();
            return;
        }
        hits.clear();
        int x = window.contentX() + PAD, w = window.contentWidth() - PAD * 2, top = window.contentY() + PAD;
        List<ClientScripts.Info> all = ClientScripts.list();
        long builtin = all.stream().filter(ClientScripts.Info::builtin).count();
        int cx = chip(g, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.tab_builtin", builtin), x, top, showBuiltin, mouseX, mouseY, 0, 0, x + w);
        chip(g, Component.translatable("gui." + GdynWorld.MOD_ID + ".client_scripts.tab_local", all.size() - builtin), cx, top, !showBuiltin,
                mouseX, mouseY, 1, 0, x + w);
        TreeSet<String> gs = new TreeSet<>();
        all.stream().filter(i -> i.builtin() == showBuiltin).forEach(i -> gs.add(ScriptGroups.top(i.group())));
        groups = List.copyOf(gs);
        int gx = chip(g, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.group_all"), x, top + 15, group == null, mouseX, mouseY, 2, -1, x + w);
        for (int i = 0; i < groups.size(); i++) {
            gx = chip(g, groupName(groups.get(i)), gx, top + 15, groups.get(i).equals(group), mouseX, mouseY, 2, i, x + w);
        }
        TreeSet<String> ss = new TreeSet<>();
        if (!showBuiltin && group != null) {
            all.stream().filter(i -> !i.builtin() && group.equals(ScriptGroups.top(i.group()))).forEach(i -> ss.add(ScriptGroups.sub(i.group())));
        }
        subs = ss.size() > 1 || ss.size() == 1 && !ss.first().isEmpty() ? List.copyOf(ss) : List.of();
        if (!subs.isEmpty()) {
            int sx = chip(g, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.group_all"), x + 6, top + 30, sub == null, mouseX, mouseY, 5, -1, x + w);
            for (int i = 0; i < subs.size(); i++) {
                String f = subs.get(i);
                sx = chip(g, f.isEmpty() ? Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.group_root") : Component.literal(f + "/"),
                        sx, top + 30, f.equals(sub), mouseX, mouseY, 5, i, x + w);
            }
        }
        int listTop = top + 31 + (subs.isEmpty() ? 0 : 15), listBottom = window.contentY() + window.contentHeight() - PAD;
        UiDraw.sunken(g, x, listTop, w, listBottom - listTop, UiTheme.WELL, 1.0F);
        rows = all.stream().filter(i -> i.builtin() == showBuiltin && (group == null || group.equals(ScriptGroups.top(i.group())))
                && (sub == null || sub.equals(ScriptGroups.sub(i.group())))).toList();
        params = ClientScriptParams.all();
        g.enableScissor(x + 1, listTop + 1, x + w - 1, listBottom - 1);
        int y = listTop + 3 - scroll;
        if (rows.isEmpty()) {
            g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".client_scripts.none"), x + 5, y, UiTheme.TEXT_SUBTLE, false);
        }
        for (int r = 0; r < rows.size(); r++) {
            ClientScripts.Info info = rows.get(r);
            g.drawString(font, font.plainSubstrByWidth(scriptName(info.id()).getString(), w - 50), x + 5, y + 2,
                    info.enabled() ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE, false);
            Component state = Component.translatable("gui." + GdynWorld.MOD_ID + (info.enabled() ? ".client_scripts.on" : ".client_scripts.off"));
            chip(g, state, x + w - 34, y, info.enabled(), mouseX, mouseY, 3, r, x + w - 2);
            y += ROW + 2;
            for (int p = 0; p < params.size(); p++) {
                var d = params.get(p);
                if (!d.scriptId().equals(info.id())) {
                    continue;
                }
                String label = d.param().label().isEmpty() ? "param." + d.scriptId().replace('/', '.').replace(':', '.') + "." + d.id() : d.param().label();
                String value = d.isBoolean() ? Component.translatable("gui." + GdynWorld.MOD_ID + (d.get() > 0 ? ".client_scripts.on" : ".client_scripts.off")).getString()
                        : d.param().kind() == 2 ? d.text() : trim(d.get());
                boolean hot = mouseX >= x + 12 && mouseX < x + w - 2 && mouseY >= y && mouseY < y + ROW;
                if (hot) {
                    g.fill(x + 12, y, x + w - 2, y + ROW, 0x30FFFFFF);
                }
                g.drawString(font, font.plainSubstrByWidth(ScriptText.get(label, d.id()).getString(), w - 70), x + 14, y + 2, UiTheme.TEXT_SUBTLE, false);
                g.drawString(font, value, x + w - 8 - font.width(value), y + 2, UiTheme.ACCENT_HOVER, false);
                hits.add(new int[] {x + 12, y, x + w - 2, y + ROW, 4, p});
                y += ROW;
            }
        }
        contentHeight = y + scroll - listTop;
        g.disableScissor();
        super.render(g, mouseX, mouseY, partialTick);
    }

    private static String trim(double v) {
        return v == Math.rint(v) ? Long.toString((long) v) : String.format(java.util.Locale.ROOT, "%.2f", v);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (window.mouseClicked(mx, my, button)) {
            return true;
        }
        if (button != 0) {
            return false;
        }
        for (int[] hit : List.copyOf(hits)) {
            if (mx < hit[0] || mx >= hit[2] || my < hit[1] || my >= hit[3]) {
                continue;
            }
            switch (hit[4]) {
                case 0, 1 -> {
                    showBuiltin = hit[4] == 0;
                    group = null;
                    sub = null;
                    scroll = 0;
                }
                case 2 -> {
                    group = hit[5] < 0 ? null : groups.get(hit[5]);
                    sub = null;
                    scroll = 0;
                }
                case 5 -> {
                    sub = hit[5] < 0 ? null : subs.get(hit[5]);
                    scroll = 0;
                }
                case 3 -> {
                    var info = rows.get(hit[5]);
                    ClientScripts.setEnabled(info.id(), !info.enabled());
                }
                case 4 -> ClientScriptParams.step(params.get(hit[5]));
                default -> {
                }
            }
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            return true;
        }
        return false;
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
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int view = window.contentHeight() - 31 - PAD * 2;
        scroll = Math.max(0, Math.min(Math.max(0, contentHeight - view), scroll - (int) Math.signum(sy) * ROW * 2));
        return true;
    }
}
