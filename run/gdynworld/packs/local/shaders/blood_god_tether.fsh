#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
out vec4 fragColor;

void main() {
    float wave = sin(uv.x * 17.0 - Time * 6.0);
    float fringe = (uv.y * 2.0 - 1.0) - wave * 0.15;
    float core = exp(-fringe * fringe * 37.0);
    float halo = exp(-fringe * fringe * 6.8) * (1.0 - smoothstep(0.68, 1.0, abs(fringe)));
    float flow = pow(0.5 + 0.5 * cos(uv.x * 19.0 - Time * 12.0), 5.0);
    float ends = 0.57 + 0.43 * smoothstep(0.0, 0.08, uv.x) * (1.0 - smoothstep(0.92, 1.0, uv.x));
    vec3 color = mix(vec3(0.41, 0.013, 0.063), vec3(0.97, 0.18, 0.27), core * (0.37 + flow * 0.59));
    float alpha = ends * min(0.92, core * 0.66 + halo * 0.40);
    if (alpha < 0.012) discard;
    fragColor = vec4(color, alpha) * vertexColor;
}
