package com.gaodynasty.gdynworld.internal.client.building;

import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.client.control.ViewProjector;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.DyeColor;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 每个建筑物上面浮着的标签：一个小的，方形的LDLib样式的板块，上面有名称和百分比，完整性以钟表方向绕着边界的环形绘制。标签的尺寸是按距离 (就像世界对象一样),因此放大大使它更大。
 */
public final class BuildingTags {
    private static final double RANGE = 160.0;
    /** 摄像机处于这个距离时，标签以原始大小绘制。 */
    private static final double REFERENCE_DISTANCE = 22.0;
    private static final int RING = 2;
    private static final int RING_TRACK = 0xFF1C1A20;
    private static final int RING_DONE = 0xFF34C759;
    private static final int RING_BUILDING = 0xFFFF9F0A;
    private static final int MAX_NAME_WIDTH = 64;

    /** 低于这个完整度标红。 */
    private static final float LOW = 0.5F;

    private BuildingTags() {}

    /** 标记颜色：阵营色；玩家没加入阵营是灰色；无主是 0（不画）。 */
    private static int markColor(String side, @Nullable DyeColor faction) {
        if (faction != null) {
            return 0xFF000000 | Factions.rgb(faction);
        }
        return side != null && side.startsWith("p:") ? 0xFF8E8E93 : 0;
    }

    @Nullable
    private static DyeColor factionOf(String side) {
        if (side == null || !side.startsWith("f:")) {
            return null;
        }
        return DyeColor.byName(side.substring(2), null);
    }

