package com.example.data.local.editor

internal object GlslColorAndOverlayShaders {

    const val STANDARD_VERTEX_SHADER = """
        attribute vec4 aFramePosition;
        varying vec2 vTexSamplingCoord;
        void main() {
            gl_Position = aFramePosition;
            vTexSamplingCoord = (aFramePosition.xy + 1.0) * 0.5;
        }
    """

    const val COLOR_GRADING_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uTexSampler;
        uniform sampler2D uLutSampler;
        varying vec2 vTexSamplingCoord;

        uniform vec2 uTexelSize;
        uniform float uBrightness;
        uniform float uContrast;
        uniform float uSaturation;
        uniform float uTemperature;
        uniform float uTint;
        uniform float uVignette;
        uniform float uClarity;

        uniform vec3 uShadowsShift;
        uniform vec3 uMidtonesShift;
        uniform vec3 uHighlightsShift;

        uniform float uSplashEnabled;
        uniform float uSplashHueDeg;
        uniform float uSplashTolDeg;

        uniform float uDuotoneEnabled;
        uniform vec3 uDuotoneShadow;
        uniform vec3 uDuotoneHighlight;

        uniform float uReinhardEnabled;
        uniform vec3 uReinhardScale;
        uniform vec3 uReinhardShift;

        uniform float uLutEnabled;
        uniform float uLutSize;
        uniform float uLutIntensity;

        uniform float uSplitEnabled;
        uniform float uSplitX;

        uniform float uZebraEnabled;
        uniform float uTimeSec;

        float lumaOf(vec3 c) {
            return dot(c, vec3(0.299, 0.587, 0.114));
        }

        float rgbToHueDeg(vec3 c) {
            float maxC = max(c.r, max(c.g, c.b));
            float minC = min(c.r, min(c.g, c.b));
            float d = maxC - minC;
            if (d < 0.0001) return 0.0;
            float h = 0.0;
            if (maxC == c.r) h = (c.g - c.b) / d + (c.g < c.b ? 6.0 : 0.0);
            else if (maxC == c.g) h = (c.b - c.r) / d + 2.0;
            else h = (c.r - c.g) / d + 4.0;
            return h * 60.0;
        }

        vec3 applyLut2DAtlas(vec3 c) {
            float n = max(2.0, uLutSize);
            float sliceSize = 1.0 / n;
            float slicePixelSize = sliceSize / n;
            float blueColor = clamp(c.b, 0.0, 1.0) * (n - 1.0);
            float q1 = floor(blueColor);
            float q2 = min(n - 1.0, q1 + 1.0);
            float rOff = slicePixelSize * 0.5 + clamp(c.r, 0.0, 1.0) * (sliceSize - slicePixelSize);
            float gCoord = (0.5 / n) + clamp(c.g, 0.0, 1.0) * (1.0 - 1.0 / n);
            vec3 s1 = texture2D(uLutSampler, vec2(q1 * sliceSize + rOff, gCoord)).rgb;
            vec3 s2 = texture2D(uLutSampler, vec2(q2 * sliceSize + rOff, gCoord)).rgb;
            return mix(s1, s2, fract(blueColor));
        }

