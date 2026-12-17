#version 120
// Edge Adaptive Spatial Upsampling, from AMD FidelityFX Super Resolution 1 (FSR 1).
// Copyright (c) 2021 Advanced Micro Devices, Inc. All rights reserved. MIT licence, see LICENSE-FSR.txt.
// Rewritten for GLSL 1.20: plain texture reads in place of gathers, exact maths in place of the bit tricks.

uniform sampler2D Source;
uniform vec2 SourceSize;
uniform vec2 TargetSize;

vec3 pixel(vec2 p) {
    return texture2D(Source, (p + 0.5) / SourceSize).rgb;
}

float luma(vec3 c) {
    return c.b * 0.5 + (c.r * 0.5 + c.g);
}

// Edge direction and length around one of the four nearest pixels:
//     a
//   b c d
//     e
void edge(inout vec2 dir, inout float len, float w, float a, float b, float c, float d, float e) {
    float spanX = max(abs(d - c), abs(c - b));
    float dirX = d - b;
    float lenX = clamp(abs(dirX) / max(spanX, 1.0e-5), 0.0, 1.0);
    float spanY = max(abs(e - c), abs(c - a));
    float dirY = e - a;
    float lenY = clamp(abs(dirY) / max(spanY, 1.0e-5), 0.0, 1.0);
    dir += vec2(dirX, dirY) * w;
    len += (lenX * lenX + lenY * lenY) * w;
}

void tap(inout vec3 sum, inout float weight, vec2 off, vec2 dir, vec2 len, float lobe, float clip, vec3 c) {
    vec2 v = vec2(off.x * dir.x + off.y * dir.y, off.y * dir.x - off.x * dir.y) * len;
    float d2 = min(dot(v, v), clip);
    float wB = 0.4 * d2 - 1.0;
    float wA = lobe * d2 - 1.0;
    wB *= wB;
    wA *= wA;
    wB = 1.5625 * wB - 0.5625;
    float w = wB * wA;
    sum += c * w;
    weight += w;
}

void main() {
    vec2 pos = gl_FragCoord.xy * SourceSize / TargetSize - 0.5;
    vec2 base = floor(pos);
    vec2 f = pos - base;

    //     b c
    //   e f g h
    //   i j k l
    //     n o
    vec3 cb = pixel(base + vec2( 0.0, -1.0));
    vec3 cc = pixel(base + vec2( 1.0, -1.0));
    vec3 ce = pixel(base + vec2(-1.0,  0.0));
    vec3 cf = pixel(base);
    vec3 cg = pixel(base + vec2( 1.0,  0.0));
    vec3 ch = pixel(base + vec2( 2.0,  0.0));
    vec3 ci = pixel(base + vec2(-1.0,  1.0));
    vec3 cj = pixel(base + vec2( 0.0,  1.0));
    vec3 ck = pixel(base + vec2( 1.0,  1.0));
    vec3 cl = pixel(base + vec2( 2.0,  1.0));
    vec3 cn = pixel(base + vec2( 0.0,  2.0));
    vec3 co = pixel(base + vec2( 1.0,  2.0));

    float lb = luma(cb), lc = luma(cc), le = luma(ce), lf = luma(cf), lg = luma(cg), lh = luma(ch);
    float li = luma(ci), lj = luma(cj), lk = luma(ck), ll = luma(cl), ln = luma(cn), lo = luma(co);

    vec2 dir = vec2(0.0);
    float len = 0.0;
    edge(dir, len, (1.0 - f.x) * (1.0 - f.y), lb, le, lf, lg, lj);
    edge(dir, len, f.x * (1.0 - f.y),         lc, lf, lg, lh, lk);
    edge(dir, len, (1.0 - f.x) * f.y,         lf, li, lj, lk, ln);
    edge(dir, len, f.x * f.y,                 lg, lj, lk, ll, lo);

    float d2 = dot(dir, dir);
    dir = d2 < 1.0 / 32768.0 ? vec2(1.0, 0.0) : dir * inversesqrt(d2);
    len *= 0.5;
    len *= len;
    float stretch = 1.0 / max(abs(dir.x), abs(dir.y));
    vec2 len2 = vec2(1.0 + (stretch - 1.0) * len, 1.0 - 0.5 * len);
    float lobe = 0.5 - 0.29 * len;
    float clip = 1.0 / lobe;

    vec3 sum = vec3(0.0);
    float weight = 0.0;
    tap(sum, weight, vec2( 0.0, -1.0) - f, dir, len2, lobe, clip, cb);
    tap(sum, weight, vec2( 1.0, -1.0) - f, dir, len2, lobe, clip, cc);
    tap(sum, weight, vec2(-1.0,  1.0) - f, dir, len2, lobe, clip, ci);
    tap(sum, weight, vec2( 0.0,  1.0) - f, dir, len2, lobe, clip, cj);
    tap(sum, weight, vec2( 0.0,  0.0) - f, dir, len2, lobe, clip, cf);
    tap(sum, weight, vec2(-1.0,  0.0) - f, dir, len2, lobe, clip, ce);
    tap(sum, weight, vec2( 1.0,  1.0) - f, dir, len2, lobe, clip, ck);
    tap(sum, weight, vec2( 2.0,  1.0) - f, dir, len2, lobe, clip, cl);
    tap(sum, weight, vec2( 2.0,  0.0) - f, dir, len2, lobe, clip, ch);
    tap(sum, weight, vec2( 1.0,  0.0) - f, dir, len2, lobe, clip, cg);
    tap(sum, weight, vec2( 1.0,  2.0) - f, dir, len2, lobe, clip, co);
    tap(sum, weight, vec2( 0.0,  2.0) - f, dir, len2, lobe, clip, cn);

    vec3 low = min(min(cf, cg), min(cj, ck));
    vec3 high = max(max(cf, cg), max(cj, ck));
    gl_FragColor = vec4(clamp(sum / weight, low, high), 1.0);
}
