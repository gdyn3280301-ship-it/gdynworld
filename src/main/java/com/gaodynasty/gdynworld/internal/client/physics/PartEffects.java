package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.physics.space.PartBlock;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.extensions.common.IClientBlockExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/** 零件挖出来的碎屑用它「像」的那种方块的，位置由 {@code FarZone} 摊到整个盒子上。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
final class PartEffects implements IClientBlockExtensions {
    @SubscribeEvent
    static void register(RegisterClientExtensionsEvent event) {
        event.registerBlock(new PartEffects(), PartBlock.block());
    }

    @Override public boolean addDestroyEffects(BlockState state, Level level, BlockPos at, ParticleEngine engine) {
        BlockState like = PartBlock.made(level, at);
        if (like != null) engine.destroy(at, like);
        return true;
    }

    @Override public boolean addHitEffects(BlockState state, Level level, HitResult target, ParticleEngine engine) {
        if (!(target instanceof BlockHitResult hit) || !(level instanceof ClientLevel client)) return true;
        BlockPos at = hit.getBlockPos();
        BlockState like = PartBlock.made(level, at);
        if (like == null) return true;
        var n = hit.getDirection().getNormal();
        var r = level.random;
        double x = n.getX() == 0 ? 0.1 + r.nextDouble() * 0.8 : 0.5 + n.getX() * 0.55, y = n.getY() == 0 ? 0.1 + r.nextDouble() * 0.8 : 0.5 + n.getY() * 0.55,
                z = n.getZ() == 0 ? 0.1 + r.nextDouble() * 0.8 : 0.5 + n.getZ() * 0.55;
        Vec3 p = new Vec3(at.getX() + x, at.getY() + y, at.getZ() + z);
        engine.add(new TerrainParticle(client, p.x, p.y, p.z, 0, 0, 0, like, at).setPower(0.2F).scale(0.6F));
        return true;
    }
}
