package demo.parts;

import com.gaodynasty.gdynworld.api.script.NpcScript;

/** 字段技能示例：同一个技能类放两份，各是一个技能（{@code narrow}、{@code wide}），冷却、参数、按钮都分开。 */
public class Archer extends NpcScript {
    final Volley narrow = new Volley(10);
    final Volley wide = new Volley(60).with(Volley.ARROWS, 7);   // 参数初始值：玩家在面板上改过的照样优先
}