        void main() {
            vec2 uv = vTexSamplingCoord;
            vec4 orig = texture2D(uTexSampler, uv);
            vec3 c = orig.rgb;

            if (uReinhardEnabled > 0.5) {
                c = clamp(c * uReinhardScale + uReinhardShift, 0.0, 1.0);
            }

            if (uClarity > 0.01) {
                vec3 blur = (
                    texture2D(uTexSampler, uv + vec2(uTexelSize.x, 0.0)).rgb +
                    texture2D(uTexSampler, uv - vec2(uTexelSize.x, 0.0)).rgb +
                    texture2D(uTexSampler, uv + vec2(0.0, uTexelSize.y)).rgb +
                    texture2D(uTexSampler, uv - vec2(0.0, uTexelSize.y)).rgb
                ) * 0.25;
                c = clamp(c + (c - blur) * (uClarity * 1.35), 0.0, 1.0);
            }

            c += vec3(uBrightness);
            c = (c - 0.5) * uContrast + 0.5;
            c.r += uTemperature * 0.16;
            c.b -= uTemperature * 0.16;
            c.g += uTint * 0.12;
            c = clamp(c, 0.0, 1.0);

            float lum = lumaOf(c);
            float wSh = 1.0 - smoothstep(0.0, 0.45, lum);
            float wHi = smoothstep(0.55, 1.0, lum);
            float wMid = max(0.0, 1.0 - wSh - wHi);
            c = clamp(c + uShadowsShift * wSh + uMidtonesShift * wMid + uHighlightsShift * wHi, 0.0, 1.0);

            float lum2 = lumaOf(c);
            c = mix(vec3(lum2), c, uSaturation);

            if (uSplashEnabled > 0.5) {
                float h = rgbToHueDeg(c);
                float diff = abs(h - uSplashHueDeg);
                diff = min(diff, 360.0 - diff);
                float mask = 1.0 - smoothstep(uSplashTolDeg * 0.6, max(uSplashTolDeg, 5.0), diff);
                c = mix(vec3(lumaOf(c)), c, mask);
            }

            if (uDuotoneEnabled > 0.5) {
                float dl = lumaOf(c);
                c = mix(uDuotoneShadow, uDuotoneHighlight, dl);
            }

            if (uLutEnabled > 0.5) {
                vec3 lutCol = applyLut2DAtlas(clamp(c, 0.0, 1.0));
                c = mix(c, lutCol, uLutIntensity);
            }

            if (uVignette > 0.01) {
                float dist = distance(uv, vec2(0.5, 0.5));
                float vig = smoothstep(0.85, 0.25, dist * (0.7 + uVignette * 0.75));
                c *= mix(1.0, vig, uVignette);
            }

            c = clamp(c, 0.0, 1.0);

            if (uSplitEnabled > 0.5) {
                if (uv.x < uSplitX - 0.003) {
                    c = orig.rgb;
                } else if (abs(uv.x - uSplitX) <= 0.003) {
                    c = vec3(1.0, 1.0, 1.0);
                }
            }

            if (uZebraEnabled > 0.5) {
                float finalLum = lumaOf(c);
                float stripe = step(0.5, fract((uv.x + uv.y) * 26.0 + uTimeSec * 2.5));
                if (finalLum > 0.94 && stripe > 0.5) {
                    c = vec3(1.0, 0.2, 0.2);
                } else if (finalLum < 0.04 && stripe > 0.5) {
                    c = vec3(0.15, 0.55, 1.0);
                }
            }

            gl_FragColor = vec4(c, orig.a);
        }
    """

    const val PIP_COMPOSITOR_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uTexSampler;
        uniform sampler2D uPipSampler;
        varying vec2 vTexSamplingCoord;

        uniform vec4 uPipRect;
        uniform float uPipRotationRad;
        uniform float uPipOpacity;
        uniform int uBlendMode;

        uniform int uMaskType;
        uniform float uMaskFeather;
        uniform float uMaskInvert;

        uniform float uChromaEnabled;
        uniform vec3 uKeyColor;
        uniform float uChromaSim;
        uniform float uChromaSmooth;
        uniform float uChromaSpill;

        uniform mat3 uInvHomography;

        float maskAlpha(vec2 p) {
            float f = max(0.01, uMaskFeather);
            float a = 1.0;
            vec2 c = p - 0.5;
            if (uMaskType == 1) {
                a = 1.0 - smoothstep(0.46 - f, 0.46 + f, length(c));
            } else if (uMaskType == 2) {
                vec2 q = abs(c) - vec2(0.36, 0.36);
                float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - 0.08;
                a = 1.0 - smoothstep(-f, f, d);
            } else if (uMaskType == 3) {
                float r = length(c);
                float ang = atan(c.y, c.x);
                float starRad = 0.28 + 0.14 * cos(ang * 5.0);
                a = 1.0 - smoothstep(starRad - f, starRad + f, r);
            } else if (uMaskType == 4) {
                a = smoothstep(0.0, 0.65 + f, p.y);
            } else if (uMaskType == 5) {
                a = smoothstep(0.95 - f, 0.95 + f, p.x + p.y);
            }
            return uMaskInvert > 0.5 ? (1.0 - a) : a;
        }

        vec3 applyBlend(vec3 bg, vec3 fg, int mode) {
            if (mode == 1) return 1.0 - (1.0 - bg) * (1.0 - fg);
            if (mode == 2) return bg * fg;
            if (mode == 3) {
                return mix(2.0 * bg * fg, 1.0 - 2.0 * (1.0 - bg) * (1.0 - fg), step(0.5, bg));
            }
            if (mode == 4) return clamp(bg + fg, 0.0, 1.0);
            return fg;
        }

        void main() {
            vec2 uv = vTexSamplingCoord;
            vec4 bg = texture2D(uTexSampler, uv);

            vec2 pipCenter = uPipRect.xy + uPipRect.zw * 0.5;
            vec2 d = (uv - pipCenter);
            float ca = cos(-uPipRotationRad);
            float sa = sin(-uPipRotationRad);
            vec2 rotD = vec2(d.x * ca - d.y * sa, d.x * sa + d.y * ca);
            vec2 localUv = (rotD / max(uPipRect.zw, vec2(0.001))) + 0.5;

            vec3 hUv = uInvHomography * vec3(localUv, 1.0);
            vec2 warpedUv = hUv.xy / max(hUv.z, 0.0001);

            if (warpedUv.x < 0.0 || warpedUv.x > 1.0 || warpedUv.y < 0.0 || warpedUv.y > 1.0) {
                gl_FragColor = bg;
                return;
            }

            vec4 fg = texture2D(uPipSampler, warpedUv);
            float alpha = fg.a * uPipOpacity * maskAlpha(warpedUv);

            if (uChromaEnabled > 0.5) {
                float dist = distance(fg.rgb, uKeyColor);
                float keyMask = smoothstep(uChromaSim, uChromaSim + max(0.02, uChromaSmooth), dist);
                alpha *= keyMask;
                if (uKeyColor.g >= uKeyColor.b) {
                    float maxRB = max(fg.r, fg.b);
                    fg.g = mix(fg.g, min(fg.g, maxRB * 0.96 + 0.03), uChromaSpill);
                } else {
                    float maxRG = max(fg.r, fg.g);
                    fg.b = mix(fg.b, min(fg.b, maxRG * 0.96 + 0.03), uChromaSpill);
                }
            }

            vec3 blended = applyBlend(bg.rgb, fg.rgb, uBlendMode);
            gl_FragColor = vec4(mix(bg.rgb, blended, clamp(alpha, 0.0, 1.0)), bg.a);
        }
    """

