package creation.tools;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import net.minecraft.server.MinecraftServer;

@Script(defaultOn = true)
public final class WorkshopTransfers extends RuleScript {
    @Override public void onAttach(MinecraftServer server) {
        own(Bodies.PIECE_TRANSFER.on(ShipWorkshop::transfer));
    }
}
