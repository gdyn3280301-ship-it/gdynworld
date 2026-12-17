import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.api.script.client.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import java.util.Optional;
import java.util.WeakHashMap;

public class ToolPose extends ClientScript {
    private static final String TOOL="demo:tool";
    private static final ScriptModel VIEW=ScriptModel.define("demo:tool_view")
            .glb("local:models/tech_tool").animation("Idle");
    private static final class Blend {
        double last=Double.NaN, lift;
    }
    private final WeakHashMap<AbstractClientPlayer,Blend> blends=new WeakHashMap<>();
    private RenderHooks.Binding firstPerson;

    @Override public void init() {
        GlbEquipment.hideItemWhenMounted(TOOL,GlbEquipment.Slot.RIGHT_HAND,s->s.is(Items.BLAZE_ROD));
        GlbArmPose.register(TOOL,this::aim);
        // The persistent attachment supplies the last few lowering frames after tool removal.
        GlbArmPose.register("demo:orb",(player,side,out)->{
            if(!ClientPlayerModels.attached(player,TOOL) && blends.containsKey(player)) aim(player,side,out);
        });
        GlbAnimation.register(TOOL,(player,out)->{
            // Tool axis correction in palm space. Use non-zero angles for differently authored grips.
            out.wrist(0,0,0);
        });
        firstPerson=RenderHooks.HAND_APPEARANCE.on((frame,previous)->{
            if(previous.isPresent() || frame.arm()!=HumanoidArm.RIGHT ||
                    !frame.hand().stack().is(Items.BLAZE_ROD) ||
                    !ClientPlayerModels.attached(frame.player(),TOOL)) return previous;
            var position=new Vec3(.28,-.32-.18*frame.hand().equip(),-.44);
            return Optional.of(new RenderHooks.HandAppearance(VIEW,
                    new RenderHooks.Pose(position,new Vec3(180,0,0),1),false));
        });
    }

    private void aim(AbstractClientPlayer player,HumanoidArm side,GlbArmPose.Control out) {
        if(side!=HumanoidArm.RIGHT) return;
        var right=player.getMainArm()==side?player.getMainHandItem():player.getOffhandItem();
        boolean up=right.is(Items.BLAZE_ROD) && ClientPlayerModels.attached(player,TOOL);
        var b=blends.computeIfAbsent(player,k->new Blend());
        double now=player.tickCount+(double)Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        double dt=now-b.last;
        b.last=now;
        if(!(dt>=0 && dt<20)) dt=0;
        b.lift=Math.clamp(b.lift+dt*(up?.20:-1.0/7),0,1);
        if(!up && b.lift==0) { blends.remove(player); return; }
        double w=b.lift*b.lift*(3-2*b.lift);
        out.rotation(-90+out.pitch(),out.yaw(),0,w);
    }

    @Override public void close() {
        if(firstPerson!=null) firstPerson.close();
        firstPerson=null;
        blends.clear();
    }
}
