#version 330
#moj_import <gdynworld:terrain_vanilla.glsl>
#moj_import <gdynworld:terrain_fluid.glsl>

uniform sampler2D Sampler0;
uniform sampler2D OpaqueDepthSampler;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform mat4 ProjMat;
uniform vec3 SunDir;
uniform vec3 CameraPos;
uniform float WaterId;
uniform float LoggedId;
uniform float Clock;
uniform float WaterQuality;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in vec3 viewPos;
in vec3 sectionPos;
flat in uint material;

out vec4 fragColor;

float linearDepth(float d) {
    return ProjMat[3][2] / (d * 2.0 - 1.0 + ProjMat[2][2]);
}

// 多频波纹高度梯度，生成现代光影自然水面法线扰动
vec2 waterWave(vec2 p, float t) {
    float a = sin(p.x * 2.4 + t * 1.8) * cos(p.y * 2.1 - t * 1.4);
    float b = sin((p.x * 0.7 - p.y * 1.3) * 4.2 + t * 2.6);
    float c = cos((p.x * 1.6 + p.y * 0.9) * 6.5 - t * 3.1) * 0.45;
    float dx = cos(p.x * 2.4 + t * 1.8) * cos(p.y * 2.1 - t * 1.4) * 0.085
             + cos((p.x * 0.7 - p.y * 1.3) * 4.2 + t * 2.6) * 0.045
             - sin((p.x * 1.6 + p.y * 0.9) * 6.5 - t * 3.1) * 0.03 * WaterQuality;
    float dz = -sin(p.x * 2.4 + t * 1.8) * sin(p.y * 2.1 - t * 1.4) * 0.085
             - cos((p.x * 0.7 - p.y * 1.3) * 4.2 + t * 2.6) * 0.055
             - sin((p.x * 1.6 + p.y * 0.9) * 6.5 - t * 3.1) * 0.025 * WaterQuality;
    return vec2(dx + a * 0.01, dz + (b + c) * 0.01);
}

// 浅水阳光焦散闪光纹路
float waterCaustics(vec2 p, float t) {
    vec2 p1 = p * 1.9 + vec2(t * 0.55, -t * 0.42);
    vec2 p2 = p * 2.7 + vec2(-t * 0.48, t * 0.62);
    float w1 = sin(p1.x + cos(p1.y * 1.2 + t * 0.7));
    float w2 = sin(p2.y + cos(p2.x * 1.15 - t * 0.6));
    float ridge = 1.0 - abs(w1 + w2) * 0.5;
    return pow(clamp(ridge, 0.0, 1.0), 4.0);
}

void main() {
    bool isWater = (WaterId > 0.5 && material == uint(WaterId)) || (LoggedId > 0.5 && material == uint(LoggedId));
    if (!isWater) {
        // 玻璃、冰与染色玻璃保持原版渲染
        fragColor = terrain_vanilla(Sampler0, texCoord0, vertexColor, ColorModulator, 0.0, vertexDistance, FogStart, FogEnd, FogColor);
        return;
    }

    // 水体跳过原版雾，在线性空间完成光学吸收、菲涅耳反射、焦散与高光计算
    vec4 rawTex = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    vec3 baseLinear = pow(max(rawTex.rgb, vec3(0.0)), vec3(2.2));

    vec3 geomN = terrain_face_normal(viewPos);
    vec3 worldXZ = viewPos + CameraPos;
    vec2 ripple = waterWave(worldXZ.xz, Clock);
    float horiz = terrain_fluid_horizontal(geomN);
    vec3 n = normalize(geomN + vec3(ripple.x, 0.0, ripple.y) * (horiz > 0.5 ? 1.0 : 0.45));
    vec3 V = normalize(-viewPos);
    vec3 sun = normalize(SunDir);
    float dayFactor = smoothstep(-0.1, 0.25, sun.y);

    // 尝试用不透明深度算真实水深吸收；若无深度拷贝则优雅退化为视角光学深度
    vec2 depthSize = vec2(textureSize(OpaqueDepthSampler, 0));
    float behind = texture(OpaqueDepthSampler, gl_FragCoord.xy / max(depthSize, vec2(1.0))).r;
    float rawThickness = behind < 0.9995
            ? max(linearDepth(behind) - linearDepth(gl_FragCoord.z), 0.0)
            : mix(1.4, 7.5, 1.0 - max(dot(V, n), 0.0));
    float thickness = clamp(rawThickness, 0.15, 24.0);
    float absorb = 1.0 - exp(-thickness * 0.22);
    float shoreFade = smoothstep(0.0, 0.65, rawThickness);

    vec3 shallowCol = mix(vec3(0.008, 0.035, 0.060), vec3(0.040, 0.240, 0.320), dayFactor);
    vec3 deepCol = mix(vec3(0.003, 0.009, 0.022), vec3(0.008, 0.045, 0.115), dayFactor);
    vec3 waterBody = mix(shallowCol, deepCol, absorb);

    // Schlick 菲涅耳天空反射 + 太阳/月亮高光（线性空间）
    float NoV = clamp(dot(n, V), 0.0, 1.0);
    float fresnel = 0.04 + 0.96 * pow(1.0 - NoV, 4.2);
    float dusk = exp(-pow((sun.y - 0.08) * 5.0, 2.0));
    vec3 skyReflect = mix(vec3(0.012, 0.022, 0.052), vec3(0.28, 0.54, 0.96), dayFactor);
    skyReflect = mix(skyReflect, vec3(0.95, 0.32, 0.10), dusk * 0.65);

    vec3 lightDir = sun.y > 0.0 ? sun : normalize(-sun + vec3(0.0, 0.15, 0.0));
    vec3 H = normalize(V + lightDir);
    float spec = pow(max(dot(n, H), 0.0), mix(96.0, 160.0, WaterQuality));
    vec3 specColor = sun.y > 0.0
            ? mix(vec3(1.85, 1.72, 1.48), vec3(1.95, 0.82, 0.32), dusk)
            : vec3(0.32, 0.48, 0.85) * 0.75;

    // 阳光照入浅水时的微妙水波焦散闪光（线性空间）
    float shallowMask = exp(-rawThickness * 0.5) * smoothstep(0.02, 0.3, rawThickness);
    float sunLit = smoothstep(0.02, 0.3, sun.y);
    float caustics = waterCaustics(worldXZ.xz + ripple * 1.8, Clock) * shallowMask * sunLit * horiz * (1.0 - fresnel * 0.65);
    vec3 causticCol = mix(vec3(0.22, 0.78, 0.92), vec3(1.0, 0.56, 0.22), dusk * 0.7) * caustics * mix(0.28, 0.45, WaterQuality);

    vec3 finalLinear = mix(mix(baseLinear * 0.45 + waterBody * 0.75, waterBody, 0.55), skyReflect, fresnel * 0.78);
    finalLinear += causticCol + specColor * spec;

    float baseAlpha = clamp(mix(0.62, 0.94, absorb * 0.65 + fresnel * 0.45), 0.55, 0.96);
    float alpha = clamp(mix(0.22 + fresnel * 0.25, baseAlpha, shoreFade), 0.22, 0.96);
    // 与主管线一致的 HDR 线性编码，供 celestial_post.fsh 解包 pow(x, 2.2) * 2.0 并统一叠加线性雾
    // 输出标准 sRGB，由后续 celestial_lighting.fsh 统一解包线性化并打包进 0.5x HDR 缓冲，避免水体被二次缩放变暗
    vec3 encoded = pow(clamp(finalLinear, 0.0, 1.0), vec3(1.0 / 2.2));
    fragColor = vec4(encoded, alpha);
}
