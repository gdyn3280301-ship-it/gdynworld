#version 150
uniform sampler2D DepthSampler;
uniform vec2 TargetSize;
in float strength;
out vec4 fragColor;

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    float z = texelFetch(DepthSampler,ivec2(uv*vec2(textureSize(DepthSampler,0))),0).r;
    fragColor = vec4(z,0.0,0.0,strength);
}
