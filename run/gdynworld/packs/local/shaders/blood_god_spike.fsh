#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Progress;
uniform float Time;
uniform vec4 Params;
out vec4 fragColor;

void main() {
    float age = Progress * 59.0;
    float growth = clamp((age - Params.x) / 6.0, 0.0, 1.0);
    float height = 1.0 - (1.0 - growth) * (1.0 - growth);
    if (height <= 0.0 || uv.x > height) discard;

    float y = uv.x / height;
    float x = uv.y * 2.0 - 1.0;
    float width = 1.0 - 0.88 * y;
    float edge = abs(x) / width;
    float core = 1.0 - smoothstep(0.91, 1.0, edge);
    float glow = (1.0 - smoothstep(0.75, 1.24, edge)) * (1.0 - smoothstep(0.83, 1.0, abs(x)));
    float leftFacet = smoothstep(-0.06, 0.15, x / width);
    float striation = pow(0.5 + 0.5 * cos(y * 30.0 + x * 12.0 - Time * 4.0 + Params.y * 5.0), 7.0);
    float ridge = exp(-pow(abs(x / width - 0.06) * 9.0, 2.0));
    float flare = exp(-pow((1.0 - y) * 5.0, 2.0));
    vec3 red = mix(vec3(0.26, 0.006, 0.036), vec3(0.90, 0.056, 0.14), leftFacet * 0.55 + striation * 0.24);
    red = mix(red, vec3(1.0, 0.52, 0.57), ridge * 0.39 + flare * 0.21);
    red *= 0.78 + 0.22 * smoothstep(0.0, 0.14, y);
    float alpha = min(1.0, core * 0.97 + glow * 0.32) * (1.0 - smoothstep(53.0, 59.0, age));
    if (alpha < 0.012) discard;
    fragColor = vec4(red, alpha) * vertexColor;
}
