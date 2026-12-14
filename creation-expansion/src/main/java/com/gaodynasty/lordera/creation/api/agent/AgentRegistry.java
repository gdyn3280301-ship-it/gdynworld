package com.gaodynasty.lordera.creation.api.agent;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** Trusted installed add-ons only. Tools must be read-only, worker-safe and never issue commands.
 * Register the same tools on both sides when using server-proxied inference. */
public final class AgentRegistry {
    private AgentRegistry() {}
    public interface AgentTool {
        String name();
        String description();
        JsonObject parametersSchema();
        String execute(JsonObject args) throws Exception;
    }
    private static final Map<String,AgentTool> TOOLS=new ConcurrentHashMap<>();
    private static final Set<String> PACKAGES=ConcurrentHashMap.newKeySet();
    private static final Set<ResourceLocation> DOCS=ConcurrentHashMap.newKeySet();
    private static final List<Supplier<String>> CONTEXT=new CopyOnWriteArrayList<>();

    public static void registerTool(AgentTool tool) {
        if (!tool.name().matches("addon_[a-z0-9_]{1,34}") || TOOLS.putIfAbsent(tool.name(),tool)!=null)
            throw new IllegalArgumentException("Unique addon_ tool name required");
    }
    public static void registerDoc(String modId,ResourceLocation docPath) {
        if (!docPath.getNamespace().equals(modId) || docPath.getPath().contains("..") || !docPath.getPath().endsWith(".md"))
            throw new IllegalArgumentException("Expected bundled Markdown asset");
        DOCS.add(docPath);
    }
    public static void allowInspectPackage(String prefix) {
        if (!prefix.matches("(?:[a-zA-Z_$][a-zA-Z0-9_$]*\\.){2,}")) throw new IllegalArgumentException();
        PACKAGES.add(prefix);
    }
    public static void registerContextProvider(Supplier<String> provider) { CONTEXT.add(Objects.requireNonNull(provider)); }
    public static boolean allows(String name) { return PACKAGES.stream().anyMatch(name::startsWith); }
    public static Set<ResourceLocation> docs() { return Set.copyOf(DOCS); }
    public static Map<String,AgentTool> tools() { return Map.copyOf(TOOLS); }
    public static String context() {
        var out=new StringBuilder();
        for (var provider:CONTEXT) try {
            String s=provider.get();
            if (s!=null) out.append('\n').append(s,0,Math.min(s.length(),1024));
            if (out.length()>=4096) break;
        } catch (RuntimeException | LinkageError ignored) {}
        return out.toString();
    }
}
