package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;

/** 在独立 JVM 中执行。父加载器不应有预编译的示例类。 */
public final class GlbEventsScriptCheck {
    public static void main(String[] args) throws Exception {
        net.neoforged.fml.ModList.of(java.util.List.of(), java.util.List.of());
        var parent = GlbEventsScriptCheck.class.getClassLoader();
        var files = new HashMap<String,String>();
        Path root = Path.of("examples/glb-events/client_scripts");
        for (String name : new String[]{"visuals/ClipEvents.java", "AuroraSteps.java"})
            files.put("local/"+name, Files.readString(root.resolve(name)));
        var lib = new ScriptLibrary(false);
        lib.reload(null, parent, files);
        for (String name : files.keySet()) {
            var entry = lib.byMainClass(name.substring("local/".length()).replace('/', '.').replace(".java", ""));
            if (!entry.errors.isEmpty()) throw new AssertionError(entry.errors);
        }
        var loader = lib.newGeneration(parent);
        var script = (ClientScript) loader.loadClass("AuroraSteps").getConstructor().newInstance();
        var wanted = Class.forName("com.gaodynasty.gdynworld.internal.client.asset.GlbSamples")
                .getDeclaredMethod("wanted", String.class);
        wanted.setAccessible(true);
        script.init();
        if (!(boolean) wanted.invoke(null, "demo:aurora_wings")) throw new AssertionError("not registered");
        script.close();
        ClientPlayerModels.purge(c -> c.getClassLoader() == loader);
        if ((boolean) wanted.invoke(null, "demo:aurora_wings")) throw new AssertionError("stale observer");
        System.out.println("PASS GLB event script compilation, registration and teardown");
    }
}
