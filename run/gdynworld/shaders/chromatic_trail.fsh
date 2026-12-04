#version 150

in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;

out vec4 fragColor;

void main() {
    // 跟随端是 x=0，固定的起飞点是 x=1，尾巴从远端收回。
    float x = uv.x;
    float y = uv.y * 2.0 - 1.0;
    float fade = 1.0 - smoothstep(0.70, 1.0, Progress);
    float extent = mix(1.0, 0.025, smoothstep(0.34, 1.0, Progress));
    if (x >= extent) discard;
    float along = x / extent;
    float tip = 1.0 - smoothstep(0.64, 1.0, along);
    float envelope = tip * smoothstep(0.0, 0.065, along);
    float twist = sin(x * 15.0 - Time * 12.0) * 0.20 * sin(x * 3.14159);
    float width = mix(0.77, 0.025, along) * mix(0.27, 1.0, fade);
    float across = (y - twist) / width;
    float edge = 1.0 - smoothstep(0.42, 1.0, abs(across));
    float core = 1.0 - smoothstep(0.02, 0.18, abs(across));
    float phase = across * 0.40 + x * 0.73 - Time * 0.79;
    vec3 rainbow = 0.58 + 0.42 * cos(6.28318 * (phase + vec3(0.0, 0.66, 0.33)));
    vec3 color = mix(rainbow, vec3(0.96, 1.0, 1.0), core * 0.68);
    fragColor = vec4(color, edge * envelope * fade) * vertexColor;
}
