#version 330
uniform sampler2D SceneSampler;
uniform vec2 TargetSize;
uniform vec4 CameraMedium;
out vec4 fragColor;

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec4 scene = texture(SceneSampler, uv);
    if (CameraMedium.x < 0.5) {   // 不在流体里：原样
        fragColor = scene;
        return;
    }
    vec3 tint = CameraMedium.x < 1.5 ? vec3(0.35, 0.65, 0.9) : CameraMedium.x < 2.5 ? vec3(1.0, 0.45, 0.1) : vec3(0.9, 0.95, 1.0);
    float edge = smoothstep(0.35, 0.95, length(uv - 0.5) * 1.4);
    fragColor = vec4(mix(scene.rgb, scene.rgb * tint, 0.35 + 0.4 * edge), scene.a);
}
