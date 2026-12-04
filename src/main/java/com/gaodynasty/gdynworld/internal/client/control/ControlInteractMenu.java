package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.building.Interactions;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 右键单击一个建筑物( 选择单位): 光标上一个小菜单，上面有所选择的所有内容 —— 建筑物的相互作用，然后修复和拆除。一个简单的右键单击第一个( 默认值，
 * 参见 {@link ControlBuildingHover})。
 */
final class ControlInteractMenu {
    /** 在建筑物上，右键必须保持多长时间才能打开菜单。 */
    static final long HOLD_MILLIS = 300;
    private static final int ROW = 14;

    /** {@code reason} 不为 null 表示现在用不了：变灰，鼠标指着时显示原因，点了提示原因。 */
    private record Option(Component label, int color, Runnable run, @Nullable String reason) {}

    @Nullable
    private static ClientBuildings.View building;
    private static final List<Option> options = new ArrayList<>();
    private static int x, y, w;

    private ControlInteractMenu() {}

    /** 菜单开在一个 NPC 上（NPC 脚本的交互）时它的实体 ID，否则 -1。 */
    private static int npcTarget = -1;

    static boolean isOpen() {
        return building != null || npcTarget >= 0;
    }

    static void close() {
        building = null;
        npcTarget = -1;
        options.clear();
    }

    /**
     * 选中单位后长按 NPC：这个 NPC 的脚本提供的交互（服务端按玩家和它的关系筛过）。交互和建筑上的一样：
     * 选中的 NPC 是发动者，被点的 NPC 是提供技能的一方。没有就不开。
     */
    static boolean openNpc(int npcId, List<com.gaodynasty.gdynworld.internal.building.InteractionInfo> infos, int mouseX, int mouseY,
                           Font font, int screenW, int screenH) {
        options.clear();
        for (var info : infos) {
            String id = info.id();
            Component name = com.gaodynasty.gdynworld.internal.client.script.ScriptText.interaction(info);
            options.add(new Option(name, info.colorOrDefault(), () -> ControlCommands.interactNpc(npcId, id),
                    info.usable() ? null : info.reason()));
        }
        if (options.isEmpty()) {
            return false;
        }
        building = null;
        npcTarget = npcId;
        layout(font, mouseX, mouseY, screenW, screenH);
        return true;
    }

    private static void layout(Font font, int mouseX, int mouseY, int screenW, int screenH) {
        w = 0;
        for (Option o : options) {
            w = Math.max(w, font.width(o.label()));
        }
        w += 14;
        int h = options.size() * ROW + 4;
        x = Math.min(mouseX + 4, screenW - w - 2);
        y = Math.min(mouseY + 4, screenH - h - 2);
    }

    /** 在光标位置打开该建筑的交互菜单。没有可用交互时返回 false。 */
    static boolean open(ClientBuildings.View view, int mouseX, int mouseY, Font font, int screenW, int screenH) {
        options.clear();
        var rel = ClientRelations.to(view);
        boolean mine = rel == com.gaodynasty.gdynworld.api.script.Relation.SELF || rel == com.gaodynasty.gdynworld.api.script.Relation.NONE;
        for (var info : view.interactions()) {
            if (!ClientRelations.shows(view, info)) {
                continue; // 不对我们这一方开放
            }
            String id = info.id();
            Component name = com.gaodynasty.gdynworld.internal.client.script.ScriptText.interaction(info);
            options.add(new Option(name, info.colorOrDefault(),
                    () -> ControlCommands.interact(view.id(), id), info.usable() ? null : info.reason()));
        }
        if (mine && view.completeness() < 0.9999F && !view.demolishing()) {
            options.add(new Option(Component.translatable("gui." + GdynWorld.MOD_ID + ".interact.repair",
                    Math.round(view.completeness() * 100)), ControlBuildingHover.Action.REPAIR.color,
                    () -> ControlCommands.workOnBuilding(view.id()), null));
        }
        options.add(new Option(Component.translatable("gui." + GdynWorld.MOD_ID + ".interact.approach"),
                ControlBuildingHover.Action.APPROACH.color,
                () -> ControlCommands.buildingAction(com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.APPROACH, view.id(), 0), null));
        if (mine && !view.demolishing()) {
            options.add(new Option(Component.translatable("gui." + GdynWorld.MOD_ID + ".interact.demolish"),
                    ControlBuildingHover.Action.DEMOLISH.color,
                    () -> ControlCommands.buildingAction(
                            com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.DEMOLISH, view.id(), 0), null));
        }
        if (options.isEmpty()) {
            return false;
        }
        building = view;
        npcTarget = -1;
        layout(font, mouseX, mouseY, screenW, screenH);
        return true;
    }

    private static int rowAt(double mx, double my) {
        if (mx < x || mx >= x + w || my < y + 2) {
            return -1;
        }
        int row = (int) ((my - y - 2) / ROW);
        return row < options.size() ? row : -1;
    }

    /** 开放时点击：选择其下面的行，或只是关闭。 */
    static void click(double mx, double my) {
        int row = rowAt(mx, my);
        ClientBuildings.View view = building;
        Option option = row >= 0 ? options.get(row) : null;
        close();
        if (option == null) {
            return;
        }
        if (option.reason() != null) {
            ControlToasts.local(option.reason()); // 用不了：说为什么
            return;
        }
        option.run().run();
        if (view != null) {
            ControlBuildingHover.flash(view);
        }
    }

    static void render(GuiGraphics g, Font font, int mouseX, int mouseY) {
        if (!isOpen()) {
            return;
        }
        int h = options.size() * ROW + 4;
        g.pose().pushPose();
        g.pose().translate(0, 0, 450);
        UiDraw.raised(g, x, y, w, h, UiTheme.BODY, 1.0F);
        int hovered = rowAt(mouseX, mouseY);
        for (int i = 0; i < options.size(); i++) {
            Option o = options.get(i);
            int ry = y + 2 + i * ROW;
            if (i == hovered) {
                g.fill(x + 2, ry, x + w - 2, ry + ROW, UiTheme.BUTTON_HOVER);
            }
            boolean off = o.reason() != null;
            g.fill(x + 3, ry + 2, x + 5, ry + ROW - 2, off ? UiDraw.withAlpha(o.color, 0.35F) : o.color);
            g.drawString(font, o.label, x + 9, ry + 3, off ? 0xFF6E6A78 : i == 0 ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE, false);
        }
        g.pose().popPose();
        if (hovered >= 0 && options.get(hovered).reason() != null) {
            g.renderTooltip(font, Component.translatable(options.get(hovered).reason()).withColor(0xFF6A5F), mouseX, mouseY);
        }
    }

    /** 选择已经消失了：菜单没有人可以订购。 */
    static boolean stale() {
        return isOpen() && ControlSelection.isEmpty();
    }
}
