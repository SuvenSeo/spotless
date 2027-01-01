/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell.backdrop.internal

import org.intellij.lang.annotations.Language

/*
 * Spotless's Liquid Glass material, as two shaders that share it: a single rounded surface, and up
 * to three of them flowing into one while the dock parts.
 *
 * Two materials share the lens. The floating chrome ([tone].w above zero) is Apple's regular glass as
 * iOS 27 draws it: the page arrives mixed from a wide blur and a share of its own detail (GlassMix),
 * the rim pulls it inwards, its tone is lifted (pale glass) or folded into a mid grey (dark glass)
 * with the colours kept, and a thin bright bead runs just inside the top and bottom edge. The curve,
 * the colour gains, the lens depth and the bead's levels are the values measured on iOS 27 by
 * github.com/shayann07/liquidglass (Apache-2.0), docs/research/measured-model.md.
 *
 * Panels (cards, sheets, plates) take the page blurred and saturated, keep bright pages under the
 * words' limit by scaling their light down (never by washing them with grey), and light it softly.
 */

@Language("AGSL")
private const val LIQUID_MATERIAL = """
uniform float2 offset;
uniform float bezel;       // width of the curved edge, layer px
uniform float bend;        // how far the very edge reaches inwards, layer px
layout(color) uniform half4 bodyTint;  // the theme's ground colour; alpha is its veil
uniform float4 tone;       // lightness 0 (dark glass) to 1 (pale), luma limit, lift, Apple's material
uniform float3 light;      // towards the light on screen (y down), strength
uniform float3 touch;      // finger in surface px, press 0..1
uniform float2 mood;       // Apple's material: the ground laid over it, and the page let back through
uniform float unit;        // layer px per dp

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

// Apple's regular glass over [lin], the page's mix: the tone of its luma, and its colour around it.
float3 appleTone(float3 lin, float pale) {
    float y = dot(lin, LUMA);
    float3 chroma = lin - float3(y);
    float3 dim = float3((31.72 + 254.40 * y - 101.01 * y * y) / 255.0)
        + (float3(1.317, 1.256, 1.314) + float3(-0.427, -0.351, -0.429) * y) * chroma;
    // Apple's pale glass tops out a little under white, which keeps its bright edge visible.
    float lifted = 132.5 / 255.0 + 0.502 * y;
    float knee = 240.0 / 255.0;
    float3 bright = float3(lifted > knee ? knee + (lifted - knee) * 0.45 : lifted)
        + (float3(0.988, 0.952, 0.979) + float3(-0.076, 0.028, -0.045) * y) * chroma;
    return clamp(mix(dim, bright, pale), 0.0, 1.0);
}

// A finger lights the glass from where it touches, and the light spreads as the press deepens.
float3 touched(float3 c, float2 at, float2 halfSize, float pale) {
    if (touch.z <= 0.0) return c;
    float2 d = at - touch.xy;
    float reach = max(min(halfSize.x, halfSize.y) * (0.9 + 1.5 * touch.z), 1.0);
    float glow = touch.z * exp(-dot(d, d) / (reach * reach));
    return c + (float3(1.0) - c) * glow * (pale > 0.5 ? 0.40 : 0.26);
}

float3 apple(half4 under, float2 n, float inside, float2 at, float2 halfSize) {
    float3 rgb = clamp(float3(under.rgb) / max(float(under.a), 0.001), 0.0, 1.0);
    rgb = mix(float3(bodyTint.rgb), rgb, smoothstep(0.0, 0.8, float(under.a)));
    float pale = tone.x;
    float3 c = appleTone(rgb, pale);
    // The Clear to Solid slider: the default adds neither.
    c = mix(c, rgb, mood.y);
    c = mix(c, float3(bodyTint.rgb), mood.x);

    float d = inside / max(unit, 0.001);
    // A bead just inside the outline, bright where the edge faces up or down.
    float facing = abs(dot(n, light.xy));
    float lobe = 0.7 * pow(facing, 16.0) + 0.3 * pow(facing, 4.0);
    float off = (d - 0.8) / 0.55;
    float bead = (60.0 * exp(-off * off) + 4.0 * exp(-d / 1.5)) / 255.0;
    c += float3(bead * lobe * light.z);
    // Under a finger the whole surface lifts a little.
    c += float3(touch.z * 16.0 / 255.0);
    c = clamp(touched(c, at, halfSize, pale), 0.0, 1.0);
    // A fine grey line on the outline, as Apple's glass has on white, and a dark step at the sides.
    c -= float3((1.0 - smoothstep(0.2, 0.9, d)) * mix(6.0, 18.0, pale) / 255.0);
    c -= float3((1.0 - smoothstep(0.3, 0.7, facing)) * (1.0 - smoothstep(0.5, 1.4, d)) * 0.04);
    return clamp(c, 0.0, 1.0);
}

// How far inwards Apple's lens at rest reads, [inside] px from the edge of a corner of radius [R]:
// 0.4 R at the edge, nothing from 0.46 R on.
float appleBend(float inside, float R) {
    float u = inside / max(0.46 * R, 0.001);
    return u >= 1.0 ? 0.0 : 0.40 * R * pow(1.0 - u, 2.2);
}

// It is the rounded ends that bend; the straight runs hardly do.
float curvedShare(float2 p, float2 halfSize, float R) {
    float2 cc = abs(p) - (halfSize - float2(R));
    // Wide enough that the bend fades in along the edge rather than starting at a point.
    float band = max(0.8 * R, 0.5);
    float a = smoothstep(-band, band, cc.x) * smoothstep(-band, band, cc.y + band);
    float b = smoothstep(-band, band, cc.y) * smoothstep(-band, band, cc.x + band);
    return 0.1 + 0.9 * max(a, b);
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

    return touched(c, at, halfSize, tone.x);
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
    if (tone.w > 0.5) {
        float R = min(radius, min(halfSize.x, halfSize.y));
        float2 out0 = outward(p, halfSize, max(R, 0.5));
        float2 q = coord - out0 * appleBend(inside, R) * curvedShare(p, halfSize, R);
        return half4(half3(apple(content.eval(q), out0, inside, at, halfSize)), 1.0);
    }
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 n = outward(p, halfSize, gradRadius);
    n += 0.3 * p / max(length(p), 0.001);
    n /= max(length(n), 0.001);

    float t = clamp(1.0 - inside / max(bezel, 0.001), 0.0, 1.0);
    float2 pull = -n * bend * lensCurve(t);
    float2 q = coord + pull - p * zoom;

    half4 under = content.eval(q);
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

    if (tone.w > 0.5) {
        float R = radii.x;
        float2 q = coord - n * appleBend(inside, R);
        float3 glass = apple(content.eval(q), n, inside, at, box0.zw);
        return half4(half3(glass * cover), half(cover + dark * (1.0 - cover)));
    }

    float t = clamp(1.0 - inside / max(bezel, 0.001), 0.0, 1.0);
    float2 pull = -n * bend * lensCurve(t);
    float2 q = coord + pull;

    half4 under = content.eval(q);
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
