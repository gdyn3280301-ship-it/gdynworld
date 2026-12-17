package demo;

import com.gaodynasty.gdynworld.api.script.client.ClientKeys;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** 脚本按键示例：「选项 → 按键 → 领主纪元 · 脚本」里出现「打个招呼」，默认 J，可以改。 */
public class KeyDemo extends ClientScript {
    @Override
    public void init() {
        ClientKeys.define("demo:wave", GLFW.GLFW_KEY_J).onPress(() -> {
            var p = Minecraft.getInstance().player;
            if (p != null) {
                p.displayClientMessage(Component.literal("👋"), true);
            }
        });
    }
}
