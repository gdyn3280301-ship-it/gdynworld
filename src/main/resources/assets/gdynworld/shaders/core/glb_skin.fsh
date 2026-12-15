#version 150
#moj_import <fog.glsl>

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler3;
uniform sampler2D Sampler4;
uniform sampler2D Sampler5;
uniform vec4 Surface; // metallic, roughness, normal scale, occlusion strength
uniform int HasMetalMap;
uniform int ModelPass;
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

#moj_import <gdynworld:model_light.glsl>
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

vec4 shade(vec3 color) {
    vec2 mr = Surface.xy;
    if (HasMetalMap!=0) mr *= texture(Sampler3,uv).bg;
    float rough = max(0.12,mr.y);
    float ao = 1.0;
    if (Surface.w>0.0) ao = mix(1.0,texture(Sampler5,uv).r,Surface.w);
    vec3 n = unitOr(normal,vec3(0,1,0));
    if (Surface.z!=0.0) n = mappedNormal(n);
    vec3 v = unitOr(-pos,n);
    if (dot(n,v)<0.0) n = -n;
    if(ModelPass==2) return packSurface(n,mr,color);
    vec3 albedo = pow(max(color,vec3(0)),vec3(2.2));
    vec3 f0 = mix(vec3(0.04),albedo,mr.x);
    vec3 diffuse = albedo*(1.0-mr.x);
    vec3 direct = directLight(n,v,Light0_Direction,diffuse,f0,rough)
                + directLight(n,v,Light1_Direction,diffuse,f0,rough);
    float sky = smoothstep(-0.2-rough,0.2+rough,reflect(-v,n).y);
    vec3 env = mix(vec3(0.18,0.15,0.13),vec3(0.68,0.8,1.0),sky);
    vec3 indirect = 0.24*diffuse + env*f0*(1.0-0.55*rough);
    return vec4(pow(ao*indirect+0.65*direct,vec3(1.0/2.2))*lightmap,1.0);
}

void main() {
    vec4 surface = texture(Sampler0,uv) * BaseColor;
    if (ModelPass==1) {
        if (surface.a<0.1) discard;
        vec3 glow = texture(Sampler1,uv).rgb * Emission.rgb * Emission.a * ColorModulator.rgb;
        fragColor = linear_fog(vec4(glow,1.0),distanceToCamera,FogStart,FogEnd,vec4(0,0,0,1));
        return;
    }
    vec4 lit = Surface.x<0.0 ? vec4(surface.rgb*illumination,1) : shade(surface.rgb);
    if (surface.a < 0.1) discard;
    if(ModelPass==2) { fragColor=lit; return; }
    surface.rgb = lit.rgb;
    if (Emission.a > 0.0) surface.rgb += texture(Sampler1,uv).rgb * Emission.rgb;
    fragColor = linear_fog(surface * ColorModulator, distanceToCamera, FogStart, FogEnd, FogColor);
}
