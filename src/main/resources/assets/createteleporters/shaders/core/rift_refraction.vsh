#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
out vec2 displacement;
out float weight;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    displacement = clamp(UV0, vec2(-30.0), vec2(30.0));
    weight = Color.a;
}
