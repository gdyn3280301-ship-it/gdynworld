#version 330

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D NormalSampler;
uniform sampler2D LightSampler;
uniform sampler2D Cascade0Depth;
uniform sampler2D Cascade1Depth;
uniform sampler2D Cascade2Depth;

uniform vec2 TargetSize;
uniform mat4 InvProjMat;
uniform mat4 InvViewMat;
uniform vec3 SunDir;
uniform vec4 EnvironmentInfo;   // x=dayTime, y=rain, z=thunder, w=hdr
uniform mat4 Cascade0Matrix;
uniform mat4 Cascade1Matrix;
uniform mat4 Cascade2Matrix;
uniform vec4 Cascade0Region;
uniform vec4 Cascade1Region;
uniform vec4 Cascade2Region;
uniform vec4 Cascade0Info;
uniform vec4 Cascade1Info;
uniform vec4 Cascade2Info;
uniform vec4 Params;            // x=shadowStrength, y=torchWarmth, z=quality(0..2), w=aoStrength
uniform vec3 CameraPos;
uniform vec4 CameraMedium;      // x=medium(0=air, 1=water, 2=lava)
uniform vec4 HandLight;         // rgb=color, a=strength/radius scale 0..1
uniform float Time;

in float strength;
out vec4 fragColor;

const vec3 CASCADE_EXTENTS = vec3(28.0, 64.0, 128.0);
const vec3 CASCADE_BIASES = vec3(0.0006, 0.0010, 0.0016);

const vec2 AO_KERNEL[8] = vec2[8](
    vec2( 0.25,  0.10),
    vec2(-0.18,  0.34),
    vec2(-0.46, -0.15),
    vec2( 0.14, -0.54),
    vec2( 0.64, -0.22),
    vec2( 0.42,  0.66),
    vec2(-0.62,  0.58),
    vec2(-0.78, -0.52)
);

// 前 6 个采样点在圆盘各象限均匀分布（性能档 6-tap），完整 12 个用于均衡/电影档
const vec2 POISSON_12[12] = vec2[12](
    vec2( 0.507431,  0.064425),
    vec2(-0.326212, -0.405810),
    vec2(-0.203345,  0.620716),
    vec2( 0.896420,  0.412458),
    vec2(-0.840144, -0.073580),
    vec2( 0.185461, -0.893124),
    vec2( 0.519456,  0.767022),
    vec2(-0.695914,  0.457137),
    vec2( 0.473434, -0.480026),
    vec2( 0.962340, -0.194983),
    vec2(-0.321940, -0.932615),
    vec2(-0.791559, -0.597710)
);

float ign(vec2 p) {
    return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));
}

vec3 hash23(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yxz + 33.33);
    return fract((p3.xxy + p3.yzz) * p3.zyx);
}

float computeScreenSpaceAO(vec2 uv, vec2 size, vec3 viewPos, vec3 viewN, float quality) {
    float viewDist = max(-viewPos.z, 0.5);
    if (viewDist > 64.0) return 1.0;

    float distFade = 1.0 - smoothstep(32.0, 64.0, viewDist);
    float angle = ign(gl_FragCoord.xy) * 6.2831853;
    float s = sin(angle);
    float c = cos(angle);
    mat2 rot = mat2(c, -s, s, c);

    int taps = quality >= 1.5 ? 8 : 6;
    float radiusPx = clamp(26.0 / viewDist, 3.0, 26.0);
    vec2 radiusUv = radiusPx / size;
    const float worldRadius = 1.35;

    float occlusion = 0.0;
    for (int i = 0; i < taps; i++) {
        vec2 sUv = uv + (rot * AO_KERNEL[i]) * radiusUv;
        if (any(lessThan(sUv, vec2(0.0))) || any(greaterThan(sUv, vec2(1.0)))) continue;
        float sz = texture(DepthSampler, sUv).r;
        if (sz >= 0.9999) continue;

        vec4 sView = InvProjMat * vec4(vec3(sUv, sz) * 2.0 - 1.0, 1.0);
        if (abs(sView.w) < 0.0001) continue;
        vec3 sViewPos = sView.xyz / sView.w;
        vec3 diff = sViewPos - viewPos;
        float d = length(diff);
        if (d > 0.025 && d < worldRadius) {
            float nd = dot(viewN, diff / d);
            float occ = max(nd - 0.15, 0.0);
            float falloff = 1.0 - smoothstep(0.30, worldRadius, d);
            occlusion += occ * falloff;
        }
    }

    float normalizedOcc = clamp((occlusion / float(taps)) * 2.35, 0.0, 1.0);
    return 1.0 - normalizedOcc * distFade;
}

