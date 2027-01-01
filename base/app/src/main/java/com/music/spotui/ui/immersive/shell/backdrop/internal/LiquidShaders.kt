/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell.backdrop.internal

import org.intellij.lang.annotations.Language

/*
 * Spotless's Liquid Glass material, as two shaders that share it: a single rounded surface, and up
 * to three of them flowing into one while the dock parts.
 *
 * The page arrives already blurred and saturated. The shader bends it at the curved edge, splits the
 * colours a little where it bends, magnifies the middle, keeps bright pages under the words' limit by
 * scaling their light down (never by washing them with grey), and lights the glass from [light].
 */

@Language("AGSL")
private const val LIQUID_MATERIAL = """
uniform float2 offset;
uniform float bezel;       // width of the curved edge, layer px
uniform float bend;        // how far the very edge reaches inwards, layer px
uniform float dispersion;  // share of the bend by which red and blue part
layout(color) uniform half4 bodyTint;  // the theme's ground colour; alpha is its veil
uniform float4 tone;       // light palette flag, luma limit, lift, unused
uniform float3 light;      // towards the light on screen (y down), strength
uniform float3 touch;      // finger in surface px, press 0..1

const float3 LUMA = float3(0.2126, 0.7152, 0.0722);

// The page's light held on the readable side of the limit, with its hue and its detail kept.
// No words sit in the curved edge, so there [open] lets the page's colour through bright.
float3 readable(float3 rgb, float open) {
    float pale = tone.x;
    float3 c = pale > 0.5 ? float3(1.0) - rgb : rgb;
    float limit = pale > 0.5 ? 1.0 - tone.y : tone.y;
    limit += (1.0 - limit) * 0.3 * open;
    // A breath of light so the glass still shows over a flat black (or white) page.
    c = c + (float3(1.0) - c) * tone.z;
    float l = dot(c, LUMA);
    float knee = limit * 0.55;
    if (l > knee) {
        float room = max(limit - knee, 0.001);
        float held = knee + room * (1.0 - exp(-(l - knee) / room));
        c *= held / l;
        // Yellows darkened hard turn olive: take a little of their colour with their light.
        c = mix(c, float3(held), (1.0 - held / l) * 0.22);
    }
    return pale > 0.5 ? float3(1.0) - c : c;
}

// [n] points out of the glass, [inside] is the distance in from the edge, [at] is the surface px.
float3 liquid(half4 under, float2 n, float inside, float2 at, float2 halfSize) {
    float3 rgb = clamp(float3(under.rgb) / max(float(under.a), 0.001), 0.0, 1.0);
    rgb = mix(float3(bodyTint.rgb), rgb, smoothstep(0.0, 0.8, float(under.a)));
    float t = clamp(1.0 - inside / max(bezel * 0.6, 0.001), 0.0, 1.0);
    float3 c = readable(rgb, t * t);
    c = mix(c, float3(bodyTint.rgb), float(bodyTint.a));

    // Thickness: a soft pool of light just inside the edge that faces the light, a fainter one
    // across from it, and a shade between so the edge reads as a curve.
    float pool = exp(-inside / max(bezel * 0.42, 1.0));
    float facing = dot(n, light.xy);
    float key = max(facing, 0.0);
    float back = max(-facing, 0.0);
    key *= key;
    back *= back;
    float ring = (inside - bezel * 0.55) / max(bezel * 0.35, 1.0);
    float shade = exp(-ring * ring);
    c *= 1.0 - shade * (0.05 * back + 0.015) * (tone.x > 0.5 ? 0.45 : 1.0);
    // Apple's edge light is near white: a little of the page's colour, never a coloured halo.
    float3 glint = mix(float3(1.0), c, 0.12);
    float shine = pool * (0.15 * key + 0.09 * back + 0.015) * light.z;
    c += (glint - c) * clamp(shine, 0.0, 1.0);

    // A finger lights the glass from where it touches, and the light spreads as the press deepens.
    if (touch.z > 0.0) {
        float2 d = at - touch.xy;
        float reach = max(min(halfSize.x, halfSize.y) * (0.9 + 1.5 * touch.z), 1.0);
        float glow = touch.z * exp(-dot(d, d) / (reach * reach));
        c += (float3(1.0) - c) * glow * (tone.x > 0.5 ? 0.40 : 0.26);
    }
    return c;
}

// The outward direction, zero rather than undefined along the middle of a pill (the shared
// gradient divides by nothing there).
float2 outward(float2 p, float2 halfSize, float radius) {
    float2 cc = abs(p) - (halfSize - float2(radius));
    if (max(cc.x, cc.y) > 0.0) {
        float2 v = max(cc, 0.0);
        return sign(p) * v / max(length(v), 0.0001);
    }
    float x = step(cc.y, cc.x);
    return sign(p) * float2(x, 1.0 - x);
}

// How far in from the edge the page is read from, at [t] of the bezel (1 at the edge).
float lensCurve(float t) {
    return 1.0 - sqrt(max(1.0 - t * t, 0.0));
}
"""

