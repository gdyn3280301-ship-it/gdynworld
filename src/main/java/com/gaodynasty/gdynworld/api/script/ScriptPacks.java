package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.asset.AssetSync;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.gdynworld.internal.script.ScriptClasses;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Pack metadata and external asset references. Resolve during registration on the server thread. */
public final class ScriptPacks {
    private ScriptPacks() {}

    /** Returns pack:path without .java. Source identity is available on either side. */
    public static Optional<String> source(Class<?> script) {
        return Optional.ofNullable(ScriptClasses.source(script));
    }

    /** Explicit class avoids a stack walk and works inside callbacks and shared libraries. */
    public static String owner(Class<?> script) {
        String id = source(script).orElseThrow(() -> new IllegalArgumentException("Not a runtime script: "+script));
        return id.substring(0, id.indexOf(':'));
    }

    /** External pack graph on the server. Re-query after a pack reload. */
    public static Set<String> visible(Class<?> script) {
        return Set.copyOf(Packs.visibleFrom(owner(script)));
    }

    public enum Access { ALLOWED, MISSING, UNDECLARED, PRIVATE, SERVER_ONLY }

    /** Check an API type (including nested classes) against the same export rules as the compiler. */
    public static Access api(Class<?> script, String pack, String binaryName) {
        Objects.requireNonNull(binaryName);
        return access(script, pack, binaryName, false);
    }

    /** Exact file path relative to assets/, including the extension. No disk access for the file itself. */
    public static Access assetAccess(Class<?> script, ResourceLocation file) {
        String path = file.getPath();
        if (path.isEmpty() || path.startsWith("/") || path.endsWith("/") || path.contains("//")
                || path.equals(".") || path.equals("..") || path.startsWith("./") || path.startsWith("../")
                || path.contains("/./") || path.contains("/../") || path.endsWith("/.") || path.endsWith("/.."))
            throw new IllegalArgumentException("Invalid asset path: "+file);
        return access(script, file.getNamespace(), Packs.ASSETS+"/"+path, true);
    }

    /** Local paths default to the calling script's pack. Missing optional dependencies return empty. */
    public static Optional<ResourceLocation> asset(Class<?> script, String ref) {
        ResourceLocation file = ref.indexOf(':') < 0
                ? ResourceLocation.fromNamespaceAndPath(owner(script),ref) : ResourceLocation.parse(ref);
        return assetAccess(script,file) == Access.ALLOWED ? Optional.of(file) : Optional.empty();
    }

    /** Server-side snapshot of the current asset index. Registration can precede the first index scan. */
    public static boolean indexed(Class<?> script, ResourceLocation file) {
        return assetAccess(script,file) == Access.ALLOWED && AssetSync.indexed(file);
    }

    private static Access access(Class<?> script, String pack, String key, boolean asset) {
        String from = owner(script);
        if (asset && Packs.bundled(pack)) return Access.ALLOWED;
        var target = Packs.get(pack);
        if (target == null) return Access.MISSING;
        if (!from.equals(pack)) {
            if (Packs.externalNamespace(from) && !Packs.visibleFrom(from).contains(pack)) return Access.UNDECLARED;
            if (!target.exported(key)) return Access.PRIVATE;
        }
        return asset && !target.client() ? Access.SERVER_ONLY : Access.ALLOWED;
    }
}
