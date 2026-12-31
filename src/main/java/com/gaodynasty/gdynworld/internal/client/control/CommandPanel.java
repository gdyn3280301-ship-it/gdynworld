package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.api.ui.Cursor;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.npc.NpcStatDraw;
import com.gaodynasty.gdynworld.internal.client.ui.CommandButton;
import com.gaodynasty.gdynworld.internal.client.uikit.window.UiCursor;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcons;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.ui.UiToolbar;
import com.gaodynasty.gdynworld.internal.client.uikit.window.FloatingPanel;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * 控制模式的单位窗口（能移动、拉大小、折叠、关闭）。
 * <ul>
 * <li>左边：一个 NPC →肖像 (点击 = 打开其详细视图),名称，水平，当前行动，统计条。几个 →肖像网与健康条 (点击一个 = 选择它).</li>
 * <li>你拖拉的两个井间的高度差距 left/right.</li>
 * <li>右侧：指令按钮，重排到其宽度。</li>
 * </ul>
 * 鼠标悬停在头像上时，在世界中勾勒该 NPC 的轮廓。
 */
final class CommandPanel implements ControlWindow {
    private static final int DEFAULT_WIDTH = 380;
    private static final int SCROLL_STEP = 12;
    private static final int DEFAULT_CONTENT_HEIGHT = 54;
    private static final int GAP_ABOVE_TOOLBAR = 2;
    private static final int WELL_INSET = 2;
    private static final int PADDING = 5;
    private static final int SPLITTER = 4;

    private static final int BUTTON = 20;
    private static final int BUTTON_GAP = 2;
    private static final int MIN_RIGHT = BUTTON + PADDING * 2;
    private static final int MIN_LEFT = 90;

    private static final int PORTRAIT = 36;
    private static final int TILE_W = 17;
    private static final int TILE_H = 19;

    /** 指令的宽度很好，记得会议。 */
    private static int rightWidth = 6 * BUTTON + 5 * BUTTON_GAP + PADDING * 2;

    /** 左井卷轴(像素)和右井卷轴(按键行),上面摆放的是最后一个框。 */
    private int leftScroll;
    /** 上一帧实测的左栏内容高度（参数、条、职位行都画完才知道）：滚动范围和滚动条都按它算。 */
    private int leftMeasured;
    private int leftContent;
    private int rightRowScroll;
    private int rightRows;
    private int rightVisibleRows = 1;
    /** 最后绘制的井直角 (x0, y0, x1, y1):击中测试只在它们内计算。 */
    private final int[] leftWell = new int[4];
    private final int[] rightWell = new int[4];

    private static boolean inside(int[] r, double mx, double my) {
        return mx >= r[0] && mx < r[2] && my >= r[1] && my < r[3];
    }

    private record Hit(int x0, int y0, int x1, int y1, int npcId, boolean portrait) {
        boolean contains(double mx, double my) {
            return mx >= x0 && mx < x1 && my >= y0 && my < y1;
        }
    }

    private final FloatingPanel window;
    /** 命令格按钮（选 NPC 时 / 选建筑时）：客户端脚本登记的（{@code ClientUi.command}），版本变了重建。 */
    private List<CommandButton> commands = List.of();
    private List<CommandButton> buildingCommands = List.of();
    private int commandsVersion = -1;
    private final List<Hit> hits = new ArrayList<>();

    /** 建筑物的砖瓦(居民-1)或建筑景观中的居民面孔。 */
    private record BHit(int x0, int y0, int x1, int y1, java.util.UUID building, int resident) {
        boolean contains(double mx, double my) {
            return mx >= x0 && mx < x1 && my >= y0 && my < y1;
        }
    }

    private final List<BHit> buildingHits = new ArrayList<>();
    /** 单个单位 / 建筑的脚本参数（左边属性栏下半部分）。 */
    private final ParamPanel params = new ParamPanel();
    /** 这一帧左边内容画到的底边（算滚动用）。 */
    private int leftBottom;
    private static final java.util.Map<net.minecraft.resources.ResourceLocation, net.minecraft.world.item.ItemStack> ICONS = new java.util.HashMap<>();

    static void evictSelected() {
        ControlSelection.buildingViews().forEach(v -> ControlCommands.leave(v.id(), -1));
    }

    static void demolishSelected() {
        ControlSelection.buildingViews().forEach(v -> ControlCommands.buildingAction(
                com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.DEMOLISH, v.id(), 0));
    }

    /** 技能槽快捷键：为选择(如果任何单位可以)投出显示的{@code slot}-th技能。 */
    /** 技能键只给能点的技能（被动的不占键）：第 slot 个能点的技能。 */
    boolean castSlot(int slot) {
        List<SkillGroup> groups = currentGroups();
        for (int i = 0; i < groups.size(); i++) {
            if (keySlot(groups, i) == slot) {
                cast(groups.get(i));
                return true;
            }
        }
        return false; // 这个键下面没有技能：让这个键去做它别的事
    }

    /** 第 index 个技能用第几个技能键；被动技能返回 -1（不占键）。 */
    private static int keySlot(List<SkillGroup> groups, int index) {
        if (groups.get(index).passive()) {
            return -1;
        }
        int slot = 0;
        for (int i = 0; i < index; i++) {
            if (!groups.get(i).passive()) {
                slot++;
            }
        }
        return slot;
    }

