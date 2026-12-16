#version 330
#moj_import <fog.glsl>
#moj_import <gdynworld:terrain_atlas.glsl>

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform sampler2D AtlasRects;
uniform usampler2D AtlasMaterial;
uniform sampler2D NormalAtlas;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in vec3 normal;
in vec2 light;
in vec3 viewPos;
flat in uint material;

layout(location = 0) out vec4 fragColor;
layout(location = 1) out vec4 normalOut;
layout(location = 2) out uint materialOut;
layout(location = 3) out vec4 lightOut;
layout(location = 4) out vec4 localOut;

void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    if (color.a < 0.1) discard;
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
    vec3 n = terrain_tbn(viewPos, normal, texCoord0) * terrain_labpbr_normal(texture(NormalAtlas, texCoord0));
    normalOut = vec4(normalize(n) * 0.5 + 0.5, 1.0);
    vec2 local = terrain_local_uv(terrain_sprite_rect(AtlasRects, texCoord0), texCoord0);
    ivec2 grid = textureSize(AtlasMaterial, 0);
    uint sprite = texelFetch(AtlasMaterial, ivec2(clamp(texCoord0 * vec2(grid), vec2(0.0), vec2(grid) - 1.0)), 0).r;
    localOut = vec4(local, sprite > 0u ? 1.0 : 0.0, 1.0);
    materialOut = material;
    lightOut = vec4(light, 0.0, 1.0);
}
