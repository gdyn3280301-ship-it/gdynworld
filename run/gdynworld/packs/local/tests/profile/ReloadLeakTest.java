package profile;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.gdynworld.internal.profile.Leaks;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/**
 * 热重载不留东西：在测试世界里放一个临时的包，两端各一个什么都登记一点的脚本，改一次重载一次，前后各数一遍（{@link Leaks}）。
 * 分两段看，两段都在涨的才算漏，偶尔多一个、只涨一次的不算。
 */
public class ReloadLeakTest extends ScriptTest {
    private static final int WARM = 4, HALF = 10, LEAK = 5;
    private static final String PACK = "leakprobe", SERVER = "lordera.leakprobe.server", CLIENT = "lordera.leakprobe.client";

    private static final String SERVER_SCRIPT = """
            package leakprobe;

            import com.gaodynasty.gdynworld.api.physics.*;
            import com.gaodynasty.gdynworld.api.script.*;
            import net.minecraft.server.MinecraftServer;
            import net.minecraft.world.phys.AABB;
            import net.minecraft.world.phys.Vec3;

            @Script(defaultOn = true, hidden = true)
            public class LeakProbe extends RuleScript {
                static { Damage.DEALT.on(d -> {}); }

                @Override
                public void onAttach(MinecraftServer server) {
                    var level = server.overworld();
                    var at = new Vec3(@AT@);
                    own(Skills.USED.on(u -> {}));
                    Damage.KILLED.on(k -> {});
                    Gdyn.later(level, 1000000, () -> System.out.println("too late"));
                    Physics.region(level, new AABB(at, at.add(1, 1, 1)), (body, out) -> {});
                    var a = Bodies.create(this, level, Colliders.box(1, 1, 1)).at(at).gravityScale(0).spawn();
                    var b = Bodies.create(this, level, Colliders.box(1, 1, 1)).at(at.add(2, 0, 0)).gravityScale(0).spawn();
                    Joints.fix(this, a, b);
                    Physics.attach(a, (body, out) -> {});
                    System.setProperty("lordera.leakprobe.server", "@N@");
                }
            }
            """;

    private static final String CLIENT_SCRIPT = """
            package leakprobe;

            import com.gaodynasty.gdynworld.api.render.GpuResources;
            import com.gaodynasty.gdynworld.api.render.RenderHooks;
            import com.gaodynasty.gdynworld.api.script.client.*;
            import net.minecraft.network.chat.Component;

            public class LeakProbeClient extends ClientScript {
                @Override
                public void init() {
                    ClientEvents.on("leakprobe", d -> {});
                    ClientInputs.onScroll(d -> false);
                    ClientUi.button("leakprobe", Component.literal("probe"), () -> false, () -> {});
                    RenderHooks.CLOUDS.on((frame, on) -> on);
                    GpuResources.buffer("LeakProbe", GpuResources.Format.RGBA32F, 64);
                    GpuResources.volume("LeakProbeVolume", GpuResources.Format.RGBA8, 8, 8, 8, true);
                    System.setProperty("lordera.leakprobe.client", "@N@");
                }
            }
            """;

    /** 写第 {@code n} 版，马上重载。客户端那一半要等它自己在后台编好。 */
    private static void reload(TestSite t, int n) throws IOException {
        Path root = Packs.worldRoot().resolve(PACK);
        Vec3 at = t.at(0, 6, 0);
        write(root.resolve("server_scripts/leakprobe/LeakProbe.java"), SERVER_SCRIPT.replace("@AT@", at.x + ", " + at.y + ", " + at.z).replace("@N@", "" + n));
        write(root.resolve("client_scripts/leakprobe/LeakProbeClient.java"), CLIENT_SCRIPT.replace("@N@", "" + n));
        if (n == 1) write(root.resolve("pack.json"), "{\"id\": \"" + PACK + "\", \"version\": \"1.0.0\", \"apiVersion\": \"" + Packs.API_VERSION + "\"}");
        Packs.refresh();
        ScriptRuntime.reload(t.level().getServer());
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private static boolean loaded(String side, int n) {
        return String.valueOf(n).equals(System.getProperty(side));
    }

    /** 撤掉临时的包。目录可能还被文件监听占着，删不掉就空着，没有 pack.json 就不算一个包。 */
    private static void remove(MinecraftServer server, Path root) throws IOException {
        List<Path> all;
        try (var walk = Files.walk(root)) {
            all = new ArrayList<>(walk.toList());
        }
        for (int i = all.size() - 1; i >= 0; i--) {
            try {
                Files.deleteIfExists(all.get(i));
            } catch (java.nio.file.FileSystemException e) {
                if (Files.isRegularFile(all.get(i))) throw e;
            }
        }
        System.clearProperty(SERVER);
        System.clearProperty(CLIENT);
        Packs.refresh();
        ScriptRuntime.reload(server);
    }

    @Test(timeout = 12000)
    @Coroutine
    public void nothingGrows(TestSite t) throws IOException {
        boolean client = t.eye() != null;
        MinecraftServer server = t.level().getServer();
        Path root = Packs.worldRoot().resolve(PACK);
        Files.createDirectories(root);
        own(() -> remove(server, root));
        Map<String, Long> before = Map.of(), middle = Map.of();
        for (int n = 1; n <= WARM + 2 * HALF; n++) {
            reload(t, n);
            for (int w = 0; w < 200 && !(loaded(SERVER, n) && (!client || loaded(CLIENT, n))); w++) sleep(2);
            if (!loaded(SERVER, n)) t.expect("server script replaced, reload " + n, false);
            if (client && !loaded(CLIENT, n)) t.expect("client script replaced, reload " + n, false);
            sleep(5);
            if (n == WARM) before = Leaks.count();
            if (n == WARM + HALF) middle = Leaks.count();
        }
        Map<String, Long> after = Leaks.count();
        t.note("kinds counted", after.size());
        t.note("script class loaders alive", after.getOrDefault("script class loaders", 0L));
        t.expect("the probe's joint is there", after.getOrDefault("joints", 0L) > 0);
        List<String> grew = grew(before, middle, after);
        t.expect("nothing grew" + (grew.isEmpty() ? "" : ": " + String.join("; ", grew)), grew.isEmpty());
    }

    private static List<String> grew(Map<String, Long> before, Map<String, Long> middle, Map<String, Long> after) {
        List<String> out = new ArrayList<>();
        for (String name : new TreeSet<>(after.keySet())) {
            long a = before.getOrDefault(name, 0L), b = middle.getOrDefault(name, 0L), c = after.get(name);
            if (b - a >= LEAK && c - b >= LEAK) out.add(name + " " + a + " -> " + b + " -> " + c);
        }
        return out;
    }
}