    /** 现在选中的东西的技能：选着建筑就是建筑的，否则是 NPC 的。 */
    private static List<SkillGroup> currentGroups() {
        boolean building = ControlSelection.hasBuildings();
        if (!building && ControlSelection.ids().isEmpty()) {
            return List.of();
        }
        return com.gaodynasty.gdynworld.internal.script.ScriptNet.clientGroups().stream()
                .filter(group -> group.building() == building)
                .map(group -> {
                    var skill = group.skill();
                    return new SkillGroup(skill.key(), skill.passive() && !skill.manual(), group.totalCount(),
                            group.readyCount(), skill.usable(), skill.cooldownLeft(), skill.cooldownTotal(),
                            skill.reason(), skill.costs(), skill.targetType(), skill.range(), skill.color(),
                            building, skill.modes(), skill.reticle(), skill.selection(), skill.timedCooldown(), skill.tags());
                }).toList();
    }

    /** 点技能（按钮或快捷键）：要选目标的进入瞄准，否则马上放。都放不了就直接提示原因，不进瞄准。 */
    private static void cast(SkillGroup group) {
        if (!group.canCast()) {
            ControlToasts.local(!group.reason().isEmpty() ? group.reason()
                    : group.cooldownLeft() > 0 ? "gui.gdynworld.skill.cooling" : "gui.gdynworld.skill.unavailable");
            return;
        }
        ControlTargeting.reticle = group.reticle();
        ControlTargeting.begin(group.key(), group.target(), group.range(), group.color(), group.byBuildings(), group.modes(), group.selection());
    }

    /** 将所选建筑从管理系统移除，保留世界中的方块。 */
    static void abandonSelected() {
        ControlSelection.buildingViews().forEach(v -> ControlCommands.buildingAction(
                com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.ABANDON, v.id(), 0));
        ControlSelection.clear();
    }

    private List<CommandButton> active() {
        refreshCommands();
        return ControlSelection.hasBuildings() ? buildingCommands : commands;
    }

    /** 按脚本登记的命令格按钮重建（脚本改了才重建）。 */
    private void refreshCommands() {
        int v = com.gaodynasty.gdynworld.api.script.client.ClientUi.toolsVersion();
        if (v == commandsVersion) {
            return;
        }
        commandsVersion = v;
        commands = build(com.gaodynasty.gdynworld.api.script.client.ClientUi.For.UNITS);
        buildingCommands = build(com.gaodynasty.gdynworld.api.script.client.ClientUi.For.BUILDINGS);
    }

    private static List<CommandButton> build(com.gaodynasty.gdynworld.api.script.client.ClientUi.For when) {
        List<CommandButton> out = new ArrayList<>();
        for (var c : com.gaodynasty.gdynworld.api.script.client.ClientUi.commands(when)) {
            var action = c.action() != null ? com.gaodynasty.gdynworld.api.script.client.ClientUi.action(c.action()) : null;
            Runnable press = action != null ? action.run() : c.onClick() != null ? c.onClick() : () -> {};
            BooleanSupplier on = action != null ? action.on() : c.on() != null ? c.on() : () -> false;
            java.util.function.Supplier<Component> key = action != null && action.key() != null
                    ? () -> shortKey(action.key()) : Component::empty;
            out.add(new CommandButton(0, 0, BUTTON, PixelIcons.BY_ID.get(c.icon()), c.label(), key, () -> {
                try {
                    press.run();
                } catch (Throwable ignored) {
                }
            }, () -> {
                try {
                    return on.getAsBoolean();
                } catch (Throwable t) {
                    return false;
                }
            }).withItem(c.item()));
        }
        return out;
    }
    private final IntConsumer onOpenView;
    private boolean draggingSplitter;
    private double splitterGrab;
    private int splitterStart;

    /** 命令格按钮由客户端脚本登记（{@code ClientUi.command}），绑的界面动作由控制界面登记。 */
    CommandPanel(int screenWidth, int screenHeight, IntConsumer onOpenView) {
        this.onOpenView = onOpenView;
        int totalHeight = FloatingPanel.TITLE_HEIGHT + DEFAULT_CONTENT_HEIGHT + FloatingPanel.BORDER;
        window = new FloatingPanel("units", Component.empty(),
                (screenWidth - DEFAULT_WIDTH) / 2, screenHeight - UiToolbar.HEIGHT - GAP_ABOVE_TOOLBAR - totalHeight,
                DEFAULT_WIDTH, DEFAULT_CONTENT_HEIGHT, true, true, true, true);
        window.clampTo(screenWidth, screenHeight);
    }

    /** 转过井来，井里卷着一个井(老鼠下面的井), */
    @Override
    public boolean mouseScrolled(double mx, double my, double amount) {
        if (!window.isOpen()) {
            return window.contains(mx, my);
        }
        if (inside(leftWell, mx, my)) {
            int max = Math.max(0, leftContent - (leftWell[3] - leftWell[1]));
            leftScroll = Mth.clamp(leftScroll - (int) Math.signum(amount) * SCROLL_STEP, 0, max);
        } else if (inside(rightWell, mx, my)) {
            rightRowScroll = Mth.clamp(rightRowScroll - (int) Math.signum(amount), 0, Math.max(0, rightRows - rightVisibleRows));
        }
        return window.contains(mx, my);
    }

    @Override
    public FloatingPanel window() {
        return window;
    }

    /** 对修改键 ("Ctrl", "Alt", "Shft") 的短快捷键标签。其他键如绑定。 */
    private static Component shortKey(net.minecraft.client.KeyMapping mapping) {
        String s = switch (mapping.getKey().getValue()) {
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_CONTROL, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_CONTROL -> "Ctrl";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_ALT, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_ALT -> "Alt";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT -> "Shft";
            default -> null;
        };
        return s != null ? Component.literal(s) : mapping.getTranslatedKeyMessage();
    }

