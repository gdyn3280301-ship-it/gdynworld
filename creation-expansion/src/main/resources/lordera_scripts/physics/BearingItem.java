package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.script.ScriptItem;

/** 轴承：绕先点的那一面朝外的方向转。先点轴装在哪，再点要跟着转的（或者底座）。 */
public final class BearingItem extends LinkItem {
    public BearingItem() {
        super("bearing");
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/physics_bearing").stackSize(1);
    }

    @Override protected Joints.Joint link(Spot a, Spot b, Spot from) {
        return Joints.hinge(this, a.body(), b.body(), from.world(), outward(a, from));
    }
}
