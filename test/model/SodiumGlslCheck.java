package com.gaodynasty.gdynworld.internal.client.fx;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL33C.*;
import java.nio.file.*;
import java.util.regex.*;

/** 离线检查：示例地形着色器经 SodiumGlsl 改写后在 GL 3.3 核心模式下能编译链接，属性位置和 Sodium 的绑定点一致。 */
public final class SodiumGlslCheck {
    static String expand(String src) throws Exception {
        Matcher m = Pattern.compile("#moj_import <([^>]+)>").matcher(src);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String id = m.group(1);
            String ns = id.contains(":") ? id.substring(0, id.indexOf(':')) : "minecraft";
            String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
            var res = SodiumGlslCheck.class.getResourceAsStream("/assets/" + ns + "/shaders/include/" + path);
            String body = res != null ? new String(res.readAllBytes()) : Files.readString(Path.of("src/main/resources/assets/" + ns + "/shaders/include/" + path));
            m.appendReplacement(out, Matcher.quoteReplacement(expand(SodiumGlsl.include(body).replaceAll("(?m)^#version.*$", ""))));
        }
        m.appendTail(out);
        return out.toString();
    }

    static int compile(int type, String file) throws Exception {
        String src = expand(SodiumGlsl.main(Files.readString(Path.of(file)), type == GL_VERTEX_SHADER));
        int s = glCreateShader(type);
        glShaderSource(s, src);
        glCompileShader(s);
        if (glGetShaderi(s, GL_COMPILE_STATUS) == 0) throw new AssertionError(file + ":\n" + glGetShaderInfoLog(s) + "\n" + src);
        return s;
    }

    public static void main(String[] a) throws Exception {
        glfwInit();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        long w = glfwCreateWindow(16, 16, "glsl", 0, 0);
        glfwMakeContextCurrent(w);
        org.lwjgl.opengl.GL.createCapabilities();
        for (int i = 0; i < a.length; i += 2) {
            int p = glCreateProgram();
            glAttachShader(p, compile(GL_VERTEX_SHADER, a[i]));
            glAttachShader(p, compile(GL_FRAGMENT_SHADER, a[i + 1]));
            glLinkProgram(p);
            if (glGetProgrami(p, GL_LINK_STATUS) == 0) throw new AssertionError("link " + a[i + 1] + ":\n" + glGetProgramInfoLog(p));
            String[] attrs = {"a_Position", "a_Color", "a_TexCoord", "a_LightAndData"};
            for (int k = 0; k < attrs.length; k++) {
                int loc = glGetAttribLocation(p, attrs[k]);
                if (loc != -1 && loc != k) throw new AssertionError(attrs[k] + " at " + loc);
            }
            if (glGetUniformLocation(p, "u_RegionOffset") < 0) throw new AssertionError("ChunkOffset not mapped");
            System.out.println("PASS " + a[i] + " + " + a[i + 1]);
        }
    }
}
