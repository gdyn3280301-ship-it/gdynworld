#version 150
uniform sampler2D SceneSampler;
in float strength;
out vec4 fragColor;

void main() {
    fragColor=texelFetch(SceneSampler,ivec2(gl_FragCoord.xy),0);
    fragColor.a*=strength;
}
