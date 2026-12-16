import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import com.gaodynasty.gdynworld.api.script.Shaders;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import visuals.PassGroup;
import visuals.SceneInputs;
import visuals.SurfacePass;
import static visuals.SceneInputs.Stage.*;
import static visuals.SceneInputs.Input.*;

/** Optional visual inspection. Sneak with prismarine crystals to toggle, offhand chooses the layer. */
public final class SceneStudy extends ClientScript {
    private final PassGroup passes = new PassGroup();
    private Object world;
    private boolean held;
    private long view;

    @Override public void tick() {
        var mc=Minecraft.getInstance();
        if (world!=mc.level) {
            close();
            world=mc.level;
        }
        if (mc.player==null || mc.level==null) return;
        boolean down=mc.options.keyShift.isDown(), pressed=down && !held;
        held=down;
        if (!pressed || mc.screen!=null || mc.isPaused()
                || !mc.player.getMainHandItem().is(Items.PRISMARINE_CRYSTALS)) return;
        if (passes.active()) { stop(); return; }
        var off=mc.player.getOffhandItem();
        passes.replace(group -> {
            if (off.is(Items.SUNFLOWER)) {
                group.open(40,"server:study_sun",SceneInputs.at(BEFORE_TONE,SUN_SHADOW).param(0,.55));
            } else if (off.is(Items.ENDER_PEARL)) {
                var light=SceneInputs.directional(BEFORE_TONE,new net.minecraft.world.phys.Vec3(-1,.45,.7),24);
                group.open(40,"server:study_sun",light.param(0,.85).param(1,1));
            } else if (off.is(Items.SPYGLASS)) {
                group.open(40,"server:study_view",SceneInputs.at(FINAL,SECONDARY));
                view=ClientShaders.screen("gdynworld:world_view",Shaders.screen().loop()
                        .param(0,180).param(2,72).param(3,-1));
            } else if (off.is(Items.CLOCK)) {
                group.open(40,"server:study_meter",SceneInputs.at(FINAL,EXPOSURE));
            } else {
                SceneInputs.depth(group,SOLID,90,"study:opaque");
                var rim=SurfacePass.input(SceneInputs.at(BLOCK_ENTITIES),"OpaqueDepth","study:opaque");
                group.open(-10,"server:study_rim",rim.param(0,.8));
            }
        });
    }

    private void stop() {
        passes.close();
        if (view!=0) ClientShaders.stop(view);
        view=0;
    }

    @Override public void close() {
        stop();
        held=false;
        world=null;
    }
}
