#version 150
uniform sampler2D SceneSampler;
uniform vec2 TargetSize;
in float strength;
out vec4 fragColor;

void main() {
    fragColor=texture(SceneSampler,gl_FragCoord.xy / TargetSize);
    fragColor.a*=strength;
}
