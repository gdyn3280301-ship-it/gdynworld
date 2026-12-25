#version 150
in vec4 seen;
uniform sampler2D scene;
uniform int live;
uniform float time;
uniform vec3 fog;
out vec4 result;
void main() {
    vec2 uv = seen.xy / seen.w * 0.5 + 0.5;
    if (live == 1) {
        result = vec4(texture(scene, uv).rgb, 1.0);
    } else if (live == 2) {
        // 层数用完、没排上名额：雾的颜色，像看不清的远处
        result = vec4(fog, 1.0);
    } else if (live == 3) {
        // 不看穿：慢慢流动的一层，底色跟着天色
        vec2 p = uv * 6.0;
        float w = sin(p.x + time * 0.6 + sin(p.y * 1.3 - time * 0.4) * 1.5) * 0.5 + 0.5;
        result = vec4(mix(fog * 0.45 + vec3(0.02, 0.03, 0.06), fog * 0.9 + vec3(0.06, 0.09, 0.14), w), 1.0);
    } else {
        // 还没连上：一层慢慢动的暗色
        float w = sin(uv.x * 9.0 + time * 0.7) * sin(uv.y * 7.0 - time * 0.5);
        result = vec4(mix(vec3(0.05, 0.07, 0.13), vec3(0.12, 0.16, 0.28), w * 0.5 + 0.5), 1.0);
    }
}
