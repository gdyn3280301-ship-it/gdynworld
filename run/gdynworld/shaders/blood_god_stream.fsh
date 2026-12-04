#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Progress;
uniform float Time;
uniform vec4 Params;
out vec4 fragColor;

void main() {
    vec2 point = uv * 2.0 - 1.0;
    float life = clamp(Progress, 0.0, 1.0);
    vec3 color;
    float alpha;
    if (Params.z > 0.5) {
        // 弹幕撞击后，球壳向外推开，由红转淡。
        float radius = length(point);
        float front = mix(0.12, 0.88, 1.0 - (1.0 - life) * (1.0 - life));
        float ring = exp(-pow(abs(radius - front) * 10.0, 2.0));
        float fill = (1.0 - smoothstep(0.0, max(0.04, front), radius)) * (1.0 - life);
        color = mix(vec3(0.76, 0.027, 0.11), vec3(1.0, 0.65, 0.69), life * 0.8 + fill * 0.2);
        alpha = (ring * 0.66 + fill * 0.55) * (1.0 - smoothstep(0.34, 1.0, life));
    } else {
        // 圆形截面和球面法线决定高光，屏幕上的横纵尺寸使用相同的世界半径。
        point.x = (uv.x - (1.0 - life)) / max(0.0005, Params.x);
        float radiusSquared = dot(point, point);
        float core = 1.0 - smoothstep(0.42, 0.49, radiusSquared);
        vec3 normal = normalize(vec3(point / 0.70, sqrt(max(0.001, 1.0 - radiusSquared / 0.49))));
        float light = max(0.0, dot(normal, normalize(vec3(-0.5, 0.52, 0.70))));
        float ripple = 0.5 + 0.5 * sin(19.0 * point.x + 8.0 * normal.z + Time * 13.0 + Params.y * 6.2831853);
        vec3 crimson = mix(vec3(0.30, 0.008, 0.042), vec3(0.91, 0.067, 0.18), 0.65 * light + 0.13 * ripple);
        vec3 sphere = mix(crimson, vec3(1.0, 0.73, 0.75), pow(light, 13.0) * 0.77);
        float halo = exp(-radiusSquared * 2.75) * (1.0 - smoothstep(0.79, 1.0, abs(point.y)));
        float back = clamp(point.x / mix(4.2, 6.7, Params.w), 0.0, 1.0);
        float tail = smoothstep(0.0, 0.16, back) * (1.0 - smoothstep(0.24, 1.0, back))
                * exp(-point.y * point.y * mix(8.0, 27.0, back));
        color = mix(vec3(0.72, 0.022, 0.12), sphere, core);
        alpha = min(1.0, core * 0.98 + halo * 0.34 + tail * 0.48)
                * smoothstep(0.0, 0.045, life) * (1.0 - smoothstep(0.91, 1.0, life));
    }
    if (alpha < 0.012) discard;
    fragColor = vec4(color, alpha) * vertexColor;
}
