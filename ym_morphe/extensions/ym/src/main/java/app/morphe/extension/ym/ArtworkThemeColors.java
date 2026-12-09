package app.morphe.extension.ym;

/**
 * Pure-Java color math used by the artwork driven player/app themes.
 *
 * <p>Deliberately free of {@code android.*} imports so the whole class can be exercised on the
 * JVM by {@code tests/java/app/morphe/extension/ym/ArtworkThemeColorsTest.java}. The palette
 * helpers have package-private visibility, never mutate their input arrays and always return
 * opaque ARGB colors (alpha {@code 0xFF}) unless documented otherwise; the small numeric and
 * HSV conversion utilities they build on are private.
 *
 * <p>{@link #resolveAppThemeStrength} is the single source of truth for the 0..100% app-wide
 * strength; {@link #applyAppThemeStrength} and {@link #blendLegacySurfaces} blend from the base
 * palette toward the extracted/legacy colors.
 */
final class ArtworkThemeColors {
    private ArtworkThemeColors() {}

    /** App-wide theme at 0% strength: top, mid, bottom, navigation bar. */
    static final int[] BASE_APP_PALETTE = {0xFF000000, 0xFF000000, 0xFF000000, 0xFF1D1D1D};

    /** App-wide theme used when no artwork pixels are available at all. */
    static final int[] FALLBACK_APP_PALETTE = {0xFF1A1A1A, 0xFF121212, 0xFF0C0C0C, 0xFF1D1D1D};

    /**
     * Derives a 4-stop app-wide theme palette from artwork pixels.
     *
     * <p>Pixels are clustered into 36 hue buckets (10 degrees each); colorful pixels
     * ({@code s >= 0.14 && v >= 0.12}) vote with weight {@code 1 + 3 * s} so saturated artwork wins
     * over large neutral areas, and near-white pixels are heavily penalised. If no colorful bucket
     * wins the plain weighted average is used instead.
     *
     * @return {@code {topColor, midColor, bottomColor, navBarColor}}, all opaque
     */
    static int[] extractAppPalette(int[] pixels) {
        if (pixels == null || pixels.length == 0) return FALLBACK_APP_PALETTE.clone();

        final int bucketCount = 36; // 360 / 10
        double[] bucketWeight = new double[bucketCount];
        double[] bucketR = new double[bucketCount];
        double[] bucketG = new double[bucketCount];
        double[] bucketB = new double[bucketCount];
        double allWeight = 0.0;
        double allR = 0.0;
        double allG = 0.0;
        double allB = 0.0;

        float[] hsv = new float[3];
        for (int argb : pixels) {
            int r = (argb >>> 16) & 0xFF;
            int g = (argb >>> 8) & 0xFF;
            int b = argb & 0xFF;
            rgbToHsv(r, g, b, hsv);
            float h = hsv[0];
            float s = hsv[1];
            float v = hsv[2];

            double weight = 1.0 + 3.0 * s;
            // Near-white pixels would otherwise wash the average out to grey.
            if (s < 0.10f && v > 0.90f) weight *= 0.1;

            allWeight += weight;
            allR += r * weight;
            allG += g * weight;
            allB += b * weight;

            if (s >= 0.14f && v >= 0.12f) {
                int bucket = (int) (h / 10f);
                if (bucket < 0) bucket = 0;
                if (bucket >= bucketCount) bucket = bucketCount - 1;
                bucketWeight[bucket] += weight;
                bucketR[bucket] += r * weight;
                bucketG[bucket] += g * weight;
                bucketB[bucket] += b * weight;
            }
        }

        int best = -1;
        double bestWeight = 0.0;
        for (int i = 0; i < bucketCount; i++) {
            if (bucketWeight[i] > bestWeight) {
                bestWeight = bucketWeight[i];
                best = i;
            }
        }

        double winR;
        double winG;
        double winB;
        if (best >= 0 && bestWeight > 0.0) {
            winR = bucketR[best] / bestWeight;
            winG = bucketG[best] / bestWeight;
            winB = bucketB[best] / bestWeight;
        } else {
            if (allWeight <= 0.0) return FALLBACK_APP_PALETTE.clone();
            winR = allR / allWeight;
            winG = allG / allWeight;
            winB = allB / allWeight;
        }

        rgbToHsv(clamp((int) Math.round(winR), 0, 255),
                clamp((int) Math.round(winG), 0, 255),
                clamp((int) Math.round(winB), 0, 255), hsv);
        float h = hsv[0];
        float s = hsv[1];
        float v = hsv[2];

        float topS;
        float topV;
        if (s > 0.08f) {
            topS = clampF(s * 1.25f, 0.38f, 0.78f);
            topV = clampF(v * 0.65f, 0.34f, 0.50f);
        } else {
            // Monochrome artwork: keep it neutral and dark instead of inventing a hue.
            topS = s;
            topV = 0.28f;
        }

        return new int[] {
            hsvToRgb(h, topS, topV),
            hsvToRgb(h, topS * 0.95f, topV * 0.72f),
            hsvToRgb(h, topS * 0.90f, topV * 0.52f),
            hsvToRgb(h, topS * 0.92f, topV * 0.62f)
        };
    }

