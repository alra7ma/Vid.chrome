package com.example.data.editor

object GlslShaderCatalog {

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

    const val ARTISTIC_FX_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uTexSampler;
        varying vec2 vTexSamplingCoord;

        uniform int uEffectCode;
        uniform float uIntensity;
        uniform float uTimeSec;
        uniform float uBpm;
        uniform float uOpacity;
        uniform int uTransitionType;
        uniform float uTransitionProgress;

        float hash21(vec2 p) {
            p = fract(p * vec2(123.34, 456.21));
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        float lumaOf(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }

        vec3 applySingleEffect(vec2 uv, int code, float amt) {
            vec2 center = vec2(0.5, 0.5);
            vec2 delta = uv - center;
            if (code == 1) { // GLITCH
                float band = floor(uv.y * 28.0);
                float noise = hash21(vec2(band, floor(uTimeSec * 14.0)));
                float jitter = (noise > 0.72 ? (noise - 0.5) * 0.12 * amt : 0.0);
                vec2 gUv = vec2(fract(uv.x + jitter), uv.y);
                float r = texture2D(uTexSampler, gUv + vec2(0.014 * amt, 0.0)).r;
                float g = texture2D(uTexSampler, gUv).g;
                float b = texture2D(uTexSampler, gUv - vec2(0.014 * amt, 0.0)).b;
                return vec3(r, g, b);
            }
            if (code == 2) { // RGB SPLIT
                float off = 0.025 * amt;
                return vec3(
                    texture2D(uTexSampler, clamp(uv + vec2(off, 0.0), 0.0, 1.0)).r,
                    texture2D(uTexSampler, uv).g,
                    texture2D(uTexSampler, clamp(uv - vec2(off, 0.0), 0.0, 1.0)).b
                );
            }
            if (code == 3) { // CAMERA SHAKE
                vec2 shake = vec2(sin(uTimeSec * 37.0), cos(uTimeSec * 43.0)) * (0.025 * amt);
                return texture2D(uTexSampler, clamp((uv - 0.5) * (1.0 - 0.06 * amt) + 0.5 + shake, 0.0, 1.0)).rgb;
            }
            if (code == 4) { // ZOOM BLUR
                vec3 acc = vec3(0.0);
                for (int i = 0; i < 8; i++) {
                    float fi = float(i) / 7.0;
                    vec2 zUv = center + delta * (1.0 - fi * 0.18 * amt);
                    acc += texture2D(uTexSampler, clamp(zUv, 0.0, 1.0)).rgb;
                }
                return acc / 8.0;
            }
            if (code == 5) { // RADIAL SPIN BLUR
                vec3 acc = vec3(0.0);
                for (int i = 0; i < 8; i++) {
                    float a = (float(i) - 3.5) * 0.03 * amt;
                    float ca = cos(a); float sa = sin(a);
                    vec2 rUv = center + vec2(delta.x * ca - delta.y * sa, delta.x * sa + delta.y * ca);
                    acc += texture2D(uTexSampler, clamp(rUv, 0.0, 1.0)).rgb;
                }
                return acc / 8.0;
            }
            if (code == 6) { // MOTION TRAILS
                vec3 cur = texture2D(uTexSampler, uv).rgb;
                vec3 t1 = texture2D(uTexSampler, clamp(uv - vec2(0.02, 0.005) * amt, 0.0, 1.0)).rgb;
                vec3 t2 = texture2D(uTexSampler, clamp(uv - vec2(0.04, 0.01) * amt, 0.0, 1.0)).rgb;
                return clamp(cur * 0.55 + t1 * 0.30 + t2 * 0.25, 0.0, 1.0);
            }
            if (code == 7) { // PIXELATE
                float cells = mix(160.0, 22.0, amt);
                vec2 pUv = floor(uv * cells) / cells;
                return texture2D(uTexSampler, pUv).rgb;
            }
            if (code == 8) { // RETRO VHS
                float wave = sin(uv.y * 40.0 + uTimeSec * 12.0) * 0.004 * amt;
                float scan = 0.88 + 0.12 * sin(uv.y * 320.0);
                vec3 vhs = vec3(
                    texture2D(uTexSampler, clamp(uv + vec2(wave + 0.008 * amt, 0.0), 0.0, 1.0)).r,
                    texture2D(uTexSampler, clamp(uv + vec2(wave, 0.0), 0.0, 1.0)).g,
                    texture2D(uTexSampler, clamp(uv + vec2(wave - 0.008 * amt, 0.0), 0.0, 1.0)).b
                );
                return vhs * scan;
            }
            if (code == 9) { // BLOOM
                vec3 base = texture2D(uTexSampler, uv).rgb;
                vec3 glow = vec3(0.0);
                float rad = 0.012 * amt;
                glow += texture2D(uTexSampler, clamp(uv + vec2(rad, 0.0), 0.0, 1.0)).rgb;
                glow += texture2D(uTexSampler, clamp(uv - vec2(rad, 0.0), 0.0, 1.0)).rgb;
                glow += texture2D(uTexSampler, clamp(uv + vec2(0.0, rad), 0.0, 1.0)).rgb;
                glow += texture2D(uTexSampler, clamp(uv - vec2(0.0, rad), 0.0, 1.0)).rgb;
                glow *= 0.25;
                vec3 bright = max(glow - vec3(0.55), vec3(0.0));
                return clamp(base + bright * (1.8 * amt), 0.0, 1.0);
            }
            if (code == 10) { // BEAT ZOOM PULSE
                float beatPhase = fract(uTimeSec * (max(uBpm, 60.0) / 60.0));
                float pulse = exp(-beatPhase * 4.5) * 0.14 * amt;
                vec2 bUv = center + delta / (1.0 + pulse);
                return texture2D(uTexSampler, clamp(bUv, 0.0, 1.0)).rgb;
            }
            if (code == 11) { // ATMOSPHERIC DEHAZE
                vec3 c = texture2D(uTexSampler, uv).rgb;
                float dark = min(c.r, min(c.g, c.b));
                float t = clamp(1.0 - dark * 0.72 * amt, 0.25, 1.0);
                return clamp((c - vec3(dark * 0.45 * amt)) / t, 0.0, 1.0);
            }
            if (code == 12) { // TILT-SHIFT MINIATURE
                float focusDist = abs(uv.y - 0.5);
                float blurMask = smoothstep(0.14, 0.42, focusDist) * amt;
                vec3 sharp = texture2D(uTexSampler, uv).rgb;
                float r = 0.014 * blurMask;
                vec3 blurred = (
                    texture2D(uTexSampler, clamp(uv + vec2(r, r), 0.0, 1.0)).rgb +
                    texture2D(uTexSampler, clamp(uv - vec2(r, r), 0.0, 1.0)).rgb +
                    texture2D(uTexSampler, clamp(uv + vec2(-r, r), 0.0, 1.0)).rgb +
                    texture2D(uTexSampler, clamp(uv + vec2(r, -r), 0.0, 1.0)).rgb
                ) * 0.25;
                vec3 res = mix(sharp, blurred, blurMask);
                float lm = lumaOf(res);
                return clamp(mix(vec3(lm), res, 1.0 + 0.35 * amt), 0.0, 1.0);
            }
            if (code == 13) { // FISHEYE CORRECTION
                float r2 = dot(delta, delta);
                vec2 fUv = center + delta * (1.0 - 0.45 * amt * r2);
                return texture2D(uTexSampler, clamp(fUv, 0.0, 1.0)).rgb;
            }
            if (code == 14) { // LOW-LIGHT GAMMA LIFT
                vec3 c = texture2D(uTexSampler, uv).rgb;
                vec3 lift = pow(max(c, vec3(0.001)), vec3(mix(1.0, 0.56, amt)));
                return clamp(lift, 0.0, 1.0);
            }
            if (code == 15) { // DE-FLICKER
                vec3 c = texture2D(uTexSampler, uv).rgb;
                vec3 up = texture2D(uTexSampler, clamp(uv + vec2(0.0, 0.008), 0.0, 1.0)).rgb;
                vec3 dn = texture2D(uTexSampler, clamp(uv - vec2(0.0, 0.008), 0.0, 1.0)).rgb;
                return mix(c, (c + up + dn) / 3.0, 0.55 * amt);
            }
            if (code == 16) { // WATER MIRROR
                vec2 wUv = uv;
                if (uv.y < 0.5) {
                    float rip = sin(uv.y * 65.0 + uTimeSec * 5.0) * 0.015 * amt;
                    wUv = vec2(clamp(uv.x + rip, 0.0, 1.0), 1.0 - uv.y);
                    return texture2D(uTexSampler, wUv).rgb * vec3(0.84, 0.94, 1.0);
                }
                return texture2D(uTexSampler, wUv).rgb;
            }
            if (code == 17) { // KALEIDOSCOPE
                float r = length(delta);
                float ang = atan(delta.y, delta.x);
                float seg = 6.283185 / mix(4.0, 8.0, amt);
                ang = abs(mod(ang, seg) - seg * 0.5);
                vec2 kUv = clamp(center + r * vec2(cos(ang), sin(ang)), 0.0, 1.0);
                return texture2D(uTexSampler, kUv).rgb;
            }
            if (code == 18) { // SKETCH
                float dx = 0.003;
                float g1 = lumaOf(texture2D(uTexSampler, clamp(uv + vec2(dx, 0.0), 0.0, 1.0)).rgb);
                float g2 = lumaOf(texture2D(uTexSampler, clamp(uv - vec2(dx, 0.0), 0.0, 1.0)).rgb);
                float g3 = lumaOf(texture2D(uTexSampler, clamp(uv + vec2(0.0, dx), 0.0, 1.0)).rgb);
                float g4 = lumaOf(texture2D(uTexSampler, clamp(uv - vec2(0.0, dx), 0.0, 1.0)).rgb);
                float edge = clamp((abs(g1 - g2) + abs(g3 - g4)) * 5.5, 0.0, 1.0);
                vec3 orig = texture2D(uTexSampler, uv).rgb;
                return mix(orig, vec3(1.0 - edge), amt);
            }
            if (code == 19) { // COMIC
                vec3 orig = texture2D(uTexSampler, uv).rgb;
                vec3 quant = floor(orig * 4.5 + 0.5) / 4.5;
                float dx = 0.003;
                float e = abs(lumaOf(orig) - lumaOf(texture2D(uTexSampler, clamp(uv + vec2(dx, dx), 0.0, 1.0)).rgb));
                vec3 comic = quant * (1.0 - step(0.09, e));
                return mix(orig, comic, amt);
            }
            if (code == 20) { // ASCII MATRIX RETRO
                float grid = mix(90.0, 40.0, amt);
                vec2 cell = floor(uv * grid) / grid;
                vec2 sub = fract(uv * grid);
                float lum = lumaOf(texture2D(uTexSampler, cell).rgb);
                float mask = step(0.18, sub.x) * step(sub.x, 0.82) * step(0.15, sub.y) * step(sub.y, 0.25 + lum * 0.65);
                vec3 ascii = vec3(0.06, 0.95, 0.35) * mask * (0.4 + lum * 0.8);
                return mix(texture2D(uTexSampler, uv).rgb, ascii, amt);
            }
            if (code == 21) { // THERMAL VISION
                float lum = lumaOf(texture2D(uTexSampler, uv).rgb);
                vec3 therm = mix(vec3(0.1, 0.0, 0.45), vec3(0.95, 0.12, 0.1), smoothstep(0.0, 0.55, lum));
                therm = mix(therm, vec3(1.0, 0.95, 0.35), smoothstep(0.55, 1.0, lum));
                return mix(texture2D(uTexSampler, uv).rgb, therm, amt);
            }
            if (code == 22) { // NIGHT VISION
                float lum = lumaOf(texture2D(uTexSampler, uv).rgb);
                float scan = 0.85 + 0.15 * sin(uv.y * 280.0);
                float vig = smoothstep(0.9, 0.2, length(delta));
                vec3 nv = vec3(0.12, 1.0, 0.28) * pow(lum, 0.65) * 1.45 * scan * vig;
                return mix(texture2D(uTexSampler, uv).rgb, clamp(nv, 0.0, 1.0), amt);
            }
            if (code == 23) { // FILM GRAIN & DUST
                vec3 orig = texture2D(uTexSampler, uv).rgb;
                float grain = (hash21(uv * 500.0 + uTimeSec * 31.0) - 0.5) * 0.22 * amt;
                float scratchX = hash21(vec2(floor(uTimeSec * 8.0), 7.0));
                float scratch = step(abs(uv.x - scratchX), 0.0018) * 0.35 * amt;
                return clamp(orig + vec3(grain + scratch), 0.0, 1.0);
            }
            return texture2D(uTexSampler, uv).rgb;
        }

        void main() {
            vec2 uv = vTexSamplingCoord;
            vec4 src = texture2D(uTexSampler, uv);
            vec3 c = (uEffectCode > 0 && uIntensity > 0.01)
                ? applySingleEffect(uv, uEffectCode, clamp(uIntensity, 0.0, 1.0))
                : src.rgb;

            // Transition mask/fade (0 = full black/off, 1 = fully visible)
            float vis = 1.0;
            if (uTransitionType > 0 && uTransitionProgress < 0.999) {
                float p = clamp(uTransitionProgress, 0.0, 1.0);
                if (uTransitionType == 1 || uTransitionType == 2) {
                    vis = p;
                } else if (uTransitionType == 3) { // WIPE_LEFT
                    vis = smoothstep(p - 0.04, p + 0.04, 1.0 - uv.x);
                } else if (uTransitionType == 4) { // RADIAL_REVEAL
                    vis = 1.0 - smoothstep(p * 0.78 - 0.03, p * 0.78 + 0.03, length(uv - 0.5));
                } else if (uTransitionType == 5) { // SLIDE_LEFT
                    c = texture2D(uTexSampler, vec2(fract(uv.x + (1.0 - p)), uv.y)).rgb;
                    vis = smoothstep(0.0, 0.25, p);
                } else if (uTransitionType == 6) { // ZOOM_IN
                    vec2 zUv = 0.5 + (uv - 0.5) * mix(1.8, 1.0, p);
                    c = texture2D(uTexSampler, clamp(zUv, 0.0, 1.0)).rgb;
                    vis = p;
                } else if (uTransitionType == 7) { // DIAGONAL_WIPE
                    vis = 1.0 - smoothstep(p * 2.0 - 0.04, p * 2.0 + 0.04, uv.x + uv.y);
                }
            }

            gl_FragColor = vec4(c * vis * clamp(uOpacity, 0.0, 1.0), src.a);
        }
    """

    const val PROCEDURAL_BG_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uTexSampler;
        varying vec2 vTexSamplingCoord;
        uniform int uGeneratorCode;
        uniform float uTimeSec;
        uniform float uDurationSec;

        float hash21(vec2 p) {
            p = fract(p * vec2(234.34, 435.345));
            p += dot(p, p + 34.23);
            return fract(p.x * p.y);
        }

        float noise(vec2 p) {
            vec2 i = floor(p); vec2 f = fract(p);
            f = f * f * (3.0 - 2.0 * f);
            float a = hash21(i);
            float b = hash21(i + vec2(1.0, 0.0));
            float c = hash21(i + vec2(0.0, 1.0));
            float d = hash21(i + vec2(1.0, 1.0));
            return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
        }

        float drawSegmentDigit(vec2 uv, int digit) {
            // Draws 7-segment style digit inside [-0.22..0.22, -0.35..0.35]
            vec2 p = uv;
            float d = 1.0;
            float w = 0.14; float t = 0.028;
            bool segA = (digit == 2 || digit == 3);
            bool segB = (digit == 1 || digit == 2 || digit == 3);
            bool segC = (digit == 1 || digit == 3);
            bool segD = (digit == 2 || digit == 3);
            bool segE = (digit == 2);
            bool segG = (digit == 2 || digit == 3);
            if (segA) d = min(d, max(abs(p.x) - w, abs(p.y - 0.24) - t));
            if (segG) d = min(d, max(abs(p.x) - w, abs(p.y) - t));
            if (segD) d = min(d, max(abs(p.x) - w, abs(p.y + 0.24) - t));
            if (segB) d = min(d, max(abs(p.x - w) - t, abs(p.y - 0.12) - 0.12));
            if (segC) d = min(d, max(abs(p.x - w) - t, abs(p.y + 0.12) - 0.12));
            if (segE) d = min(d, max(abs(p.x + w) - t, abs(p.y + 0.12) - 0.12));
            return 1.0 - smoothstep(0.0, 0.015, d);
        }

        void main() {
            vec2 uv = vTexSamplingCoord;
            vec3 col = vec3(0.05, 0.07, 0.12);

            if (uGeneratorCode == 1) { // ANIMATED GRADIENT
                float w1 = sin(uv.x * 3.5 + uTimeSec * 1.4) * 0.5 + 0.5;
                float w2 = cos(uv.y * 3.0 - uTimeSec * 1.1) * 0.5 + 0.5;
                col = mix(vec3(0.08, 0.12, 0.36), vec3(0.55, 0.14, 0.62), w1);
                col = mix(col, vec3(0.05, 0.72, 0.78), w2 * 0.55);
            } else if (uGeneratorCode == 2) { // NEON WAVES
                col = vec3(0.03, 0.03, 0.08);
                for (int i = 0; i < 4; i++) {
                    float fi = float(i);
                    float yWave = 0.5 + 0.18 * sin(uv.x * (3.0 + fi) + uTimeSec * (1.8 + fi * 0.4));
                    float glow = 0.012 / (abs(uv.y - yWave) + 0.008);
                    vec3 waveCol = (i == 0 || i == 2) ? vec3(0.0, 0.9, 1.0) : vec3(1.0, 0.15, 0.75);
                    col += waveCol * glow * 0.35;
                }
            } else if (uGeneratorCode == 3) { // FLOATING PARTICLES
                col = mix(vec3(0.04, 0.06, 0.14), vec3(0.09, 0.04, 0.18), uv.y);
                for (int i = 0; i < 12; i++) {
                    float fi = float(i);
                    vec2 pos = vec2(
                        fract(hash21(vec2(fi, 1.0)) + uTimeSec * (0.04 + fi * 0.005)),
                        fract(hash21(vec2(fi, 2.0)) + uTimeSec * (0.06 + fi * 0.004))
                    );
                    float d = length(uv - pos);
                    col += vec3(0.4, 0.85, 1.0) * (0.0028 / (d * d + 0.002));
                }
            } else if (uGeneratorCode == 4) { // RETRO GRID
                float horizon = 0.52;
                if (uv.y > horizon) {
                    col = mix(vec3(0.95, 0.2, 0.55), vec3(0.12, 0.04, 0.32), (uv.y - horizon) * 2.0);
                    float sun = 1.0 - smoothstep(0.14, 0.15, length(uv - vec2(0.5, 0.68)));
                    col = mix(col, vec3(1.0, 0.82, 0.25), sun);
                } else {
                    float depth = 0.5 / max(horizon - uv.y, 0.02);
                    float gx = abs(fract((uv.x - 0.5) * depth * 1.4) - 0.5);
                    float gz = abs(fract(depth + uTimeSec * 2.4) - 0.5);
                    float line = step(0.45, max(gx, gz));
                    col = mix(vec3(0.04, 0.01, 0.10), vec3(0.0, 0.92, 0.98), line * 0.85);
                }
            } else if (uGeneratorCode == 5) { // COLOR NEBULA
                float n1 = noise(uv * 3.5 + vec2(uTimeSec * 0.25, -uTimeSec * 0.18));
                float n2 = noise(uv * 7.0 - vec2(uTimeSec * 0.3, uTimeSec * 0.22));
                float neb = n1 * 0.65 + n2 * 0.35;
                col = mix(vec3(0.03, 0.02, 0.09), vec3(0.65, 0.18, 0.78), smoothstep(0.25, 0.75, neb));
                col += vec3(0.12, 0.75, 0.95) * smoothstep(0.55, 0.95, n2);
            } else if (uGeneratorCode == 6) { // OLD CINEMA 3-2-1 COUNTDOWN & GATE WEAVE
                vec2 weave = vec2(sin(uTimeSec * 29.0) * 0.004, cos(uTimeSec * 37.0) * 0.005);
                vec2 cUv = (uv - 0.5) + weave;
                float r = length(cUv);
                float flicker = 0.88 + 0.12 * sin(uTimeSec * 45.0);
                col = vec3(0.76, 0.72, 0.63) * flicker;
                float ring1 = 1.0 - smoothstep(0.0, 0.006, abs(r - 0.38));
                float ring2 = 1.0 - smoothstep(0.0, 0.005, abs(r - 0.28));
                float cross = max(1.0 - smoothstep(0.0, 0.004, abs(cUv.x)), 1.0 - smoothstep(0.0, 0.004, abs(cUv.y)));
                float ang = atan(cUv.y, cUv.x);
                float sweepAng = mod(-uTimeSec * 6.283185, 6.283185) - 3.141592;
                float sweep = smoothstep(0.15, 0.0, abs(mod(ang - sweepAng + 3.141592, 6.283185) - 3.141592));
                col = mix(col, vec3(0.55, 0.50, 0.42), sweep * 0.35);
                col = mix(col, vec3(0.12, 0.11, 0.10), clamp(ring1 + ring2 + cross * 0.7, 0.0, 1.0));
                int secLeft = 3 - int(min(2.0, floor(mod(uTimeSec, 3.0))));
                float digitMask = drawSegmentDigit(cUv, secLeft);
                col = mix(col, vec3(0.06, 0.05, 0.05), digitMask);
                float vig = smoothstep(0.75, 0.25, r);
                col *= vig;
            }
            gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
        }
    """

    const val PIP_COMPOSITOR_FRAGMENT_SHADER = """
        precision mediump float;
        uniform sampler2D uTexSampler;
        uniform sampler2D uPipSampler;
        varying vec2 vTexSamplingCoord;

        uniform vec4 uPipRect; // (x, y, width, height) in [0..1]
        uniform float uPipRotationRad;
        uniform float uPipOpacity;
        uniform int uBlendMode; // 0=Normal,1=Screen,2=Multiply,3=Overlay,4=Add

        uniform int uMaskType; // 0=None,1=Circle,2=RoundedRect,3=Star,4=SoftGradient,5=DiagonalSplit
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
            if (uMaskType == 1) { // CIRCLE
                a = 1.0 - smoothstep(0.46 - f, 0.46 + f, length(c));
            } else if (uMaskType == 2) { // ROUNDED RECT
                vec2 q = abs(c) - vec2(0.36, 0.36);
                float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - 0.08;
                a = 1.0 - smoothstep(-f, f, d);
            } else if (uMaskType == 3) { // 5-POINT STAR
                float r = length(c);
                float ang = atan(c.y, c.x);
                float starRad = 0.28 + 0.14 * cos(ang * 5.0);
                a = 1.0 - smoothstep(starRad - f, starRad + f, r);
            } else if (uMaskType == 4) { // SOFT GRADIENT
                a = smoothstep(0.0, 0.65 + f, p.y);
            } else if (uMaskType == 5) { // DIAGONAL SPLIT
                a = smoothstep(0.95 - f, 0.95 + f, p.x + p.y);
            }
            return uMaskInvert > 0.5 ? (1.0 - a) : a;
        }

        vec3 applyBlend(vec3 bg, vec3 fg, int mode) {
            if (mode == 1) return 1.0 - (1.0 - bg) * (1.0 - fg); // SCREEN
            if (mode == 2) return bg * fg; // MULTIPLY
            if (mode == 3) { // OVERLAY
                return mix(2.0 * bg * fg, 1.0 - 2.0 * (1.0 - bg) * (1.0 - fg), step(0.5, bg));
            }
            if (mode == 4) return clamp(bg + fg, 0.0, 1.0); // ADD
            return fg;
        }

        void main() {
            vec2 uv = vTexSamplingCoord;
            vec4 bg = texture2D(uTexSampler, uv);

            // Transform screen UV into local PIP quad [0..1]^2
            vec2 pipCenter = uPipRect.xy + uPipRect.zw * 0.5;
            vec2 d = (uv - pipCenter);
            float ca = cos(-uPipRotationRad);
            float sa = sin(-uPipRotationRad);
            vec2 rotD = vec2(d.x * ca - d.y * sa, d.x * sa + d.y * ca);
            vec2 localUv = (rotD / max(uPipRect.zw, vec2(0.001))) + 0.5;

            // Apply 4-corner perspective homography warp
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
                // Spill suppression on green/blue channel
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
            // Convert GL bottom-up UV to top-down Canvas & ML Kit coordinates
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
                // Show full-brightness playing video inside Arabic letter shapes, dim outside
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
