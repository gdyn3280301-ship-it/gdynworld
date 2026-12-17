#version 330

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;

uniform vec2 TargetSize;
uniform mat4 InvProjMat;
uniform mat4 InvViewMat;
uniform vec3 SunDir;
uniform vec3 CameraPos;
uniform vec4 EnvironmentInfo;   // x=dayTime, y=rain, z=thunder, w=hdr
uniform vec4 Params;            // x=cloudsStrength(0..1), y=quality(0..2), z=dimType(0=overworld, 1=nether, 2=end), w=reserved
uniform float Time;

in float strength;
out vec4 fragColor;

const mat2 FBM_ROT = mat2(0.80, -0.60, 0.60, 0.80);

// 统一线性地平线颜色（与 celestial_post.fsh 严格一致，消除地平线断层）
vec3 computeHorizonLinear(float dayFactor, float dusk, float rain) {
    vec3 dayCol = vec3(0.46, 0.66, 0.96);
    vec3 duskCol = vec3(1.05, 0.42, 0.16);
    vec3 nightCol = vec3(0.012, 0.020, 0.048);
    vec3 h = mix(nightCol, dayCol, dayFactor);
    h = mix(h, duskCol, dusk * 0.80);
    h = mix(h, vec3(0.24, 0.28, 0.34) * mix(0.15, 1.0, dayFactor), rain * 0.72);
    return h;
}

