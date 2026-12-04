#version 150

// The plumes, drawn small, stretched back over the scene (premultiplied alpha).
uniform sampler2D PlumeSampler;

in vec2 uv;
out vec4 fragColor;

void main() {
    fragColor = texture(PlumeSampler, uv);
}
