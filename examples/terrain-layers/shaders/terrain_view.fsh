#version 330
uniform sampler2D SceneSampler;
uniform sampler2D NormalSampler;
uniform usampler2D MaterialSampler;
uniform sampler2D LightSampler;
uniform sampler2D LocalSampler;
uniform vec2 TargetSize;
uniform float Mode;
in float strength;
out vec4 fragColor;

vec3 hue(uint id) {
    float h = fract(float(id) * 0.61803);
    return clamp(abs(fract(h + vec3(0.0, 2.0, 1.0) / 3.0) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
}

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec4 scene = texture(SceneSampler, uv);
    vec4 n = texture(NormalSampler, uv);
    vec3 shown = scene.rgb;
    if (n.a > 0.5) {   // 这一像素最后写的是被替换的地形层（实体挡住时也可能残留，验收时注意）
        if (Mode < 1.5) {
            uint id = texture(MaterialSampler, uv).r;
            shown = id == 0u ? scene.rgb * 0.35 : mix(scene.rgb, hue(id), 0.7);
        } else if (Mode < 2.5) {
            shown = n.rgb;
        } else if (Mode < 3.5) {
            vec2 l = texture(LightSampler, uv).rg;
            shown = vec3(l.x, l.y, 0.0);   // 红 = 方块光，绿 = 天空光
        } else {
            vec4 local = texture(LocalSampler, uv);
            shown = vec3(local.rg, local.b);   // 红绿 = 贴图内 UV，蓝 = 贴图材质
        }
    }
    fragColor = vec4(shown, strength);
}
