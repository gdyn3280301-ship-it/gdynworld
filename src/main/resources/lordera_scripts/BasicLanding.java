package core;

import com.gaodynasty.gdynworld.api.physics.Damages;
import com.gaodynasty.gdynworld.api.physics.Landing;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

/** Server policy. Immersion adjusts the incoming energy first, vanilla applies damage once. */
@Script(defaultOn = true)
public class BasicLanding extends RuleScript {
    static final Param<Boolean> MATERIALS = Param.bool("materials", true);
    static final Param<Boolean> ROLL = Param.bool("roll", true);
    static final Param.Dbl RELIEF = Param.decimal("relief", 0.30).range(0, 0.65).step(0.05);
    static final Param<Boolean> BREAK = Param.bool("breakFragile", false);
    static final Param.Dbl THRESHOLD = Param.decimal("threshold", 9).range(3, 60).step(1);

    @Override
    public void onAttach(MinecraftServer server) {
        own(Landing.CONTACT.on(this::adjust));
        own(Landing.LANDED.on(this::fracture));
    }

    private void adjust(Landing hit) {
        double distance = hit.distance();
        if (distance <= 0) return;
        if (hit.surface.platform() && hit.speed > 0) {
            // Preserve the vanilla distance calibration on a stationary horizontal floor.
            double normal = hit.normalSpeed();
            double ratio = normal / hit.speed;
            double gravity = hit.entity.getGravity() * 400;
            if (gravity > 0) distance = Math.min(distance * ratio * ratio,
                    distance + Math.max(0, normal * normal - hit.speed * hit.speed) / (2 * gravity));
        }
        var state = hit.state;
        // These blocks already reduce fall damage or rebound in fallOn.
        if (!state.is(Blocks.HAY_BLOCK) && !state.is(Blocks.HONEY_BLOCK)
                && !state.is(Blocks.SLIME_BLOCK) && !state.is(BlockTags.BEDS)) {
            if (MATERIALS.get(this)) distance *= response(hit);
            if (distance > 3 && hit.waterDepth == 0 && ROLL.get(this)
                    && hit.entity instanceof Player player && player.isShiftKeyDown()) {
                double relief = RELIEF.get(this);
                Vec3 look = Vec3.directionFromRotation(0, player.getYRot());
                Vec3 relative = hit.incoming.subtract(hit.surface.velocity());
                double forward = relative.x * look.x + relative.z * look.z;
                // Actual forward travel is available on dedicated servers even without input packets.
                if (forward > 0.8 && relief > 0) {
                    Vec3 normal = hit.surface.normal();
                    Vec3 tangent = look.subtract(normal.scale(look.dot(normal))).normalize();
                    double slide = Math.min(2.5, Math.min(forward, hit.normalSpeed() * relief * 0.45));
                    Physics.kick(player, tangent.scale(slide));
                    distance *= 1 - relief;
                }
            }
        }
        hit.distance(distance);
    }

    private static double response(Landing hit) {
        BlockState s = hit.state;
        if (s.isAir() || s.is(Blocks.WATER) || s.is(Blocks.LAVA)) return 1;
        if (s.is(Blocks.POWDER_SNOW)) return 0.25;
        if (s.is(Blocks.SNOW_BLOCK)) return 0.50;
        if (s.is(Blocks.SNOW)) return 1 - 0.50 * s.getValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS) / 8.0;
        if (s.is(BlockTags.WOOL) || s.is(BlockTags.LEAVES)) return 0.40;
        if (s.is(BlockTags.SAND) || s.is(Blocks.SOUL_SAND) || s.is(Blocks.MUD)) return 0.75;
        if (s.is(BlockTags.PLANKS) || s.getSoundType() == SoundType.WOOD) return 0.88;
        if (fragile(s)) return 1;
        return 0.80 + 0.20 * hit.hardness();
    }

    private static boolean fragile(BlockState state) {
        return state.is(Blocks.ICE) || state.is(Blocks.FROSTED_ICE)
                || state.is(Tags.Blocks.GLASS_BLOCKS) || state.is(Tags.Blocks.GLASS_PANES);
    }

    private void fracture(Landing hit) {
        if (!BREAK.get(this) || !fragile(hit.state) || hit.distance() <= 0) return;
        // A non-block platform must never break a coincident world block.
        if (hit.surface.platform() && hit.level == hit.entity.level()) return;
        var level = hit.level;
        var pos = hit.support;
        if (!level.hasChunkAt(pos) || level.getBlockState(pos) != hit.state || hit.state.hasBlockEntity()
                || !Damages.fair(level, pos)) return;
        if (hit.entity instanceof Player player) {
            if (!player.mayBuild() || !level.mayInteract(player, pos)) return;
        } else if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) return;
        // Equivalent fall height for a standard player of mass 2. Repeated heavy hits accumulate.
        double load = hit.distance() * Physics.mass(hit.entity) / (2 * THRESHOLD.get(this));
        if (load > 0.5) Damages.add(level, pos, Math.min(1, 2 * load - 1), true);
    }
}
