package core;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Penetration;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;

/** Material presets. A compacted cell is still the original block. */
@Script(defaultOn = true)
public final class SoftMedia extends RuleScript {
    @Override public void onAttach(MinecraftServer server) {
        var foliage = new Penetration(.12,.06,0,.012,.04,1,Double.POSITIVE_INFINITY);
        var powder = new Penetration(.4,2,1,.35,.3,.4,Double.POSITIVE_INFINITY);
        var snow = new Penetration(1.6,9,5,1.2,1,.08,Double.POSITIVE_INFINITY);
        var sand = new Penetration(3,17,12,2.2,2,.035,Double.POSITIVE_INFINITY);
        for (var block : BuiltInRegistries.BLOCK)
            if (block instanceof LeavesBlock) Bodies.penetration(this,block,foliage);
        Bodies.penetration(this,Blocks.POWDER_SNOW,powder);
        Bodies.penetration(this,Blocks.SNOW,snow);
        Bodies.penetration(this,Blocks.SNOW_BLOCK,snow);
        Bodies.penetration(this,Blocks.SAND,sand);
        Bodies.penetration(this,Blocks.RED_SAND,sand);
        Bodies.penetration(this,Blocks.SOUL_SAND,sand);
        Bodies.penetration(this,Blocks.GRAVEL,new Penetration(8,28,12,3,1,.02,Double.POSITIVE_INFINITY));
    }
}
