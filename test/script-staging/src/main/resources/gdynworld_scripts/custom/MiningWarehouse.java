package custom;

import com.gaodynasty.gdynworld.api.script.Bar;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.Needs;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.Urgency;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import net.minecraft.world.item.Items;

import java.util.List;

/** 把仓库设置为收货点，使用现有调度预约和运输产物。 */
public class MiningWarehouse extends BuildingScript {
    private static final List<Res> PRODUCTS = List.of(
            Res.item(Items.RAW_IRON), Res.item(Items.RAW_COPPER), Res.item(Items.RAW_GOLD),
            Res.item(Items.COAL), Res.item(Items.LAPIS_LAZULI), Res.item(Items.REDSTONE),
            Res.item(Items.DIAMOND), Res.item(Items.EMERALD), Res.item(Items.QUARTZ),
            Res.item(Items.IRON_NUGGET), Res.item(Items.GOLD_NUGGET));

    @Param(order = 0)
    boolean collect;

    @Param(min = 1, max = 64, step = 1, order = 1)
    int targetPerItem = 16;

    @Override
    public boolean shareStorage(BuildingInstance building) {
        return !collect;
    }

    @Override
    public void needs(BuildingInstance building, Needs out) {
        if (!collect) {
            return;
        }
        var storage = building.storage();
        if (storage.getSlots() == 0) {
            return;
        }
        for (Res product : PRODUCTS) {
            int missing = targetPerItem - Gdyn.Items.count(storage, product.asItem());
            out.need(product, missing).urgency(Urgency.LOW).via(Channel.HAUL);
        }
    }

    @Override
    public List<Bar> bars(BuildingInstance building) {
        if (!collect) {
            return List.of();
        }
        var storage = building.storage();
        long total = 0;
        int filled = 0;
        for (Res product : PRODUCTS) {
            int amount = Gdyn.Items.count(storage, product.asItem());
            total += amount;
            filled += Math.min(targetPerItem, amount);
        }
        float progress = filled / (float) (targetPerItem * PRODUCTS.size());
        return List.of(Bar.of("bar.gdynworld.mining.warehouse_stock", progress, 0xFF6DB1D9).withText(Long.toString(total)));
    }
}
