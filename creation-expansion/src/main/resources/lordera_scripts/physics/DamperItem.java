package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.script.ScriptItem;

/** 阻尼器：不管多长都不使劲，只拦着两头，越快拦得越狠。和弹簧并排装就是减震。 */
public final class DamperItem extends LinkItem {
    public DamperItem() {
        super("damper");
    }

    @Override public void configure(ScriptItem def) {
        def.texture("minecraft:item/iron_ingot").stackSize(1);
    }

    @Override protected Joints.Joint link(Spot a, Spot b, Spot from) {
        return Joints.rope(this, a.body(), a.world(), b.body(), b.world());
    }
}
