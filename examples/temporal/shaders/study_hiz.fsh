#version 150
uniform sampler2D SceneSampler;
uniform sampler2D RangeDepth;
uniform mat4 InvProjMat;
in float strength;
out vec4 fragColor;

float distanceAt(float z) {
    vec4 p=InvProjMat*vec4(0.0,0.0,z*2.0-1.0,1.0);
    return abs(p.z)/max(abs(p.w),1e-6);
}

void main() {
    ivec2 pixel=ivec2(gl_FragCoord.xy);
    vec4 scene=texelFetch(SceneSampler,pixel,0);
    vec2 range=texelFetch(RangeDepth,pixel/32,0).rg;
    float front=distanceAt(range.x);
    float span=max(0.0,distanceAt(range.y)-front);
    vec3 c=mix(vec3(.06,.42,.59),vec3(.99,.5,.1),smoothstep(.05,1.0,span/max(front,.1)));
    fragColor=vec4(mix(scene.rgb,c,range.x<1.0 ? .5*strength : 0.0),scene.a);
}
