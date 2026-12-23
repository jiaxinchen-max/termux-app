#version 450
layout(push_constant) uniform Constants { vec4 color; } pc;
layout(set=0, binding=0) uniform Multiplier { vec4 value; } multiplier;
layout(location=0) out vec4 resultColor;
void main() { resultColor = pc.color * multiplier.value; }
