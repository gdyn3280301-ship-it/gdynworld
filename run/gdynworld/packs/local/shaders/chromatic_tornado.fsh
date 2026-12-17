#version 150

flat in vec3 base;
flat in vec2 spine[9];
in vec4 vertexColor;
noperspective in vec3 rayNear;
noperspective in vec3 rayMid;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D SceneSampler;
uniform vec2 ScreenSize;
uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

// 三组流纹共享一张圆台侧面。转速的单位是每秒圈数。
const vec3 SPEEDS = vec3(0.32, 0.62, 0.98);
const vec3 TURNS = vec3(2.12, 2.55, 2.94);
const vec3 BAND_COUNTS = vec3(4.0, 5.0, 3.0);
const vec3 BAND_WIDTHS = vec3(1.0, 1.90, 0.64);
const float NO_HIT = 1.0e8;
const float BEND_PADDING = 1.80;

float radiusAt(float height) {
    return Params.x * mix(Params.z, 1.0, height);
}

vec2 boundSides(vec3 start, vec3 dir) {
    float r = radiusAt(start.y / Params.y) + BEND_PADDING;
    float dr = Params.x * (1.0 - Params.z) * dir.y / Params.y;
    float a = dot(dir.xz, dir.xz) - dr * dr;
    float b = dot(start.xz, dir.xz) - r * dr;
    float c = dot(start.xz, start.xz) - r * r;
    if (abs(a) < 0.00001) {
        return abs(b) < 0.00001 ? vec2(-1.0) : vec2(-c / (2.0 * b), -1.0);
    }
    float discriminant = b * b - a * c;
    if (discriminant < 0.0) return vec2(-1.0);
    float root = sqrt(discriminant);
    float one = (-b - root) / a;
    float two = (-b + root) / a;
    return vec2(min(one, two), abs(one - two) > 0.001 ? max(one, two) : -1.0);
}

bool onSide(vec3 start, vec3 dir, float t, float tailY, float headY) {
    float y = start.y + dir.y * t;
    return t >= 0.0 && y >= tailY && y <= headY;
}

vec2 boundSpan(vec3 start, vec3 dir, float tailY, float headY) {
    vec2 sides = boundSides(start, dir);
    vec2 span = vec2(NO_HIT, -1.0);
    if (onSide(start, dir, sides.x, tailY, headY)) span = vec2(sides.x);
    if (onSide(start, dir, sides.y, tailY, headY)) span = vec2(min(span.x, sides.y), max(span.y, sides.y));
    if (abs(dir.y) > 0.00001) {
        for (int i = 0; i < 2; ++i) {
            float y = i == 0 ? tailY : headY;
            float t = (y - start.y) / dir.y;
            vec2 offset = start.xz + dir.xz * t;
            float r = radiusAt(y / Params.y) + BEND_PADDING;
            if (t >= 0.0 && dot(offset, offset) < r * r) {
                span = vec2(min(span.x, t), max(span.y, t));
            }
        }
    }
    float r = radiusAt(start.y / Params.y) + BEND_PADDING;
    if (start.y >= tailY && start.y <= headY && dot(start.xz, start.xz) < r * r) span.x = 0.0;
    return span;
}

vec2 centerAt(float h) {
    float index = clamp(h, 0.0, 1.0) * 8.0;
    int lower = int(min(index, 7.0));
    return mix(spine[lower], spine[lower + 1], index - float(lower));
}

float sideDistance(vec3 point) {
    float h = point.y / Params.y;
    vec2 offset = point.xz - centerAt(h);
    float radius = radiusAt(h);
    return dot(offset, offset) - radius * radius;
}

// 在粗包围范围内找弯曲侧面的交点，只有穿过侧面时才细分。
vec4 bentSpan(vec3 start, vec3 dir, vec2 bounds) {
    vec2 volume = vec2(NO_HIT, -1.0);
    vec2 sides = vec2(-1.0);
    float previous = bounds.x;
    bool wasInside = sideDistance(start + dir * previous) <= 0.0;
    if (wasInside) volume.x = previous;

    for (int i = 1; i <= 24; ++i) {
        float current = mix(bounds.x, bounds.y, float(i) / 24.0);
        bool inside = sideDistance(start + dir * current) <= 0.0;
        if (inside != wasInside) {
            float low = previous;
            float high = current;
            for (int j = 0; j < 5; ++j) {
                float middle = 0.5 * (low + high);
                if ((sideDistance(start + dir * middle) <= 0.0) == wasInside) low = middle;
                else high = middle;
            }
            float hit = 0.5 * (low + high);
            if (sides.x < 0.0) sides.x = hit;
            else sides.y = hit;
            if (inside) volume.x = min(volume.x, hit);
            else volume.y = hit;
        }
        previous = current;
        wasInside = inside;
    }
    if (wasInside) volume.y = bounds.y;
    return vec4(volume, sides);
}