    /** Linear ARGB interpolation; {@code t} is clamped to {@code 0..1}. */
    static int lerpArgb(int c0, int c1, float t) {
        float f = clampF(t, 0f, 1f);
        int a = Math.round(((c0 >>> 24) & 0xFF) + (((c1 >>> 24) & 0xFF) - ((c0 >>> 24) & 0xFF)) * f);
        int r = Math.round(((c0 >>> 16) & 0xFF) + (((c1 >>> 16) & 0xFF) - ((c0 >>> 16) & 0xFF)) * f);
        int g = Math.round(((c0 >>> 8) & 0xFF) + (((c1 >>> 8) & 0xFF) - ((c0 >>> 8) & 0xFF)) * f);
        int b = Math.round((c0 & 0xFF) + ((c1 & 0xFF) - (c0 & 0xFF)) * f);
        return (clamp(a, 0, 255) << 24) | (clamp(r, 0, 255) << 16)
                | (clamp(g, 0, 255) << 8) | clamp(b, 0, 255);
    }

    /**
     * Blends a derived palette from {@link #BASE_APP_PALETTE} (0%) toward {@code palette} (100%).
     * A {@code null}/short palette falls back to the neutral base so callers never crash.
     */
    static int[] applyAppThemeStrength(int[] palette, int strength) {
        int clamped = clamp(strength, 0, 100);
        float f = clamped / 100f;
        int[] out = new int[4];
        for (int i = 0; i < 4; i++) {
            int target = palette != null && palette.length > i ? palette[i] : BASE_APP_PALETTE[i];
            out[i] = lerpArgb(BASE_APP_PALETTE[i], target, f);
        }
        return out;
    }

    /**
     * Resolves the app-wide theme strength (0..100).
     *
     * <p>A stored {@code app_theme_color_strength} always wins. When it is absent the value derives
     * from the patch configuration: the restored engine defaults to full strength, while the legacy
     * engine keeps the behaviour of its boolean switch ({@code true} -> 100, {@code false}/absent -> 0)
     * so an update never turns the theme on for someone who had it off.
     */
    static int resolveAppThemeStrength(boolean newEngineInstalled, boolean hasStrength,
            int storedStrength, boolean legacyEnabled) {
        if (hasStrength) return clamp(storedStrength, 0, 100);
        if (newEngineInstalled) return 100;
        return legacyEnabled ? 100 : 0;
    }

