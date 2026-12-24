package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.script.ScriptItem;

/** 扭簧：像轴承，但会弹回装上时的角度。 */
public final class TorsionItem extends LinkItem {
    public TorsionItem() {
        super("torsion");
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/physics_torsion").stackSize(1);
    }

    @Override protected Joints.Joint link(Spot a, Spot b, Spot from) {
        return Joints.hinge(this, a.body(), b.body(), from.world(), outward(a, from));
    }
}
