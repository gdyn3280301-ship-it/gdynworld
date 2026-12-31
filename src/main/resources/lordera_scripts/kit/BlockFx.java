package core.kit;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.script.Particles;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Pass the original level and local block position, including on moving structures. */
public final class BlockFx {
    private BlockFx() {}

    public static void sound(ServerLevel level, BlockPos pos, SoundEvent sound, float volume, float pitch) {
        if (!(BlockPiece.realLevel(level) instanceof ServerLevel world)) return;
        var point = BlockPiece.real(level, pos);
        world.playSound(null, point.x, point.y, point.z, sound, SoundSource.BLOCKS, volume, pitch);
    }

    public static void particle(ServerLevel level, BlockPos pos, ParticleOptions type, int count,
                                double spread, double speed) {
        particle(level, pos, type, 0.5, count, spread, spread, spread, speed);
    }

    /** Height above the local block bottom, in blocks. Spread is along world axes. */
    public static void particle(ServerLevel level, BlockPos pos, ParticleOptions type, double height,
                                int count, double dx, double dy, double dz, double speed) {
        if (BlockPiece.realLevel(level) instanceof ServerLevel world) {
            Vec3 point = BlockPiece.real(level, new Vec3(pos.getX()+0.5, pos.getY()+height, pos.getZ()+0.5));
            Particles.send(world, type, point, count, dx, dy, dz, speed);
        }
    }
}
