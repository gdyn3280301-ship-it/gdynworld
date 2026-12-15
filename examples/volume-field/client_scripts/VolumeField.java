import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Sneak once with an amethyst shard (energy) or a snowball (mist). Sneak again to relocate. */
public class VolumeField extends ClientScript {
    private long field,light;
    private boolean held;

    @Override public void tick() {
        var mc=Minecraft.getInstance();
        var player=mc.player;
        if(player==null || mc.level==null || mc.isPaused()) return;
        boolean down=mc.options.keyShift.isDown();
        boolean pressed=down && !held;
        held=down;
        if(!pressed || mc.screen!=null) return;
        var item=player.getMainHandItem();
        boolean energy=item.is(Items.AMETHYST_SHARD);
        if(!energy && !item.is(Items.SNOWBALL)) return;
        clear();
        Vec3 eye=player.getEyePosition();
        Vec3 aim=eye.add(player.getLookAngle().scale(5));
        var hit=mc.level.clip(new ClipContext(eye,aim,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        Vec3 center=hit.getType()==HitResult.Type.MISS?aim:
                hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(0.35));
        if(energy) {
            field=ClientShaders.at(center,"gdynworld:energy_field",
                    Shaders.billboard(2.4).color(0x65DCFF).param(0,2.3).param(1,2.7)
                            .param(2,0.65).param(3,5).seconds(12));
            light=ClientShaders.at(center,"gdynworld:point_light",
                    Shaders.billboard(4).color(0x477EFF).param(0,0.48).seconds(12));
        } else {
            field=ClientShaders.at(center,"gdynworld:volume_mist",
                    Shaders.billboard(3).color(0xBCD8F4).param(0,3).param(1,2.2)
                            .param(2,0.32).seconds(12));
        }
    }

    private void clear() {
        if(field!=0) ClientShaders.stop(field);
        if(light!=0) ClientShaders.stop(light);
        field=light=0;
    }

    @Override public void close() { clear(); }
}
