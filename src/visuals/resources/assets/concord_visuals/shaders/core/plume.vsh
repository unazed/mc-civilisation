#version 150

in vec3 Position;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

// The box's surface, relative to the camera (which sits at the origin).
out vec3 vPos;
// Where it lands on the screen (clip space), to find the scene's depth behind it.
out vec4 vClip;

void main() {
    vPos = Position;
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vClip = gl_Position;
}
