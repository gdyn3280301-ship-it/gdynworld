package creationui;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import static com.gaodynasty.gdynworld.api.script.Co.await;
import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 找卡顿的工具在真客户端里：命令、AI 工具、F8 带上刚才的卡顿。 */
public class ProfileToolsTest extends ScriptTest {
    private static Path game() { return Minecraft.getInstance().gameDirectory.toPath(); }

    private static Set<Path> in(String dir) {
        try (var s = Files.list(game().resolve("gdynworld").resolve(dir))) {
            return s.collect(Collectors.toSet());
        } catch (java.io.IOException e) {
            return Set.of();
        }
    }

    /** AI 那头调一个工具，不走网络。 */
    private static CompletableFuture<JsonObject> tool(String name, String args) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                String p = "com.gaodynasty.lordera.creation.mcp.";
                Class<?> config = Class.forName(p + "McpConfig"), tools = Class.forName(p + "McpTools");
                var load = config.getDeclaredMethod("load", Path.class);
                load.setAccessible(true);
                var make = tools.getDeclaredConstructor(config, Path.class);
                make.setAccessible(true);
                var call = tools.getDeclaredMethod("call", JsonObject.class, AtomicBoolean.class);
                call.setAccessible(true);
                Path file = Files.createTempDirectory("lordera-test").resolve("mcp.json");
                return (JsonObject) call.invoke(make.newInstance(load.invoke(null, file), game()),
                        JsonParser.parseString("{\"name\":\"lordera_" + name + "\",\"arguments\":" + args + "}").getAsJsonObject(), new AtomicBoolean(true));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static String text(JsonObject r) { return r.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString(); }

    @Test(timeout = 2400)
    @Coroutine
    public void command(TestSite t) {
        if (t.eye() == null) return;
        var was = in("profiles");
        t.level().getServer().getCommands().performPrefixedCommand(t.eye().createCommandSourceStack().withPermission(2), "lordera profile 3");
        for (int i = 0; i < 40 && in("profiles").size() == was.size(); i++) sleep(10);
        sleep(20);
        var now = in("profiles");
        now.removeAll(was);
        t.expect("saved one", now.size() == 1);
        t.expect("flame graph", now.stream().allMatch(d -> Files.exists(d.resolve("flame.html"))));
        t.note("where", now);
    }

    @Test(timeout = 2400)
    @Coroutine
    public void tools(TestSite t) {
        if (t.eye() == null) return;
        JsonObject r = await(tool("profile", "{\"seconds\":3}"));
        t.note("profile", text(r));
        t.expect("profile works", !r.get("isError").getAsBoolean());
        r = await(tool("check_script", "{\"files\":[{\"path\":\"local/server_scripts/demo/Broken.java\",\"text\":\"package demo;\\nclass Broken { int a = \\\"b\\\"; }\"}]}"));
        t.note("check", text(r));
        t.expect("a broken script is refused", r.get("isError").getAsBoolean() && text(r).contains("\"line\":2"));
        r = await(tool("recent_logs", "{\"digest\":true}"));
        t.note("digest", text(r));
        t.expect("digest works", !r.get("isError").getAsBoolean());
    }

    @Test(timeout = 2400)
    @Coroutine
    public void hitch(TestSite t) {
        if (t.eye() == null) return;
        var was = in("marks");
        boolean before = GdynClientConfig.hitchLog();
        t.client(() -> GdynClientConfig.setHitchLog(true));
        sleep(60);
        t.client(() -> {
            long end = System.nanoTime() + 300_000_000L;   // 故意卡一下
            while (System.nanoTime() < end) Thread.onSpinWait();
        });
        sleep(20);
        t.client(() -> {
            for (KeyMapping k : Minecraft.getInstance().options.keyMappings) if (k.getName().equals("key.lordera_creation.mark")) KeyMapping.click(k.getKey());
        });
        sleep(80);
        t.client(() -> GdynClientConfig.setHitchLog(before));
        var now = in("marks");
        now.removeAll(was);
        t.expect("one mark", now.size() == 1);
        for (Path d : now) {
            String[] files = d.toFile().list();
            t.note("files", String.join(" ", files));
            t.expect("samples came along", Files.exists(d.resolve("flame.html")));
        }
    }
}
