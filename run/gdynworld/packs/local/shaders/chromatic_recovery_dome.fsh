#version 150

flat in vec3 base;
noperspective in vec3 rayNear;
noperspective in vec3 rayMid;
in vec4 vertexColor;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D SceneSampler;
uniform vec2 ScreenSize;
uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    float fade = smoothstep(0.0, 0.28, Time) * (1.0 - smoothstep(0.85, 1.0, Progress));
    if (fade <= 0.0) discard;
    vec3 origin = rayNear - base;
    vec3 dir = normalize(rayMid - rayNear);
    float radius = Params.x * mix(0.55, 1.0, smoothstep(0.0, 0.31, Time));
    float b = dot(origin, dir);
    float discriminant = b * b - (dot(origin, origin) - radius * radius);
    if (discriminant < 0.0) discard;
    float root = sqrt(discriminant);
    float front = -b - root;
    float back = -b + root;
    float t = front >= 0.0 && origin.y + front * dir.y >= 0.0 ? front : back;
    vec3 point = origin + dir * t;
    if (t < 0.0 || point.y < 0.0) discard;

    vec3 n = point / radius;
    float rim = pow(1.0 - clamp(abs(dot(n, dir)), 0.0, 1.0), 2.45);
    vec3 source = normalize(vec3(0.43 * sin(Time * 0.82), 1.0, 0.43 * cos(Time * 0.82)));
    float arc = acos(clamp(dot(n, source), -1.0, 1.0));
    float primary = cos(arc * 20.0 - Time * 7.6);
    float small = cos(n.x * 23.0 - n.z * 18.0 + n.y * 13.0 - Time * 5.1);
    float ripples = pow(0.5 + 0.5 * primary, 4.0);
    float lace = pow(0.5 + 0.5 * small, 7.0);
    float foot = 1.0 - smoothstep(0.02, 0.11, n.y);
    vec3 cool = vec3(0.68, 0.90, 1.0);
    vec3 warm = vec3(0.94, 0.77, 0.99);
    vec3 tint = mix(cool, warm, 0.5 + 0.5 * sin(arc * 2.7 - Time * 1.7));
    tint = mix(tint, vec3(0.98, 1.0, 0.99), ripples * 0.60 + rim * 0.28);

    vec2 size = max(ScreenSize, vec2(1.0));
    vec2 screen = gl_FragCoord.xy / size;
    vec2 normal = (mat3(ModelViewMat) * n).xy;
    vec2 warp = normal * (primary * 12.0 + small * 4.0) * fade * clamp(size.y / 720.0, 0.68, 1.75) / size;
    vec3 background = texture(SceneSampler, clamp(screen + warp, 0.001, 0.999)).rgb;
    vec3 color = mix(background, tint, clamp(0.31 + 0.56 * rim + 0.26 * ripples, 0.0, 1.0));
    float alpha = fade * clamp(0.16 + 0.38 * rim + 0.31 * ripples + 0.10 * lace + 0.22 * foot, 0.0, 0.89);
    vec4 clip = ProjMat * ModelViewMat * vec4(base + point, 1.0);
    if (clip.w <= 0.0) discard;
    gl_FragDepth = clamp(0.5 * (clip.z / clip.w + 1.0), 0.0, 1.0);
    fragColor = vec4(color, alpha) * vertexColor;
}
