#version 330

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D NormalSampler;

uniform vec2 TargetSize;
uniform mat4 InvProjMat;
uniform mat4 SceneProjMat;
uniform mat4 InvViewMat;
uniform mat4 SceneViewProjMat;
uniform vec3 SunDir;
uniform vec4 EnvironmentInfo;   // x=dayTime, y=rain, z=thunder, w=hdr
uniform vec4 CameraMedium;      // x: 0=air, 1=water, 2=lava, 3=powder_snow
uniform vec4 Params;            // x=atmosphere, y=godrays, z=bloom, w=acesStrength
uniform float ReflectionStrength;

in float strength;
out vec4 fragColor;

// 从 [0, 1] sRGB 打包缓冲解包为 [0, 2.0] 线性 HDR
vec3 decodeLinear(vec3 packed) {
    return pow(max(packed, 0.0), vec3(2.2)) * 2.0;
}

// 统一线性地平线颜色（与 celestial_sky.fsh 严格一致，彻底消灭地平线白缝）
vec3 computeHorizonLinear(float dayFactor, float dusk, float rain) {
    vec3 dayCol = vec3(0.46, 0.66, 0.96);
    vec3 duskCol = vec3(1.05, 0.42, 0.16);
    vec3 nightCol = vec3(0.012, 0.020, 0.048);
    vec3 h = mix(nightCol, dayCol, dayFactor);
    h = mix(h, duskCol, dusk * 0.80);
    h = mix(h, vec3(0.24, 0.28, 0.34) * mix(0.15, 1.0, dayFactor), rain * 0.72);
    return h;
}

// 线性 HDR 阈值高亮提取（仅亮度 > 0.95 的太阳、火把、自发光方块泛出电影光晕）
vec3 sampleBloomTap(vec2 sampleUv) {
    vec3 lin = decodeLinear(texture(SceneSampler, clamp(sampleUv, vec2(0.001), vec2(0.999))).rgb);
    float luma = dot(lin, vec3(0.2126, 0.7152, 0.0722));
    float excess = max(luma - 0.95, 0.0);
    return lin * (excess / max(luma, 0.0001));
}

