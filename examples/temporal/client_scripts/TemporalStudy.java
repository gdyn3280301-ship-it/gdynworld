import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import visuals.DepthPyramid;
import visuals.PassGroup;
import visuals.SceneInputs;
import visuals.SurfacePass;
import visuals.TemporalPass;
import static visuals.SceneInputs.Stage.FINAL;

/** Sneak with a clock. Select a layer with the other hand before activating. */
public final class TemporalStudy extends ClientScript {
    private final TemporalPass resolve=new TemporalPass();
    private final PassGroup inspect=new PassGroup();
    private Object world;
    private boolean held;

    @Override public void tick() {
        var mc=Minecraft.getInstance();
        if (world!=mc.level) {
            close();
            world=mc.level;
        }
        if (mc.player==null || mc.level==null) return;
        boolean down=mc.options.keyShift.isDown(), pressed=down && !held;
        held=down;
        if (!pressed || mc.screen!=null || mc.isPaused() || !mc.player.getMainHandItem().is(Items.CLOCK)) return;
        if (resolve.active() || inspect.active()) {
            stop();
            return;
        }
        var off=mc.player.getOffhandItem();
        if (off.is(Items.FEATHER)) inspect.replace(group -> {
            TemporalPass.motion(group,FINAL,300,"study:motion",.5f);
            var show=SurfacePass.input(SceneInputs.at(FINAL),"Velocity","study:motion");
            group.open(301,"server:study_motion",show);
        });
        else if (off.is(Items.SPYGLASS)) inspect.replace(group -> {
            var pyramid=new DepthPyramid("study:hiz",5);
            pyramid.build(group,FINAL,300);
            var show=pyramid.input(SceneInputs.at(FINAL),"RangeDepth",5);
            group.open(305,"server:study_hiz",show);
        });
        else resolve.open("study:temporal",FINAL,300,.88f,off.is(Items.AMETHYST_SHARD));
    }

    private void stop() {
        resolve.close();
        inspect.close();
    }

    @Override public void close() {
        stop();
        held=false;
        world=null;
    }
}
