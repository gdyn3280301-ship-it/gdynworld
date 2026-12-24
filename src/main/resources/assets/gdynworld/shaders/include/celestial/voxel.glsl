// 镜头周围的方块格子（CelVoxel 颜色和挡光，CelVoxelLight 方块光和天光），在里面打光线。
#ifndef CELESTIAL_VOXEL
#define CELESTIAL_VOXEL
#moj_import <gdynworld:celestial/sky.glsl>
#moj_import <gdynworld:celestial/shadow.glsl>
uniform sampler3D CelVoxel;
uniform sampler3D CelVoxelLight;
uniform samplerBuffer LightBuffer;
uniform int LightCount;
uniform vec3 CameraLocal;
uniform vec3 VoxelMin;      // 有数据的范围，相对镜头
uniform vec3 VoxelMax;

struct Ray { bool hit; vec3 normal; float t; vec4 cell; vec2 level; };

// 从 o（相对镜头）往 d 走最多 far 格。leaf 是 0～1 的随机数，树叶按它漏光
Ray cel_march(vec3 o, vec3 d, float far, int steps, float leaf) {
    Ray r = Ray(false, vec3(0.0), far, vec4(0.0), vec2(0.0));
    d = mix(d, vec3(1e-5), lessThan(abs(d), vec3(1e-5)));
    vec3 inv = 1.0 / abs(d), way = sign(d), out_ = max((VoxelMin - o) / d, (VoxelMax - o) / d);
    far = min(far, min(out_.x, min(out_.y, out_.z)) - 0.01);
    vec3 p = o + CameraLocal, cell = floor(p), side = (way * (cell - p) + way * 0.5 + 0.5) * inv, mask;
    ivec3 c = ivec3(cell), go = ivec3(way), was = c;
    for (int i = 0; i < steps; i++) {
        mask = step(side.xyz, side.yzx) * step(side.xyz, side.zxy);
        float t = dot(side, mask) / max(dot(mask, vec3(1.0)), 1.0);
        if (t > far) break;
        side += mask * inv;
        was = c;
        c += ivec3(mask) * go;
        vec4 v = texelFetch(CelVoxel, c & 127, 0);
        if (v.a > 0.05 && floor(v.a * 255.0 / 16.0) > leaf * 14.9) {
            r.hit = true;
            r.normal = -way * mask / max(dot(mask, vec3(1.0)), 1.0);
            r.t = t;
            r.cell = v;
            break;
        }
    }
    r.level = texelFetch(CelVoxelLight, (r.hit ? was : c) & 127, 0).xy;
    if (!r.hit) r.t = far;
    return r;
}

float cel_sun_at(vec3 rel, vec3 n, float sky) {
    if (sky < 0.02 && SkyInfo.w < 1.5) return 0.0;
    float guess = smoothstep(0.80, 0.98, sky);
    if (CascadeSize.w < 0.5 || Cascade1Info.x < 0.5) return guess;
    vec4 clip = Cascade1Matrix * vec4(rel + n * 0.25, 1.0);
    vec3 p = clip.xyz / clip.w;
    if (any(greaterThan(abs(p), vec3(0.98)))) return guess;
    return step(p.z * 0.5 + 0.5, textureLod(Cascade0Depth, mix(Cascade1Region.xy, Cascade1Region.zw, p.xy * 0.5 + 0.5), 0.0).r);
}

// 光线那头看见的亮度：打到方块是它反出来的光，没打到是天空
vec3 cel_seen(Ray r, vec3 o, vec3 d) {
    float open = r.level.y * r.level.y * (0.25 + 0.75 * r.level.y);
    if (!r.hit) {
        vec3 sky = SkyInfo.w > 0.5 ? vec3(0.0) : d.y > 0.0 ? mix(cel_sky_base(d), cel_ambient(SunWay.y), 0.5) : cel_ambient(SunWay.y) * 0.25;
        return sky * open + cel_block(r.level.x) * 0.35;
    }
    vec3 at = o + d * r.t, albedo = cel_albedo(r.cell.rgb);
    vec3 lit = cel_ambient(SunWay.y) * open * (0.55 + 0.35 * r.normal.y) + cel_block(r.level.x) * 0.65;
    float ndl = dot(r.normal, LightDir.xyz);
    if (LightDir.w > 0.0 && ndl > 0.0) lit += cel_direct(SunWay.y) * ndl * cel_sun_at(at, r.normal, r.level.y);
    return albedo * lit;
}

float cel_reach(float d2, float range) {
    float k = d2 / (range * range);
    k = max(1.0 - k * k, 0.0);
    return k * k * 2.0 / (1.0 + 0.28 * d2);
}
#endif
