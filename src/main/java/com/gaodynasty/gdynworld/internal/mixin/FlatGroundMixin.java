package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.movement.FlatGround;
import com.gaodynasty.gdynworld.internal.physics.movement.MotionReuse;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import org.spongepowered.asm.mixin.Unique;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.List;
import java.util.Optional;

@Mixin(Entity.class)
abstract class FlatGroundMixin {
    @Unique private MotionReuse gdynworld$geometry;

    @Unique private MotionReuse gdynworld$reuse() {
        if (!((Object)this instanceof GdynNpc npc) || !(npc.level() instanceof net.minecraft.server.level.ServerLevel server) || !GdynServerConfig.motionReuse()
                || !server.getServer().isSameThread()) return null;
        if (gdynworld$geometry == null) gdynworld$geometry = new MotionReuse();
        return gdynworld$geometry;
    }

    @WrapOperation(method = "collide", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/phys/AABB;expandTowards(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/AABB;"), require = 0)
    private AABB gdynworld$sweep(AABB box, Vec3 v, Operation<AABB> original) {
        MotionReuse cache = gdynworld$reuse();
        return cache == null ? original.call(box, v) : cache.sweep(box, v);
    }

    @WrapOperation(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/AABB;deflate(D)Lnet/minecraft/world/phys/AABB;"), require = 0)
    private AABB gdynworld$inset(AABB box, double amount, Operation<AABB> original) {
        MotionReuse cache = gdynworld$reuse();
        return cache == null ? original.call(box, amount) : cache.inset(box, amount);
    }

    @WrapOperation(method = "checkSupportingBlock", at = @At(value = "NEW",
            target = "(DDDDDD)Lnet/minecraft/world/phys/AABB;"), require = 0)
    private AABB gdynworld$feet(double x, double y, double z, double x1, double y1, double z1, Operation<AABB> original) {
        MotionReuse cache = gdynworld$reuse();
        return cache == null ? original.call(x, y, z, x1, y1, z1) : cache.support(x, y, z, x1, y1, z1);
    }

    @WrapOperation(method = "isInWall", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/AABB;ofSize(Lnet/minecraft/world/phys/Vec3;DDD)Lnet/minecraft/world/phys/AABB;"), require = 0)
    private AABB gdynworld$eyes(Vec3 p, double w, double h, double d, Operation<AABB> original) {
        MotionReuse cache = gdynworld$reuse();
        return cache == null ? original.call(p, w, h, d) : cache.eyes(p, w, h, d);
    }

    @WrapOperation(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;multiply(DDD)Lnet/minecraft/world/phys/Vec3;"), require = 0)
    private Vec3 gdynworld$speed(Vec3 v, double x, double y, double z, Operation<Vec3> original) {
        if (x == 1 && y == 1 && z == 1 && v.getClass() == Vec3.class && gdynworld$reuse() != null) return v;
        return original.call(v, x, y, z);
    }

    @WrapOperation(method = "moveRelative", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;add(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"), require = 0)
    private Vec3 gdynworld$noInput(Vec3 v, Vec3 input, Operation<Vec3> original) {
        if (input == Vec3.ZERO && v.getClass() == Vec3.class && gdynworld$reuse() != null
                && MotionReuse.same(v.x, v.x + 0.0) && MotionReuse.same(v.y, v.y + 0.0)
                && MotionReuse.same(v.z, v.z + 0.0)) return v;
        return original.call(v, input);
    }

    // Keep Entity.collide's outer hooks, step-up and dynamic surface resolution intact.
    @WrapOperation(method = "collide", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;collideBoundingBox(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/world/level/Level;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;"), require = 0)
    private Vec3 gdynworld$flatMove(Entity e, Vec3 v, AABB box, Level level, List<VoxelShape> others, Operation<Vec3> original) {
        if (others.isEmpty()) {
            Vec3 result = FlatGround.move(e, level, box, v, gdynworld$reuse());
            if (result != null) return result;
        }
        return original.call(e, v, box, level, others);
    }

    @WrapOperation(method = "checkSupportingBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;findSupportingBlock(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/Optional;"), require = 0)
    private Optional<BlockPos> gdynworld$flatSupport(Level level, Entity e, AABB box, Operation<Optional<BlockPos>> original) {
        Optional<BlockPos> result = FlatGround.support(e, level, box);
        return result != null ? result : original.call(level, e, box);
    }
}
