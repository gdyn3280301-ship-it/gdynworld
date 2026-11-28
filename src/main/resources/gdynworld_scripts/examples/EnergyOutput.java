package examples;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Example building script: "EnergyOutput". Attach it with the script wand (right-click a basic
 * energy station); every building of that type runs it.
 */
public class EnergyOutput extends BuildingScript {
    /** Passive skill "produce": every 200 ticks (10 s), while the building works, one redstone into its storage. */
    @Effect(interval = 200, when = "working", reason = "effect.EnergyOutput.produce.reason")
    public void produce(BuildingInstance building) {
        ItemHandlerHelper.insertItem(building.storage(), new ItemStack(Items.REDSTONE), false);
    }

    boolean working(BuildingInstance building) {
        return building.functional() && !building.demolishing();
    }
}
