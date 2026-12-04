package core;

import com.gaodynasty.gdynworld.api.script.PathRequest;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;

/**
 * 核心内置规则脚本 core:BasicPathRules：订阅寻路事件，按移动节点带的命令修饰改这一次寻路。
 * <ul>
 *   <li>{@code lordera:clear}（清路）：允许挖开挡路的自然方块（安全时也能挖脚下一格）；</li>
 *   <li>{@code lordera:swim}（游泳）：水的寻路代价降到 0，可以下水游过去。</li>
 * </ul>
 * 几个修饰可以组合（同一条路线可以步行、游泳、搭桥和挖）。战斗附属等可以写自己的规则脚本接着改（比如烟雾里的代价）。
 */
@Script(defaultOn = true)
public class BasicPathRules extends RuleScript {
    @Override
    public void onPath(PathRequest request) {
        if (request.has("lordera:clear")) {
            request.dig = true;
            request.place = true;
        }
        if (request.has("lordera:swim")) {
            request.swim = true;
        }
    }
}