// 线性 HDR 打包输出（[0, 2.0] -> sRGB 编码，与 celestial_lighting.fsh 一致）
vec4 encodeLinearHDR(vec3 linearColor) {
    return vec4(pow(clamp(linearColor * 0.5, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
}

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 hash33(vec3 p3) {
    p3 = fract(p3 * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yxz + 33.33);
    return fract((p3.xxy + p3.yxx) * p3.zyx);
}

float valueNoise2D(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm2D(vec2 p, int octaves) {
    float val = 0.0;
    float amp = 0.5;
    float norm = 0.0;
    for (int i = 0; i < 5; i++) {
        if (i >= octaves) break;
        val += amp * valueNoise2D(p);
        norm += amp;
        p = FBM_ROT * p * 2.04 + vec2(17.3, 31.7);
        amp *= 0.5;
    }
    return val / max(norm, 0.0001);
}

// 稀疏高对比度球面星空（线性 HDR 空间，亮星轻微触发柔光 Bloom）
vec3 computeStarLayer(vec3 dir, float scale, float densityThreshold, float clock) {
    vec3 grid = dir * scale;
    vec3 cell = floor(grid);
    vec3 local = fract(grid) - 0.5;
    vec3 rnd = hash33(cell);

    if (rnd.x < densityThreshold) return vec3(0.0);

    vec3 offset = (rnd - 0.5) * 0.62;
    float dist = length(local - offset);
    float starSize = mix(0.042, 0.110, pow(rnd.y, 2.2));
    float core = smoothstep(starSize, 0.0, dist);
    float brightness = pow(core, 2.5) * mix(0.14, 1.15, pow(rnd.z, 3.2));

    float twinkle = 0.78 + 0.22 * sin(clock * (1.4 + rnd.x * 2.8) + rnd.y * 62.8318);

    // 线性星体色温：蓝白 -> 纯白 -> 暖金
    vec3 starTint = mix(vec3(0.55, 0.74, 1.10), vec3(1.12, 0.86, 0.56), rnd.y);
    return starTint * (brightness * twinkle);
}

// 夜晚星空 + 淡银河带（线性 HDR）
vec3 renderNightStars(vec3 dir, float clock, float quality) {
    vec3 galDir = normalize(vec3(
        dir.x * 0.82 - dir.y * 0.57,
        dir.x * 0.57 + dir.y * 0.82,
        dir.z
    ));
    float galBand = exp(-pow(galDir.y * 4.2, 2.0));
    // 使用连续 3D 球面坐标投影替代 atan(z, x)，彻底消除 ±π 子午线竖向切缝
    vec2 galUv = vec2(galDir.x * 2.4 + galDir.z * 1.3, galDir.z * 2.4 - galDir.x * 1.3 + galDir.y * 2.6);
    int nebOct = quality < 0.5 ? 3 : 4;
    float neb = fbm2D(galUv * 1.8 + vec2(3.1, -1.7), nebOct);
    float dust = fbm2D(galUv * 3.4 - vec2(4.2, 2.5), 3);
    float milkyWay = galBand * smoothstep(0.36, 0.84, neb) * (1.0 - 0.58 * smoothstep(0.42, 0.78, dust));

    vec3 milkyColor = mix(vec3(0.012, 0.020, 0.055), vec3(0.048, 0.042, 0.095), neb) * milkyWay * 0.65;

    vec3 stars = computeStarLayer(dir, 115.0, 0.935, clock);
    if (quality >= 0.5) {
        stars += computeStarLayer(dir.yzx, 210.0, 0.955, clock * 0.85) * 0.65;
    }
    stars *= (1.0 + galBand * 0.55);

    return milkyColor + stars;
}

// 线性 HDR 瑞利 / 米氏大气散射天空穹顶（主世界）
vec3 computeOverworldSky(vec3 dir, vec3 sun, vec3 horizonLinear, float dayFactor, float dusk, float rain, float thunder, float hdr) {
    // 地平线以下严格保持 horizonLinear，杜绝任何灰白断层
    if (dir.y <= 0.0) {
        return horizonLinear;
    }

    float up = clamp(dir.y, 0.0, 1.0);
    float rayleigh = pow(1.0 - up, 2.45);
    float horizonGlow = pow(1.0 - up, 6.0);

    // 白天（线性）：深邃蔚蓝天顶 -> 清澈中天 -> 统一地平线色
    vec3 dayZenith = vec3(0.045, 0.165, 0.560);
    vec3 dayMid = vec3(0.165, 0.385, 0.790);
    vec3 dayHorizon = vec3(0.46, 0.66, 0.96);
    vec3 daySky = mix(dayZenith, dayMid, smoothstep(0.0, 0.60, rayleigh));
    daySky = mix(daySky, dayHorizon, smoothstep(0.25, 1.0, rayleigh));

    // 晨昏（线性）：深靛蓝天顶 -> 玫瑰紫中天 -> 统一晨昏金橙地平线
    vec3 duskZenith = vec3(0.024, 0.044, 0.165);
    vec3 duskMid = vec3(0.240, 0.135, 0.275);
    vec3 duskHorizon = vec3(1.05, 0.42, 0.16);
    vec3 duskSky = mix(duskZenith, duskMid, smoothstep(0.0, 0.55, rayleigh));
    duskSky = mix(duskSky, duskHorizon, smoothstep(0.20, 1.0, rayleigh));

    // 夜晚（线性）：深邃星夜天顶 -> 统一夜雾地平线
    vec3 nightZenith = vec3(0.0025, 0.0045, 0.0145);
    vec3 nightHorizon = vec3(0.012, 0.020, 0.048);
    vec3 nightSky = mix(nightZenith, nightHorizon, rayleigh);

    vec3 sky = mix(nightSky, daySky, dayFactor);
    sky = mix(sky, duskSky, dusk * 0.80);

    // 雨天 / 雷暴平滑过渡（天顶压暗，地平线精确收敛到统一雨天地平线色）
    vec3 rainHorizon = vec3(0.24, 0.28, 0.34) * mix(0.15, 1.0, dayFactor);
    vec3 rainZenith = vec3(0.11, 0.14, 0.19) * mix(0.12, 1.0, dayFactor) * (1.0 - thunder * 0.36);
    vec3 rainSky = mix(rainZenith, rainHorizon, pow(1.0 - up, 2.0));
    sky = mix(sky, rainSky, rain * 0.72);

    // 地平线以上柔和叠加太阳米氏散射、晨昏暖霞与日月圆盘
    float aboveHorizon = smoothstep(0.0, 0.045, dir.y);
    vec3 sunHorizDir = normalize(vec3(sun.x, max(sun.y, 0.02), sun.z));
    float sunAlign = max(dot(dir, sun), 0.0);
    float sunHorizAlign = max(dot(dir, sunHorizDir), 0.0);

    float clearSky = 1.0 - rain * 0.82;
    float mieTight = pow(sunAlign, 12.0) * 0.32;
    float mieBroad = pow(sunAlign, 2.8) * 0.11;
    vec3 mieTint = mix(vec3(1.05, 0.90, 0.68), vec3(1.22, 0.46, 0.14), dusk);
    sky += mieTint * (mieTight + mieBroad) * dayFactor * clearSky * aboveHorizon;

    // 晨昏太阳侧低空暖霞
    float duskBand = horizonGlow * pow(sunHorizAlign, 2.4) * dusk * clearSky * aboveHorizon;
    sky += vec3(1.15, 0.40, 0.12) * duskBand * 0.42;

    // 太阳圆盘（中心线性亮度 ~1.8，触发后处理线性 HDR Bloom 自然光环）
    float sunVis = smoothstep(-0.08, 0.06, sun.y) * (1.0 - rain * 0.88) * aboveHorizon;
    if (sunVis > 0.001) {
        float sunCos = dot(dir, sun);
        float sunDisc = smoothstep(0.9985, 0.99945, sunCos);
        float sunCorona = pow(max(sunCos, 0.0), 150.0) * 0.52 + pow(max(sunCos, 0.0), 26.0) * 0.15;
        vec3 sunCoreCol = mix(vec3(1.80, 1.72, 1.48), vec3(1.88, 0.96, 0.38), dusk);
        float hdrBoost = mix(1.0, 1.06, hdr);
        sky += (sunCoreCol * (sunDisc * hdrBoost) + sunCoreCol * (sunCorona * 0.48)) * sunVis;
    }

    // 月亮与微弱月晕
    vec3 moon = -sun;
    float moonVis = smoothstep(-0.06, 0.10, moon.y) * (1.0 - rain * 0.85) * aboveHorizon;
    if (moonVis > 0.001) {
        float moonCos = dot(dir, moon);
        float moonDisc = smoothstep(0.9989, 0.9995, moonCos);
        float moonHalo = pow(max(moonCos, 0.0), 72.0) * 0.16 + pow(max(moonCos, 0.0), 16.0) * 0.04;
        float crater = 0.82 + 0.18 * valueNoise2D(dir.xz * 26.0 + dir.y * 19.0);
        vec3 moonCol = vec3(0.68, 0.78, 1.02);
        sky += moonCol * (moonDisc * 0.85 * crater + moonHalo) * moonVis;
    }

    // 靠近地平线平滑收敛至 horizonLinear
    sky = mix(horizonLinear, sky, smoothstep(0.0, 0.03, dir.y));
    return sky;
}

// 立体体积云密度采样
float sampleCloudDensity(vec2 p, int octaves, float rain, float thunder, float detailScale) {
    float base = fbm2D(p, octaves);
    float billow = fbm2D(p * 1.85 + vec2(base * 0.42, -base * 0.36), max(octaves - 1, 2));
    float shape = mix(base, billow, 0.36 * detailScale);

    float weatherCover = clamp(rain * 0.72 + thunder * 0.32, 0.0, 1.0);
    float lowEdge = mix(0.47, 0.25, weatherCover);
    float highEdge = mix(0.76, 0.62, weatherCover);
    float d = smoothstep(lowEdge, highEdge, shape);
    return pow(d, 0.88);
}

// 立体体积云渲染与沿太阳方向的自阴影光照（线性 HDR）
vec4 renderVolumetricClouds(vec3 dir, vec3 sun, float dayFactor, float dusk, float rain, float thunder, float quality, float clock) {
    float cloudHeight = 1.0;
    float projY = dir.y + 0.032 * pow(1.0 - clamp(dir.y, 0.0, 1.0), 2.0);
    float t = cloudHeight / max(projY, 0.02);

    vec2 worldDrift = CameraPos.xz * 0.0008 + vec2(clock * 0.004, clock * 0.0015);
    vec2 cloudUv = dir.xz * (t * 0.26) + worldDrift;

    float detailScale = smoothstep(0.015, 0.22, dir.y);
    int octaves = quality < 0.5 ? 3 : 5;

    float density = sampleCloudDensity(cloudUv, octaves, rain, thunder, detailScale);
    if (density < 0.002) return vec4(0.0);

    vec3 lightDir = sun.y > -0.05 ? sun : normalize(-sun + vec3(0.0, 0.25, 0.0));
    vec2 sunStep = normalize(lightDir.xz + vec2(0.0001, 0.0)) * 0.075;
    int shadowOct = max(octaves - 1, 2);

    float shadowAcc = sampleCloudDensity(cloudUv + sunStep, shadowOct, rain, thunder, detailScale);
    if (quality >= 0.5) {
        shadowAcc = shadowAcc * 0.65 + sampleCloudDensity(cloudUv + sunStep * 2.25, max(shadowOct - 1, 2), rain, thunder, detailScale) * 0.35;
    }

    float absorption = mix(1.45, 2.10, rain * 0.6 + thunder * 0.4);
    float transmittance = exp(-shadowAcc * absorption);
    float powder = 1.0 - exp(-density * 2.4);
    float sunDot = max(dot(dir, lightDir), 0.0);
    float silverLining = pow(sunDot, 7.0) * (1.0 - density * 0.55) * (1.0 - rain * 0.78) * 0.55;

    float litFactor = clamp(transmittance * mix(0.55, 1.0, powder) + silverLining, 0.0, 1.30);

    // 昼夜 / 晨昏 / 雨雷云层线性色调
    vec3 dayLit = vec3(0.96, 0.93, 0.88);
    vec3 dayShadow = vec3(0.22, 0.31, 0.48);

    vec3 duskLit = vec3(1.36, 0.54, 0.20);
    vec3 duskShadow = vec3(0.085, 0.062, 0.155);

    vec3 nightLit = vec3(0.032, 0.050, 0.105);
    vec3 nightShadow = vec3(0.006, 0.010, 0.024);

    vec3 cLit = mix(nightLit, dayLit, dayFactor);
    vec3 cShadow = mix(nightShadow, dayShadow, dayFactor);
    cLit = mix(cLit, duskLit, dusk * 0.85);
    cShadow = mix(cShadow, duskShadow, dusk * 0.78);

    float storm = clamp(rain * 0.72 + thunder * 0.38, 0.0, 1.0);
    vec3 stormLit = vec3(0.22, 0.25, 0.31) * mix(0.15, 1.0, dayFactor) * (1.0 - thunder * 0.32);
    vec3 stormShadow = vec3(0.07, 0.09, 0.13) * mix(0.15, 1.0, dayFactor) * (1.0 - thunder * 0.42);
    cLit = mix(cLit, stormLit, storm * 0.82);
    cShadow = mix(cShadow, stormShadow, storm * 0.85);

    vec3 cloudCol = mix(cShadow, cLit, clamp(litFactor, 0.0, 1.0));
    cloudCol += cLit * max(litFactor - 1.0, 0.0) * 0.65;

    // 晨昏太阳方向暖金云边
    cloudCol += vec3(1.15, 0.42, 0.12) * pow(sunDot, 4.0) * dusk * (1.0 - rain * 0.8) * (1.0 - density * 0.45) * 0.36;

    float cloudAlpha = clamp(density * mix(0.86, 0.96, storm), 0.0, 0.96);
    return vec4(cloudCol, cloudAlpha);
}

// 末地宇宙星云 + 繁星 + 柔和星环光带（线性 HDR）
vec3 renderEndSky(vec3 dir, float clock, float quality) {
    vec3 baseZenith = vec3(0.0035, 0.0014, 0.0095);
    vec3 baseMid = vec3(0.016, 0.005, 0.038);
    vec3 col = mix(baseMid, baseZenith, abs(dir.y));

    vec3 ringDir = normalize(vec3(
        dir.x * 0.86 + dir.y * 0.51,
        -dir.x * 0.51 + dir.y * 0.86,
        dir.z
    ));

    // 使用连续 3D 球面方向坐标替代 atan，360° 全向无缝
    vec2 nebUv = vec2(ringDir.x * 2.2 + ringDir.z * 1.4 + clock * 0.0025,
                      ringDir.z * 2.2 - ringDir.x * 1.4 + ringDir.y * 2.4 - clock * 0.0012);
    int oct = quality < 0.5 ? 3 : 5;

    float neb1 = fbm2D(nebUv * 1.7 + vec2(1.4, 2.9), oct);
    float neb2 = fbm2D(nebUv * 3.1 - vec2(neb1 * 0.8, clock * 0.003), max(oct - 1, 2));

    vec3 purpleNeb = vec3(0.095, 0.022, 0.210) * smoothstep(0.32, 0.82, neb1);
    vec3 magentaNeb = vec3(0.165, 0.026, 0.175) * smoothstep(0.44, 0.86, neb2) * 0.72;
    vec3 cyanAccent = vec3(0.024, 0.080, 0.185) * smoothstep(0.55, 0.90, neb1 * neb2 * 1.45) * 0.55;
    col += (purpleNeb + magentaNeb + cyanAccent) * (0.65 + 0.35 * (1.0 - abs(ringDir.y)));

    float ringBand = exp(-pow(ringDir.y * 11.5, 2.0));
    float ringStripes = 0.62 + 0.38 * sin(ringDir.y * 95.0 + neb1 * 6.0);
    float ringBreakup = smoothstep(0.24, 0.78, fbm2D(vec2(ringDir.x * 5.2 + ringDir.z * 3.1 + clock * 0.005, ringDir.y * 10.0), 3));
    vec3 ringColor = mix(vec3(0.18, 0.07, 0.42), vec3(0.55, 0.34, 0.88), ringStripes);
    col += ringColor * ringBand * ringBreakup * 0.48;

    vec3 stars = computeStarLayer(dir, 105.0, 0.925, clock);
    if (quality >= 0.5) {
        stars += computeStarLayer(dir.zxy, 195.0, 0.948, clock * 0.9) * 0.72;
    }
    stars *= vec3(0.92, 0.82, 1.16);
    col += stars;

    return col;
}

void main() {
    vec2 size = max(TargetSize, vec2(1.0));
    vec2 uv = gl_FragCoord.xy / size;
    vec4 scene = texture(SceneSampler, uv);
    float z = texture(DepthSampler, uv).r;

    // 非天空像素原样返回
    if (z < 0.9999) {
        fragColor = scene;
        return;
    }

    // 下界原样返回
    float dimType = Params.z;
    if (dimType > 0.5 && dimType < 1.5) {
        fragColor = scene;
        return;
    }

    // 屏幕 UV 重建世界空间视线方向
    vec4 view = InvProjMat * vec4(uv * 2.0 - 1.0, 1.0, 1.0);
    vec3 dir = normalize(mat3(InvViewMat) * (view.xyz / view.w));

    float quality = clamp(Params.y, 0.0, 2.0);

    // 末地宇宙天空（线性 HDR 编码输出）
    if (dimType > 1.5) {
        vec3 endSkyLinear = renderEndSky(dir, Time, quality);
        fragColor = encodeLinearHDR(endSkyLinear);
        return;
    }

    // 主世界天空（与 celestial_post.fsh 共享昼夜/晨昏曲线和地平线公式）
    vec3 sun = length(SunDir) > 0.0001 ? normalize(SunDir) : vec3(0.0, 1.0, 0.0);
    float rain = clamp(EnvironmentInfo.y, 0.0, 1.0);
    float thunder = clamp(EnvironmentInfo.z, 0.0, 1.0);
    float hdr = clamp(EnvironmentInfo.w, 0.0, 1.0);

    float dayFactor = smoothstep(-0.12, 0.25, sun.y);
    float nightFactor = 1.0 - smoothstep(-0.16, 0.08, sun.y);
    float dusk = exp(-pow((sun.y - 0.08) * 5.0, 2.0));
    vec3 horizonLinear = computeHorizonLinear(dayFactor, dusk, rain);

    vec3 skyLinear = computeOverworldSky(dir, sun, horizonLinear, dayFactor, dusk, rain, thunder, hdr);

    // 夜晚璀璨星空 + 淡银河带
    float starVis = nightFactor * (1.0 - rain * 0.92) * smoothstep(0.02, 0.18, dir.y);
    if (starVis > 0.002) {
        skyLinear += renderNightStars(dir, Time, quality) * starVis;
    }

    // 立体体积云（靠近地平线平滑融入 horizonLinear，杜绝硬切线）
    float cloudsStrength = clamp(Params.x, 0.0, 1.0);
    if (cloudsStrength > 0.01 && dir.y > 0.015) {
        float horizonFade = smoothstep(0.015, 0.15, dir.y);
        vec4 clouds = renderVolumetricClouds(dir, sun, dayFactor, dusk, rain, thunder, quality, Time);
        vec3 distCloud = mix(horizonLinear, clouds.rgb, mix(0.48, 1.0, smoothstep(0.015, 0.28, dir.y)));
        skyLinear = mix(skyLinear, distCloud, clouds.a * cloudsStrength * horizonFade);
    }

    fragColor = encodeLinearHDR(skyLinear);
}
