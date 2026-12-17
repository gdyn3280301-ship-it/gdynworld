package demo.parts;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.ProductionSkill;

/**
 * 组件示例：面包房。两份厨房组件：快的和慢的，各是一条转换（{@code fast.bread}、{@code slow.bread}），面板上的参数各自调
 * （{@code fast.runs}、{@code slow.runs}）。挂到一座有住户位置的建筑上试，住户就是厨师。
 */
public class Bakery extends BuildingScript {
    final Kitchen fast = new Kitchen(200);
    final Kitchen slow = new Kitchen(600);

    /** 每秒推进一次生产。 */
    @Effect(interval = 20, button = false)
    public static class Bake extends ProductionSkill {}
}
