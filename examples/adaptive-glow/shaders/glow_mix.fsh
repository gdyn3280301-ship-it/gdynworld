#version 150
uniform sampler2D SceneSampler;
uniform sampler2D Halo;
uniform vec2 TargetSize;
uniform vec4 Params;
in float strength;
out vec4 fragColor;

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec4 c = texture(SceneSampler,uv);
    vec3 glow = texture(Halo,uv).rgb;
    fragColor = vec4(c.rgb + glow * (Params.x * strength),c.a);
}
