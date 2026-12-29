#version 150
#moj_import <fog.glsl>

uniform sampler2D Sampler0;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
in float distanceToEye;
in vec4 vertexColor;
in vec4 coordinates;
flat in int galaxy;
out vec4 fragColor;

void main() {
    vec3 color = vertexColor.rgb;
    if (galaxy != 0) {
        // Each layer occupies a vertical strip of rift.png. Mirror within each
        // strip so parallax never pulls in the neighboring strip or white swatch.
        vec2 u = 0.014 + 0.88 * abs(fract(coordinates.xz * 0.5 + 0.5) - 0.5);
        vec3 stars = texture(Sampler0, vec2(u.x, coordinates.y)).rgb;
        vec4 mist = texture(Sampler0, vec2(0.5 + u.y, coordinates.w));
        vec3 field = mix(stars, mist.rgb, mist.a);
        if (vertexColor.a < 0.99) {
            vec3 dye = mix(vec3(0.16, 0.12, 0.25), color, 0.87);
            color = dye * field.b * 1.45 + vec3(smoothstep(0.52, 1.0, stars.b));
        } else {
            color = field + vec3(0.35 * smoothstep(0.52, 1.0, stars.b));
        }
    }
    fragColor = linear_fog(vec4(color, vertexColor.a), distanceToEye, FogStart, FogEnd, FogColor);
}
