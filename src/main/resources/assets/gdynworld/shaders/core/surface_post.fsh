#version 150
#moj_import <gdynworld:effect_depth.glsl>
uniform sampler2D SceneSampler;
uniform int TapCount;
in float strength;
out vec4 fragColor;

uniform int SurfaceFlags;
#moj_import <gdynworld:surface_sun.glsl>
#moj_import <gdynworld:surface_contact.glsl>

void main() {
    ivec2 size=textureSize(DepthSampler,0);
    ivec2 pixel=ivec2(gl_FragCoord.xy);
    vec4 src=texelFetch(SceneSampler,pixel,0);
    fragColor=src;
    float z=sceneDepth();
    if(z>=1.0 || any(lessThan(pixel,ivec2(1))) || any(greaterThanEqual(pixel,size-1))) return;

    vec3 p=viewPosition(z);
    float fade=1.0-smoothstep(18.0,36.0,-p.z);
    if(fade<=0.0) return;
    vec3 dx=surfaceEdge(p,pixel,ivec2(1,0)), dy=surfaceEdge(p,pixel,ivec2(0,1));
    vec3 normal=cross(dx,dy);
    float n2=dot(normal,normal);
    if(n2<1e-20) return;
    normal*=inversesqrt(n2);

    if((SurfaceFlags & 4)!=0) fragColor.rgb*=shadeSun(p,normal);
    if((SurfaceFlags & 1)==0) return;
    fragColor.rgb*=contactShade(p,normal,pixel,size,z,fade,src.rgb);
}