    const val STAGE6_COMPOSITOR_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uTexSampler;
        uniform sampler2D uOverlaySampler;
        uniform sampler2D uTextMatteSampler;
        varying vec2 vTexSamplingCoord;

        uniform vec2 uTexelSize;
        uniform int uBlurCount;
        uniform vec4 uBlurRect0;
        uniform vec4 uBlurRect1;
        uniform vec4 uBlurRect2;
        uniform vec4 uBlurRect3;
        uniform vec4 uBlurRect4;
        uniform vec4 uBlurRect5;
        uniform vec4 uBlurRect6;
        uniform vec4 uBlurRect7;
        uniform float uBlurStrength;
        uniform float uHasOverlay;
        uniform float uHasTextMatte;

        vec3 sampleRegionBlur(vec2 uv, float strength) {
            float cell = mix(220.0, 26.0, clamp(strength, 0.0, 1.0));
            vec2 pxUv = (floor(uv * cell) + 0.5) / cell;
            vec2 off = uTexelSize * (4.0 + 10.0 * strength);
            vec3 acc = texture2D(uTexSampler, pxUv).rgb * 0.40;
            acc += texture2D(uTexSampler, clamp(pxUv + vec2(off.x, 0.0), 0.0, 1.0)).rgb * 0.15;
            acc += texture2D(uTexSampler, clamp(pxUv - vec2(off.x, 0.0), 0.0, 1.0)).rgb * 0.15;
            acc += texture2D(uTexSampler, clamp(pxUv + vec2(0.0, off.y), 0.0, 1.0)).rgb * 0.15;
            acc += texture2D(uTexSampler, clamp(pxUv - vec2(0.0, off.y), 0.0, 1.0)).rgb * 0.15;
            return acc;
        }

