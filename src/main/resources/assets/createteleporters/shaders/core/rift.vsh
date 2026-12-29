#version 150
#moj_import <fog.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;
out float distanceToEye;
out vec4 vertexColor;
out vec4 coordinates;
flat out int galaxy;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    distanceToEye = fog_distance(Position, FogShape);
    coordinates = vec4(UV0, vec2(UV2) / 16384.0);
    galaxy = UV2.x == -32768 ? 0 : 1;
    vertexColor = Color;
}
