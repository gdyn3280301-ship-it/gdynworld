#version 150
#moj_import <fog.glsl>

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler3;
uniform sampler2D Sampler4;
uniform sampler2D Sampler5;
uniform vec4 Surface; // metallic, roughness, normal scale, occlusion strength
uniform int HasMetalMap;
uniform int BloomPass;
uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;
uniform vec4 BaseColor;
uniform vec4 Emission;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in float distanceToCamera;
in vec2 uv;
in vec3 illumination;
in vec3 pos;
in vec3 normal;
in vec3 lightmap;
out vec4 fragColor;

vec3 unitOr(vec3 v, vec3 fallback) {
    float q = dot(v,v);
    return q > 1e-16 ? v * inversesqrt(q) : fallback;
}

// Recover the tangent frame after skinning. Preserve mirrored UV islands.
vec3 mappedNormal(vec3 n) {
    vec3 dx = dFdx(pos), dy = dFdy(pos);
    vec2 u = dFdx(uv), v = dFdy(uv);
    float det = u.x*v.y - u.y*v.x;
    vec3 map = texture(Sampler4,uv).xyz * 2.0 - 1.0;
    if (abs(det) < 1e-12) return n;
    vec3 t = (dx*v.y - dy*u.y)*sign(det);
    vec3 b = (dy*u.x - dx*v.x)*sign(det);
    t = unitOr(t - n*dot(t,n),vec3(0));
    if (dot(t,t)<0.5) return n;
    vec3 axis = cross(n,t);
    b = axis*sign(dot(axis,b));
    return unitOr((t*map.x+b*map.y)*Surface.z+n*map.z,n);
}

vec3 directLight(vec3 n, vec3 v, vec3 dir, vec3 diffuse, vec3 f0, float rough) {
    vec3 l = unitOr(dir,vec3(0));
    float nl = max(dot(n,l),0.0);
    float nv = max(dot(n,v),0.001);
    vec3 h = unitOr(v+l,n);
    float nh = max(dot(n,h),0.0);
    float a2 = rough*rough*rough*rough;
    float d = nh*nh*(a2-1.0)+1.0;
    float ggx = a2 / max(d*d,1e-8);
    float k = (rough+1.0)*(rough+1.0)/8.0;
    float vis = 0.25 / (mix(nv,1.0,k)*mix(nl,1.0,k));
    vec3 f = mix(f0,vec3(1),pow(clamp(1.0-dot(h,v),0.0,1.0),5.0));
    return nl*((1.0-f)*diffuse + f*ggx*vis);
}

vec3 shade(vec3 color) {
    vec2 mr = Surface.xy;
    if (HasMetalMap!=0) mr *= texture(Sampler3,uv).bg;
    float rough = max(0.12,mr.y);
    float ao = 1.0;
    if (Surface.w>0.0) ao = mix(1.0,texture(Sampler5,uv).r,Surface.w);
    vec3 n = unitOr(normal,vec3(0,1,0));
    if (Surface.z!=0.0) n = mappedNormal(n);
    vec3 v = unitOr(-pos,n);
    if (dot(n,v)<0.0) n = -n;
    vec3 albedo = pow(max(color,vec3(0)),vec3(2.2));
    vec3 f0 = mix(vec3(0.04),albedo,mr.x);
    vec3 diffuse = albedo*(1.0-mr.x);
    vec3 direct = directLight(n,v,Light0_Direction,diffuse,f0,rough)
                + directLight(n,v,Light1_Direction,diffuse,f0,rough);
    float sky = smoothstep(-0.2-rough,0.2+rough,reflect(-v,n).y);
    vec3 env = mix(vec3(0.18,0.15,0.13),vec3(0.68,0.8,1.0),sky);
    vec3 indirect = 0.24*diffuse + env*f0*(1.0-0.55*rough);
    return pow(ao*indirect+0.65*direct,vec3(1.0/2.2))*lightmap;
}

void main() {
    vec4 surface = texture(Sampler0,uv) * BaseColor;
    if (BloomPass!=0) {
        if (surface.a<0.1) discard;
        vec3 glow = texture(Sampler1,uv).rgb * Emission.rgb * Emission.a * ColorModulator.rgb;
        fragColor = linear_fog(vec4(glow,1.0),distanceToCamera,FogStart,FogEnd,vec4(0,0,0,1));
        return;
    }
    vec3 lit = Surface.x<0.0 ? surface.rgb*illumination : shade(surface.rgb);
    if (surface.a < 0.1) discard;
    surface.rgb = lit;
    if (Emission.a > 0.0) surface.rgb += texture(Sampler1,uv).rgb * Emission.rgb;
    fragColor = linear_fog(surface * ColorModulator, distanceToCamera, FogStart, FogEnd, FogColor);
}
