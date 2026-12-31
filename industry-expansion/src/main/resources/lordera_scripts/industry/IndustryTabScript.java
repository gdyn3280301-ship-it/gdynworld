package industry.core;

import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.api.script.ScriptTabs;
import com.gaodynasty.gdynworld.api.script.TabScript;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 「领主纪元：工业」专属创造物品栏标签页。 */
@Script(defaultOn = true)
public final class IndustryTabScript extends TabScript {
    @Override
    public String id() {
        return "lordera_industry:main";
    }

    @Override
    public void configure(ScriptTabs def) {
        def.title("itemGroup.lordera_industry.main")
                .icon(Items.BLAST_FURNACE)
                .stack(() -> ScriptItem.stackOf("lordera_industry:prospecting_hammer", 1))
                .stack(() -> new ItemStack(StormLampScript.STORM_LAMP.block()))
                .stack(() -> new ItemStack(BlastFurnaceMultiblock.HEARTH.block()))
                .stack(() -> new ItemStack(CokeOvenMultiblock.COKE_OVEN_DOOR.block()))
                .stack(() -> new ItemStack(SteamBoilerMultiblock.STEAM_BOILER.block()))
                .stack(() -> new ItemStack(IndustryAlloysAndRefractory.FIREBRICK.block()))
                .stack(() -> CokeOvenMultiblock.COKE.stack(1))
                .stack(() -> IndustryAlloysAndRefractory.STEEL_INGOT.stack(1))
                .stack(() -> IndustryAlloysAndRefractory.BRASS_INGOT.stack(1))
                .stack(() -> new ItemStack(MiningDrillAndCharge.MINING_DRILL.block()))
                .stack(() -> new ItemStack(MiningDrillAndCharge.MINING_CHARGE.block()))
                .stack(() -> new ItemStack(IndustryOresAndResources.RUBBER_LOG_TAP.block()))
                .stack(() -> IndustryOresAndResources.RAW_LATEX.stack(1))
                .stack(() -> IndustryOresAndResources.INDUSTRIAL_RUBBER.stack(1))
                .stack(() -> IndustryOresAndResources.PLANT_OIL.stack(1))
                .stack(() -> IndustryOresAndResources.SLAG.stack(1))
                .stack(() -> new ItemStack(IndustryOresAndResources.SLAG_CONCRETE.block()))
                .stack(() -> new ItemStack(IndustryOresAndResources.TIN_ORE.block()))
                .stack(() -> new ItemStack(IndustryOresAndResources.ZINC_ORE.block()))
                .stack(() -> new ItemStack(IndustryOresAndResources.BAUXITE_ORE.block()))
                .stack(() -> new ItemStack(IndustryOresAndResources.SULFUR_ORE.block()))
                .stack(() -> new ItemStack(IndustryOresAndResources.SALTPETER_ORE.block()))
                .stack(() -> new ItemStack(IndustryOresAndResources.LIMESTONE.block()));
    }
}