    boolean isInteracting() {
        return window.isInteracting() || draggingSplitter || params.isDragging();
    }

    /** NPC 图像位于线索下，或 -1. */
    /** 指着左栏里的建筑格或住户头像：那座建筑（I 优先打开它）。 */
    @org.jetbrains.annotations.Nullable
    java.util.UUID hoveredBuilding(double mx, double my) {
        if (!window.isOpen() || !inside(leftWell, mx, my)) {
            return null;
        }
        for (BHit hit : buildingHits) {
            if (hit.contains(mx, my)) {
                return hit.building;
            }
        }
        return null;
    }

    int hoveredNpcId(double mx, double my) {
        if (!window.isOpen()) {
            return -1;
        }
        if (!inside(leftWell, mx, my)) {
            return -1;
        }
        for (Hit hit : hits) {
            if (hit.contains(mx, my)) {
                return hit.npcId;
            }
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (window.mouseClicked(mx, my, button)) {
            return true;
        }
        if (!window.isOpen()) {
            return window.contains(mx, my);
        }
        if (inside(rightWell, mx, my)) {
            for (CommandButton b : active()) {
                if (b.mouseClicked(mx, my, button)) {
                    return true;
                }
            }
            if (button == 0 && clickSkill(mx, my)) {
                return true;
            }
        }
        if (inside(leftWell, mx, my) && params.mouseClicked(mx, my, button)) {
            return true;
        }
        if ((button == 0 || button == 1) && inside(leftWell, mx, my)) {
            for (BHit hit : buildingHits) {
                if (hit.contains(mx, my) && (button == 0 || hit.resident >= 0)) {
                    if (hit.resident >= 0) {
                        ControlCommands.leave(hit.building, hit.resident, button == 1);   // 右键：换职位
                    } else {
                        ControlSelection.selectBuilding(hit.building);
                    }
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    return true;
                }
            }
        }
        if (button == 0 && onSplitter(mx, my)) {
            draggingSplitter = true;
            splitterGrab = mx;
            splitterStart = rightWidth;
            return true;
        }
        if (button == 0 && inside(leftWell, mx, my)) {
            for (Hit hit : hits) {
                if (hit.contains(mx, my) && Minecraft.getInstance().level != null
                        && Minecraft.getInstance().level.getEntity(hit.npcId) instanceof GdynNpc npc) {
                    if (hit.portrait) {
                        onOpenView.accept(npc.getId()); // 大肖像：打开这个单元的细节视图
                    } else {
                        ControlSelection.selectOnly(npc);
                    }
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    return true;
                }
            }
        }
        return window.contains(mx, my);
    }

    @Override
    public boolean mouseDragged(double mx, double my) {
        if (draggingSplitter) {
            rightWidth = clampRight(splitterStart - (int) Math.round(mx - splitterGrab));
            return true;
        }
        if (params.mouseDragged(mx, my)) {
            return true;
        }
        return window.mouseDragged(mx, my);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        for (CommandButton b : active()) {
            b.mouseReleased(mx, my, button);
        }
        boolean was = draggingSplitter | params.mouseReleased();
        draggingSplitter = false;
        return window.mouseReleased() || was;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        hits.clear();
        List<GdynNpc> npcs = ControlSelection.npcs();
        List<com.gaodynasty.gdynworld.internal.building.ClientBuildings.View> selectedBuildings = ControlSelection.buildingViews();
        if (!selectedBuildings.isEmpty()) {
            window.setTitle(selectedBuildings.size() == 1
                    ? Component.translatable("gui." + GdynWorld.MOD_ID + ".window.building")
                    : Component.translatable("gui." + GdynWorld.MOD_ID + ".window.buildings_n", selectedBuildings.size()));
        } else {
            window.setTitle(npcs.size() <= 1
                    ? Component.translatable("gui." + GdynWorld.MOD_ID + ".window.unit")
                    : Component.translatable("gui." + GdynWorld.MOD_ID + ".window.units", npcs.size()));
        }
        window.render(g, font, mouseX, mouseY);
        if (!window.isOpen()) {
            return;
        }

        int cx = window.contentX(), cy = window.contentY();
        int cw = window.contentWidth(), ch = window.contentHeight();
        int sx = splitterX();
        int wellTop = cy + WELL_INSET, wellBottom = cy + ch - WELL_INSET;

        // 并排放置两个凹槽，中间的缝隙用作分隔条。
        int leftX = cx + WELL_INSET;
        UiDraw.sunken(g, leftX, wellTop, sx - leftX, wellBottom - wellTop, UiTheme.WELL, 1.0F);
        int rightX = sx + SPLITTER;
        UiDraw.sunken(g, rightX, wellTop, cx + cw - WELL_INSET - rightX, wellBottom - wellTop, UiTheme.WELL, 1.0F);
        boolean hot = draggingSplitter || onSplitter(mouseX, mouseY);
        if (hot) {
            g.fill(sx + 1, wellTop + 2, sx + SPLITTER - 1, wellBottom - 2, UiTheme.BEVEL_LIGHT);
            UiCursor.request(Cursor.RESIZE_X);
        }

        // 左边：像素卷。内容从 (上方卷) 划出，然后剪切。
        leftWell[0] = leftX + 1;
        leftWell[1] = wellTop + 1;
        leftWell[2] = sx - 1;
        leftWell[3] = wellBottom - 1;
        int wellH = wellBottom - wellTop;
        int areaX = leftX + PADDING;
        int areaW = sx - PADDING - areaX - 3; // 滚动栏的空间
        int cols0 = Math.max(1, areaW / TILE_W);
        leftContent = !selectedBuildings.isEmpty()
                ? (selectedBuildings.size() == 1 ? PADDING * 2 + PORTRAIT + 2 : tileRows(selectedBuildings.size(), cols0))
                : npcs.size() <= 1 ? PADDING * 2 + PORTRAIT + 10 : tileRows(npcs.size(), cols0);
        leftContent = Math.max(leftContent, leftMeasured);   // 用实测高度，不然估算偏小时每帧都把滚动夹回去
        leftScroll = Mth.clamp(leftScroll, 0, Math.max(0, leftContent - wellH));
        int top = wellTop - leftScroll;
        g.enableScissor(leftWell[0], leftWell[1], leftWell[2], leftWell[3]);
        buildingHits.clear();
        params.clear();
        leftBottom = Integer.MIN_VALUE;
        if (!selectedBuildings.isEmpty()) {
            if (selectedBuildings.size() == 1) {
                buildingSingle(g, font, selectedBuildings.get(0), areaX, top, areaW, mouseX, mouseY);
            } else {
                buildingGroup(g, font, selectedBuildings, areaX, top, areaW, mouseX, mouseY);
            }
        } else if (npcs.isEmpty()) {
            Component none = Component.translatable("gui." + GdynWorld.MOD_ID + ".window.no_selection");
            g.drawString(font, none, areaX, wellTop + (wellH - font.lineHeight) / 2 + 1, UiTheme.TEXT_SUBTLE, false);
        } else if (npcs.size() == 1 && ControlSelection.deadCount() == 0) {
            single(g, font, npcs.get(0), areaX, top, areaW, mouseX, mouseY);
        } else {
            group(g, font, npcs, areaX, top, areaW, mouseX, mouseY);
        }
        g.disableScissor();
        leftMeasured = leftBottom != Integer.MIN_VALUE ? leftBottom - top + PADDING : 0;   // 实测内容高度，下一帧用
        leftContent = Math.max(leftContent, leftMeasured);
        scrollBar(g, leftWell, leftScroll, leftContent);
        params.drawTooltip(g, font);

        // 在一个网格中，由整个行滚动。
        // 如果整个行合适，其他的一切都隐藏了。
        int rightEdge = cx + cw - WELL_INSET;
        rightWell[0] = rightX + 1;
        rightWell[1] = wellTop + 1;
        rightWell[2] = rightEdge - 1;
        rightWell[3] = wellBottom - 1;
        int bx0 = rightX + PADDING - 1;
        int cols = Math.max(1, (rightEdge - rightX - PADDING * 2 - 3 + BUTTON_GAP + 2) / (BUTTON + BUTTON_GAP));
        List<CommandButton> shown = com.gaodynasty.gdynworld.internal.config.GdynClientConfig.basicButtons()
                == com.gaodynasty.gdynworld.internal.config.GdynClientConfig.BasicButtons.HIDDEN ? List.of() : active();
        List<SkillGroup> groups = currentGroups();
        int cells = shown.size() + groups.size();
        rightRows = (cells + cols - 1) / cols;
        rightVisibleRows = Math.max(1, (wellH - (PADDING - 1) * 2 + BUTTON_GAP) / (BUTTON + BUTTON_GAP));
        rightRowScroll = Mth.clamp(rightRowScroll, 0, Math.max(0, rightRows - rightVisibleRows));
        for (CommandButton b : commands) {
            b.visible = false;
        }
        for (CommandButton b : buildingCommands) {
            b.visible = false;
        }
        skillTiles.clear();
        for (int i = 0; i < cells; i++) {
            int row = i / cols - rightRowScroll;
            if (row < 0 || row >= rightVisibleRows) {
                continue;
            }
            int bx = bx0 + (i % cols) * (BUTTON + BUTTON_GAP);
            int by = wellTop + PADDING - 1 + row * (BUTTON + BUTTON_GAP);
            if (by + BUTTON > wellBottom - 1) {
                continue;
            }
            if (i < shown.size()) {
                CommandButton b = shown.get(i);
                b.setPosition(bx, by);
                b.visible = true;
                b.render(g, mouseX, mouseY, partialTick);
            } else {
                SkillGroup group = groups.get(i - shown.size());
                drawSkill(g, font, group, keySlot(groups, i - shown.size()), bx, by, mouseX, mouseY);
                skillTiles.add(new SkillTile(bx, by, group));
            }
        }
        scrollBar(g, rightWell, rightRowScroll * (BUTTON + BUTTON_GAP), rightRows * (BUTTON + BUTTON_GAP) + (PADDING - 1) * 2);
    }

    private static int tileRows(int count, int cols) {
        return ((count + cols - 1) / cols) * (TILE_H + 2) + PADDING * 2;
    }

    /** 在井口右边的薄条，当其含量高于井口时。 */
    private static void scrollBar(GuiGraphics g, int[] well, int scroll, int content) {
        int h = well[3] - well[1];
        if (content <= h || h <= 4) {
            return;
        }
        int barH = Math.max(6, h * h / content);
        int y = well[1] + (h - barH) * scroll / Math.max(1, content - h);
        g.fill(well[2] - 3, well[1] + 1, well[2] - 1, well[3] - 1, 0x40000000);
        g.fill(well[2] - 3, y, well[2] - 1, y + barH, UiTheme.BEVEL_LIGHT);
    }

    // ---- 技能 ----

    /** 在选择的单元中，有多少人拥有它，有多少人可以使用它。 */
    private record SkillGroup(String key, boolean passive, int total, int usable, boolean canCast, int cooldownLeft, int cooldownTotal,
                              String reason, String costs, com.gaodynasty.gdynworld.api.script.TargetType target, double range,
                              int color, boolean byBuildings, List<String> modes, String reticle,
                              net.minecraft.nbt.CompoundTag selection, boolean timedCooldown, List<String> tags) {}

    private record SkillTile(int x, int y, SkillGroup group) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + BUTTON && my >= y && my < y + BUTTON;
        }
    }

    private final List<SkillTile> skillTiles = new ArrayList<>();

    private void drawSkill(GuiGraphics g, Font font, SkillGroup s, int slot, int x, int y, int mouseX, int mouseY) {
        boolean hot = mouseX >= x && mouseX < x + BUTTON && mouseY >= y && mouseY < y + BUTTON;
        boolean available = !s.passive() && s.canCast();
        int body = s.passive() ? UiTheme.WELL_DARK : available ? (hot ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON) : UiTheme.BUTTON_PRESSED;
        UiDraw.button(g, x, y, BUTTON, BUTTON, body, false);
        String name = com.gaodynasty.gdynworld.internal.client.script.ScriptText.skillName(s.key()).getString();
        String label = name.codePointCount(0, name.length()) > 2 ? name.substring(0, name.offsetByCodePoints(0, 2)) : name;
        int color = s.passive() ? 0xFF8BC4FF : available ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE;
        g.drawString(font, label, x + (BUTTON - font.width(label)) / 2, y + 4, color, false);
        // 降温：一个黑暗的阴影随着最快的单位准备而缩小。
        // 技能自己的颜色：按钮一圈细边；正在瞄准这个技能时整个按钮亮起来。
        int skillColor = s.color() != 0 ? s.color() : 0xFFB07CFF;
        boolean aiming = ControlTargeting.mode == ControlTargeting.Mode.SKILL && ControlTargeting.skillKey.equals(s.key());
        g.renderOutline(x, y, BUTTON, BUTTON, aiming ? skillColor : UiDraw.withAlpha(skillColor, 0.45F));
        com.gaodynasty.gdynworld.api.script.client.ClientUi.drawPulse(g, s.key(), x, y, BUTTON);   // 客户端脚本触发的按钮动效
        if (aiming) {
            g.fill(x + 1, y + 1, x + BUTTON - 1, y + BUTTON - 1, UiDraw.withAlpha(skillColor, 0.25F));
        }
        // 冷却（被动技能是离下次触发还有多久）：阴影随时间缩小。
        if ((s.passive() || !s.canCast()) && s.cooldownLeft() > 0 && s.cooldownTotal() > 0) {
            int h = Math.round((BUTTON - 2) * Math.min(1.0F, s.cooldownLeft() / (float) s.cooldownTotal()));
            g.fill(x + 1, y + BUTTON - 1 - h, x + BUTTON - 1, y + BUTTON - 1, 0x90000000);
        }
        // 底行，一个基线：左边的usable/selected,右边的槽位热钥匙。
        if (s.total() > 1 && !s.passive()) {
            smallText(g, font, s.usable() + "/" + s.total(), x + 2.5F, y + BUTTON - 2.5F, false,
                    available ? 0xFF8BE08B : 0xFFFF6A5F);
        }
        if (!s.passive() && slot < ControlModeKeys.SKILLS.length) {
            String key = ControlModeKeys.SKILLS[slot].getTranslatedKeyMessage().getString();
            if (key.length() <= 4) {
                smallText(g, font, key, x + BUTTON - 2.5F, y + BUTTON - 2.5F, true, available ? 0xFFFFD866 : UiTheme.TEXT_SUBTLE);
            }
        }
        if (hot) {
            List<Component> lines = new ArrayList<>();
            lines.add(com.gaodynasty.gdynworld.internal.client.script.ScriptText.skillName(s.key()).copy()
                    .withStyle(net.minecraft.ChatFormatting.AQUA));
            Component desc = com.gaodynasty.gdynworld.internal.client.script.ScriptText.skillDescription(s.key());
            if (desc != null) {
                lines.add(desc.copy().withStyle(net.minecraft.ChatFormatting.GRAY));
            }
            lines.add(Component.translatable(s.passive() ? "gui.gdynworld.skill.passive" : "gui.gdynworld.skill.active")
                    .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
            if (!s.tags().isEmpty()) {   // 语义标签：攻击 · 远程
                net.minecraft.network.chat.MutableComponent tags = Component.empty();
                for (int i = 0; i < s.tags().size(); i++) {
                    if (i > 0) {
                        tags.append(" · ");
                    }
                    tags.append(com.gaodynasty.gdynworld.api.script.Parts.name(s.tags().get(i)));
                }
                lines.add(tags.withStyle(net.minecraft.ChatFormatting.DARK_AQUA));
            }
            for (String part : s.costs().isEmpty() ? new String[0] : s.costs().split(";")) {   // 消耗：列的显示名 + 数量
                String[] kv = part.split("=");
                var d = com.gaodynasty.gdynworld.internal.npc.data.NpcDataSync.def(kv[0]);
                Component what = d != null && !d.label().isEmpty() ? Component.translatable(d.label()) : Component.literal(kv[0]);
                lines.add(Component.translatable("gui.gdynworld.skill.cost", what, kv.length > 1 ? (kv[1].endsWith(".0") ? kv[1].substring(0, kv[1].length() - 2) : kv[1]) : "?")
                        .withStyle(net.minecraft.ChatFormatting.BLUE));
            }
            if (s.cooldownTotal() > 0 || s.cooldownLeft() > 0) {
                lines.add(s.timedCooldown()
                        ? Component.translatable("gui.gdynworld.skill.cooldown_left", String.format("%.1f", s.cooldownLeft() / 20.0F))
                        : Component.translatable("gui.gdynworld.skill.cooldown_progress", s.cooldownTotal() - s.cooldownLeft(), s.cooldownTotal()));   // 自定义冷却：写进度
            }
            if (!s.passive() && slot < ControlModeKeys.SKILLS.length) {
                lines.add(Component.translatable("gui.gdynworld.skill.hotkey_direct",
                        ControlModeKeys.SKILLS[slot].getTranslatedKeyMessage()).withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
            }
            if (!s.passive()) {
                lines.add(Component.translatable("gui.gdynworld.skill.usable", s.usable(), s.total())
                        .withStyle(available ? net.minecraft.ChatFormatting.GREEN : net.minecraft.ChatFormatting.RED));
            }
            if (!s.reason().isEmpty()) {
                lines.add(com.gaodynasty.gdynworld.internal.client.script.ScriptText.get(s.reason(), s.reason())
                        .copy().withStyle(net.minecraft.ChatFormatting.RED));
            }
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    /** 半尺寸的文本，底部位于{@code bottom}上。在左边或右边固定。 */
    private static void smallText(GuiGraphics g, Font font, String text, float x, float bottom, boolean rightAligned, int color) {
        g.pose().pushPose();
        g.pose().translate(x, bottom, 0);
        g.pose().scale(0.5F, 0.5F, 1.0F);
        g.drawString(font, text, rightAligned ? -font.width(text) : 0, -font.lineHeight + 1, color, false);
        g.pose().popPose();
    }

    /** 演员：现在可以使用的每一个选择的单元都会 (无目标的技能，SC2风格). */
    private boolean clickSkill(double mx, double my) {
        for (SkillTile tile : skillTiles) {
            if (tile.contains(mx, my)) {
                if (!tile.group().passive()) {
                    cast(tile.group());
                }
                return true;
            }
        }
        return false;
    }

    private int splitterX() {
        return window.contentX() + window.contentWidth() - WELL_INSET - clampRight(rightWidth) - SPLITTER;
    }

    private int clampRight(int width) {
        int max = window.contentWidth() - WELL_INSET * 2 - MIN_LEFT - SPLITTER;
        return Mth.clamp(width, MIN_RIGHT, Math.max(MIN_RIGHT, max));
    }

    private boolean onSplitter(double mx, double my) {
        int sx = splitterX();
        return window.isOpen() && mx >= sx - 1 && mx < sx + SPLITTER + 1
                && my >= window.contentY() && my < window.contentY() + window.contentHeight();
    }

    /** 建筑物类型主要由块构成，作为其标志。 */
    private static net.minecraft.world.item.ItemStack icon(net.minecraft.resources.ResourceLocation typeId) {
        return ICONS.computeIfAbsent(typeId, id -> {
            java.util.Map<net.minecraft.world.item.Item, Integer> counts = new java.util.HashMap<>();
            for (var cell : com.gaodynasty.gdynworld.internal.building.ClientBuildings.blueprint(id)) {
                var item = cell.state().getBlock().asItem();
                if (item != net.minecraft.world.item.Items.AIR) {
                    counts.merge(item, 1, Integer::sum);
                }
            }
            return counts.entrySet().stream().max(java.util.Map.Entry.comparingByValue())
                    .map(e -> new net.minecraft.world.item.ItemStack(e.getKey()))
                    .orElse(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BRICKS));
        });
    }

    private static boolean working(com.gaodynasty.gdynworld.internal.building.ClientBuildings.View v) {
        return v.activated() && v.completeness() >= com.gaodynasty.gdynworld.internal.building.BuildingInstance.FUNCTIONAL_THRESHOLD;
    }

    private static int stateColor(com.gaodynasty.gdynworld.internal.building.ClientBuildings.View v) {
        return !v.activated() ? 0xFFFFB347 : working(v) ? 0xFF8BE08B : 0xFFFF6A5F;
    }

    /** 一个建筑：大图标，名称，状态，完整性条，居民 (点击面孔=放出). */
    private void buildingSingle(GuiGraphics g, Font font, com.gaodynasty.gdynworld.internal.building.ClientBuildings.View v,
                                int areaX, int wellTop, int areaW, int mouseX, int mouseY) {
        var type = com.gaodynasty.gdynworld.internal.building.ClientBuildings.type(v.typeId());
        int top = wellTop + PADDING;
        UiDraw.sunken(g, areaX - 1, top - 1, PORTRAIT + 2, PORTRAIT + 2, UiTheme.WELL_DARK, 1.0F);
        g.pose().pushPose();
        g.pose().translate(areaX + 2, top + 2, 0);
        g.pose().scale(2.0F, 2.0F, 1.0F);
        g.renderItem(icon(v.typeId()), 0, 0);
        g.pose().popPose();

        int infoX = areaX + PORTRAIT + 7;
        int infoW = areaX + areaW - infoX;
        if (infoW < 30) {
            return;
        }
        String name = font.plainSubstrByWidth(type != null ? type.displayName().getString() : v.typeId().getPath(), infoW - 30);
        g.drawString(font, name, infoX, top, UiTheme.TEXT, false);
        String percent = Math.round(v.completeness() * 100) + "%";
        g.drawString(font, percent, infoX + infoW - font.width(percent), top, UiTheme.TEXT_SUBTLE, false);
        String stateKey = v.demolishing() ? "building.state.demolishing"
                : !v.activated() ? "building.state.constructing" : working(v) ? "building.state.working" : "building.state.damaged";
        g.drawString(font, font.plainSubstrByWidth(Component.translatable("gui." + GdynWorld.MOD_ID + "." + stateKey).getString(), infoW),
                infoX, top + 10, stateColor(v), false);
        NpcStatDraw.bar(g, infoX, top + 20, infoW, 3, v.completeness(), stateColor(v), 1.0F);
        int housing = type != null ? type.housing() : 0;
        if (housing > 0) {
            int fy = top + 26;
            for (int i = 0; i < Math.min(housing, Math.max(1, infoW / 12)); i++) {
                int fx = infoX + i * 12;
                UiDraw.sunken(g, fx - 1, fy - 1, 11, 11, UiTheme.WELL_DARK, 1.0F);
                if (i < v.residents()) {
                    PlayerFaceRenderer.draw(g, DefaultPlayerSkin.getDefaultTexture(), fx, fy, 9);
                    BHit hit = new BHit(fx, fy, fx + 9, fy + 9, v.id(), i);
                    buildingHits.add(hit);
                    if (hit.contains(mouseX, mouseY)) {
                        g.fill(fx, fy, fx + 9, fy + 9, 0x50FFFFFF);
                    }
                }
            }
        }
        // 建筑脚本的自定义条：名字在左，数值在右，条在下面。
        var extra = com.gaodynasty.gdynworld.internal.script.ScriptNet.clientBuildings().get(v.id());
        int bottom = top + PORTRAIT + 2;
        if (extra != null && !extra.bars().isEmpty()) {
            int by = top + (housing > 0 ? 39 : 27);
            for (var bar : extra.bars()) {
                bottom = Math.max(bottom, by + 12);
                if (by > leftWell[3]) {
                    by += 13;
                    continue; // 滚出去了：只算高度
                }
                String label = font.plainSubstrByWidth(Component.translatable(bar.label()).getString(), infoW - font.width(bar.text()) - 4);
                g.drawString(font, label, infoX, by, UiTheme.TEXT_SUBTLE, false);
                if (!bar.text().isEmpty()) {
                    g.drawString(font, bar.text(), infoX + infoW - font.width(bar.text()), by, UiTheme.TEXT_SUBTLE, false);
                }
                if (bar.color2() != 0) {
                    gradientBar(g, infoX, by + 9, infoW, 2, bar.progress(), bar.color(), bar.color2());
                } else {
                    NpcStatDraw.bar(g, infoX, by + 9, infoW, 2, bar.progress(), bar.color(), 1.0F);
                }
                by += 13;
            }
        }
        // 脚本参数：整行宽，放在头像和条下面。
        List<com.gaodynasty.gdynworld.internal.script.ScriptParams.State> ps = ParamPanel.forBuilding(v.id());
        leftBottom = ps.isEmpty() ? bottom
                : params.draw(g, font, ps, -1, v.id(), areaX, bottom + 3, areaW, mouseX, mouseY, leftWell[1], leftWell[3]);
    }

    /** 选中多个建筑时显示带图标和完成度条的卡片。点击其中一张时只选中该建筑。 */
    private void buildingGroup(GuiGraphics g, Font font, List<com.gaodynasty.gdynworld.internal.building.ClientBuildings.View> views,
                               int areaX, int wellTop, int areaW, int mouseX, int mouseY) {
        int cols = Math.max(1, areaW / TILE_W);
        int top = wellTop + PADDING - 1;
        for (int i = 0; i < views.size(); i++) {
            int tx = areaX + (i % cols) * TILE_W;
            int ty = top + (i / cols) * (TILE_H + 2);
            if (ty + TILE_H < leftWell[1] || ty > leftWell[3]) {
                continue; // 滚动出视线
            }
            var v = views.get(i);
            BHit hit = new BHit(tx, ty, tx + TILE_W, ty + TILE_H, v.id(), -1);
            buildingHits.add(hit);
            if (hit.contains(mouseX, mouseY)) {
                g.fill(tx, ty - 1, tx + TILE_W - 1, ty + TILE_H, 0x30FFFFFF);
            }
            g.renderItem(icon(v.typeId()), tx, ty - 1);
            NpcStatDraw.bar(g, tx + 1, ty + 16, 14, 2, v.completeness(), stateColor(v), 1.0F);
        }
    }

    private void single(GuiGraphics g, Font font, GdynNpc npc, int areaX, int wellTop, int areaW, int mouseX, int mouseY) {
        int top = wellTop + PADDING;
        UiDraw.sunken(g, areaX - 1, top - 1, PORTRAIT + 2, PORTRAIT + 2, 1.0F);
        PlayerFaceRenderer.draw(g, DefaultPlayerSkin.getDefaultTexture(), areaX, top, PORTRAIT);
        hits.add(new Hit(areaX, top, areaX + PORTRAIT, top + PORTRAIT, npc.getId(), true));
        sideMark(g, npc, areaX, top);

        int infoX = areaX + PORTRAIT + 7;
        int infoW = areaX + areaW - infoX;
        if (infoW < 30) {
            return;
        }
        String name = font.plainSubstrByWidth(npc.getDisplayName().getString(), infoW);
        g.drawString(font, name, infoX, top, UiTheme.TEXT, false);

        int actionColor = npc.activity() == NpcActivity.IDLE ? UiTheme.TEXT_SUBTLE : UiTheme.ACCENT_HOVER;
        g.drawString(font, font.plainSubstrByWidth(actionLine(npc).getString(), infoW), infoX, top + 10, actionColor, false);

        int row = top + 18;
        // 数值行由脚本面板 lordera:unit_stats 排版（数据向服务端要，见 RuleScript.view）
        int statH = com.gaodynasty.gdynworld.internal.client.ui.PanelDraw.draw(g, font, "lordera:unit_stats",
                com.gaodynasty.gdynworld.api.script.ViewTarget.of(npc), infoX, row, infoW, mouseX, mouseY);
        // 脚本参数：整行宽，放在头像下面。
        int bottom = Math.max(top + PORTRAIT + 8, row + Math.max(0, statH) + 2);
        List<com.gaodynasty.gdynworld.internal.script.ScriptParams.State> ps = ParamPanel.forNpc(npc.getId());
        leftBottom = ps.isEmpty() ? bottom
                : params.draw(g, font, ps, npc.getId(), null, areaX, bottom + 1, areaW, mouseX, mouseY, leftWell[1], leftWell[3]);
    }

    /** "Idle"或"移动12个方块". */
    static Component actionLine(GdynNpc npc) {
        NpcActivity activity = npc.activity();
        if (activity == NpcActivity.IDLE && npc.obeying()) {
            return Component.translatable("gui." + GdynWorld.MOD_ID + ".activity.obeying");
        }
        BlockPos target = npc.taskTarget();
        if (activity == NpcActivity.MOVING && target != null) {
            double dx = target.getX() + 0.5 - npc.getX();
            double dz = target.getZ() + 0.5 - npc.getZ();
            int left = Mth.ceil(Math.sqrt(dx * dx + dz * dz));
            return Component.translatable("gui." + GdynWorld.MOD_ID + ".activity.moving_detail", left);
        }
        Component base = Component.translatable(activity.translationKey());
        String phase = npc.phase();
        return phase.isEmpty() ? base : Component.empty().append(base).append(" › ").append(Component.translatable(phase));
    }

    private void group(GuiGraphics g, Font font, List<GdynNpc> npcs, int areaX, int wellTop, int areaW,
                       int mouseX, int mouseY) {
        int cols = Math.max(1, areaW / TILE_W);
        int top = wellTop + PADDING - 1;
        for (int i = 0; i < npcs.size(); i++) {
            int tx = areaX + (i % cols) * TILE_W;
            int ty = top + (i / cols) * (TILE_H + 2);
            if (ty + TILE_H < leftWell[1] || ty > leftWell[3]) {
                continue; // 滚动出视线
            }
            GdynNpc npc = npcs.get(i);
            Hit hit = new Hit(tx, ty, tx + TILE_W, ty + TILE_H, npc.getId(), false);
            hits.add(hit);
            if (hit.contains(mouseX, mouseY)) {
                g.fill(tx, ty - 1, tx + TILE_W - 1, ty + TILE_H, 0x30FFFFFF);
            }
            PlayerFaceRenderer.draw(g, DefaultPlayerSkin.getDefaultTexture(), tx + 1, ty, 14);
            NpcStatDraw.bar(g, tx + 1, ty + 16, 14, 2, NpcStatDraw.healthRatio(npc), NpcStatDraw.COLOR_HEALTH, 1.0F);
            if (npc.activity() != NpcActivity.IDLE) {
                g.fill(tx + 12, ty, tx + 15, ty + 3, UiTheme.ACCENT_HOVER); // 忙碌的标志
            }
            sideMark(g, npc, tx + 1, ty);
        }
        // 选中后死掉的：灰色格子留在后面（星际 2），重新选择时才清掉。
        for (int d = 0; d < ControlSelection.deadCount(); d++) {
            int i = npcs.size() + d;
            int tx = areaX + (i % cols) * TILE_W;
            int ty = top + (i / cols) * (TILE_H + 2);
            if (ty + TILE_H < leftWell[1] || ty > leftWell[3]) {
                continue;
            }
            PlayerFaceRenderer.draw(g, DefaultPlayerSkin.getDefaultTexture(), tx + 1, ty, 14);
            g.fill(tx + 1, ty, tx + 15, ty + 14, 0xC0302E36);
            NpcStatDraw.bar(g, tx + 1, ty + 16, 14, 2, 0, NpcStatDraw.COLOR_HEALTH, 1.0F);
        }
    }

    /** 渐变色的条：填满的部分从左到右在两种颜色之间渐变（按整条的位置算，所以满格时右端才是第二种颜色）。 */
    static void gradientBar(GuiGraphics g, int x, int y, int w, int h, float ratio, int from, int to) {
        g.fill(x, y, x + w, y + h, 0x33FFFFFF);
        int fill = Math.round(w * Mth.clamp(ratio, 0.0F, 1.0F));
        for (int i = 0; i < fill; i++) {
            g.fill(x + i, y, x + i + 1, y + h, UiDraw.lerpColor(w <= 1 ? 0 : i / (float) (w - 1), from, to));
        }
    }

    /** 不是自己这一方的单位：头像左上角切掉一个角，涂成它的阵营色（没阵营是灰的）。 */
    private static void sideMark(GuiGraphics g, GdynNpc npc, int x, int y) {
        var me = Minecraft.getInstance().player;
        var mine = me != null ? com.gaodynasty.gdynworld.internal.faction.PlayerInfoSync.factionOf(me.getUUID()) : null;
        if (npc.faction() == mine) {
            return; // 同阵营（或者都没阵营）
        }
        int c = npc.faction() != null ? 0xFF000000 | com.gaodynasty.gdynworld.internal.faction.Factions.rgb(npc.faction()) : 0xFF8E8E93;
        // 左上角的直角三角形（两条直角边贴着头像的上边和左边），斜边描一道深色边。
        int s = 6;
        for (int i = 0; i < s; i++) {
            g.fill(x, y + i, x + s - i, y + i + 1, c);
            g.fill(x + s - i, y + i, x + s - i + 1, y + i + 1, UiTheme.OUTLINE);
        }
    }
}
