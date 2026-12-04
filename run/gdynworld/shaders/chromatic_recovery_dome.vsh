#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 Params;

flat out vec3 base;
noperspective out vec3 rayNear;
noperspective out vec3 rayMid;
out vec4 vertexColor;

void main() {
    float radius = Params.x;
    vec2 corner = UV0 * 2.0 - 1.0;
    base = Position - vec3(corner.x * Params.w, radius * 0.5 + 0.02, corner.y * Params.w);
    vertexColor = Color;
    mat4 viewProjection = ProjMat * ModelViewMat;
    vec2 lo = vec2(1.0);
    vec2 hi = vec2(-1.0);
    int visibleCorners = 0;
    for (int i = 0; i < 8; ++i) {
        vec3 bound = vec3((i & 1) == 0 ? -radius : radius,
                (i & 2) == 0 ? 0.0 : radius,
                (i & 4) == 0 ? -radius : radius);
        vec4 clip = viewProjection * vec4(base + bound, 1.0);
        if (clip.w > 0.05) {
            vec2 screen = clip.xy / clip.w;
            lo = min(lo, screen);
            hi = max(hi, screen);
            ++visibleCorners;
        }
    }
    if (visibleCorners == 0) {
        gl_Position = vec4(2.0, 2.0, 0.0, 1.0);
        rayNear = vec3(0.0);
        rayMid = vec3(0.0);
        return;
    }
    if (visibleCorners < 8) {
        lo = vec2(-1.0);
        hi = vec2(1.0);
    }
    vec2 ndc = mix(max(lo - 0.005, -1.0), min(hi + 0.005, 1.0), vec2(UV0.x, 1.0 - UV0.y));
    gl_Position = vec4(ndc, 0.0, 1.0);
    mat4 inverseProjection = inverse(viewProjection);
    vec4 nearPlane = inverseProjection * vec4(ndc, -1.0, 1.0);
    vec4 midPlane = inverseProjection * vec4(ndc, 0.0, 1.0);
    rayNear = nearPlane.xyz / nearPlane.w;
    rayMid = midPlane.xyz / midPlane.w;
}
