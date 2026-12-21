package com.gaodynasty.gdynworld.internal.client.fx;

import java.util.regex.Pattern;

/**
 * 把原版 BLOCK 格式的地形着色器改写成能读 Sodium 0.8 压缩顶点的版本（纯文本变换，不引用 Sodium 类）。
 * 原版契约的名字（Position、ChunkOffset、Sampler0……）在前置代码里接到 Sodium 的属性和 uniform；脚本自己的 uniform 不动。
 * 解码和 Sodium 自带的 {@code chunk_vertex.glsl}、{@code block_layer_opaque.vsh} 一致；Sodium 换顶点格式时只改这里。
 */
final class SodiumGlsl {
    private SodiumGlsl() {}

    private static final Pattern VERSION = Pattern.compile("#version[^\\n]*");
    private static final Pattern UNIFORMS = Pattern.compile(
            "uniform\\s+\\w+\\s+(ModelViewMat|ProjMat|ChunkOffset|Sampler0|Sampler2|FogStart|FogEnd|FogColor|FogShape|ColorModulator)\\s*;");
    private static final Pattern ATTRIBUTES = Pattern.compile(
            "(layout\\s*\\([^)]*\\)\\s*)?\\bin\\s+\\w+\\s+(Position|Color|UV0|UV2|Normal|MaterialId)\\s*;");
    private static final Pattern MAIN = Pattern.compile("void\\s+main\\s*\\(\\s*(void)?\\s*\\)");

    private static final String COMMON = """
            #define LORDERA_SODIUM 1
            uniform mat4 u_ModelViewMatrix;
            uniform mat4 u_ProjectionMatrix;
            uniform vec3 u_RegionOffset;
            uniform sampler2D u_BlockTex;
            uniform sampler2D u_LightTex;
            uniform vec4 u_FogColor;
            uniform float u_FogStart;
            uniform float u_FogEnd;
            uniform int u_FogShape;
            #define ModelViewMat u_ModelViewMatrix
            #define ProjMat u_ProjectionMatrix
            #define ChunkOffset u_RegionOffset
            #define Sampler0 u_BlockTex
            #define Sampler2 u_LightTex
            #define FogColor u_FogColor
            #define FogStart u_FogStart
            #define FogEnd u_FogEnd
            #define FogShape u_FogShape
            #define ColorModulator vec4(1.0)
            """;

    private static final String VERTEX = """
            layout(location = 0) in uvec2 a_Position;
            layout(location = 1) in vec4 a_Color;
            layout(location = 2) in uvec2 a_TexCoord;
            layout(location = 3) in uvec4 a_LightAndData;
            uniform vec2 u_TexCoordShrink;
            vec3 Position;
            vec4 Color;
            vec2 UV0;
            ivec2 UV2;
            vec3 Normal;
            uint MaterialId;
            """;

    private static final String WRAPPER = """

            void main() {
                uvec3 lordera_hi = (uvec3(a_Position.x) >> uvec3(0u, 10u, 20u)) & 0x3FFu;
                uvec3 lordera_lo = (uvec3(a_Position.y) >> uvec3(0u, 10u, 20u)) & 0x3FFu;
                vec3 lordera_local = vec3((lordera_hi << 10u) | lordera_lo) * (32.0 / 1048576.0) - 8.0;
                vec3 lordera_section = vec3((uvec3(a_LightAndData.w) >> uvec3(5u, 0u, 2u)) & uvec3(7u, 3u, 7u)) * 16.0;
                Position = lordera_local + lordera_section;   // 区段在区域里的位置已经算进去，加 ChunkOffset（区域相对镜头）就是相对镜头
                Color = a_Color;
                vec2 lordera_coord = vec2(a_TexCoord & 0x7FFFu) / 32768.0;
                vec2 lordera_bias = mix(vec2(-1.0), vec2(1.0), bvec2(a_TexCoord >> 15u));
                UV0 = lordera_bias * u_TexCoordShrink + lordera_coord;
                UV2 = ivec2(a_LightAndData.xy);
                Normal = vec3(0.0);   // Sodium 顶点没有法线
                MaterialId = (a_LightAndData.z >> 3u) & 31u;   // 材质字节高 5 位（低 3 位是 Sodium 的 mip 和镂空阈值）
                lordera_main();
            }
            """;

    /** 主文件（.vsh / .fsh）。 */
    static String main(String src, boolean vertex) {
        String body = strip(src, vertex);
        var m = VERSION.matcher(body);
        String head = "#version 330 core\n" + COMMON + (vertex ? VERTEX : "");
        body = m.find() ? body.substring(0, m.start()) + head + body.substring(m.end()) : head + body;
        if (vertex) {
            var mm = MAIN.matcher(body);
            if (!mm.find()) throw new IllegalStateException("vertex shader has no main()");
            body = body.substring(0, mm.start()) + "void lordera_main()" + body.substring(mm.end()) + WRAPPER;
        }
        return body;
    }

    /** #moj_import 进来的公共文件。 */
    static String include(String src) {
        return strip(src, true);
    }

    private static String strip(String src, boolean attributes) {
        String s = UNIFORMS.matcher(src).replaceAll("");
        return attributes ? ATTRIBUTES.matcher(s).replaceAll("") : s;
    }
}