    /** 建筑阵营三角（尖朝下、带一圈描边），尖在 (x, y)。按浮点坐标平移，镜头动时每帧平滑跟着走。 */
    /** 阵营三角：小一号（和 NPC 的阵营点同屏时差不多大），描边只是半透明的一圈细线，不抢建筑本身。 */
    private static void farTriangle(GuiGraphics g, float x, float y, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0.0F);
        final int rows = 4;
        final int edge = 0x80000000 | (UiTheme.OUTLINE & 0xFFFFFF);
        for (int r = 0; r < rows; r++) {   // 第 r 行（从尖往上）：两端各一格描边，中间填色
            g.fill(-r - 1, -r - 1, -r, -r, edge);
            g.fill(r + 1, -r - 1, r + 2, -r, edge);
            g.fill(-r, -r - 1, r + 1, -r, color);
        }
        g.fill(-rows, -rows - 1, rows + 1, -rows, edge);   // 顶边
        g.pose().popPose();
    }

    public static void draw(GuiGraphics g, Font font, int screenWidth, int screenHeight, @Nullable UUID highlight) {
        com.gaodynasty.gdynworld.internal.client.ui.UiDraw.batch(g, () -> draw0(g, font, screenWidth, screenHeight, highlight));
    }

    private static void draw0(GuiGraphics g, Font font, int screenWidth, int screenHeight, @Nullable UUID highlight) {
        Vec3 cam = ViewProjector.cameraPosition();
        for (ClientBuildings.View view : ClientBuildings.buildings()) {
            var b = view.bounds();
            Vec3 anchor = new Vec3((b.minX() + b.maxX() + 1) / 2.0, b.maxY() + 1.4, (b.minZ() + b.maxZ() + 1) / 2.0);
            double distance = anchor.distanceTo(cam);
            if (distance > RANGE) {
                continue;
            }
            double[] screen = ViewProjector.toScreen(anchor, screenWidth, screenHeight);
            if (screen == null) {
                continue;
            }
            // 和世界里的东西一样近大远小（以前上下限卡得太死，缩放视角时几乎不变）；太远就不画。
            float scale = com.gaodynasty.gdynworld.internal.client.control.UnitTags.scale(distance, REFERENCE_DISTANCE);
            DyeColor faction = factionOf(view.side());
            int mark = markColor(view.side(), faction);   // 阵营色；没加入阵营的玩家的建筑是灰色；无主的不画
            if (scale <= 0.0F) {
                // 缩得太小：留一个阵营色三角（固定最小尺寸，跟着建筑顶上的锚点）
                if (mark != 0) {
                    farTriangle(g, (float) screen[0], (float) screen[1], mark);
                }
                continue;
            }
            // 非友方的建筑写出实际阵营
            var rel = com.gaodynasty.gdynworld.internal.client.control.ClientRelations.to(view.side());
            boolean foreign = faction != null && rel != com.gaodynasty.gdynworld.api.script.Relation.SELF
                    && rel != com.gaodynasty.gdynworld.api.script.Relation.ALLY;
            BuildingType type = ClientBuildings.type(view.typeId());
            String name = font.plainSubstrByWidth(type != null ? type.displayName().getString() : view.typeId().getPath(), MAX_NAME_WIDTH);
            String percent = Math.round(view.completeness() * 100) + "%";
            if (!view.activated()) {
                percent = net.minecraft.network.chat.Component.translatable("gui.gdynworld.building.inactive", percent).getString();
            } else if (type != null && type.housing() > 0) {
                percent = net.minecraft.network.chat.Component.translatable("gui.gdynworld.building.tag_residents",
                        percent, view.residents(), type.housing()).getString();
            }

            g.pose().pushPose();
            g.pose().translate((float) screen[0], (float) screen[1], 0.0F);
            g.pose().scale(scale, scale, 1.0F);
            if (foreign) {
                name = font.plainSubstrByWidth(Factions.name(faction).getString() + " · " + name, MAX_NAME_WIDTH + 40);
            }
            int tagH = drawTag(g, font, name, percent, view.completeness(), view.id().equals(highlight));
            if (mark != 0) {
                farTriangle(g, 0, -tagH - 1, mark);   // 标签上方的阵营三角（NPC 是圆点 / 菱形，建筑是三角）
            }
            g.pose().popPose();
        }
    }

    /** 绘制在 (0, 0) 上水平中心的标签，坐在上面。 */
    /** 画标签，返回高度。 */
    private static int drawTag(GuiGraphics g, Font font, String name, String percent, float completeness, boolean highlighted) {
        int inner = Math.max(Math.max(font.width(name), font.width(percent)) + 8, 26);
        int w = inner + RING * 2;
        int h = 22 + RING * 2;
        int x = -w / 2, y = -h;

        // 环：轨道，然后从左上角的方向完成的部分。
        g.fill(x, y, x + w, y + h, RING_TRACK);
        ring(g, x, y, w, h, completeness, completeness >= 0.999F ? RING_DONE : completeness < LOW ? 0xFFFF453A : RING_BUILDING);
        UiDraw.raised(g, x + RING, y + RING, inner, 22, highlighted ? UiTheme.BUTTON_HOVER : UiTheme.BODY, 1.0F);

        g.drawString(font, name, -font.width(name) / 2, y + RING + 3, UiTheme.TEXT, false);
        // 完整度低（不到一半）标红
        g.drawString(font, percent, -font.width(percent) / 2, y + RING + 12, completeness < LOW ? 0xFFFF5A4F : UiTheme.TEXT_SUBTLE, false);
        return h;
    }

    /** 填写矩形周边的第一个 {@code fraction} (厚度 RING),以时钟方向。 */
    private static void ring(GuiGraphics g, int x, int y, int w, int h, float fraction, int color) {
        int perimeter = 2 * (w + h);
        int remaining = Math.round(perimeter * Mth.clamp(fraction, 0.0F, 1.0F));
        // 上面：左 →右
        int top = Math.min(remaining, w);
        g.fill(x, y, x + top, y + RING, color);
        remaining -= top;
        // 右：上 →下
        int right = Math.min(remaining, h);
        g.fill(x + w - RING, y, x + w, y + right, color);
        remaining -= right;
        // 下：右 →左
        int bottom = Math.min(remaining, w);
        g.fill(x + w - bottom, y + h - RING, x + w, y + h, color);
        remaining -= bottom;
        // 左：底 →上
        int left = Math.min(remaining, h);
        g.fill(x, y + h - left, x + RING, y + h, color);
    }
}
