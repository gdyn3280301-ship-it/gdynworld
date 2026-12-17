package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.ui.TextButton;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.ui.UiWindow;
import com.gaodynasty.gdynworld.internal.script.ScriptNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 脚本法杖编辑器采用 LDLib2 风格。左栏是可用脚本并提供搜索，右栏是已启用脚本。点左栏添加，支持重复挂载。点右栏移除，拖拽右栏调整顺序。编译失败的脚本标红，悬停显示错误，无法添加。
 */
public class ScriptEditorScreen extends Screen {
    private static final int W = 300;
    private static final int CONTENT_H = 224;
    /** 分类按钮（内置 / 外置）和分组按钮（模组 / 文件夹）两行占的高度。 */
    private static final int FILTER_H = 30;
    private static final int ROW = 13;
    private static final int PAD = 4;

    private final ScriptNet.OpenEditorPayload data;
    private final boolean building;
    /** NPC / 建筑的编辑器按「是不是建筑脚本」筛；世界脚本、区块脚本的列表服务端已经按种类筛好了。 */
    private final boolean byKind;
    private final List<ScriptNet.EditorRow> enabled;
    /** 打开时的启用列表（按顺序比，有差别才算有改动）。 */
    private final List<ScriptNet.EditorRow> initial;
    private TextButton saveButton;
    /** 正在问「有未保存的更改，确定关闭吗？」。 */
    private boolean confirming;
    private final List<int[]> confirmHits = new ArrayList<>();
    private UiWindow window;
    private EditBox search;
    private int dragIndex = -1;
    private double dragStartY;
    private boolean dragging;
    private int leftScroll;
    private int rightScroll;
    /** 左边看内置的还是外置的；分组（内置按模组，外置按文件夹），null = 全部。 */
    private boolean showBuiltin;
    @org.jetbrains.annotations.Nullable
    private String group;
    /** 外置时第二级：选中包里的文件夹（null = 全部）。 */
    private String sub;
    private List<String> subsShown = List.of();
    /** 上一帧画出来的分类、分组按钮（x0, y0, x1, y1, 种类：0 内置 1 外置 2 分组, 分组下标）。 */
    private final List<int[]> filterHits = new ArrayList<>();
    private List<String> groupsShown = List.of();

