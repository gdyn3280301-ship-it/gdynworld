package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.registry.GdynItems;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Finds the NPC the player is looking at (long range, blocked by walls). */
public final class NpcTargeting {
    public static final double SPYGLASS_RANGE = 64.0;

    private NpcTargeting() {}

    public static boolean hasSpyglass(Player player) {
        return player.getMainHandItem().is(GdynItems.NPC_SPYGLASS.get())
                || player.getOffhandItem().is(GdynItems.NPC_SPYGLASS.get())
                || player.getItemBySlot(EquipmentSlot.HEAD).is(GdynItems.NPC_SPYGLASS.get());
    }

    @Nullable
    public static GdynNpc lookedAt(Player player, double range, float partialTick) {
        Vec3 eye = player.getEyePosition(partialTick);
        Vec3 look = player.getViewVector(partialTick);
        Vec3 end = eye.add(look.scale(range));

        HitResult block = player.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double max = block.getType() == HitResult.Type.MISS ? range : block.getLocation().distanceTo(eye);
        end = eye.add(look.scale(max));

        AABB area = player.getBoundingBox().expandTowards(look.scale(max)).inflate(1.0);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, eye, end, area,
                e -> e instanceof GdynNpc npc && npc.isAlive(), max * max);
        return hit != null ? (GdynNpc) hit.getEntity() : null;
    }
}