// 返回 vec2(shadowLit, edgeFade)，edgeFade == 0 表示不在当前级联内
vec2 sampleCascadePoisson(
        sampler2D atlas, mat4 m, vec4 region, vec4 info,
        vec3 rel, float bias, mat2 rot, int taps, float spread) {
    if (info.x < 0.5) return vec2(1.0, 0.0);
    vec4 clip = m * vec4(rel, 1.0);
    if (abs(clip.w) < 0.0001) return vec2(1.0, 0.0);
    vec3 ndc = clip.xyz / clip.w;
    float edgeDist = max(max(abs(ndc.x), abs(ndc.y)), abs(ndc.z));
    if (edgeDist >= 0.97) return vec2(1.0, 0.0);

    float edgeFade = 1.0 - smoothstep(0.84, 0.97, edgeDist);
    vec2 uv = mix(region.xy, region.zw, ndc.xy * 0.5 + 0.5);
    float depth = ndc.z * 0.5 + 0.5;
    float texel = 1.0 / max(info.w, 1.0);
    vec2 uvMin = region.xy + vec2(texel * 0.5);
    vec2 uvMax = max(region.zw - vec2(texel * 0.5), uvMin);
    float radius = texel * spread;

    float sum = 0.0;
    for (int i = 0; i < taps; i++) {
        vec2 offset = (rot * POISSON_12[i]) * radius;
        vec2 sampleUv = clamp(uv + offset, uvMin, uvMax);
        float d = texture(atlas, sampleUv).r;
        sum += (depth - bias <= d) ? 1.0 : 0.0;
    }
    return vec2(sum / float(taps), edgeFade);
}

vec2 rippleLayer(vec2 p, float t) {
    vec2 id = floor(p);
    vec2 f = fract(p);
    vec3 h = hash23(id);
    vec2 center = vec2(0.25) + h.xy * 0.5;
    float life = fract(t + h.z);
    float r = life * 0.23;
    vec2 dVec = f - center;
    float d = length(dVec);
    float ringDelta = (d - r) * 20.0;
    float envelope = exp(-(ringDelta * ringDelta)) * (1.0 - life) * smoothstep(0.0, 0.08, life) * smoothstep(0.25, 0.17, d);
    float wave = sin((d - r) * 52.0) * envelope;
    return (dVec / max(d, 0.001)) * wave;
}

vec2 computeRainRipples(vec2 worldXZ, float t) {
    vec2 g1 = rippleLayer(worldXZ * 1.15, t * 0.85);
    vec2 g2 = rippleLayer(worldXZ * 1.85 + vec2(17.3, 29.1), t * 1.12 + 0.37);
    return g1 + g2 * 0.75;
}

float computeCaustics(vec2 worldXZ, float t) {
    vec2 p1 = worldXZ * 0.72 + vec2(t * 0.38, t * 0.24);
    vec2 p2 = vec2(worldXZ.x * 0.62 - worldXZ.y * 0.54, worldXZ.x * 0.54 + worldXZ.y * 0.62) * 0.88
            - vec2(t * 0.31, -t * 0.27);
    float w1 = sin(p1.x * 3.1 + sin(p1.y * 2.4 + t * 0.9)) * cos(p1.y * 2.9 - cos(p1.x * 2.2 - t * 0.7));
    float w2 = sin(p2.x * 3.4 - cos(p2.y * 2.7 + t * 0.8)) * cos(p2.y * 3.2 + sin(p2.x * 2.5 + t * 0.6));
    float web = abs(w1 + w2) * 0.5;
    return pow(clamp(1.0 - web, 0.0, 1.0), 3.2);
}

