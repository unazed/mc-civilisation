#version 150

// A quad over the whole screen, at the far end of the view: it only lands where nothing else was drawn.
in vec3 Position;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

// The way the eye looks through this corner, in the world's own directions.
out vec3 vDir;

void main() {
    vec4 v = inverse(ProjMat) * vec4(Position.xy, 1.0, 1.0);
    vDir = transpose(mat3(ModelViewMat)) * (v.xyz / v.w);
    gl_Position = vec4(Position.xy, 1.0, 1.0);
}
