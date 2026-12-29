#version 150
uniform sampler2D Sampler0;
in vec2 displacement;
in float weight;
out vec4 fragColor;

void main() {
    vec2 pixel = 1.0 / vec2(textureSize(Sampler0, 0));
    float pressure = smoothstep(0.0, 1.0, weight);
    vec2 shift = displacement * pressure;
    // The outer edge is undisturbed. The inner edge splits light like fractured glass.
    vec3 warm = texture(Sampler0, (gl_FragCoord.xy + shift * 1.06) * pixel).rgb;
    vec3 cool = texture(Sampler0, (gl_FragCoord.xy + shift * 0.94) * pixel).rgb;
    fragColor = vec4(warm.r, 0.5 * (warm.g + cool.g), cool.b, pressure);
}