void main() {
    vec2 size = max(TargetSize, vec2(1.0));
    vec2 uv = gl_FragCoord.xy / size;
    vec4 scene = texture(SceneSampler, uv);
    float z = texture(DepthSampler, uv).r;

    // 天空像素已由 celestial_sky.fsh 按线性 HDR 打包编码，直接透传
    if (z >= 0.9999) {
        fragColor = scene;
        return;
    }

    vec4 view = InvProjMat * vec4(vec3(uv, z) * 2.0 - 1.0, 1.0);
    if (abs(view.w) < 0.0001) {
        fragColor = scene;
        return;
    }
    vec3 viewPos = view.xyz / view.w;
    vec3 rel = mat3(InvViewMat) * viewPos;
    float relLen = length(rel);
    vec3 viewDir = relLen > 0.0001 ? (rel / relLen) : vec3(0.0, 0.0, -1.0);
    vec2 worldXZ = rel.xz + CameraPos.xz;

    vec4 normTex = texture(NormalSampler, uv);
    vec4 lightTex = texture(LightSampler, uv);
    // 比对地形深度与当前像素视距，精确区分真实地形与前景生物/NPC/水体/粒子
    bool hasTerrain = normTex.a > 0.02 && abs(normTex.a - relLen) < max(0.35, relLen * 0.02);
    vec3 rawN = normTex.rgb * 2.0 - 1.0;
    vec3 N = (hasTerrain && dot(rawN, rawN) > 0.0001) ? normalize(rawN) : vec3(0.0, 1.0, 0.0);
    float blockLight = hasTerrain ? clamp(lightTex.r, 0.0, 1.0) : 0.0;
    float skyLight = hasTerrain ? clamp(lightTex.g, 0.0, 1.0) : 0.85;
    bool isFoliage = hasTerrain && lightTex.b > 0.35 && lightTex.b < 0.75;
    // 显式自发光方块或极高方块光（>= 0.93，覆盖任意模组/原版光源方块）均视作光源，不接收阴影
    bool isEmissive = hasTerrain && (lightTex.b > 0.85 || blockLight >= 0.93);

    vec3 sun = dot(SunDir, SunDir) > 0.0001 ? normalize(SunDir) : vec3(0.0, 1.0, 0.0);
    bool isDay = sun.y > 0.02;
    float dayFactor = smoothstep(-0.08, 0.22, sun.y);
    vec3 moonDirRaw = -sun + vec3(0.0, 0.15, 0.0);
    vec3 lightDir = isDay ? sun : (dot(moonDirRaw, moonDirRaw) > 0.0001 ? normalize(moonDirRaw) : vec3(0.0, 1.0, 0.0));
    float rain = clamp(EnvironmentInfo.y, 0.0, 1.0);
    float duskDelta = (sun.y - 0.08) * 5.2;
    float dusk = exp(-(duskDelta * duskDelta));

    // 1. ShaderLABS / Photon 世界空间纹素法线偏移 3 级阴影 + IGN 旋转 Poisson 软阴影 + 75..120 远距淡出
    float lit = 1.0;
    float shadowDistFade = 1.0 - smoothstep(75.0, 120.0, relLen);
    if (Params.x > 0.01 && !isEmissive && shadowDistFade > 0.001) {
        float NoL = clamp(dot(N, lightDir), 0.0, 1.0);
        float normalOffsetScale = 1.35 + 1.55 * sqrt(max(1.0 - NoL * NoL, 0.0));
        float texelWorld0 = (2.0 * CASCADE_EXTENTS.x) / max(Cascade0Info.w, 1.0);
        float texelWorld1 = (2.0 * CASCADE_EXTENTS.y) / max(Cascade1Info.w, 1.0);
        float texelWorld2 = (2.0 * CASCADE_EXTENTS.z) / max(Cascade2Info.w, 1.0);

        vec3 offsetRel0 = rel + N * (texelWorld0 * normalOffsetScale);
        vec3 offsetRel1 = rel + N * (texelWorld1 * normalOffsetScale);
        vec3 offsetRel2 = rel + N * (texelWorld2 * normalOffsetScale);

        float rotAngle = ign(gl_FragCoord.xy) * 6.2831853;
        float rs = sin(rotAngle);
        float rc = cos(rotAngle);
        mat2 poissonRot = mat2(rc, -rs, rs, rc);
        int shadowTaps = (Params.z < 0.5) ? 6 : 12;

        float shadowVal = 1.0;
        float shadowCoverage = 0.0;

        vec2 c0 = sampleCascadePoisson(
                Cascade0Depth, Cascade0Matrix, Cascade0Region, Cascade0Info,
                offsetRel0, CASCADE_BIASES.x, poissonRot, shadowTaps, 1.8);
        if (c0.y > 0.001) {
            if (c0.y < 0.999) {
                vec2 c1 = sampleCascadePoisson(
                        Cascade1Depth, Cascade1Matrix, Cascade1Region, Cascade1Info,
                        offsetRel1, CASCADE_BIASES.y, poissonRot, shadowTaps, 1.6);
                if (c1.y > 0.001) {
                    shadowVal = mix(c1.x, c0.x, c0.y);
                    shadowCoverage = max(c0.y, c1.y);
                } else {
                    shadowVal = c0.x;
                    shadowCoverage = c0.y;
                }
            } else {
                shadowVal = c0.x;
                shadowCoverage = 1.0;
            }
        } else {
            vec2 c1 = sampleCascadePoisson(
                    Cascade1Depth, Cascade1Matrix, Cascade1Region, Cascade1Info,
                    offsetRel1, CASCADE_BIASES.y, poissonRot, shadowTaps, 1.6);
            if (c1.y > 0.001) {
                if (c1.y < 0.999) {
                    vec2 c2 = sampleCascadePoisson(
                            Cascade2Depth, Cascade2Matrix, Cascade2Region, Cascade2Info,
                            offsetRel2, CASCADE_BIASES.z, poissonRot, shadowTaps, 1.3);
                    if (c2.y > 0.001) {
                        shadowVal = mix(c2.x, c1.x, c1.y);
                        shadowCoverage = max(c1.y, c2.y);
                    } else {
                        shadowVal = c1.x;
                        shadowCoverage = c1.y;
                    }
                } else {
                    shadowVal = c1.x;
                    shadowCoverage = 1.0;
                }
            } else {
                vec2 c2 = sampleCascadePoisson(
                        Cascade2Depth, Cascade2Matrix, Cascade2Region, Cascade2Info,
                        offsetRel2, CASCADE_BIASES.z, poissonRot, shadowTaps, 1.3);
                if (c2.y > 0.001) {
                    shadowVal = c2.x;
                    shadowCoverage = c2.y;
                }
            }
        }

        if (shadowCoverage > 0.001) {
            // 光源附近的强方块光自然冲淡太阳暗影，避免亮火把旁边紧贴一道死黑影子
            float lightWash = 1.0 - smoothstep(0.72, 0.95, blockLight) * 0.82;
            float shadowWeight = clamp(Params.x, 0.0, 1.0) * shadowCoverage * shadowDistFade * lightWash;
            lit = mix(1.0, shadowVal, shadowWeight);
        }
    }

    vec3 linearColor;

    if (hasTerrain) {
        // 地形像素：scene.rgb 为纯净 sRGB 反照率，转入线性空间进行物理光照
        vec3 albedo = pow(max(scene.rgb, vec3(0.0)), vec3(2.2));

        if (isEmissive) {
            // 自发光方块直接输出高亮度线性值，自然进入后处理 Bloom
            linearColor = albedo * 1.95;
        } else {
            // 2. 阳光 / 月光直射（线性空间）
            vec3 sunColor = mix(vec3(1.55, 1.44, 1.28), vec3(1.90, 0.86, 0.36), dusk);
            vec3 moonColor = vec3(0.16, 0.24, 0.44);
            float sunHorizon = smoothstep(0.02, 0.07, sun.y);
            float moonHorizon = smoothstep(0.02, -0.06, sun.y);
            vec3 directColor = isDay ? (sunColor * sunHorizon) : (moonColor * moonHorizon);
            directColor *= (1.0 - rain * 0.72);

            float rawNoL = dot(N, lightDir);
            float diffuse = isFoliage
                    ? mix(0.32, 1.0, clamp(rawNoL * 0.5 + 0.5, 0.0, 1.0))
                    : max(rawNoL, 0.0);
            float directSkyMask = smoothstep(0.05, 0.42, skyLight);
            vec3 directLight = directColor * diffuse * lit * directSkyMask;

            // 3. 天空半球环境光 + 洞穴底光（线性空间）
            float skyWeight = pow(skyLight, 1.8) * mix(0.68, 1.0, N.y * 0.5 + 0.5);
            vec3 skyAmbDay = mix(vec3(0.24, 0.36, 0.56), vec3(0.28, 0.20, 0.34), dusk);
            vec3 skyAmbNight = vec3(0.032, 0.050, 0.095);
            vec3 skyAmbColor = mix(skyAmbNight, skyAmbDay, dayFactor);
            vec3 skyAmbRain = vec3(0.18, 0.22, 0.28) * mix(0.22, 1.0, dayFactor);
            skyAmbColor = mix(skyAmbColor, skyAmbRain, rain * 0.65);

            vec3 caveAmbient = vec3(0.016, 0.020, 0.028);
            vec3 ambientLight = skyAmbColor * skyWeight + caveAmbient;

            // Contact AO（SSAO）仅作用于环境光，不压暗阳光直射与自发光，保持画面通透不发脏
            float ao = 1.0;
            if (Params.w > 0.01) {
                vec3 viewN = normalize(transpose(mat3(InvViewMat)) * N);
                float rawAo = computeScreenSpaceAO(uv, size, viewPos, viewN, Params.z);
                ao = mix(1.0, rawAo, clamp(Params.w, 0.0, 1.0));
            }
            ambientLight *= ao;

            // 4. 暖色方块光 / 火把（线性空间）
            vec3 torchLight = pow(blockLight, 2.6) * 1.45 * max(Params.y, 0.0) * vec3(1.35, 0.66, 0.24);

            // 5. 动态手持光源（线性空间，白天强阳光下自动柔和减弱）
            vec3 handLight = vec3(0.0);
            if (HandLight.a > 0.01) {
                float handStrength = clamp(HandLight.a, 0.0, 1.0);
                float handDist = length(viewPos);
                float handRadius = max(9.5 * handStrength, 0.5);
                float distRatio = clamp(1.0 - handDist / handRadius, 0.0, 1.0);
                float handAtten = (distRatio * distRatio) / (1.0 + 0.04 * handDist * handDist);
                float handNdl = mix(0.45, 1.0, max(dot(N, -viewDir), 0.0));
                float dayDamp = mix(1.0, 0.32, dayFactor * lit * directSkyMask);
                vec3 handColLin = pow(max(HandLight.rgb, vec3(0.0)), vec3(2.2));
                handLight = handColLin * (handAtten * handNdl * handStrength * dayDamp * 1.25);
            }

            linearColor = albedo * (directLight + ambientLight + torchLight + handLight);

            // 植被逆光次表面散射（SSS，线性空间）
            if (isFoliage && sun.y > -0.02) {
                float backScatter = pow(max(dot(viewDir, lightDir), 0.0), 3.2);
                float dayFade = smoothstep(-0.02, 0.08, sun.y);
                float sssMask = dayFade * (1.0 - rain * 0.72) * smoothstep(0.15, 0.85, skyLight) * mix(0.12, 1.0, lit);
                vec3 sssTint = mix(vec3(0.55, 0.92, 0.28), vec3(1.35, 0.62, 0.18), dusk);
                linearColor += albedo * sssTint * (backScatter * sssMask * 0.85);
            }

            // 7a. 雨天露天湿润反光 + 程序化雨滴涟漪（线性空间）
            if (rain > 0.05 && skyLight > 0.65 && N.y > 0.85) {
                float puddleDistFade = 1.0 - smoothstep(24.0, 56.0, relLen);
                if (puddleDistFade > 0.001) {
                    float wetness = rain * smoothstep(0.65, 0.92, skyLight) * smoothstep(0.85, 0.96, N.y);
                    vec2 rippleGrad = computeRainRipples(worldXZ, Time);
                    vec3 wetN = normalize(N + vec3(rippleGrad.x, 0.0, rippleGrad.y) * 0.24 * wetness * puddleDistFade);

                    linearColor *= mix(1.0, 0.72, wetness * 0.85 * puddleDistFade);

                    float NoV = clamp(dot(wetN, -viewDir), 0.0, 1.0);
                    float fresnel = 0.04 + 0.96 * pow(1.0 - NoV, 4.0);
                    vec3 wetSkyCol = mix(
                            vec3(0.025, 0.040, 0.075),
                            mix(vec3(0.28, 0.38, 0.54), vec3(0.18, 0.22, 0.28), rain * 0.7),
                            dayFactor);

                    vec3 halfRaw = lightDir - viewDir;
                    float halfLen = length(halfRaw);
                    vec3 H = halfLen > 0.0001 ? (halfRaw / halfLen) : wetN;
                    float spec = pow(max(dot(wetN, H), 0.0), 56.0) * lit * directSkyMask;

                    linearColor += (wetSkyCol * (0.04 + 0.45 * fresnel) + directColor * spec * 0.40) * wetness * puddleDistFade;
                }
            }

            // 7b. 水下阳光焦散（Caustics，线性空间）
            if (CameraMedium.x > 0.5 && CameraMedium.x < 1.5 && isDay) {
                float causticsFade = 1.0 - smoothstep(18.0, 44.0, relLen);
                if (causticsFade > 0.001) {
                    float caustics = computeCaustics(worldXZ, Time);
                    float upMask = clamp(rawNoL * 0.75 + 0.35, 0.0, 1.0) * smoothstep(-0.2, 0.35, N.y);
                    float causticsMask = smoothstep(0.02, 0.25, sun.y) * smoothstep(0.1, 0.7, skyLight)
                            * mix(0.18, 1.0, lit) * (1.0 - rain * 0.65) * causticsFade * upMask;
                    vec3 causticColor = mix(vec3(0.25, 0.78, 0.92), vec3(1.05, 0.62, 0.24), dusk * 0.65);
                    linearColor += albedo * causticColor * (caustics * causticsMask * 0.95);
                }
            }
        }
    } else {
        // 前景非地形像素（生物/NPC/水体/粒子）：柔和线性化 + 轻量阴影与手持光融合，确保实体明亮自然不透明
        vec3 lin = pow(max(scene.rgb, vec3(0.0)), vec3(2.2)) * 1.15;
        float entityShadow = mix(1.0, mix(0.76, 1.0, lit), dayFactor * (1.0 - rain * 0.65));
        lin *= entityShadow;

        if (HandLight.a > 0.01) {
            float handStrength = clamp(HandLight.a, 0.0, 1.0);
            float handDist = length(viewPos);
            float handRadius = max(9.5 * handStrength, 0.5);
            float distRatio = clamp(1.0 - handDist / handRadius, 0.0, 1.0);
            float handAtten = (distRatio * distRatio) / (1.0 + 0.04 * handDist * handDist);
            float dayDamp = mix(1.0, 0.32, dayFactor * lit);
            vec3 handColLin = pow(max(HandLight.rgb, vec3(0.0)), vec3(2.2));
            lin += lin * handColLin * (handAtten * 0.80 * handStrength * dayDamp);
        }

        linearColor = lin;
    }

    // 统一线性 HDR 打包输出给 celestial_post.fsh
    fragColor = vec4(pow(clamp(linearColor * 0.5, 0.0, 1.0), vec3(1.0 / 2.2)), scene.a);
}
