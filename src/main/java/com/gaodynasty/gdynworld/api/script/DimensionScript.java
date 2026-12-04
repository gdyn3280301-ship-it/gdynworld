package com.gaodynasty.gdynworld.api.script;

import net.minecraft.server.level.ServerLevel;

/**
 * 维度脚本：只挂在一个维度上，改这个维度里的规则。它的钩子和改写对这个维度里的 NPC、建筑生效，优先级在规则脚本之下、
 * 建筑 / NPC 脚本之上。
 */
public abstract class DimensionScript extends ScriptBase {
    public void onAttach(ServerLevel level) {}

    /** 寻路事件（这个维度的）：在规则脚本之后调。 */
    public void onPath(PathRequest request) {}

    public void onDetach(ServerLevel level) {}
}
