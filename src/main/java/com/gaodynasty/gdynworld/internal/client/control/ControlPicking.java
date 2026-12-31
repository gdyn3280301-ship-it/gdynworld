package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.client.ui.UiToolbar;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Selection queries share projection scratch only within one control screen. */
final class ControlPicking {
    private static final double PICK_RANGE = 256.0;
    private final ViewProjector.ScreenPoint screen = new ViewProjector.ScreenPoint();

    void selectAllOnScreen(int width, int height, UiToolbar toolbar, boolean append) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        if (!append) {
            ControlSelection.clear();
        }
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof GdynNpc) || !isSelectable(entity)) {
                continue; // 双击选同屏的：只选 NPC
            }
            if (screen.center(entity.getBoundingBox(), width, height) && screen.x >= 0 && screen.x < width && screen.y >= 0 && screen.y < height
                    && !toolbar.contains(screen.x, screen.y)) {
                ControlSelection.add(entity);
            }
        }
    }

    void selectBuildingsOnScreen(int width, int height, net.minecraft.resources.ResourceLocation typeId) {
        ControlSelection.clear();
        for (var v : com.gaodynasty.gdynworld.internal.building.ClientBuildings.buildings()) {
            if (v.typeId().equals(typeId)) {
                var pos = v.bounds().getCenter();
                if (screen.project(pos.getX()+.5, pos.getY()+.5, pos.getZ()+.5, width, height) && screen.x >= 0 && screen.x <= width && screen.y >= 0 && screen.y <= height) {
                    ControlSelection.addBuilding(v.id());
                }
            }
        }
    }

    void selectInBox(int width, int height, double boxStartX, double boxStartY, double boxEndX, double boxEndY) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        double x0 = Math.min(boxStartX, boxEndX), x1 = Math.max(boxStartX, boxEndX);
        double y0 = Math.min(boxStartY, boxEndY), y1 = Math.max(boxStartY, boxEndY);
        // 框里有 NPC 就只选 NPC，没有再选玩家，再没有选原版生物（几类互斥）。
        List<Entity> npcs = new ArrayList<>(), players = new ArrayList<>(), mobs = new ArrayList<>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!isSelectable(entity)) {
                continue;
            }
            if (screen.center(entity.getBoundingBox(), width, height) && screen.x >= x0 && screen.x <= x1 && screen.y >= y0 && screen.y <= y1) {
                (entity instanceof GdynNpc ? npcs : entity instanceof net.minecraft.world.entity.player.Player ? players : mobs).add(entity);
            }
        }
        (!npcs.isEmpty() ? npcs : !players.isEmpty() ? players : mobs).forEach(ControlSelection::add);
    }

    /** 在线索下可选择的 NPC,不隐藏在方块后面，或 null. */
    @Nullable
    Entity entityAt(int width, int height, double mouseX, double mouseY) {
        return entityAt(width, height, mouseX, mouseY, ControlPicking::isSelectable);
    }

    Entity entityAt(int width, int height, double mouseX, double mouseY, java.util.function.Predicate<Entity> filter) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return null;
        }
        Vec3 start = ViewProjector.cameraPosition();
        Vec3 end = start.add(ViewProjector.rayDirection(mouseX, mouseY, width, height).scale(PICK_RANGE));

        HitResult blockHit = mc.level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        double bestSq = blockHit.getType() == HitResult.Type.MISS ? Double.MAX_VALUE : blockHit.getLocation().distanceToSqr(start);

        Entity best = null;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!filter.test(entity)) {
                continue;
            }
            AABB box = entity.getBoundingBox().inflate(entity.getPickRadius() + 0.1);
            Optional<Vec3> hit = box.clip(start, end);
            if (hit.isPresent()) {
                double sq = hit.get().distanceToSqr(start);
                if (sq < bestSq) {
                    bestSq = sq;
                    best = entity;
                }
            }
            if (entity.isMultipartEntity()) {   // 多体节（NPC、末影龙……）：点中任何一节都算本体
                for (var part : entity.getParts()) {
                    Optional<Vec3> ph = part.getBoundingBox().inflate(0.1).clip(start, end);
                    if (ph.isPresent()) {
                        double sq = ph.get().distanceToSqr(start);
                        if (sq < bestSq) {
                            bestSq = sq;
                            best = entity;
                        }
                    }
                }
            }
        }
        return best;
    }

    /** 能选中的：NPC、玩家（旁观者除外），设置里开了「框选原版生物」时还有原版和模组的 Mob。能不能下令由服务端判断。 */
    private static boolean isSelectable(Entity entity) {
        return entity instanceof GdynNpc npc && npc.isAlive()
                || entity instanceof net.minecraft.world.entity.player.Player p && p.isAlive() && !p.isSpectator()
                || entity instanceof net.minecraft.world.entity.Mob m && m.isAlive()
                        && com.gaodynasty.gdynworld.internal.config.GdynClientConfig.selectMobs();
    }
}
