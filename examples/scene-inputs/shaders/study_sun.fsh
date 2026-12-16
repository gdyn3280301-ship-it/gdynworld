#version 150
#moj_import "scene_surface.glsl"
uniform sampler2D SceneSampler;
uniform sampler2D ShadowMap;
uniform vec4 Params;
uniform mat4 ShadowMatrix;
uniform vec3 ShadowDirection;
uniform vec4 EnvironmentInfo;
in float strength;
out vec4 fragColor;

void main() {
    ivec2 p=scenePixel();
    fragColor=texelFetch(SceneSampler,p,0);
    float z=sceneZ(p);
    if (z>=1.0) return;
    vec3 pos=sceneRelative(p,z);
    if (dot(pos,pos)>529.0) return;
    vec3 normal=sceneNormal(p,pos);
    vec3 q=(ShadowMatrix*vec4(pos+normal*.04,1.0)).xyz*.5+.5;
    if (any(lessThan(q,vec3(.002))) || any(greaterThan(q,vec3(.998)))) return;
    vec2 dx=1.0/vec2(textureSize(ShadowMap,0));
    float sun=0.0;
    for (int i=0;i<4;i++) {
        vec2 offset=vec2(i&1,i>>1)-.5;
        sun+=step(q.z-.0006,textureLod(ShadowMap,q.xy+offset*dx,0.0).r)*.25;
    }
    float light=sun*max(dot(ShadowDirection,normal),0.0)*(1.0-EnvironmentInfo.y);
    float fade=1.0-smoothstep(16.0,23.0,length(pos));
    fragColor.rgb+=strength*Params.x*fade*light*mix(vec3(.48,.24,.07),vec3(.13,.26,.66),Params.y);
}
