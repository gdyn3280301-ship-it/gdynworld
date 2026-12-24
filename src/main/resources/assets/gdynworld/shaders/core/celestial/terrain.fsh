#version 330
uniform sampler2D Sampler0;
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
layout(location = 2) out vec4 lighting;     // 方块光、天光、种类（0 普通 0.5 植物 1 发光）、船身是 0.75

void main() {
    vec4 color = texture(Sampler0, texCoord0) * tint * ColorModulator;
    if (color.a < (ViewPass > 0.5 ? 0.4 : Cutoff)) discard;
    fragColor = vec4(color.rgb, 1.0);
    surface = vec4(normalize(normal), length(rel));
    lighting = vec4(light, kind, moving > 0.5 ? 0.75 : 1.0);
}
