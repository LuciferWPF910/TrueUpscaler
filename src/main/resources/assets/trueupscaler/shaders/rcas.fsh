#version 120
// Robust Contrast Adaptive Sharpening, from AMD FidelityFX Super Resolution 1 (FSR 1).
// Copyright (c) 2021 Advanced Micro Devices, Inc. All rights reserved. MIT licence, see LICENSE-FSR.txt.
// Rewritten for GLSL 1.20.

uniform sampler2D Source;
uniform vec2 SourceSize;
uniform float Strength;

vec3 pixel(vec2 off) {
    return texture2D(Source, (gl_FragCoord.xy + off) / SourceSize).rgb;
}

void main() {
    vec3 b = pixel(vec2( 0.0, -1.0));
    vec3 d = pixel(vec2(-1.0,  0.0));
    vec3 e = pixel(vec2( 0.0,  0.0));
    vec3 f = pixel(vec2( 1.0,  0.0));
    vec3 h = pixel(vec2( 0.0,  1.0));

    vec3 low = min(min(b, d), min(f, h));
    vec3 high = max(max(b, d), max(f, h));
    vec3 hitLow = min(low, e) / max(4.0 * high, vec3(1.0e-4));
    vec3 hitHigh = (1.0 - max(high, e)) / min(4.0 * low - 4.0, vec3(-1.0e-4));
    vec3 room = max(-hitLow, hitHigh);
    float lobe = clamp(max(room.r, max(room.g, room.b)), -0.1875, 0.0) * Strength;
    gl_FragColor = vec4((lobe * (b + d + f + h) + e) / (4.0 * lobe + 1.0), 1.0);
}
