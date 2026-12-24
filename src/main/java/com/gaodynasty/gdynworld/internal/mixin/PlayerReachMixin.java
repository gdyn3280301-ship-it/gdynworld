package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.space.PartCell;
import com.gaodynasty.gdynworld.internal.physics.space.PartCells;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import com.gaodynasty.gdynworld.internal.physics.space.Ship;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 「够不够得着这个方块」：船上的方块按它真正在的地方算。 */
@Mixin(Player.class)
public abstract class PlayerReachMixin {
    @Inject(method = "canInteractWithBlock", at = @At("HEAD"), cancellable = true)
    private void gdynworld$aboard(BlockPos pos, double extra, CallbackInfoReturnable<Boolean> cir) {
        if (!FarZone.far(pos.getX() >> 4, pos.getZ() >> 4)) return;
        Player p = (Player) (Object) this;
        // 人已经换算过去了就直接量；船开得快时画面晚几刻，放宽一点
        Ship s = FarZone.ship(p.level(), pos);
        if (s == null) return;
        Vec3 eye = p.getEyePosition(), at = FarZone.far(p.blockPosition()) ? Vec3.atCenterOf(pos).lerp(eye, Math.min(1, 0.5 / Math.max(0.5, eye.distanceTo(Vec3.atCenterOf(pos))))) : s.nearest(pos, eye);
        var body = s instanceof Piece x ? x.body() : s instanceof PartCells.Cell x ? x.body : null;
        double late = body != null ? Math.min(4, body.velocity().subtract(p.getDeltaMovement().scale(20)).length() * 0.2) : 0;
        double r = p.blockInteractionRange() + extra + late;
        cir.setReturnValue(at.distanceToSqr(eye) < r * r);
    }

    /** 零件旁边那一格不是真地方，水、火、刷怪蛋不能放过去。 */
    @Inject(method = "mayUseItemAt", at = @At("HEAD"), cancellable = true)
    private void gdynworld$beside(BlockPos pos, net.minecraft.core.Direction side, net.minecraft.world.item.ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        Player p = (Player) (Object) this;
        if (FarZone.far(pos) && FarZone.ship(p.level(), pos.relative(side.getOpposite())) instanceof PartCell) cir.setReturnValue(false);
    }
}