    public ScriptEditorScreen(ScriptNet.OpenEditorPayload data) {
        super(Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.title"));
        this.data = data;
        this.building = data.npcId() < 0;
        this.byKind = !ScriptNet.RULE_TARGET.equals(data.buildingType()) && !data.buildingType().startsWith(ScriptNet.CHUNK_TARGET)
                && !data.buildingType().startsWith(ScriptNet.PLAYER_TARGET);
        this.enabled = new ArrayList<>(data.current());
        this.initial = List.copyOf(data.current());
        this.showBuiltin = data.catalog().stream().noneMatch(e -> !e.builtin());   // 没有外置的就先看内置的
    }

    @Override
    protected void init() {
        Component title = ScriptNet.RULE_TARGET.equals(data.buildingType())
                ? Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.title_rule")
                : data.buildingType().startsWith(ScriptNet.PLAYER_TARGET)
                ? Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.title_player", data.targetName())
                : data.buildingType().startsWith(ScriptNet.CHUNK_TARGET)
                ? Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.title_chunk", data.targetName())
                : building
                ? Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.title_building", data.buildingType())
                : Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.title_npc", data.targetName());
        window = new UiWindow("script_editor", title, (width - W) / 2, (height - CONTENT_H) / 2 - UiWindow.TITLE_HEIGHT,
                W, CONTENT_H, false, false, true, true);
        window.setVisible(true);
        window.clampTo(width, height);
        search = new EditBox(font, 0, 0, 100, 12, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.search"));
        search.setHint(Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.search"));
        search.setBordered(false);
        search.setResponder(s -> leftScroll = 0);
        addRenderableWidget(search);
        saveButton = addRenderableWidget(new TextButton(0, 0, 60, 16, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.save"), this::save));
        addRenderableWidget(new TextButton(0, 0, 60, 16, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.cancel"), this::onClose));
    }

    /** 嵌在控制界面里时：关的时候回到控制界面（不关控制界面）。 */
    @org.jetbrains.annotations.Nullable
    private Runnable closer;

    public void closeWith(Runnable onClose) {
        this.closer = onClose;
    }

    private boolean dirty() {
        return !enabled.equals(initial);
    }

    /** 取消、关闭按钮、Esc：没改动直接走，有改动先问。 */
    @Override
    public void onClose() {
        if (dirty() && !confirming) {
            confirming = true;
            return;
        }
        close();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (confirming && keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            confirming = false;   // 确认框里按 Esc：继续编辑
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void close() {
        if (closer != null) {
            closer.run();
        } else {
            super.onClose();
        }
    }

    private void save() {
        if (!dirty()) {
            return;
        }
        PacketDistributor.sendToServer(new ScriptNet.SetScriptsPayload(data.npcId(), data.buildingType(), List.copyOf(enabled)));
        close();   // 保存了就直接关
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- 布局 ----

    private int colW() {
        return (window.contentWidth() - PAD * 3) / 2;
    }

    private int leftX() {
        return window.contentX() + PAD;
    }

    private int rightX() {
        return leftX() + colW() + PAD;
    }

    private int filterTop() {
        return window.contentY() + PAD + 16;
    }

    private int listTop() {
        return filterTop() + FILTER_H + (subRow() ? 15 : 0);
    }

    private int listBottom() {
        return window.contentY() + window.contentHeight() - PAD - 20;
    }

    private int visibleRows() {
        return (listBottom() - listTop() - 2) / ROW;
    }

    private List<ScriptNet.CatalogEntry> available() {
        String q = search.getValue().trim().toLowerCase(Locale.ROOT);
        List<ScriptNet.CatalogEntry> out = new ArrayList<>();
        for (ScriptNet.CatalogEntry e : data.catalog()) {
            boolean broken = !e.error().isEmpty();
            if (!broken && byKind && e.building() != building) {
                continue;
            }
            if (e.builtin() != showBuiltin || group != null && !group.equals(ScriptGroups.top(e.group()))
                    || sub != null && !sub.equals(ScriptGroups.sub(e.group()))) {
                continue;   // 不是这个分类、这个分组的
            }
            String shown = ScriptText.scriptName(e.name()).getString().toLowerCase(Locale.ROOT);
            if (q.isEmpty() || e.name().toLowerCase(Locale.ROOT).contains(q) || shown.contains(q)) {
                out.add(e);
            }
        }
        return out;
    }

    /** 当前分类下有哪些分组（按名字排）。 */
    private List<String> groups() {
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        for (ScriptNet.CatalogEntry e : data.catalog()) {
            if (e.builtin() == showBuiltin && (!byKind || e.building() == building || !e.error().isEmpty())) {
                out.add(ScriptGroups.top(e.group()));
            }
        }
        return List.copyOf(out);
    }

    /** 选中的包里有哪些文件夹。 */
    private List<String> subs() {
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        if (showBuiltin || group == null) return List.of();
        for (ScriptNet.CatalogEntry e : data.catalog()) {
            if (!e.builtin() && group.equals(ScriptGroups.top(e.group())) && (!byKind || e.building() == building || !e.error().isEmpty())) {
                out.add(ScriptGroups.sub(e.group()));
            }
        }
        return List.copyOf(out);
    }

    /** 第三行（文件夹）显示不显示：外置、选了包、包里不止根目录。 */
    private boolean subRow() {
        List<String> s = subs();
        return s.size() > 1 || s.size() == 1 && !s.get(0).isEmpty();
    }

    private int count(boolean builtin) {
        int n = 0;
        for (ScriptNet.CatalogEntry e : data.catalog()) {
            if (e.builtin() == builtin && (!byKind || e.building() == building || !e.error().isEmpty())) {
                n++;
            }
        }
        return n;
    }

    /** 分组的显示名：内置的是模组名（核心写「领主纪元」），外置的是文件夹（根目录写「根目录」）。 */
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

    private Component subName(String f) {
        return f.isEmpty() ? Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.group_root") : Component.literal(f + "/");
    }

    /** 画一个小按钮（分类、分组），记下点击区域。 */
    private int chip(GuiGraphics g, Component label, int x, int y, boolean on, int mouseX, int mouseY, int kind, int index, int maxX) {
        int w = Math.min(font.width(label) + 8, Math.max(0, maxX - x));
        if (w < 12) {
            return x;
        }
        boolean hot = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 12;
        UiDraw.button(g, x, y, w, 12, on ? UiTheme.ACCENT : hot ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON, on);
        g.drawString(font, font.plainSubstrByWidth(label.getString(), w - 6), x + 4, y + 2, on ? UiTheme.TEXT_ON_ACCENT : UiTheme.TEXT, false);
        filterHits.add(new int[] {x, y, x + w, y + 12, kind, index});
        return x + w + 2;
    }

    // ---- 绘制 ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(g);
        window.render(g, font, mouseX, mouseY);
        if (!window.isVisible()) {   // 点了窗口的 ×：有改动就先问（窗口留着）
            if (dirty()) {
                window.setVisible(true);
                confirming = true;
            } else {
                close();
                return;
            }
        }
        int lx = leftX(), rx = rightX(), cw = colW();
        int top = listTop(), bottom = listBottom();
        g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.available"), lx, window.contentY() + PAD + 4, UiTheme.TEXT_SUBTLE, false);
        g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.enabled", enabled.size()), rx, window.contentY() + PAD + 4, UiTheme.TEXT_SUBTLE, false);
        // 搜索框位于左列右上方。
        search.setX(lx + cw - 70);
        search.setY(window.contentY() + PAD + 4);
        search.setWidth(68);
        UiDraw.sunken(g, lx + cw - 72, window.contentY() + PAD + 1, 72, 13, UiTheme.WELL_DARK, 1.0F);

        UiDraw.sunken(g, lx, top, cw, bottom - top, UiTheme.WELL, 1.0F);
        UiDraw.sunken(g, rx, top, cw, bottom - top, UiTheme.WELL, 1.0F);

        // 左上：分类（内置 / 外置），下面一行分组（模组 / 文件夹）
        filterHits.clear();
        int fy = filterTop();
        int fx = chip(g, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.tab_builtin", count(true)), lx, fy, showBuiltin, mouseX, mouseY, 0, 0, lx + cw);
        chip(g, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.tab_external", count(false)), fx, fy, !showBuiltin, mouseX, mouseY, 1, 0, lx + cw);
        groupsShown = groups();
        int gx = chip(g, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.group_all"), lx, fy + 15, group == null, mouseX, mouseY, 2, -1, lx + cw);
        for (int i = 0; i < groupsShown.size(); i++) {
            gx = chip(g, groupName(groupsShown.get(i)), gx, fy + 15, groupsShown.get(i).equals(group), mouseX, mouseY, 2, i, lx + cw);
        }
        subsShown = subRow() ? subs() : List.of();
        if (!subsShown.isEmpty()) {
            int sx = chip(g, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.group_all"), lx + 6, fy + 30, sub == null, mouseX, mouseY, 3, -1, lx + cw);
            for (int i = 0; i < subsShown.size(); i++) {
                sx = chip(g, subName(subsShown.get(i)), sx, fy + 30, subsShown.get(i).equals(sub), mouseX, mouseY, 3, i, lx + cw);
            }
        }
        Component tooltip = null;
        List<FormattedCharSequence> tooltipLines = null;
        // 左：可用。
        List<ScriptNet.CatalogEntry> list = available();
        g.enableScissor(lx + 1, top + 1, lx + cw - 1, bottom - 1);
        for (int i = 0; i < list.size() - leftScroll && i < visibleRows(); i++) {
            ScriptNet.CatalogEntry e = list.get(i + leftScroll);
            int y = top + 2 + i * ROW;
            boolean hot = mouseX >= lx && mouseX < lx + cw && mouseY >= y && mouseY < y + ROW;
            boolean broken = !e.error().isEmpty();
            if (hot) {
                g.fill(lx + 1, y, lx + cw - 1, y + ROW, 0x30FFFFFF);
                tooltipLines = describe(e);
            }
            g.drawString(font, font.plainSubstrByWidth(ScriptText.scriptName(e.name()).getString(), cw - 22), lx + 5, y + 3,
                    broken ? 0xFFFF6A5F : UiTheme.TEXT, false);
            if (!broken) {
                g.drawString(font, "+", lx + cw - 10, y + 3, hot ? UiTheme.ACCENT_HOVER : UiTheme.TEXT_SUBTLE, false);
            }
        }
        g.disableScissor();

        // 右：启用 (拖转).
        int dropAt = dragging ? dropIndex(mouseY) : -1;
        g.enableScissor(rx + 1, top + 1, rx + cw - 1, bottom - 1);
        for (int i = 0; i < enabled.size() - rightScroll && i < visibleRows(); i++) {
            int index = i + rightScroll;
            var entry = enabled.get(index);
            String name = entry.name();
            int y = top + 2 + i * ROW;
            boolean hot = !dragging && mouseX >= rx && mouseX < rx + cw && mouseY >= y && mouseY < y + ROW;
            if (dragging && index == dragIndex) {
                g.fill(rx + 1, y, rx + cw - 1, y + ROW, 0x20FFFFFF);
            } else if (hot) {
                g.fill(rx + 1, y, rx + cw - 1, y + ROW, 0x30FFFFFF);
                ScriptNet.CatalogEntry e = find(name);
                tooltipLines = e != null ? describe(e) : List.of(Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.missing").getVisualOrderText());
            }
            boolean known = find(name) != null;
            g.drawString(font, (index + 1) + ". " + font.plainSubstrByWidth(ScriptText.scriptName(name).getString(), cw - 30), rx + 5, y + 3,
                    known ? UiTheme.TEXT : 0xFFFFB347, false);
            g.drawString(font, "×", rx + cw - 10, y + 3, hot ? 0xFFFF6A5F : UiTheme.TEXT_SUBTLE, false);
        }
        if (dropAt >= 0) {
            int y = top + 2 + (dropAt - rightScroll) * ROW;
            g.fill(rx + 2, y - 1, rx + cw - 2, y + 1, UiTheme.ACCENT);
        }
        g.disableScissor();

        // 按钮。
        int by = window.contentY() + window.contentHeight() - PAD - 16;
        renderables.stream().filter(r -> r instanceof TextButton).map(r -> (TextButton) r).forEach(b -> {
            boolean save = b.getMessage().getString().equals(Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.save").getString());
            b.setPosition(window.contentX() + window.contentWidth() - PAD - (save ? 124 : 60), by);
        });
        g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.hint"), window.contentX() + PAD, by + 4, UiTheme.TEXT_SUBTLE, false);

        saveButton.active = dirty();   // 没改动（或者改回原样）时保存置灰
        super.render(g, mouseX, mouseY, partialTick);
        if (confirming) {
            drawConfirm(g, mouseX, mouseY);
            return;
        }
        if (tooltipLines != null) {
            g.renderTooltip(font, tooltipLines, mouseX, mouseY);
        }
    }

    /** 「有未保存的更改，确定关闭吗？」：继续编辑 / 放弃更改。 */
    private void drawConfirm(GuiGraphics g, int mouseX, int mouseY) {
        confirmHits.clear();
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        g.fill(0, 0, width, height, 0x80000000);
        Component q = Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.unsaved");
        int w = Math.max(200, font.width(q) + 20), h = 52, x = (width - w) / 2, y = (height - h) / 2;
        UiDraw.raised(g, x, y, w, h, UiTheme.BODY, 1.0F);
        g.drawString(font, q, x + (w - font.width(q)) / 2, y + 10, UiTheme.TEXT, false);
        Component keep = Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.keep_editing");
        Component discard = Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.discard");
        int bw = 80, by = y + h - 22;
        button(g, keep, x + w / 2 - bw - 4, by, bw, mouseX, mouseY, 0);
        button(g, discard, x + w / 2 + 4, by, bw, mouseX, mouseY, 1);
        g.pose().popPose();
    }

    private void button(GuiGraphics g, Component label, int x, int y, int w, int mouseX, int mouseY, int kind) {
        boolean hot = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 16;
        UiDraw.button(g, x, y, w, 16, hot ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON, false);
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + 4, UiTheme.TEXT, false);
        confirmHits.add(new int[] {x, y, x + w, y + 16, kind});
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // 在 render() 中绘制，让窗口位于控件下方。
    }

    private List<FormattedCharSequence> describe(ScriptNet.CatalogEntry e) {
        List<FormattedCharSequence> lines = new ArrayList<>();
        lines.add(ScriptText.scriptName(e.name()).getVisualOrderText());
        if (!e.error().isEmpty()) {
            lines.add(Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.error").withStyle(net.minecraft.ChatFormatting.RED).getVisualOrderText());
            for (String line : e.error().split("\n")) {
                lines.addAll(font.split(Component.literal(line).withStyle(net.minecraft.ChatFormatting.RED), 260));
            }
            return lines;
        }
        if (e.effects().isEmpty()) {
            lines.add(Component.translatable("gui." + GdynWorld.MOD_ID + ".scripts.no_skills").withStyle(net.minecraft.ChatFormatting.GRAY).getVisualOrderText());
        }
        for (String id : e.effects()) {
            String key = e.name() + "." + id;
            lines.add(Component.literal("• ").append(ScriptText.skillName(key)).withStyle(net.minecraft.ChatFormatting.AQUA).getVisualOrderText());
            Component desc = ScriptText.skillDescription(key);
            if (desc != null) {
                lines.addAll(font.split(desc.copy().withStyle(net.minecraft.ChatFormatting.GRAY), 240));
            }
        }
        return lines;
    }

    @org.jetbrains.annotations.Nullable
    private ScriptNet.CatalogEntry find(String name) {
        for (ScriptNet.CatalogEntry e : data.catalog()) {
            if (e.name().equals(name) && e.error().isEmpty()) {
                return e;
            }
        }
        return null;
    }

    private int dropIndex(double mouseY) {
        int i = (int) Math.floor((mouseY - listTop() - 2 + ROW / 2.0) / ROW) + rightScroll;
        return Math.max(0, Math.min(enabled.size(), i));
    }

    // ---- 输入 ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (confirming) {   // 确认框开着：只认这两个按钮
            for (int[] hit : List.copyOf(confirmHits)) {
                if (mx >= hit[0] && mx < hit[2] && my >= hit[1] && my < hit[3]) {
                    click();
                    if (hit[4] == 0) {
                        confirming = false;   // 继续编辑
                    } else {
                        close();   // 放弃更改
                    }
                    return true;
                }
            }
            return true;
        }
        if (super.mouseClicked(mx, my, button)) {
            return true;
        }
        if (window.mouseClicked(mx, my, button)) {
            return true;
        }
        if (button != 0) {
            return false;
        }
        for (int[] hit : filterHits) {
            if (mx >= hit[0] && mx < hit[2] && my >= hit[1] && my < hit[3]) {
                if (hit[4] == 3) {
                    sub = hit[5] < 0 ? null : subsShown.get(hit[5]);
                } else if (hit[4] == 2) {
                    group = hit[5] < 0 ? null : groupsShown.get(hit[5]);
                    sub = null;
                } else {
                    showBuiltin = hit[4] == 0;
                    group = null;
                    sub = null;
                }
                leftScroll = 0;
                click();
                return true;
            }
        }
        int lx = leftX(), rx = rightX(), cw = colW(), top = listTop();
        if (my >= top && my < listBottom()) {
            int row = (int) ((my - top - 2) / ROW);
            if (mx >= lx && mx < lx + cw) {
                List<ScriptNet.CatalogEntry> list = available();
                int index = row + leftScroll;
                if (row >= 0 && row < visibleRows() && index < list.size() && list.get(index).error().isEmpty()) {
                    enabled.add(new ScriptNet.EditorRow(list.get(index).name()));
                    click();
                }
                return true;
            }
            if (mx >= rx && mx < rx + cw) {
                int index = row + rightScroll;
                if (row >= 0 && row < visibleRows() && index < enabled.size()) {
                    dragIndex = index;
                    dragStartY = my;
                    dragging = false;
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragIndex >= 0 && Math.abs(my - dragStartY) > 3) {
            dragging = true;
            return true;
        }
        if (window.mouseDragged(mx, my)) {
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (dragIndex >= 0) {
            if (dragging) {
                int to = dropIndex(my);
                var moved = enabled.remove(dragIndex);
                enabled.add(to > dragIndex ? to - 1 : to, moved);
            } else {
                // 按一下右边，没有拖动：× 删除它。
                int rx = rightX(), cw = colW();
                if (mx >= rx + cw - 16) {
                    enabled.remove(dragIndex);
                    click();
                }
            }
            dragIndex = -1;
            dragging = false;
            return true;
        }
        window.mouseReleased();
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int step = sy > 0 ? -1 : 1;
        if (mx < rightX()) {
            leftScroll = Math.max(0, Math.min(Math.max(0, available().size() - visibleRows()), leftScroll + step));
        } else {
            rightScroll = Math.max(0, Math.min(Math.max(0, enabled.size() - visibleRows()), rightScroll + step));
        }
        return true;
    }

    private static void click() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
