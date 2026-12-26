package creation.physics;

import com.gaodynasty.gdynworld.api.script.client.ClientEffects;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;

/** 清除法杖的画面那一半：粒子和特效只在客户端有。 */
public final class ClearWandClient extends ClientScript {
    @Override
    public void init() {
        ClientEvents.on("demo:clear_effects", d -> ClientEffects.clear());
    }
}
