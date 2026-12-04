package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.control.OpPayload;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * 控制模式的 OP 组合键（按住 Q + 键）：聚集、传送、复制粘贴、撤回、改阵营、生成、补满、一键建完 / 拆掉、删除。
 * 改阵营会在光标处弹出 16 色 + 「无阵营」的色板。真正的检查在服务端。
 */
final class ControlOp {
    private static final int CELL = 12;

    /** 色板开着的话在哪（-1 = 没开）。 */
    private static int paletteX = -1, paletteY;

    private ControlOp() {}

    static boolean paletteOpen() {
        return paletteX >= 0;
    }

    static void closePalette() {
        paletteX = -1;
    }

    static void key(int keyCode, int scanCode, @Nullable Vec3 ground, int mouseX, int mouseY) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.hasPermissions(2)) {
            ControlToasts.local("message.gdynworld.ops_only");
            return;
        }
        OpPayload.Action action = null;
        KeyMapping[] keys = ControlModeKeys.OP_KEYS;
        OpPayload.Action[] actions = {OpPayload.Action.GATHER, OpPayload.Action.TELEPORT, OpPayload.Action.TELEPORT_SELF,
                OpPayload.Action.COPY, OpPayload.Action.PASTE, OpPayload.Action.UNDO, OpPayload.Action.FACTION, OpPayload.Action.SPAWN,
                OpPayload.Action.HEAL, OpPayload.Action.INSTANT_BUILD, OpPayload.Action.INSTANT_DEMOLISH, OpPayload.Action.DELETE,
                OpPayload.Action.CLEAR_EMPTY, OpPayload.Action.RULE_SCRIPTS, OpPayload.Action.UNIT_SCRIPTS,
                OpPayload.Action.PAUSE, OpPayload.Action.NPC_LIBRARY, OpPayload.Action.KILL_NPCS, OpPayload.Action.KILL_ITEMS};
        for (int i = 0; i < keys.length; i++) {
            if (ControlModeKeys.sameKey(keys[i], keyCode, scanCode)) {
                action = actions[i];
            }
        }
        if (action == null) {
            return;
        }
        if (action == OpPayload.Action.NPC_LIBRARY) {
            com.gaodynasty.gdynworld.api.script.client.ClientUi.run("lordera:npc_library");   // NPC 复制库：控制界面的子界面
            return;
        }
        if (action == OpPayload.Action.KILL_NPCS || action == OpPayload.Action.KILL_ITEMS) {
            // 渲染范围：以镜头为中心、渲染距离那么远
            Minecraft m = Minecraft.getInstance();
            send(action, ViewProjector.cameraPosition(), m.options.getEffectiveRenderDistance() * 16);
            return;
        }
        if (action == OpPayload.Action.UNIT_SCRIPTS && ControlChunkView.active && ControlChunkView.selected != null) {
            send(OpPayload.Action.CHUNK_SCRIPTS, Vec3.ZERO, 0, ControlChunkView.selected.toLong());   // 区块视图开着：编辑选中区块的脚本
            return;
        }
        if (action == OpPayload.Action.FACTION) {
            paletteX = mouseX + 6;
            paletteY = mouseY + 6;
            return;
        }
        boolean needsPoint = action == OpPayload.Action.GATHER || action == OpPayload.Action.TELEPORT
                || action == OpPayload.Action.TELEPORT_SELF || action == OpPayload.Action.PASTE || action == OpPayload.Action.SPAWN;
        if (needsPoint && ground == null) {
            ControlToasts.local("fail.gdynworld.need_point");
            return;
        }
        if (action == OpPayload.Action.TELEPORT_SELF) {
            ground = ground.add(0, 0.1, 0);
        }
        send(action, ground != null ? ground : Vec3.ZERO, 0);
        if (needsPoint) {
            ControlWorldMarkers.ping(ground);
        }
    }

    /** 区块脚本编辑：区块 x 放在 arg、z 放在 pos.z。 */
    private static void send(OpPayload.Action action, Vec3 pos, int arg, long chunk) {
        send(action, new Vec3(0, 0, net.minecraft.world.level.ChunkPos.getZ(chunk)), net.minecraft.world.level.ChunkPos.getX(chunk));
    }

    private static void send(OpPayload.Action action, Vec3 pos, int arg) {
        List<Integer> players = ControlSelection.players().stream().map(Player::getId).toList();
        List<UUID> buildings = ControlSelection.buildingViews().stream().map(ClientBuildings.View::id).toList();
        PacketDistributor.sendToServer(new OpPayload(action, ControlSelection.ids(), buildings, players, pos, arg));
    }

    // ---- 阵营色板：4×4 种颜色 + 下面一行「无阵营」 ----

    private static int width() {
        return 4 * CELL + 6;
    }

    private static int height() {
        return 4 * CELL + 6 + 13;
    }

    static void render(GuiGraphics g, Font font, int mouseX, int mouseY, int screenW, int screenH) {
        if (paletteX < 0) {
            return;
        }
        paletteX = Math.min(paletteX, screenW - width() - 2);
        paletteY = Math.min(paletteY, screenH - height() - 2);
        g.pose().pushPose();
        g.pose().translate(0, 0, 460);
        UiDraw.raised(g, paletteX, paletteY, width(), height(), UiTheme.BODY, 1.0F);
        Component hovered = null;
        for (int i = 0; i < 16; i++) {
            DyeColor c = DyeColor.byId(i);
            int x = paletteX + 3 + (i % 4) * CELL, y = paletteY + 3 + (i / 4) * CELL;
            g.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, 0xFF000000 | Factions.rgb(c));
            if (mouseX >= x && mouseX < x + CELL && mouseY >= y && mouseY < y + CELL) {
                g.renderOutline(x, y, CELL, CELL, 0xFFFFFFFF);
                hovered = Factions.name(c);
            }
        }
        int ny = paletteY + 4 + 4 * CELL;
        Component none = Component.translatable("gui." + GdynWorld.MOD_ID + ".player.no_faction");
        boolean hotNone = mouseX >= paletteX && mouseX < paletteX + width() && mouseY >= ny && mouseY < ny + 12;
        g.drawString(font, none, paletteX + 4, ny + 2, hotNone ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE, false);
        g.pose().popPose();
        if (hovered != null) {
            g.renderTooltip(font, Component.translatable("op.gdynworld.faction_to", hovered), mouseX, mouseY);
        }
    }

    /** 色板开着时的点击：选颜色或者关掉。总是吃掉这次点击。 */
    static void click(double mx, double my) {
        int x0 = paletteX + 3, y0 = paletteY + 3;
        int col = (int) Math.floor((mx - x0) / CELL), row = (int) Math.floor((my - y0) / CELL);
        int ny = paletteY + 4 + 4 * CELL;
        if (col >= 0 && col < 4 && row >= 0 && row < 4) {
            send(OpPayload.Action.FACTION, Vec3.ZERO, row * 4 + col);
        } else if (mx >= paletteX && mx < paletteX + width() && my >= ny && my < ny + 12) {
            send(OpPayload.Action.FACTION, Vec3.ZERO, -1);
        }
        closePalette();
    }
}
