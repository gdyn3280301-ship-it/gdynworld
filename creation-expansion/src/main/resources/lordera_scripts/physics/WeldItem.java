package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.script.ScriptItem;

/** 焊：按现在的相对位置粘死。 */
public final class WeldItem extends LinkItem {
    public WeldItem() {
        super("weld");
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/physics_weld").stackSize(1);
    }

    @Override protected Joints.Joint link(Spot a, Spot b, Spot from) {
        return Joints.fix(this, a.body(), b.body());
    }
}
