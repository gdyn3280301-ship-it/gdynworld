#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 Params;
uniform float Time;

flat out vec3 base;
flat out vec2 spine[9];
out vec4 vertexColor;
noperspective out vec3 rayNear;
noperspective out vec3 rayMid;

vec2 bendAt(float h) {
    float amplitude = h * (0.65 + 0.85 * h) + 0.44 * sin(3.14159265 * h);
    float angle = Time * 2.8 - h * 4.4;
    float ripple = h * 9.0 + Time * 1.7;
    return amplitude * vec2(sin(angle), cos(angle)) + 0.24 * h * vec2(sin(ripple), cos(ripple));
}

void main() {
    // 地面四边形只用来提供世界坐标和驱动一次绘制。实际像素由射线命中圆台决定。
    vec2 corner = UV0 * 2.0 - 1.0;
    base = Position - vec3(corner.x * Params.w, Params.y * 0.5 + 0.02, corner.y * Params.w);
    for (int i = 0; i < 9; ++i) {
        spine[i] = bendAt(float(i) / 8.0);
    }
    vertexColor = Color;
    mat4 viewProjection = ProjMat * ModelViewMat;
    vec2 low = vec2(1.0);
    vec2 high = vec2(-1.0);
    int inFront = 0;
    float extent = Params.x + 1.86;
    for (int i = 0; i < 8; ++i) {
        vec3 bound = vec3((i & 1) == 0 ? -extent : extent,
                (i & 2) == 0 ? 0.0 : Params.y,
                (i & 4) == 0 ? -extent : extent);
        vec4 clip = viewProjection * vec4(base + bound, 1.0);
        if (clip.w > 0.05) {
            vec2 ndc = clip.xy / clip.w;
            low = min(low, ndc);
            high = max(high, ndc);
            ++inFront;
        }
    }
    if (inFront == 0) {
        gl_Position = vec4(2.0, 2.0, 0.0, 1.0);
        rayNear = vec3(0.0);
        rayMid = vec3(0.0);
        return;
    }
    if (inFront < 8) {
        low = vec2(-1.0);
        high = vec2(1.0);
    }
    vec2 ndc = mix(max(low - 0.005, -1.0), min(high + 0.005, 1.0), vec2(UV0.x, 1.0 - UV0.y));
    gl_Position = vec4(ndc, 0.0, 1.0);

    mat4 inverseProjection = inverse(viewProjection);
    vec4 nearPoint = inverseProjection * vec4(ndc, -1.0, 1.0);
    vec4 midPoint = inverseProjection * vec4(ndc, 0.0, 1.0);
    rayNear = nearPoint.xyz / nearPoint.w;
    rayMid = midPoint.xyz / midPoint.w;
}
