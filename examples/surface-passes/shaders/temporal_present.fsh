#version 150
uniform sampler2D Resolved;
in float strength;
out vec4 fragColor;

void main() {
    fragColor=texelFetch(Resolved,ivec2(gl_FragCoord.xy),0);
    fragColor.a*=strength;
}
