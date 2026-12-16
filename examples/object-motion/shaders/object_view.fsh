#version 330
uniform sampler2D SceneSampler;
uniform sampler2D VelocitySampler;
uniform usampler2D ObjectSampler;
uniform vec2 TargetSize;
uniform float Mode;
out vec4 fragColor;

vec3 hue(uint n) {   // 每个编号一种颜色
    float h = fract(float(n) * 0.618034);
    return clamp(abs(fract(h + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
}

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec4 scene = texture(SceneSampler, uv);
    ivec2 texel = ivec2(gl_FragCoord.xy);
    uvec4 obj = texelFetch(ObjectSampler, texel, 0);
    if (obj.x == 0u) {   // 没有记录的对象：画面压暗，便于看出哪些被记录了
        fragColor = vec4(scene.rgb * 0.45, scene.a);
        return;
    }
    vec3 color;
    if (Mode < 0.5) {
        vec4 v = texelFetch(VelocitySampler, texel, 0);
        // 无效（新出现、瞬移、换模型）画洋红；有效的按方向着色、长度决定亮度（约 8 像素饱和）
        color = v.z < 0.5 ? vec3(1.0, 0.0, 1.0)
              : vec3(0.5 + 0.5 * clamp(v.xy / 8.0, -1.0, 1.0), clamp(length(v.xy) / 8.0, 0.0, 1.0));
    } else if (Mode < 1.5) {
        color = hue(obj.x);
    } else if (Mode < 2.5) {
        color = obj.y == 0u ? vec3(0.3) : hue(obj.y + 17u);
    } else {
        color = hue(obj.z + 5u);
    }
    fragColor = vec4(mix(scene.rgb, color, 0.7), scene.a);
}
