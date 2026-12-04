package examples;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Interaction;
import com.gaodynasty.gdynworld.api.script.Tasks;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * 建筑脚本示例「EnergyOutput」。拿脚本法杖右键基础能源站，将它挂到该建筑类型。同类型的每座建筑都会运行。
 */
public class EnergyOutput extends BuildingScript {
    /** 被动技能「produce」。建筑运作时每 200 个游戏刻（约 10 秒）尝试往仓储放入一颗红石。 */
    @Effect(interval = 200, when = "working")
    public void produce(BuildingInstance building) {
        ItemHandlerHelper.insertItem(building.storage(), new ItemStack(Items.REDSTONE), false);
    }

    /** 视图：仓储里还剩多少红石（没有「红石」这个属性，只是把库存显示成一条，红到暗红渐变）。 */
    @Override
    public java.util.List<com.gaodynasty.gdynworld.api.script.Bar> bars(BuildingInstance building) {
        return java.util.List.of(com.gaodynasty.gdynworld.api.script.Bar.stock(building, "bar.EnergyOutput.redstone",
                com.gaodynasty.gdynworld.api.script.Res.item(Items.REDSTONE), 64, 0xFFFF6A5F, 0xFF8B0000));
    }

    com.gaodynasty.gdynworld.api.script.Usable working(BuildingInstance building) {
        return com.gaodynasty.gdynworld.api.script.Usable.when(building.functional() && !building.demolishing(),
                "effect.EnergyOutput.produce.reason");
    }

    /**
     * 默认交互「collect」。选中单位并右键能源站后，单位会走过去取红石。仓储有红石时才提供此交互。
     */
    @Interaction(isDefault = true, when = "hasRedstone")
    public NpcTask collect(GdynNpc npc, BuildingInstance building) {
        return Tasks.visit(building, "withdrawing",
                (n, storage) -> Tasks.withdraw(n, storage, stack -> stack.is(Items.REDSTONE), 64));
    }

    /** 交互的判断：仓储里有红石才能用，没有就在菜单里变灰并说原因。 */
    com.gaodynasty.gdynworld.api.script.Usable hasRedstone(BuildingInstance building) {
        return com.gaodynasty.gdynworld.api.script.Usable.when(containsRedstone(building), "interaction.EnergyOutput.collect.empty");
    }

    private boolean containsRedstone(BuildingInstance building) {
        var storage = building.storage();
        for (int i = 0; i < storage.getSlots(); i++) {
            if (storage.getStackInSlot(i).is(Items.REDSTONE)) {
                return true;
            }
        }
        return false;
    }
}
