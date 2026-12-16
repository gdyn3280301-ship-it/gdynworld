#version 330
#moj_import <gdynworld:terrain_vanilla.glsl>
#moj_import <gdynworld:terrain_fluid.glsl>
#moj_import <gdynworld:terrain_atlas.glsl>

uniform sampler2D Sampler0;
uniform sampler2D OpaqueDepthSampler;
uniform usampler2D AtlasMaterial;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform mat4 ProjMat;
uniform vec3 SunDir;
uniform vec4 CameraMedium;
uniform float WaterId;
uniform float LoggedId;
uniform float FlowSprite;
uniform float Mode;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in vec3 viewPos;
in vec3 sectionPos;
flat in uint material;

layout(location = 0) out vec4 fragColor;
layout(location = 1) out vec4 waterDepth;

float linear(float depth) {
    return ProjMat[3][2] / (depth * 2.0 - 1.0 + ProjMat[2][2]);
}

void main() {
    waterDepth = vec4(gl_FragCoord.z);
    vec4 base = terrain_vanilla(Sampler0, texCoord0, vertexColor, ColorModulator, 0.0, vertexDistance, FogStart, FogEnd, FogColor);
    bool water = (WaterId > 0.5 && material == uint(WaterId)) || (LoggedId > 0.5 && material == uint(LoggedId));
    if (!water || Mode < 0.5) {   // 玻璃、冰和模式 0：和原版一样
        fragColor = base;
        return;
    }
    vec3 n = terrain_face_normal(viewPos);
    if (Mode < 1.5) {
        vec2 size = vec2(textureSize(OpaqueDepthSampler, 0));
        float behind = texture(OpaqueDepthSampler, gl_FragCoord.xy / size).r;
        float thickness = behind >= 1.0 ? 32.0 : max(0.0, linear(behind) - linear(gl_FragCoord.z));
        float absorb = 1.0 - exp(-thickness * 0.18);
        float sun = max(dot(n, normalize(SunDir)), 0.0);
        vec3 deep = vec3(0.02, 0.10, 0.16) * (0.4 + 0.6 * sun);
        fragColor = vec4(mix(base.rgb, deep, absorb * 0.85), mix(base.a, 0.92, absorb));
    } else if (Mode < 2.5) {
        bool flowing = FlowSprite > 0.5 && texture(AtlasMaterial, texCoord0).r == uint(FlowSprite);
        vec3 flow = terrain_fluid_flow(viewPos, texCoord0);
        vec3 shown = flowing && terrain_fluid_horizontal(n) > 0.5 ? vec3(flow.x * 0.5 + 0.5, 0.2, flow.z * 0.5 + 0.5) : vec3(0.2);
        fragColor = vec4(shown, 0.85);
    } else {
        float level = terrain_fluid_level(sectionPos);
        vec3 shown = terrain_fluid_horizontal(n) > 0.5 ? vec3(0.0, level, 0.0) : vec3(0.9, 0.1, 0.1);
        if (LoggedId > 0.5 && material == uint(LoggedId)) shown = vec3(0.1, 0.3, 1.0);
        if (CameraMedium.x > 0.5) shown *= 0.6;   // 相机在水下时变暗，验收介质编号
        fragColor = vec4(shown, 0.85);
    }
}
