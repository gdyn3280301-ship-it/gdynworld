#version 150

flat in vec4 beamStart;
flat in vec4 beamEnd;
flat in vec4 scanStyle;
flat in vec4 cloudCenter;
flat in float beamPower;
flat in float impactPower;
out vec4 fragColor;

float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }

float mist(vec2 p) {
    vec2 cell = floor(p);
    vec2 local = fract(p);
    local = local * local * (3.0 - 2.0 * local);
    return mix(mix(hash(cell), hash(cell + vec2(1, 0)), local.x),
            mix(hash(cell + vec2(0, 1)), hash(cell + vec2(1)), local.x), local.y);
}

vec4 cloud(vec2 point, float hue, float time) {
    float r = length(point);
    if (r > 0.99) return vec4(0.0);
    float phase = hue * 10.44;
    float a = phase + time * 0.51;
    float b = phase - time * 0.83;
    mat2 rotateA = mat2(cos(a), sin(a), -sin(a), cos(a));
    mat2 rotateB = mat2(cos(b), sin(b), -sin(b), cos(b));
    vec2 broad = rotateA * point + vec2(0.10 * cos(time * 1.22 + phase), 0.13);
    vec2 wisps = rotateB * point + vec2(0.18, 0.14 * sin(time * 1.47 + phase));
    vec2 q = broad * 4.8 + vec2(time * 0.17, -time * 0.24);
    vec2 v = wisps * 6.2 + vec2(-time * 0.37, time * 0.16);
    float bank = 0.68 * mist(q + mist(q * 0.62)) + 0.32 * mist(q * 2.02);
    float streaks = smoothstep(0.29, 0.8, 0.67 * mist(v) + 0.33 * mist(v * 1.68 + 3.1));
    float baseBody = 1.0 - smoothstep(0.20, 0.93, length(broad * vec2(1.06, 0.89)) + (0.50 - bank) * 0.32);
    float outerBody = (1.0 - smoothstep(0.29, 0.94, length(wisps * vec2(0.92, 1.15)))) * streaks;
    float haze = exp(-r * r * 4.1) * (1.0 - smoothstep(0.61, 0.98, r));
    vec3 rainbow = 0.66 + 0.34 * cos(6.2831853 * (hue + bank * 0.21 + streaks * 0.15 - time * 0.09
            + vec3(0.0, 0.666667, 0.333333)));
    float fade = smoothstep(0.05, 0.32, time) * (1.0 - smoothstep(34.25, 35.60, time));
    float outerFade = 1.0 - smoothstep(0.77, 0.99, r);
    return vec4(mix(vec3(0.89, 0.94, 1.0), rainbow, 0.38 + 0.30 * outerBody),
                fade * outerFade * min(0.91, baseBody * (0.41 + 0.35 * bank) + outerBody * 0.38 + haze * 0.24));
}

void main() {
    vec2 segment = beamEnd.xy - beamStart.xy;
    vec2 offset = gl_FragCoord.xy - beamStart.xy;
    float along = clamp(dot(offset, segment) / max(dot(segment, segment), 0.001), 0.0, 1.0);
    float width = mix(beamStart.w, beamEnd.w, along);
    float side = length(offset - segment * along) / width;
    float axial = along * scanStyle.z / mix(scanStyle.w, scanStyle.z, along);
    float core = exp(-side * side * 21.0);
    float halo = exp(-side * side * 3.8) * (1.0 - smoothstep(0.69, 1.0, side));
    float hue = scanStyle.x + axial * 0.56 - scanStyle.y * 0.34;
    vec3 rainbow = 0.63 + 0.37 * cos(6.2831853 * (hue + vec3(0.0, 0.666667, 0.333333)));
    vec3 color = mix(rainbow, vec3(0.85, 0.90, 1.0), 0.41 + 0.31 * core);
    float shimmer = 0.94 + 0.06 * cos(axial * 24.0 - scanStyle.y * 14.0);
    float rayAlpha = beamPower * (core * 0.48 + halo * shimmer * 0.27);
    vec4 fog = vec4(0.0);
    if (cloudCenter.w > 0.0) fog = cloud((gl_FragCoord.xy - cloudCenter.xy) / cloudCenter.w, scanStyle.x, scanStyle.y);
    float endRadius = length(gl_FragCoord.xy - beamEnd.xy) / beamEnd.w;
    float ring = exp(-pow((endRadius - (0.72 + 0.17 * sin(scanStyle.y * 21.0))) * 4.5, 2.0));
    float bloom = exp(-endRadius * endRadius * 1.45) * 0.54 + ring * 0.22;
    float flare = beamPower * impactPower * bloom * (1.0 - smoothstep(1.7, 2.4, endRadius));
    vec3 contactColor = mix(vec3(0.95, 0.97, 1.0), color, 0.45);
    float beamAlpha = flare + rayAlpha * (1.0 - flare);
    float alpha = fog.a + beamAlpha * (1.0 - fog.a);
    if (alpha < 0.009) discard;
    float beamDepth = mix(beamStart.z, beamEnd.z, along);
    gl_FragDepth = fog.a > 0.025 ? cloudCenter.z : flare > 0.02 ? max(0.0, beamEnd.z - 0.00004) : beamDepth;
    vec3 laser = contactColor * flare + color * rayAlpha * (1.0 - flare);
    fragColor = vec4((fog.rgb * fog.a + laser * (1.0 - fog.a)) / alpha, alpha);
}
