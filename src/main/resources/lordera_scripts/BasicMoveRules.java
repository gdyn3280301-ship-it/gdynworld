package core;

import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Movement;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.task.AttackMoveTask;

/**
 * 核心内置规则脚本 core:BasicMoveRules：小键盘的命令修饰都是在改移动子树（{@code Moves.goTo}，见 {@link Movement}）。
 * <ul>
 *   <li>0 {@code lordera:attack_move}（攻击移动）：在走到一个点的移动子树（{@code lordera:move/path}）外面套「附近有敌人 → 打，否则 → 接着走」；
 *   追目标的移动（攻击里的追击）不套，清路、游泳照样带着；</li>
 *   <li>1 {@code lordera:clear}（清路）：在走法规则节点（{@code lordera:move/rules}）前面加一步「允许挖、允许垫」；</li>
 *   <li>2 {@code lordera:swim}（游泳）：同样加一步「可以下水」（水的寻路代价 0，原版寻路规划水路）。</li>
 * </ul>
 * 几个修饰可以组合（同一条路线可以步行、游泳、搭桥和挖，路上见敌就打）。别的规则脚本可以接着套（比如烟雾里的代价），
 * 关掉这个脚本小键盘修饰就不起作用。
 */
@Script(defaultOn = true)
public class BasicMoveRules extends RuleScript {
    public static final String ATTACK_MOVE = "lordera:attack_move", CLEAR = "lordera:clear", SWIM = "lordera:swim";

    @Around("tree:lordera:move/path")
    public Node attackMove(GdynNpc npc, Orig<Node> orig) {
        Node walk = orig.call();
        Movement m = Movement.current();
        // 追一个目标（攻击、施法走过去）时已经在打了：不再套一层，否则追击里又套攻击移动、越套越深
        return m != null && m.has(ATTACK_MOVE) && !m.following() ? AttackMoveTask.wrap(walk) : walk;
    }

    @Around("tree:lordera:move/rules")
    public Node style(GdynNpc npc, Orig<Node> orig) {
        Node rules = orig.call();
        Movement m = Movement.current();
        if (m == null || !m.has(CLEAR) && !m.has(SWIM)) {
            return rules;
        }
        return Nodes.sequence(Nodes.run("", n -> {
            if (m.has(CLEAR)) {
                m.request().dig = true;
                m.request().place = true;
            }
            if (m.has(SWIM)) {
                m.request().swim = true;
            }
        }), rules);
    }
}
