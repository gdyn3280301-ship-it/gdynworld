#version 150

in vec2 skinUv;
in vec4 tint;
in vec2 fx;
in vec3 surfaceNormal;
in vec3 viewDirection;
in vec3 lightColor;

uniform sampler2D Sampler0;
uniform float GameTime;

out vec4 fragColor;

float hash21(vec2 p) {
    vec3 h = fract(vec3(p.xyx) * vec3(0.1031, 0.11369, 0.13787));
    h += dot(h, h.yzx + 19.19);
    return fract((h.x + h.y) * h.z);
}

vec3 spectrum(float x) {
    return 0.51 + 0.49 * cos(6.28318 * (x + vec3(0.0, 0.64, 0.29)));
}

float narrowLine(float phase, float width) {
    float d = abs(fract(phase + 0.5) - 0.5);
    return 1.0 - smoothstep(width, width + max(0.012, fwidth(phase)), d);
}

void main() {
    vec4 skin = texture(Sampler0, skinUv);
    if (skin.a < 0.10) discard;

    float time = GameTime * 1200.0;
    float progress = clamp(fx.x, 0.0, 1.0);
    float phaseMode = step(1.0, fx.y) * (1.0 - step(2.0, fx.y));
    float climax = step(2.0, fx.y);
    float wake = smoothstep(0.0, 0.17, progress) * (1.0 - smoothstep(0.80, 1.0, progress));
    vec3 n = surfaceNormal / max(length(surfaceNormal), 0.001);
    vec3 v = viewDirection / max(length(viewDirection), 0.001);
    float rim = pow(1.0 - clamp(abs(dot(n, v)), 0.0, 1.0), 2.15);

    // 连续的虹彩沿 UV 流过各骨骼，第二条反向细纹像光从晶体接缝里漏出来。
    vec2 atlas = skinUv;
    vec2 cell = floor(vec2(atlas.x + atlas.y * 0.36, atlas.y - atlas.x * 0.21) * 58.0);
    float tile = hash21(cell);
    float fold = sin(atlas.x * 23.0 + time * 1.65) * 0.43;
    float flow = atlas.y * 13.6 + atlas.x * 7.4 + fold - time * (1.26 + climax * 0.8);
    float ribbon = narrowLine(flow, 0.048);
    float thread = narrowLine(atlas.y * 38.0 - atlas.x * 11.0 + time * 2.35, 0.024);
    float lattice = narrowLine(atlas.y * 55.0 + atlas.x * 35.0, 0.025)
                  * narrowLine(atlas.x * 54.0 - atlas.y * 16.0, 0.075);
    float stars = smoothstep(0.965, 0.995, tile)
                * pow(0.5 + 0.5 * sin(time * 5.0 + tile * 117.0), 7.0);

    vec3 hue = spectrum(atlas.x * 1.6 + atlas.y * 1.35 - time * 0.15 + rim * 0.19 + tile * 0.09);
    hue = mix(hue, tint.rgb, 0.26);
    vec3 secondary = spectrum(atlas.y * 1.2 + time * 0.19 + 0.24);
    float skinValue = dot(skin.rgb, vec3(0.2126, 0.7152, 0.0722));
    vec3 metal = mix(skin.rgb * 0.43, vec3(0.028, 0.045, 0.105) + skinValue * hue * 0.27, 0.56);
    vec3 material = metal * (0.45 + 0.65 * lightColor)
                  + hue * (0.18 + 0.65 * rim + 0.84 * ribbon + 0.23 * lattice)
                  + secondary * (0.31 * thread + stars * 0.82);

    // 相位折叠：同一组晶格先散开再按原顺序拼回，断边有青白色电弧。
    float collapse = phaseMode * sin(progress * 3.14159);
    float cut = collapse * 1.12 - 0.11;
    float phaseTile = tile * 0.82 + (0.5 + 0.5 * sin(atlas.y * 19.0)) * 0.18;
    float edge = phaseTile - cut;
    if (phaseMode > 0.5 && edge < 0.0) discard;
    float phaseEdge = phaseMode * wake * (1.0 - smoothstep(0.015, 0.15, edge));
    material = mix(material, (hue * 0.56 + vec3(0.06, 0.42, 0.58)) * (0.6 + rim), phaseMode * collapse * 0.6);
    material += vec3(0.28, 0.94, 1.0) * phaseEdge * 1.55;

    // 炫动高潮：两层扫描带交汇处亮成白金，加上顶点阶段的表面呼吸。
    float burstGrid = narrowLine(atlas.x * 22.0 - atlas.y * 9.0 + time * 3.0, 0.06);
    float crossed = ribbon * burstGrid;
    material += (secondary * burstGrid * 0.72 + vec3(1.0, 0.88, 0.67) * crossed * 2.6) * wake * climax;
    material += vec3(0.67, 0.78, 1.0) * stars * 0.45;
    vec3 color = 1.0 - exp(-max(material, vec3(0.0)) * (1.06 + wake * 0.37));
    float opacity = mix(1.0, 0.49 + rim * 0.40 + phaseEdge * 0.5, phaseMode * collapse);
    fragColor = vec4(color, clamp(opacity, 0.0, 1.0) * skin.a);
}
