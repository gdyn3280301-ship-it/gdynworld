package com.gaodynasty.gdynworld.internal.client.fx;

import java.nio.file.*;
import org.lwjgl.opengl.GL;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL32C.*;

/** 编译 pass/ 下每个完整的着色器和 core/ 里天穹光影的全部通道，成对链接；后者还查用到的 uniform 都写进了 JSON。 */
class PassShaderCheck {
    static String source(String id, java.util.Set<String> seen) throws Exception {
        Path root = Path.of("src/main/resources/assets/gdynworld/shaders");
        var out = new StringBuilder();
        for (String line : Files.readAllLines(root.resolve("core").resolve(id.substring(id.indexOf(':') + 1)))) expand(line, seen, out, root);
        return out.toString();
    }

    private static void expand(String line, java.util.Set<String> seen, StringBuilder out, Path root) throws Exception {
        if (!line.startsWith("#moj_import")) {
            out.append(line).append('\n');
            return;
        }
        String name = line.replaceAll(".*<gdynworld:(.*)>.*", "$1");
        if (seen.add(name)) for (String l : Files.readAllLines(root.resolve("include").resolve(name))) expand(l, seen, out, root);
    }

    public static void main(String[] args) throws Exception {
        if (!glfwInit()) throw new Error("No GLFW");
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwMakeContextCurrent(glfwCreateWindow(64, 64, "pass", 0, 0));
        GL.createCapabilities();
        Path dir = Path.of("src/main/resources/assets/gdynworld/shaders/pass");
        try (var all = Files.list(dir)) {
            for (Path f : all.filter(p -> p.toString().endsWith(".fsh")).toList()) {
                Path v = Path.of(f.toString().replace(".fsh", ".vsh"));
                if (!Files.exists(v)) v = dir.resolve("fullscreen.vsh");
                int p = glCreateProgram();
                PassState.compile(p, GL_VERTEX_SHADER, Files.readString(v));
                PassState.compile(p, GL_FRAGMENT_SHADER, Files.readString(f));
                glBindFragDataLocation(p, 0, "result");
                glLinkProgram(p);
                if (glGetProgrami(p, GL_LINK_STATUS) == 0) throw new Error(f + "\n" + glGetProgramInfoLog(p));
                System.out.println("PASS " + f.getFileName());
            }
        }
        Path core = Path.of("src/main/resources/assets/gdynworld/shaders/core");
        try (var all = Files.list(core)) {
            for (Path f : all.filter(p -> p.getFileName().toString().matches("celestial_.*[.]json")).toList()) {
                var json = com.google.gson.JsonParser.parseString(Files.readString(f)).getAsJsonObject();
                int p = glCreateProgram();
                PassState.compile(p, GL_VERTEX_SHADER, source(json.get("vertex").getAsString() + ".vsh", new java.util.HashSet<>()));
                PassState.compile(p, GL_FRAGMENT_SHADER, source(json.get("fragment").getAsString() + ".fsh", new java.util.HashSet<>()));
                glLinkProgram(p);
                if (glGetProgrami(p, GL_LINK_STATUS) == 0) throw new Error(f + "\n" + glGetProgramInfoLog(p));
                var known = new java.util.HashSet<String>();
                for (String kind : new String[]{"samplers", "uniforms"}) for (var e : json.getAsJsonArray(kind)) known.add(e.getAsJsonObject().get("name").getAsString());
                var size = org.lwjgl.BufferUtils.createIntBuffer(1);
                var type = org.lwjgl.BufferUtils.createIntBuffer(1);
                for (int i = 0; i < glGetProgrami(p, GL_ACTIVE_UNIFORMS); i++) {
                    String name = glGetActiveUniform(p, i, size, type);
                    if (!known.contains(name)) throw new Error(f + " misses " + name);
                }
                System.out.println("PASS " + f.getFileName());
            }
        }
        glfwTerminate();
    }
}
