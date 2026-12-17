package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Run in a fresh JVM without Gauntlets on the parent class path. */
public final class GauntletsReloadCheck {
    private static ClientScript compile(ScriptLibrary lib, String source) throws Exception {
        var parent = GauntletsReloadCheck.class.getClassLoader();
        lib.reload(null, parent, Map.of("local/Gauntlets.java", source));
        var entry = lib.byMainClass("Gauntlets");
        if (!entry.errors.isEmpty()) throw new AssertionError(entry.errors);
        var loader = lib.newGeneration(parent);
        var script = (ClientScript) loader.loadClass("Gauntlets").getConstructor().newInstance();
        if (script.getClass().getClassLoader() != loader) throw new AssertionError("Parent script");
        return script;
    }

    private static void check(ClientScript script, String id) throws Exception {
        var field = script.getClass().getDeclaredField("ARM");
        field.setAccessible(true);
        var model = (ScriptModel) field.get(null);
        if (!model.geometry().equals("local:models/gauntlet.glb") || !model.id().equals(id))
            throw new AssertionError(model);
    }

    public static void main(String[] args) throws Exception {
        net.neoforged.fml.ModList.of(List.of(), List.of());
        var source = Files.readString(Path.of("examples/glb-first-person/client_scripts/Gauntlets.java"));
        var lib = new ScriptLibrary(false);
        var hook = RenderHooks.HAND_APPEARANCE;
        var old = compile(lib, source);
        check(old, "demo:gauntlet");
        old.init();
        old.init();
        old.close();
        if (hook.active()) throw new AssertionError("Double init leaked a binding");
        old.init();
        if (!hook.active()) throw new AssertionError("Missing old binding");
        var fresh = compile(lib, source.replace("demo:gauntlet", "demo:gauntlet_v2"));
        check(fresh, "demo:gauntlet_v2");
        fresh.init();
        // Isolate the channel's actual purge path from unrelated OpenGL cleanup.
        var purge = hook.getClass().getDeclaredMethod("purge", Predicate.class);
        purge.setAccessible(true);
        Predicate<Class<?>> stale = c -> c.getClassLoader() == old.getClass().getClassLoader();
        purge.invoke(hook, stale);
        if (!hook.active()) throw new AssertionError("New binding unexpectedly removed");
        fresh.close();
        fresh.close();
        if (hook.active()) throw new AssertionError("Stale binding");
        old.close();
        System.out.println("PASS Gauntlets compile, local model, reload, selective purge and repeated close");
    }
}
