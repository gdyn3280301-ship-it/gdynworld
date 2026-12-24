package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.script.ScriptItem;

/** 滑轨：沿先点的那一面朝外的方向来回滑。 */
public final class SliderItem extends LinkItem {
    public SliderItem() {
        super("slider");
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/physics_slider").stackSize(1);
    }

    @Override protected Joints.Joint link(Spot a, Spot b, Spot from) {
        return Joints.slider(this, a.body(), b.body(), from.world(), outward(a, from));
    }
}
