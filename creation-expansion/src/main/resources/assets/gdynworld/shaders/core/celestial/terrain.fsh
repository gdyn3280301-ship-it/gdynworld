#version 330
#moj_import <gdynworld:terrain_atlas.glsl>
uniform sampler2D Sampler0;
uniform sampler2D AtlasNormal;
uniform sampler2D AtlasGloss;
uniform float Pbr;          // 资源包带了 LabPBR 的法线、高光图
uniform vec4 ColorModulator;
uniform float ViewPass;
uniform float Cutoff;
in vec4 tint;
in vec2 texCoord0;
in vec3 normal;
in vec2 light;
in vec3 rel;
flat in float kind;
flat in float moving;   // 船身
layout(location = 0) out vec4 fragColor;    // 没受光的底色
layout(location = 1) out vec4 surface;      // 法线，离镜头多远
layout(location = 3) out vec4 material;     // 光滑、反光的底（230/255 起是金属）、自发光、凹处变暗
layout(location = 2) out vec4 lighting;     // 方块光、天光、种类（0 普通 0.5 植物 1 发光）、船身是 0.75

void main() {
    vec4 color = texture(Sampler0, texCoord0) * tint * ColorModulator;
    if (color.a < (ViewPass > 0.5 ? 0.4 : Cutoff)) discard;
    fragColor = vec4(color.rgb, 1.0);
    vec3 n = normalize(normal);
    material = vec4(0.0, 0.0, 0.0, 1.0);
    if (Pbr > 0.5 && ViewPass < 0.5) {
        vec4 bump = texture(AtlasNormal, texCoord0), gloss = texture(AtlasGloss, texCoord0);
        n = normalize(terrain_tbn(rel, n, texCoord0) * terrain_labpbr_normal(bump));
        float emit = gloss.a * 255.0;
        material = vec4(gloss.r, gloss.g, emit > 254.5 ? 0.0 : emit / 254.0, bump.b);
    }
    surface = vec4(n, length(rel));
    lighting = vec4(light, kind, moving > 0.5 ? 0.75 : 1.0);
}
