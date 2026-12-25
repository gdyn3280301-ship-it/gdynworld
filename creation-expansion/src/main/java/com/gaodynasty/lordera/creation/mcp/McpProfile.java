package com.gaodynasty.lordera.creation.mcp;

import com.gaodynasty.lordera.creation.profile.Profiles;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;

import java.util.concurrent.TimeUnit;

/** {@code lordera_profile}：采几秒，返回最费时的方法、脚本、模块和卡住的那几下。只看自己这个游戏进程，联机时就是客户端。 */
final class McpProfile {
    static final int LONGEST = 40;

    private McpProfile() {}

    static String run(JsonObject a) throws Exception {
        int seconds = McpFiles.present(a, "seconds") ? a.get("seconds").getAsInt() : 10;
        if (seconds < 1 || seconds > LONGEST) throw new McpTools.Failure("params");
        var mc = Minecraft.getInstance();
        if (mc.level == null) throw new McpTools.Failure("world");
        var saved = Profiles.run(seconds).get(seconds + 20, TimeUnit.SECONDS);
        JsonObject o = saved.report().summary();
        o.addProperty("flameGraph", mc.gameDirectory.toPath().toAbsolutePath().normalize().relativize(saved.dir().toAbsolutePath().normalize()).toString().replace('\\', '/') + "/flame.html");
        return o.toString();
    }
}
