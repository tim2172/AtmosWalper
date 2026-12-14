#version 300 es
precision mediump float;
in vec2 uv;
out vec4 outColor;
uniform sampler2D landscape;
void main() {
    outColor=texture(landscape,uv);
}
