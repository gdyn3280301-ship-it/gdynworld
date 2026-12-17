package demo.parts;

import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Part;
import com.gaodynasty.gdynworld.api.script.Processes;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.Role;
import com.gaodynasty.gdynworld.api.script.Work;
import net.minecraft.world.item.Items;

/**
 * 组件示例：厨房。放进任何建筑脚本的字段里（{@code final Kitchen kitchen = new Kitchen(200);}），
 * 不用继承什么：类里有参数句柄和 {@code processes(Object, Processes)}，放进字段就是组件。
 * 那座建筑就多一条「3 小麦 → 1 面包」的生产转换，调度会派人送小麦、派住户入职；面板上的「想做几份」各座建筑各自调。
 */
@Part("demo:kitchen")
public class Kitchen {
    static final Param.Int RUNS = Param.integer("runs", 4).range(0, 16);
    private final int ticks;

    public Kitchen(int ticks) {
        this.ticks = ticks;
    }

    public void processes(Object owner, Processes out) {
        out.add("bread")                                   // 实际 ID 是「组件名.bread」
           .in(Res.item(Items.WHEAT), 3).out(Res.item(Items.BREAD), 1)
           .runs(RUNS.get(this)).ticks(ticks).role(Role.RESIDENT).work(Work.PRODUCE);
    }
}