vec3 acesFilmic(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

void main() {
    vec2 size = max(TargetSize, vec2(1.0));
    vec2 uv = gl_FragCoord.xy / size;
    vec4 scene = texture(SceneSampler, uv);
    float z = texture(DepthSampler, uv).r;

    // 0. 解包线性 HDR 场景缓冲
    vec3 color = decodeLinear(scene.rgb);

    vec3 sun = length(SunDir) > 0.0001 ? normalize(SunDir) : vec3(0.0, 1.0, 0.0);
    float dayFactor = smoothstep(-0.12, 0.25, sun.y);
    float dusk = exp(-pow((sun.y - 0.08) * 5.0, 2.0));
    float rain = clamp(EnvironmentInfo.y, 0.0, 1.0);
    vec3 horizonLinear = computeHorizonLinear(dayFactor, dusk, rain);

    vec4 view = InvProjMat * vec4(vec3(uv, z) * 2.0 - 1.0, 1.0);
    vec3 viewPos = view.xyz / view.w;
    vec3 worldRel = mat3(InvViewMat) * viewPos;
    vec3 viewDir = normalize(worldRel);
    float dist = length(viewPos);

    // 1. 可选潮湿地面 / 水面轻量屏幕空间反射（默认关闭；深度校验排除前景实体；线性空间混合）
    if (ReflectionStrength > 0.01 && z < 0.9999 && CameraMedium.x < 0.5) {
        vec4 normTex = texture(NormalSampler, uv);
        if (normTex.a > 0.02 && abs(normTex.a - dist) < max(0.35, dist * 0.02)) {
            vec3 rawN = normTex.rgb * 2.0 - 1.0;
            if (dot(rawN, rawN) > 0.0001) {
                vec3 N = normalize(rawN);
                if (N.y > 0.85) {
                    vec3 viewN = normalize(transpose(mat3(InvViewMat)) * N);
                    vec3 viewDirV = normalize(viewPos);
                    vec3 reflV = reflect(viewDirV, viewN);
                    float NoV = clamp(dot(-viewDirV, viewN), 0.0, 1.0);
                    float fresnel = pow(1.0 - NoV, 3.0);
                    float upwardMask = smoothstep(0.85, 0.96, N.y);
                    float distFade = 1.0 - smoothstep(28.0, 64.0, dist);
                    float rainBoost = mix(1.0, 1.75, rain);

                    vec3 hitColor = vec3(0.0);
                    float hitWeight = 0.0;
                    if (reflV.z < 0.15 && distFade > 0.001) {
                        float jitter = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
                        float stepLen = 0.42;
                        vec3 rayPos = viewPos + viewN * 0.06 + reflV * (stepLen * (0.5 + 0.5 * jitter));
                        for (int i = 0; i < 9; i++) {
                            rayPos += reflV * stepLen;
                            vec4 proj = SceneProjMat * vec4(rayPos, 1.0);
                            if (proj.w <= 0.0001) break;
                            vec2 rUv = (proj.xy / proj.w) * 0.5 + 0.5;
                            if (any(lessThan(rUv, vec2(0.0))) || any(greaterThan(rUv, vec2(1.0)))) break;

                            float sampleZ = texture(DepthSampler, rUv).r;
                            if (sampleZ < 0.9999) {
                                vec4 sView = InvProjMat * vec4(vec3(rUv, sampleZ) * 2.0 - 1.0, 1.0);
                                if (abs(sView.w) < 0.0001) break;
                                float sceneDepth = sView.z / sView.w;
                                float diff = sceneDepth - rayPos.z;
                                float thickness = max(0.35, stepLen * 1.45);
                                if (diff > 0.02 && diff < thickness) {
                                    hitColor = decodeLinear(texture(SceneSampler, rUv).rgb);
                                    vec2 edge = smoothstep(0.0, 0.12, rUv) * (1.0 - smoothstep(0.88, 1.0, rUv));
                                    hitWeight = edge.x * edge.y * (1.0 - float(i) / 9.0);
                                    break;
                                }
                            }
                            stepLen *= 1.32;
                        }
                    }

                    // 线性空间天光底色反射与命中像素混合
                    vec3 wetSky = horizonLinear * mix(0.70, 0.90, dayFactor);
                    vec3 reflCol = mix(wetSky, hitColor, hitWeight);
                    float baseReflect = mix(hitWeight, max(hitWeight, 0.35), rain);
                    float reflAlpha = clamp(ReflectionStrength * rainBoost * upwardMask * distFade * (0.10 + 0.52 * fresnel) * baseReflect, 0.0, 0.62);
                    color = mix(color, reflCol, reflAlpha);
                }
            }
        }
    }

    // 2. 同源线性大气雾 + 远景地平线无缝融合（无缝过渡到 1.0，彻底消灭地平线白缝）
    if (Params.x > 0.01 && z < 0.9999) {
        float fogDensity = mix(0.0028, 0.0088, rain) * Params.x;
        float heightFade = exp(-max(worldRel.y + 8.0, 0.0) * 0.016);
        float expFog = (1.0 - exp(-dist * fogDensity)) * mix(0.55, 1.0, heightFade);
        float horizonBlend = smoothstep(85.0, 175.0, dist);
        float fogAmount = clamp(max(expFog, horizonBlend), 0.0, 1.0);

        vec3 fogCol = horizonLinear;
        float sunScatter = pow(max(dot(viewDir, sun), 0.0), 6.0) * dayFactor * (1.0 - rain * 0.75);
        // 远景最边缘平滑收敛至纯 horizonLinear，确保与天空地平线像素完全无缝
        float scatterFade = 1.0 - horizonBlend * (1.0 - smoothstep(0.0, 0.06, viewDir.y));
        fogCol += mix(vec3(0.95, 0.80, 0.56), vec3(1.15, 0.44, 0.14), dusk) * sunScatter * 0.30 * scatterFade;
        color = mix(color, fogCol, fogAmount);
    }

    // 3. 屏幕空间太阳丁达尔神光（线性空间柔和叠加）
    if (Params.y > 0.01 && sun.y > 0.02 && rain < 0.85) {
        vec4 sunClip = SceneViewProjMat * vec4(sun * 256.0, 1.0);
        if (sunClip.w > 0.0) {
            vec2 sunUv = sunClip.xy / sunClip.w * 0.5 + 0.5;
            vec2 delta = (sunUv - uv) / 10.0;
            float rays = 0.0;
            vec2 sampleUv = uv;
            float decay = 1.0;
            for (int i = 0; i < 10; i++) {
                sampleUv += delta;
                if (all(greaterThanEqual(sampleUv, vec2(0.0))) && all(lessThanEqual(sampleUv, vec2(1.0)))) {
                    float sd = texture(DepthSampler, sampleUv).r;
                    rays += step(0.999, sd) * decay;
                }
                decay *= 0.88;
            }
            float align = pow(max(dot(viewDir, sun), 0.0), 4.0);
            vec3 rayColor = mix(vec3(0.95, 0.80, 0.52), vec3(1.15, 0.44, 0.14), dusk);
            color += rayColor * (rays / 10.0) * align * 0.24 * Params.y * (1.0 - rain);
        }
    }

    // 4. 线性 HDR 阈值柔光 Bloom（解包邻域后提取亮度 > 0.95 的高亮，双环柔化）
    if (Params.z > 0.01) {
        vec2 px1 = 2.0 / size;
        vec2 px2 = 5.0 / size;
        vec3 glowInner = vec3(0.0);
        glowInner += sampleBloomTap(uv + vec2( px1.x,  px1.y));
        glowInner += sampleBloomTap(uv + vec2(-px1.x,  px1.y));
        glowInner += sampleBloomTap(uv + vec2( px1.x, -px1.y));
        glowInner += sampleBloomTap(uv + vec2(-px1.x, -px1.y));

        vec3 glowOuter = vec3(0.0);
        glowOuter += sampleBloomTap(uv + vec2( px2.x,  0.0));
        glowOuter += sampleBloomTap(uv + vec2(-px2.x,  0.0));
        glowOuter += sampleBloomTap(uv + vec2( 0.0,  px2.y));
        glowOuter += sampleBloomTap(uv + vec2( 0.0, -px2.y));

        vec3 bloom = (glowInner * 0.65 + glowOuter * 0.35) * 0.25;
        color += bloom * (0.36 * Params.z);
    }

    // 5. 水下 / 熔岩 / 细雪线性光学吸收
    if (CameraMedium.x > 0.5) {
        vec3 tint = CameraMedium.x < 1.5 ? vec3(0.10, 0.42, 0.76)
                  : CameraMedium.x < 2.5 ? vec3(1.00, 0.18, 0.02)
                  : vec3(0.76, 0.88, 1.00);
        float edge = smoothstep(0.32, 0.95, length(uv - 0.5) * 1.38);
        color = mix(color, color * tint, 0.36 + 0.40 * edge);
    }

    // 6. ACES Filmic 色调映射 + 自然饱和度 + Gamma 2.2 显示校正
    vec3 linearExposed = color * 0.95;
    vec3 mapped = acesFilmic(linearExposed);
    float luma = dot(mapped, vec3(0.2126, 0.7152, 0.0722));
    mapped = max(mix(vec3(luma), mapped, 1.06), 0.0);
    vec3 finalLinear = mix(clamp(linearExposed, 0.0, 1.0), mapped, clamp(Params.w, 0.0, 1.0));
    vec3 displayColor = pow(max(finalLinear, 0.0), vec3(1.0 / 2.2));

    fragColor = vec4(displayColor, scene.a);
}
