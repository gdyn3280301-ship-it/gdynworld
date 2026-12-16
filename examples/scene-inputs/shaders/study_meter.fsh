#version 150
uniform sampler2D SceneSampler;
uniform sampler2D ExposureSampler;
uniform vec2 TargetSize;
in float strength;
out vec4 fragColor;

void main() {
    vec2 uv=gl_FragCoord.xy/TargetSize;
    fragColor=texture(SceneSampler,uv);
    if (uv.x<.35 || uv.x>.65 || uv.y<.92 || uv.y>.936) return;
    float exposure=texelFetch(ExposureSampler,ivec2(0),0).r;
    float progress=clamp((exposure-.72)/.83,0.0,1.0);
    vec3 color=mix(vec3(.05,.08,.12),mix(vec3(.23,.65,.98),vec3(1.0,.76,.36),progress),
                   step((uv.x-.35)/.3,progress));
    fragColor.rgb=mix(fragColor.rgb,color,strength);
}