    /**
     * Blends the legacy engine's full-strength flat/raised surface colours toward the stock dark
     * chrome. 0% returns the {@code {0, 0, 0}} sentinel that tells the engine to paint nothing at all,
     * 100% returns the full-strength colours unchanged.
     *
     * @return {@code {canvasColor, chromeColor, raisedColor}}
     */
    static int[] blendLegacySurfaces(int canvas100, int raised100, int strength) {
        int clamped = clamp(strength, 0, 100);
        if (clamped == 0) return new int[] {0, 0, 0};
        float f = clamped / 100f;
        // Mask the sources opaque so the 0 sentinel cannot leak back in and the callers can rely
        // on opaque roles for every strength above 0%.
        int canvas = lerpArgb(BASE_APP_PALETTE[0], 0xFF000000 | canvas100, f);
        int raised = lerpArgb(BASE_APP_PALETTE[3], 0xFF000000 | raised100, f);
        return new int[] {canvas, mixMidpoint(canvas, raised), raised};
    }

    /** Per-channel midpoint of two opaque colours (matches the engine's chrome role). */
    private static int mixMidpoint(int a, int b) {
        int r = ((((a >>> 16) & 0xFF) + ((b >>> 16) & 0xFF)) >> 1) << 16;
        int g = ((((a >>> 8) & 0xFF) + ((b >>> 8) & 0xFF)) >> 1) << 8;
        int bl = (((a & 0xFF) + (b & 0xFF)) >> 1);
        return 0xFF000000 | r | g | bl;
    }

    /**
     * True for the app's own flat dark chrome: fully opaque, all channels {@code <= 0x28} and a
     * spread of at most 10. Used to decide whether a surface still needs a theme wash.
     */
    static boolean isDarkNeutralSurface(int argb) {
        if (((argb >>> 24) & 0xFF) != 255) return false;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        return max <= 0x28 && (max - min) <= 10;
    }

    private static int clamp(int value, int min, int max) {
        return value < min ? min : Math.min(value, max);
    }

    private static float clampF(float value, float min, float max) {
        return value < min ? min : Math.min(value, max);
    }

    /** RGB (0..255) to HSV (hue 0..360, saturation/value 0..1). */
    private static void rgbToHsv(int r, int g, int b, float[] out) {
        float rf = r / 255f;
        float gf = g / 255f;
        float bf = b / 255f;
        float max = Math.max(rf, Math.max(gf, bf));
        float min = Math.min(rf, Math.min(gf, bf));
        float delta = max - min;

        float hue = 0f;
        if (delta > 1e-6f) {
            if (max == rf) {
                hue = 60f * (((gf - bf) / delta) % 6f);
            } else if (max == gf) {
                hue = 60f * (((bf - rf) / delta) + 2f);
            } else {
                hue = 60f * (((rf - gf) / delta) + 4f);
            }
        }
        if (hue < 0f) hue += 360f;
        out[0] = hue;
        out[1] = max <= 0f ? 0f : delta / max;
        out[2] = max;
    }

    /** HSV (hue 0..360, saturation/value 0..1) to opaque ARGB. */
    private static int hsvToRgb(float h, float s, float v) {
        float hue = ((h % 360f) + 360f) % 360f;
        float sat = clampF(s, 0f, 1f);
        float val = clampF(v, 0f, 1f);

        float c = val * sat;
        float x = c * (1f - Math.abs((hue / 60f) % 2f - 1f));
        float m = val - c;
        float rf;
        float gf;
        float bf;
        switch ((int) (hue / 60f) % 6) {
            case 0:
                rf = c; gf = x; bf = 0f;
                break;
            case 1:
                rf = x; gf = c; bf = 0f;
                break;
            case 2:
                rf = 0f; gf = c; bf = x;
                break;
            case 3:
                rf = 0f; gf = x; bf = c;
                break;
            case 4:
                rf = x; gf = 0f; bf = c;
                break;
            default:
                rf = c; gf = 0f; bf = x;
                break;
        }
        int r = clamp(Math.round((rf + m) * 255f), 0, 255);
        int g = clamp(Math.round((gf + m) * 255f), 0, 255);
        int b = clamp(Math.round((bf + m) * 255f), 0, 255);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
