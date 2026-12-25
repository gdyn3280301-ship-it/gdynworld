package npc;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Process;
import com.gaodynasty.gdynworld.api.script.Production;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 一条转换出好几样东西：要么全放下，要么一样都不动。 */
public class ProductionTest extends ScriptTest {
    private static final Process PAIR = Process.of("test:pair").in(Res.item(Items.COBBLESTONE), 2)
            .out(Res.item(Items.IRON_SWORD), 1).out(Res.item(Items.IRON_PICKAXE), 1).runs(1).ticks(1);
    /** 两样能叠的，各差一点就满一格。 */
    private static final Process STACKS = Process.of("test:stacks").in(Res.item(Items.COBBLESTONE), 2)
            .out(Res.item(Items.IRON_NUGGET), 40).out(Res.item(Items.GOLD_NUGGET), 40).runs(1).ticks(1);

    private static int count(Container c, Item item) {
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) if (c.getItem(i).is(item)) n += c.getItem(i).getCount();
        return n;
    }

    private static Container fill(TestSite t, int cobble, int empty) {
        var c = (Container) t.level().getBlockEntity(Plots.barrelPos(t));
        c.clearContent();
        c.setItem(0, new ItemStack(Items.COBBLESTONE, cobble));
        for (int i = 1; i < c.getContainerSize() - empty; i++) c.setItem(i, new ItemStack(Items.DIRT, 64));
        return c;
    }

    @Test
    @Coroutine
    public void allOrNothing(TestSite t) {
        BuildingInstance b = Plots.barrel(t, "production", null);
        for (int i = 0; i < 100 && !b.functional(); i++) sleep(2);
        t.expect("building works", b.functional());

        Production pair = Production.declared().withOverride(x -> PAIR);
        Container c = fill(t, 10, 1);
        for (int i = 0; i < 3; i++) pair.tick(t.level(), b, 1);
        t.expect("one free slot: no sword", count(c, Items.IRON_SWORD)).is(0);
        t.expect("one free slot: no pickaxe", count(c, Items.IRON_PICKAXE)).is(0);
        t.expect("one free slot: nothing spent", count(c, Items.COBBLESTONE)).is(10);
        c.setItem(5, ItemStack.EMPTY);
        pair.tick(t.level(), b, 1);
        t.expect("two free slots: sword", count(c, Items.IRON_SWORD)).is(1);
        t.expect("two free slots: pickaxe", count(c, Items.IRON_PICKAXE)).is(1);
        t.expect("two free slots: spent once", count(c, Items.COBBLESTONE)).is(8);

        pair = Production.declared().withOverride(x -> PAIR);
        c = fill(t, 2, 1);
        for (int i = 0; i < 3; i++) pair.tick(t.level(), b, 1);
        t.expect("the inputs' own slot counts as room", count(c, Items.IRON_SWORD) + count(c, Items.IRON_PICKAXE)).is(2);

        Production stacks = Production.declared().withOverride(x -> STACKS);
        c = fill(t, 10, 1);
        for (int i = 0; i < 3; i++) stacks.tick(t.level(), b, 1);
        t.expect("two stackables, one slot", count(c, Items.IRON_NUGGET) + count(c, Items.GOLD_NUGGET)).is(0);
        c.setItem(5, new ItemStack(Items.IRON_NUGGET, 24));
        stacks.tick(t.level(), b, 1);
        t.expect("topping up a started stack", count(c, Items.IRON_NUGGET)).is(64);
        t.expect("and the other in the free slot", count(c, Items.GOLD_NUGGET)).is(40);
        Plots.remove(t, b);
    }
}
