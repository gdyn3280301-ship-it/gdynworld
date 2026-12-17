package com.gaodynasty.gdynworld.internal.co;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;

/** 返回 {@code Node} 的协程方法造出的节点。 */
final class CoNode extends CoBehavior<GdynNpc> implements Node {
    CoNode(CoFrame f) {
        super(f);
    }
}
