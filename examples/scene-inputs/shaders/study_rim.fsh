#version 150
#moj_import "scene_surface.glsl"
uniform sampler2D SceneSampler;
uniform sampler2D OpaqueDepth;
uniform vec4 Params;
in float strength;
out vec4 fragColor;

void main() {
    ivec2 p=scenePixel();
    vec4 scene=texelFetch(SceneSampler,p,0);
    float z=sceneZ(p);
    float terrain=texelFetch(OpaqueDepth,p,0).r;
    fragColor=scene;
    if (z>=1.0 || z>=terrain-0.00000012) return;
    vec3 pos=sceneRelative(p,z);
    vec3 n=sceneNormal(p,pos);
    float rim=1.0-clamp(abs(dot(n,normalize(-pos))),0.0,1.0);
    float edge=0.0;
    ivec2 dir=ivec2(1,0);
    for (int i=0;i<4;i++) {
        float neighbor=sceneZ(p+dir);
        edge=max(edge,step(terrain-0.00000012,neighbor));
        dir=ivec2(-dir.y,dir.x);
    }
    float tint=max(edge,rim*rim*.65) * (1.0-smoothstep(16.0,40.0,length(pos)));
    vec3 ink=mix(vec3(.12,.56,.96),vec3(.55,1.0,.84),n.y*.5+.5);
    fragColor.rgb=mix(scene.rgb,ink,strength*Params.x*tint);
}
