package core;

import com.gaodynasty.gdynworld.api.physics.LivingMotion;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import java.util.IdentityHashMap;

/** One server-wide policy. No per-entity script dispatch or position corrections. */
@Script(defaultOn = true)
public class BasicLocomotion extends RuleScript {
    static final Param.Dbl GRAVITY = Param.decimal("gravity", 1).range(0.1, 3).step(0.05);
    static final Param.Dbl GRIP = Param.decimal("grip", 1).range(0.25, 1.25).step(0.05);
    static final Param.Dbl AIR = Param.decimal("air", 1).range(0, 1.5).step(0.05);
    static final Param.Dbl WET = Param.decimal("wet", 0.85).range(0.25, 1).step(0.05);

    static final Param.Dbl INERTIA = Param.decimal("inertia", 0.03).range(0, 0.5).step(0.01);
    static final Param.Dbl TURN = Param.decimal("turn", 0.85).range(0, 1).step(0.05);
    static final Param<Boolean> MATERIALS = Param.bool("materials", true);
    private LivingMotion rule;

    @Override
    public void onAttach(MinecraftServer server) {
        rule = LivingMotion.register(this);
        var table = new IdentityHashMap<Block, LivingMotion.Surface>();
        var hard = new LivingMotion.Surface(1, 1, 1);
        var timber = new LivingMotion.Surface(1, 0.7F, 1);
        var soft = new LivingMotion.Surface(1.06F, 0, 0.97F);
        var deep = new LivingMotion.Surface(1.10F, 0, 0.94F);
        for (Block block : BuiltInRegistries.BLOCK) {
            if (block == Blocks.SAND || block == Blocks.RED_SAND || block == Blocks.GRAVEL
                    || block == Blocks.SNOW_BLOCK) table.put(block, soft);
            else if (block == Blocks.MUD || block == Blocks.POWDER_SNOW) table.put(block, deep);
            // Preserve vanilla ice, soul speed, honey and slime behavior.
            else if (block != Blocks.SOUL_SAND && block != Blocks.ICE && block != Blocks.BLUE_ICE
                    && block != Blocks.FROSTED_ICE && block != Blocks.PACKED_ICE) {
                var sound = block.defaultBlockState().getSoundType();
                if (sound == SoundType.STONE || sound == SoundType.METAL || sound == SoundType.COPPER) table.put(block, hard);
                else if (sound == SoundType.WOOD) table.put(block, timber);
            }
        }
        rule.surfaces(table);
        updateMotion(server);
    }

    @Update(interval = 4)
    public void updateMotion(MinecraftServer server) {
        rule.set(GRAVITY.get(this), GRIP.get(this), AIR.get(this), WET.get(this),
                INERTIA.get(this), TURN.get(this), MATERIALS.get(this));
    }
}
