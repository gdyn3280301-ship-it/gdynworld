package core;

import com.gaodynasty.gdynworld.api.physics.Landing;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import net.minecraft.server.MinecraftServer;

/** Residual impact at the bottom only. Vanilla still moves the swimmer. */
@Script(defaultOn = true)
public class BasicImmersion extends RuleScript {
    static final Param.Dbl DRAG = Param.decimal("drag", 0.65).range(0, 4).step(0.05);

    @Override
    public void onAttach(MinecraftServer server) {
        own(Landing.CONTACT.on(100, this::land));
    }

    private void land(Landing hit) {
        if (hit.waterDepth <= 0) return;
        double g = hit.entity.getGravity() * 400.0;
        if (g <= 0) return;
        // Quadratic drag: d(v^2)/dy = -k v^2. Convert remaining specific
        // energy back to vanilla fall distance, before protection and fallOn.
        double height = hit.speed * hit.speed / (2 * g);
        hit.distance(height * Math.exp(-DRAG.get(this) * hit.waterDepth));
    }
}
