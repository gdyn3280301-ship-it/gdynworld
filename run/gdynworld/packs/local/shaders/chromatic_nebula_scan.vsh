#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec2 ScreenSize;
uniform float Time;
uniform vec4 Params;
flat out vec4 beamStart;
flat out vec4 beamEnd;
flat out vec4 scanStyle;
flat out vec4 cloudCenter;
flat out float beamPower;
flat out float impactPower;

vec3 unpackOffset(float value, float sampleScale) {
    int word = int(value);
    return (vec3(word & 255, (word >> 8) & 255, (word >> 16) & 255) - 128.0) / sampleScale;
}

vec4 projectPoint(vec4 clip, vec2 screen, float width) {
    vec3 ndc = clip.xyz / clip.w;
    return vec4((ndc.xy * 0.5 + 0.5) * screen, ndc.z * 0.5 + 0.5,
                clamp(width * abs(ProjMat[1][1]) * screen.y * 0.5 / clip.w, 1.2, width > 1.0 ? 155.0 : 64.0));
}

void main() {
    vec2 corner = UV0 * 2.0 - 1.0;
    vec3 base = Position - vec3(corner.x * 18.0, 0.02, corner.y * 18.0);
    float phase = clamp(Time * (20.0 / 3.0), 0.0, 1.0);
    bool mainRay = Color.a > 0.9;
    vec3 oldFrom = mainRay ? vec3(0.0) : unpackOffset(Params.x, 64.0);
    vec3 newFrom = mainRay ? vec3(0.0) : unpackOffset(Params.z, 64.0);
    vec3 oldRay = unpackOffset(Params.y, 7.0) - oldFrom;
    vec3 newRay = unpackOffset(Params.w, 7.0) - newFrom;
    float oldLength = length(oldRay);
    float newLength = length(newRay);
    beamPower = mix(smoothstep(0.2, 0.85, oldLength), smoothstep(0.2, 0.85, newLength), phase);
    vec3 direction = mix(oldRay / max(oldLength, 0.001), newRay / max(newLength, 0.001), phase);
    vec3 from = base + mix(oldFrom, newFrom, phase);
    vec3 to = from + direction / max(length(direction), 0.001) * mix(oldLength, newLength, phase);
    mat4 projection = ProjMat * ModelViewMat;
    vec4 a = projection * vec4(from, 1.0);
    vec4 b = projection * vec4(to, 1.0);
    vec2 screen = max(ScreenSize, vec2(1.0));
    float clipA = min(a.z + a.w, a.w - 0.05);
    float clipB = min(b.z + b.w, b.w - 0.05);
    cloudCenter = !mainRay && clipA > 0.0 ? projectPoint(a, screen, 1.95) : vec4(0.0);
    if (clipA <= 0.0 && clipB <= 0.0) {
        gl_Position = vec4(2.0, 2.0, 0.0, 1.0);
        return;
    }
    if (clipA < 0.0) a = mix(a, b, clipA / (clipA - clipB));
    if (clipB < 0.0) b = mix(b, a, clipB / (clipB - clipA));
    float width = mainRay ? 0.47 : 0.35;
    beamStart = projectPoint(a, screen, width);
    beamEnd = projectPoint(b, screen, width);
    int state = int(round(Color.b * 255.0));
    float age = round(Color.g * 255.0) + 256.0 * float(state & 3);
    impactPower = mix(float((state >> 2) & 1), float((state >> 3) & 1), phase);
    scanStyle = vec4(Color.r, age * 0.05 + Time, a.w, b.w);
    vec2 margin = vec2(max(beamStart.w, beamEnd.w * mix(1.0, 2.4, impactPower)));
    vec2 lo = min(beamStart.xy, beamEnd.xy) - margin;
    vec2 hi = max(beamStart.xy, beamEnd.xy) + margin;
    if (cloudCenter.w > 0.0) {
        lo = min(lo, cloudCenter.xy - cloudCenter.w);
        hi = max(hi, cloudCenter.xy + cloudCenter.w);
    }
    vec2 pixel = mix(clamp(lo, vec2(0.0), screen), clamp(hi, vec2(0.0), screen), UV0);
    gl_Position = vec4(pixel * 2.0 / screen - 1.0, 0.0, 1.0);
}
