package demo;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.ProductionSkill;
import com.gaodynasty.gdynworld.api.script.Processes;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.Role;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Work;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;

/**
 * 调度第一版的试玩脚本：一条两段的生产链，全靠自动调度跑起来。
 * <ol>
 *   <li>往仓库（内置的那座，箱子是共享仓储）里放圆石；</li>
 *   <li>原石提炼厂：4 圆石 → 1 铁粒（10 秒）。缺圆石 → 调度派人从仓库搬；没人在岗 → 调度派闲着的人入职；</li>
 *   <li>铁匠铺：9 铁粒 → 1 铁剑（15 秒）。缺铁粒 → 从提炼厂搬（提炼厂只对外给产出，不给原料）；</li>
 *   <li>铁剑留在铁匠铺的箱子里。</li>
 * </ol>
 * 两座建筑的住户职位就是工位（容量来自建筑类型，都是 1）。听令（H）的 NPC 不会被派。
 */
@Script(defaultOn = true)
public class DispatchDemo extends BuildingScript {
    static final ResourceLocation REFINERY = ResourceLocation.fromNamespaceAndPath("gdynworld", "builtin/stone_refinery");
    static final ResourceLocation SMITHY = ResourceLocation.fromNamespaceAndPath("gdynworld", "builtin/blacksmith");

    static boolean producer(BuildingInstance b) {
        return b.typeId().equals(REFINERY) || b.typeId().equals(SMITHY);
    }

    @Override
    public void processes(BuildingInstance b, Processes out) {
        if (!b.functional() || b.demolishing()) {
            return;
        }
        if (b.typeId().equals(REFINERY)) {
            out.add("demo:refine").in(Res.item(Items.COBBLESTONE), 4).out(Res.item(Items.IRON_NUGGET), 1)
                    .runs(8).ticks(200).role(Role.RESIDENT).work(Work.PRODUCE);
        } else if (b.typeId().equals(SMITHY)) {
            out.add("demo:forge").in(Res.item(Items.IRON_NUGGET), 9).out(Res.item(Items.IRON_SWORD), 1)
                    .runs(2).ticks(300).role(Role.RESIDENT).work(Work.PRODUCE);
        }
    }

    /** 生产建筑只对外给产出（转换声明的），箱子里的原料不给别人搬走。 */
    @Override
    public boolean shareStorage(BuildingInstance b) {
        return !producer(b);
    }

    /** 每秒推进一次生产。 */
    @Effect(interval = 20, button = false)
    public static class Produce extends ProductionSkill {}
}
