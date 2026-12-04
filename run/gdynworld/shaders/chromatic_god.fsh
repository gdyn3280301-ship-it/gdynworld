#version 150

in vec2 skinUv;
in vec4 tint;
in vec3 lightColor;
in vec3 facing;
in vec3 viewDirection;
in float avatar;

uniform sampler2D Sampler0;
uniform float GameTime;

out vec4 fragColor;

void main() {
    vec4 skin = texture(Sampler0, skinUv);
    if (skin.a < 0.5) discard;

    float time = GameTime * 1200.0;
    vec2 bent = skinUv + 0.049 * vec2(sin(skinUv.y * 22.0 - time * 0.85), sin(skinUv.x * 17.0 + time * 0.72));
    float flow = bent.x * 2.0 + bent.y * 1.65 + 0.15 * sin(bent.y * 15.0 - time) - time * 0.10;
    vec3 rainbow = 0.72 + 0.28 * cos(6.28318 * (flow + vec3(0.0, 0.66, 0.33)));
    float bands = 0.5 + 0.5 * sin(6.28318 * flow * 1.7);
    float rim = pow(1.0 - abs(clamp(dot(normalize(facing), normalize(viewDirection)), -1.0, 1.0)), 2.2);
    // 保留眼睛和像素轮廓的明暗，正面也有实色流光，不只在边缘亮。
    float value = dot(skin.rgb, vec3(0.2126, 0.7152, 0.0722));
    vec3 coloredSkin = rainbow * tint.rgb * (0.42 + 0.55 * value);
    vec3 color = mix(skin.rgb, coloredSkin, 0.14 + 0.19 * bands + 0.08 * rim) * (0.77 + 0.23 * lightColor);
    vec3 flowingLight = mix(vec3(0.97, 0.99, 1.0), rainbow, 0.46 + 0.32 * bands);
    color = mix(color, flowingLight, avatar * 0.95);
    fragColor = vec4(color, 1.0);
}
