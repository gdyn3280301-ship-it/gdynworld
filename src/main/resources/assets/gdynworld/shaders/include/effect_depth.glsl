uniform sampler2D DepthSampler;
uniform mat4 InvProjMat;
uniform float Progress;

vec3 viewPosition(vec2 pixel,float depth) {
    vec2 ndc = pixel / vec2(textureSize(DepthSampler,0))*2.0-1.0;
    vec4 p = InvProjMat*vec4(ndc,depth*2.0-1.0,1.0);
    return p.xyz/p.w;
}

vec3 viewPosition(float depth) {
    return viewPosition(gl_FragCoord.xy,depth);
}

float sceneDepth() {
    return texelFetch(DepthSampler,ivec2(gl_FragCoord.xy),0).r;
}

float lifetime() {
    return 1.0-smoothstep(0.8,1.0,Progress);
}

// Prefer the side with a smaller depth discontinuity at object silhouettes.
vec3 surfaceEdge(vec3 p,ivec2 pixel,ivec2 stepDir) {
    ivec2 a=pixel+stepDir, b=pixel-stepDir;
    vec3 forward=viewPosition(vec2(a)+0.5,texelFetch(DepthSampler,a,0).r)-p;
    vec3 backward=p-viewPosition(vec2(b)+0.5,texelFetch(DepthSampler,b,0).r);
    return abs(forward.z)<abs(backward.z)?forward:backward;
}
