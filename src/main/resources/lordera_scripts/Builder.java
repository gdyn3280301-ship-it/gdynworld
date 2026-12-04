package core;

import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Offers;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;

/**
 * 核心内置脚本 core:Builder「建筑工」：挂到 NPC 身上，它就提供「施工」这种劳动。
 * 自己这一方哪座建筑坏了，调度会在它闲着时派它去修。不挂就不会自己去修——修建筑是要人的。
 */
public class Builder extends NpcScript {
    @Override
    public void provides(GdynNpc npc, Offers out) {
        out.offer(Res.CONSTRUCTION, 1).via(Channel.WORK);
    }
}