@Language("AGSL")
internal val RoundedRectLiquidShaderString = """
uniform shader content;
uniform float2 size;
uniform float4 cornerRadii;
uniform float zoom;        // magnification of the middle
$RoundedRectSDF
$LIQUID_MATERIAL

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 at = coord + offset;
    float2 p = at - halfSize;
    float radius = radiusAt(p, cornerRadii);
    float inside = max(-sdRoundedRect(p, halfSize, radius), 0.0);
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 n = outward(p, halfSize, gradRadius);
    n += 0.3 * p / max(length(p), 0.001);
    n /= max(length(n), 0.001);

    float t = clamp(1.0 - inside / max(bezel, 0.001), 0.0, 1.0);
    float2 pull = -n * bend * lensCurve(t);
    float2 q = coord + pull - p * zoom;

    half4 under = content.eval(q);
    if (t > 0.0 && dispersion > 0.0) {
        float2 split = pull * dispersion;
        under.r = content.eval(q + split).r;
        under.b = content.eval(q - split).b;
    }
    return half4(half3(liquid(under, n, inside, at, halfSize)), 1.0);
}"""

/**
 * Up to three rounded rectangles (centre x, centre y, half width, half height, in surface px)
 * joined by a smooth union of width [fuse], so parts coming apart stretch a neck before they let
 * go. Outside the shape it draws the glass's own soft shadow.
 */
@Language("AGSL")
internal val MergedLiquidShaderString = """
uniform shader content;
uniform float4 box0;
uniform float4 box1;
uniform float4 box2;
uniform float3 radii;
uniform float fuse;
uniform float2 shadow;     // reach in px, strength
$RoundedRectSDF
$LIQUID_MATERIAL

float one(float2 at, float4 box, float radius) {
    if (box.z <= 0.0 || box.w <= 0.0) return 100000.0;
    return sdRoundedRect(at - box.xy, box.zw, min(radius, min(box.z, box.w)));
}

float join(float a, float b) {
    float k = max(fuse, 0.001);
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

float field(float2 at) {
    return join(join(one(at, box0, radii.x), one(at, box1, radii.y)), one(at, box2, radii.z));
}

half4 main(float2 coord) {
    float2 at = coord + offset;
    float sd = field(at);
    float cover = clamp(0.5 - sd, 0.0, 1.0);
    float far = max(sd, 0.0) / max(shadow.x, 1.0);
    float dark = shadow.y * exp(-far * far);
    if (cover <= 0.0) return half4(0.0, 0.0, 0.0, half(dark));

    float inside = max(-sd, 0.0);
    float2 grad = float2(
        field(at + float2(1.0, 0.0)) - field(at - float2(1.0, 0.0)),
        field(at + float2(0.0, 1.0)) - field(at - float2(0.0, 1.0)));
    float2 n = grad / max(length(grad), 0.001);

    float t = clamp(1.0 - inside / max(bezel, 0.001), 0.0, 1.0);
    float2 pull = -n * bend * lensCurve(t);
    float2 q = coord + pull;

    half4 under = content.eval(q);
    if (t > 0.0 && dispersion > 0.0) {
        float2 split = pull * dispersion;
        under.r = content.eval(q + split).r;
        under.b = content.eval(q - split).b;
    }
    float3 c = liquid(under, n, inside, at, box0.zw);
    // The rim, drawn here because no outline follows a shape that flows.
    float edge = 1.0 - smoothstep(0.0, 1.6, inside);
    float facing = abs(dot(n, light.xy));
    c += (float3(1.0) - c) * clamp(edge * (0.10 + 0.55 * facing) * light.z, 0.0, 1.0);
    return half4(half3(c * cover), half(cover + dark * (1.0 - cover)));
}"""

/**
 * The page fading away under a top bar, as iOS 26's scroll edge: the blurred page washed with the
 * page colour, thickest behind the words, thinning to nothing at the bottom so there is no seam.
 */
@Language("AGSL")
internal const val ScrollEdgeShaderString = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
layout(color) uniform half4 ground;

half4 main(float2 coord) {
    float y = clamp((coord.y + offset.y) / max(size.y, 1.0), 0.0, 1.0);
    half4 under = content.eval(coord);
    float wash = 0.94 * (1.0 - smoothstep(0.55, 1.0, y));
    float hold = 1.0 - smoothstep(0.74, 1.0, y);
    float3 page = clamp(float3(under.rgb) / max(float(under.a), 0.001), 0.0, 1.0);
    float3 rgb = mix(page, float3(ground.rgb), wash);
    return half4(half3(rgb * hold), half(hold));
}"""