vec4 windRefraction(vec3 start, vec3 dir, vec2 span, float fade) {
    vec3 middle = start + dir * mix(span.x, span.y, 0.46);
    float h = middle.y / Params.y;
    vec2 radial = (middle.xz - centerAt(h)) / radiusAt(h);
    float angle = atan(radial.y, radial.x + 0.0001);
    float strength = smoothstep(0.04, 0.70, (span.y - span.x) / Params.x) * fade;
    float wind = 0.64 + 0.36 * sin(angle * 3.0 - h * 29.0 + Time * 10.0);
    vec2 tangent = vec2(-radial.y, radial.x);
    vec3 viewTangent = mat3(ModelViewMat) * vec3(tangent.x, 0.0, tangent.y);
    vec2 wake = vec2(sin(angle * 2.0 + h * 26.0 - Time * 9.0),
            cos(angle * 3.0 - h * 23.0 + Time * 8.0));
    vec2 size = max(ScreenSize, vec2(1.0));
    vec2 screen = gl_FragCoord.xy / size;
    float pixelScale = clamp(size.y / 720.0, 0.65, 2.0);
    vec2 warp = (viewTangent.xy * (29.0 + 35.0 * wind) + wake * (8.0 + 9.0 * wind))
            * strength * pixelScale / size;
    // 通道的偏移量稍有差别，地形的硬边会像透过高速转动的透明气流那样弯曲。
    vec3 scene;
    scene.r = texture(SceneSampler, clamp(screen + warp * 1.075, 0.001, 0.999)).r;
    scene.g = texture(SceneSampler, clamp(screen + warp, 0.001, 0.999)).g;
    scene.b = texture(SceneSampler, clamp(screen + warp * 0.925, 0.001, 0.999)).b;
    float alpha = strength * 0.80;
    return vec4(scene * alpha, alpha);
}

vec4 strandAt(vec3 point, int layer, float head, float tail, float fade, bool rear) {
    float h = point.y / Params.y;
    vec2 radial = point.xz - centerAt(h);
    float turn = atan(radial.y, radial.x) * 0.15915494;
    float speed = SPEEDS[layer] * mix(1.12, 0.88, h);
    float count = BAND_COUNTS[layer];
    float phase = (turn - h * TURNS[layer] + Time * speed + float(layer) * 0.19) * count;
    float strand = floor(phase + 0.5);
    float dist = phase - strand;
    float tip = min(h - tail, head - h);
    float taper = 0.08 + 0.92 * smoothstep(0.0, 0.09, tip);
    float width = taper * BAND_WIDTHS[layer];
    float wave = 0.5 + 0.5 * cos(h * 38.0 - Time * (9.0 + 7.0 * speed) + strand * 6.2831853 / count);
    float body = 1.0 - smoothstep(0.046 * width, 0.148 * width, abs(dist));
    float core = exp(-pow(abs(dist) / max(0.036 * width, 0.001), 2.0));
    float halo = exp(-pow(abs(dist) / max(0.23 * width, 0.001), 2.0));

    // 亮丝随各自的风带走，偶尔分开，随后并回带边。
    float filamentOffset = (0.117 + 0.052 * wave) * width;
    float filament = 1.0 - smoothstep(0.009 * width, 0.030 * width, abs(dist + filamentOffset));
    float sparks = pow(max(0.0, cos(h * 73.0 - Time * 16.0 + strand * 6.2831853 / count)), 10.0);
    float mist = 0.018 + 0.045 * wave;
    float opacity = (0.70 - float(layer) * 0.12) * (rear ? 0.69 : 1.0);
    float alpha = clamp(mist + body * 0.68 + halo * 0.22 + filament * (0.21 + sparks * 0.26) + core * 0.18, 0.0, 1.0)
            * opacity * fade * smoothstep(0.0, 0.026, tip);
    vec3 tint = layer == 0 ? vec3(0.48, 0.74, 1.0) : layer == 1 ? vec3(0.74, 0.54, 0.98) : vec3(0.50, 0.94, 0.86);
    vec3 white = vec3(0.97, 0.99, 1.0);
    vec3 color = mix(tint, white, clamp(0.11 + core * (0.19 + 0.32 * wave) + sparks * filament * 0.32, 0.0, 1.0));
    return vec4(color * alpha, alpha);
}

vec4 surfaceAt(vec3 point, float head, float tail, float fade, bool rear) {
    vec4 slow = strandAt(point, 0, head, tail, fade, rear);
    vec4 middle = strandAt(point, 1, head, tail, fade, rear);
    vec4 fast = strandAt(point, 2, head, tail, fade, rear);
    vec4 combined = slow + (1.0 - slow.a) * middle;
    return combined + (1.0 - combined.a) * fast;
}

void main() {
    vec3 start = rayNear - base;
    vec3 dir = normalize(rayMid - rayNear);
    float head = smoothstep(0.0, 0.45, Time);
    float tail = smoothstep(0.76, 1.0, Progress);
    float fade = 1.0 - smoothstep(0.88, 1.0, Progress);
    if (head <= tail || fade <= 0.0) discard;
    float tailY = tail * Params.y;
    float headY = head * Params.y;
    vec2 bounds = boundSpan(start, dir, tailY, headY);
    if (bounds.x >= bounds.y) discard;
    vec4 hits = bentSpan(start, dir, bounds);
    vec2 span = hits.xy;
    vec2 outer = hits.zw;
    if (span.x >= span.y) discard;

    vec4 front = outer.x >= 0.0
            ? surfaceAt(start + dir * outer.x, head, tail, fade, false) : vec4(0.0);
    vec4 back = outer.y >= 0.0
            ? surfaceAt(start + dir * outer.y, head, tail, fade, true) : vec4(0.0);
    vec4 combined = front + (1.0 - front.a) * back;
    if (combined.a < 0.98) {
        combined += (1.0 - combined.a) * windRefraction(start, dir, span, fade);
    }
    if (combined.a < 0.018) discard;

    vec3 depthPoint = base + start + dir * span.x;
    vec4 clip = ProjMat * ModelViewMat * vec4(depthPoint, 1.0);
    if (clip.w <= 0.0) discard;
    gl_FragDepth = clamp(0.5 * (clip.z / clip.w + 1.0), 0.0, 1.0);
    fragColor = vec4(combined.rgb / combined.a, combined.a) * vertexColor;
}
