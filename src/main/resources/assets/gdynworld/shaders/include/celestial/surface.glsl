// 这个像素是什么东西的表面：位置、法线、受到的方块光和天光。
#ifndef CELESTIAL_SURFACE
#define CELESTIAL_SURFACE
#moj_import <gdynworld:celestial/common.glsl>
uniform sampler2D DepthSampler;
uniform sampler2D NormalSampler;
uniform sampler2D LightSampler;
uniform sampler2D ObjectSampler;
uniform sampler2D ObjectAlbedoSampler;
uniform mat4 InvProjMat;
uniform mat4 InvViewMat;

// 半分辨率的取样点落在四个像素中间，深度和法线会各取各的：挪到其中一个像素的正中
vec2 cel_texel(vec2 uv) {
    vec2 size = vec2(textureSize(DepthSampler, 0));
    return (floor(uv * size - 0.25) + 0.5) / size;
}

vec3 cel_position(vec2 uv, float depth) {
    vec4 v = InvProjMat * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return mat3(InvViewMat) * (v.xyz / v.w);
}

// w 是 0 就没认出来
vec4 cel_normal(vec2 uv, float dist, vec3 dir, out vec2 level) {
    if (textureLod(ObjectAlbedoSampler, uv, 0.0).a > 0.5) {
        vec4 o = textureLod(ObjectSampler, uv, 0.0);
        vec3 n = cel_unpack_normal(o.xy);
        level = o.zw;
        return vec4(dot(n, dir) > 0.0 ? -n : n, 1.0);
    }
    vec4 surface = textureLod(NormalSampler, uv, 0.0), info = textureLod(LightSampler, uv, 0.0);
    level = info.xy;
    return vec4(surface.xyz, info.a > 0.5 && abs(surface.w - dist) < 0.03 + dist * 0.012 ? 1.0 : 0.0);
}
#endif