        float evalBlurRect(vec2 canvasUv, vec4 r) {
            if (canvasUv.x >= r.x && canvasUv.x <= r.z && canvasUv.y >= r.y && canvasUv.y <= r.w) {
                vec2 center = vec2((r.x + r.z) * 0.5, (r.y + r.w) * 0.5);
                vec2 halfSize = max(vec2(0.005), vec2((r.z - r.x) * 0.5, (r.w - r.y) * 0.5));
                float ell = length((canvasUv - center) / halfSize);
                return 1.0 - smoothstep(0.75, 1.08, ell);
            }
            return 0.0;
        }

        void main() {
            vec2 uv = vTexSamplingCoord;
            vec2 canvasUv = vec2(uv.x, 1.0 - uv.y);
            vec4 src = texture2D(uTexSampler, uv);
            vec3 col = src.rgb;

            if (uBlurCount > 0) {
                float insideBlur = 0.0;
                if (uBlurCount > 0) insideBlur = max(insideBlur, evalBlurRect(canvasUv, uBlurRect0));
                if (uBlurCount > 1) insideBlur = max(insideBlur, evalBlurRect(canvasUv, uBlurRect1));
                if (uBlurCount > 2) insideBlur = max(insideBlur, evalBlurRect(canvasUv, uBlurRect2));
                if (uBlurCount > 3) insideBlur = max(insideBlur, evalBlurRect(canvasUv, uBlurRect3));
                if (uBlurCount > 4) insideBlur = max(insideBlur, evalBlurRect(canvasUv, uBlurRect4));
                if (uBlurCount > 5) insideBlur = max(insideBlur, evalBlurRect(canvasUv, uBlurRect5));
                if (uBlurCount > 6) insideBlur = max(insideBlur, evalBlurRect(canvasUv, uBlurRect6));
                if (uBlurCount > 7) insideBlur = max(insideBlur, evalBlurRect(canvasUv, uBlurRect7));
                if (insideBlur > 0.01) {
                    vec3 blurred = sampleRegionBlur(uv, uBlurStrength);
                    col = mix(col, blurred, insideBlur);
                }
            }

            if (uHasTextMatte > 0.5) {
                vec4 matte = texture2D(uTextMatteSampler, canvasUv);
                float letterMask = clamp(matte.a, 0.0, 1.0);
                vec3 dimBg = col * 0.14 + vec3(0.03, 0.04, 0.07);
                vec3 rim = vec3(0.0, 0.90, 0.64) * smoothstep(0.15, 0.5, letterMask) * (1.0 - smoothstep(0.5, 0.95, letterMask));
                col = mix(dimBg, col * 1.12, letterMask) + rim * 0.45;
            }

            if (uHasOverlay > 0.5) {
                vec4 ov = texture2D(uOverlaySampler, canvasUv);
                col = mix(col, ov.rgb, clamp(ov.a, 0.0, 1.0));
            }

            gl_FragColor = vec4(clamp(col, 0.0, 1.0), src.a);
        }
    """
}
