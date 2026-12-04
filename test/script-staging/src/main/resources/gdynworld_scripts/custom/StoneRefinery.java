package custom;

import com.gaodynasty.gdynworld.api.script.Bar;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.Needs;
import com.gaodynasty.gdynworld.api.script.Offers;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.Spot;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.Urgency;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.util.List;

/** 圆石提炼。电力模式自动工作，停电时有工人可慢速加工。 */
public class StoneRefinery extends BuildingScript {
    private static final Res INPUT = Res.item(Items.COBBLESTONE);
    private static final Res IRON = Res.item(Items.IRON_NUGGET);
    private static final Res GOLD = Res.item(Items.GOLD_NUGGET);
    private static final int BATCH_SIZE = 8;
    private static final int TARGET_STONE = 32;
    private static final int BATCH_WORK = 24;
    private static final int POWERED_RATE = 3;
    private int progress;

    @Override
    public List<Spot> residentSpots(BuildingInstance building) {
        return List.of(Spot.stand(4.5, 1, 4.5, 180));
    }

    @Override
    public boolean shareStorage(BuildingInstance building) {
        return false;
    }

    @Override
    public void needs(BuildingInstance building, Needs out) {
        ServerLevel level = building.level();
        if (level == null || !(MiningPower.available(level, building) || !building.residents().isEmpty())) {
            return;
        }
        out.need(INPUT, TARGET_STONE - Gdyn.Stocks.amount(building, INPUT)).urgency(Urgency.NORMAL).via(Channel.HAUL);
    }

    @Override
    public void provides(BuildingInstance building, Offers out) {
        out.offer(IRON, Gdyn.Stocks.amount(building, IRON)).via(Channel.HAUL);
        out.offer(GOLD, Gdyn.Stocks.amount(building, GOLD)).via(Channel.HAUL);
    }

    @Update(interval = 20)
    public void refine(BuildingInstance building) {
        ServerLevel level = building.level();
        if (level == null || !building.functional() || building.demolishing()) {
            return;
        }
        boolean powered = MiningPower.available(level, building);
        if (!powered && building.residents().isEmpty()) {
            return;
        }
        var storage = building.storage();
        if (Gdyn.Items.count(storage, Items.COBBLESTONE) < BATCH_SIZE) {
            return;
        }
        progress = Math.min(BATCH_WORK, progress + (powered ? POWERED_RATE : 1));
        if (progress < BATCH_WORK) {
            return;
        }
        boolean gold = level.random.nextInt(4) == 0;
        var output = new ItemStack(gold ? Items.GOLD_NUGGET : Items.IRON_NUGGET);
        if (!ItemHandlerHelper.insertItemStacked(storage, output.copy(), true).isEmpty()) {
            return;
        }
        ItemStack input = Gdyn.Items.take(storage, Items.COBBLESTONE, BATCH_SIZE);
        if (input.getCount() != BATCH_SIZE) {
            ItemStack leftover = Gdyn.Items.put(storage, input);
            if (!leftover.isEmpty()) {
                Block.popResource(level, building.bounds().getCenter(), leftover);
            }
            return;
        }
        ItemStack leftover = Gdyn.Items.put(storage, output);
        if (!leftover.isEmpty()) {
            Block.popResource(level, building.bounds().getCenter(), leftover);
        }
        progress = 0;
    }

    @Override
    public List<Bar> bars(BuildingInstance building) {
        boolean powered = building.level() != null && MiningPower.available(building.level(), building);
        boolean staffed = !building.residents().isEmpty();
        String mode = powered ? "bar.gdynworld.mining.powered"
                : staffed ? "bar.gdynworld.mining.manual" : "bar.gdynworld.mining.no_power";
        int color = powered ? 0xFF68CA80 : staffed ? 0xFFE5A955 : 0xFFCF6E57;
        return List.of(Bar.of(mode, progress / (float) BATCH_WORK, color),
                Bar.stock(building, "bar.gdynworld.mining.cobblestone", INPUT, TARGET_STONE, 0xFF979EAC, 0xFFC0C7CD),
                Bar.stock(building, "bar.gdynworld.mining.iron_nuggets", IRON, 64, 0xFF869CAD, 0xFFE2EEF5),
                Bar.stock(building, "bar.gdynworld.mining.gold_nuggets", GOLD, 64, 0xFFD1983E, 0xFFFFDA74));
    }
}
