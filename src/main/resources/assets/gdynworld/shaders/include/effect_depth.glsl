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
