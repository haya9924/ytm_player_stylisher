package app.morphe.extension.ym;

import java.util.Arrays;

/**
 * Pure-JVM checks for {@link ArtworkThemeColors}. No Android dependencies, no randomness.
 */
public final class ArtworkThemeColorsTest {
    public static void main(String[] args) {
        extractAppPalette();
        applyAppThemeStrength();
        resolveAppThemeStrength();
        blendLegacySurfaces();
        lerpArgb();
        isDarkNeutralSurface();
        System.out.println("ArtworkThemeColors tests passed");
    }

    private static void extractAppPalette() {
        int[] fallback = ArtworkThemeColors.FALLBACK_APP_PALETTE;
        check(ArtworkThemeColors.extractAppPalette(null).length == 4, "null input yields 4 stops");
        int[] empty = ArtworkThemeColors.extractAppPalette(new int[0]);
        check(Arrays.equals(empty, fallback), "empty input equals the fallback palette");
        check(empty != fallback, "fallback palette must be copied, not aliased");
        for (int stop : empty) check(a(stop) == 0xFF, "fallback stop is opaque: " + hex(stop));
        empty[0] = 0xFFFFFFFF;
        check(ArtworkThemeColors.extractAppPalette(null)[0] == fallback[0],
                "mutating the result must not corrupt the fallback constant");
        check(Arrays.equals(fallback, new int[]{0xFF1A1A1A, 0xFF121212, 0xFF0C0C0C, 0xFF1D1D1D}),
                "fallback constant values stay untouched");

        // Mostly saturated red with a little white: the red bucket wins.
        int[] redCover = new int[64];
        Arrays.fill(redCover, 0xFFD01010);
        for (int i = 0; i < 8; i++) redCover[i] = 0xFFFFFFFF;
        int[] red = ArtworkThemeColors.extractAppPalette(redCover);
        check(red.length == 4, "red cover yields 4 stops");
        for (int stop : red) {
            check(a(stop) == 0xFF, "red stop is opaque: " + hex(stop));
            check(r(stop) > g(stop) && r(stop) > b(stop), "red stop keeps a red hue: " + hex(stop));
        }
        check(value(red[0]) > value(red[1]) && value(red[1]) > value(red[2]),
                "red stops darken top -> mid -> bottom: " + hex(red[0]) + " " + hex(red[1]) + " " + hex(red[2]));

        // Grey / monochrome cover: neutral stops, no invented hue.
        int[] greyCover = new int[64];
        Arrays.fill(greyCover, 0xFF303030);
        for (int i = 0; i < 32; i++) greyCover[i] = 0xFFB0B0B0;
        int[] neutral = ArtworkThemeColors.extractAppPalette(greyCover);
        for (int stop : neutral) {
            check(a(stop) == 0xFF, "neutral stop is opaque: " + hex(stop));
            int max = maxChannel(stop);
            check(saturation(stop) <= 0.08f, "monochrome stop stays neutral: " + hex(stop));
            check(max == 0 || max - minChannel(stop) <= 0.12 * max,
                    "monochrome stop has no chroma spread: " + hex(stop));
        }
    }

    private static void applyAppThemeStrength() {
        int[] base = ArtworkThemeColors.BASE_APP_PALETTE;
        int[] target = {0xFF102030, 0xFF405060, 0xFF708090, 0xFFA0B0C0};

        check(Arrays.equals(ArtworkThemeColors.applyAppThemeStrength(target, 0), base),
                "0% returns the exact base palette");
        check(Arrays.equals(ArtworkThemeColors.applyAppThemeStrength(target, 100), target),
                "100% returns the exact target palette");
        check(Arrays.equals(ArtworkThemeColors.applyAppThemeStrength(target, -20), base),
                "-20 clamps to the base palette");
        check(Arrays.equals(ArtworkThemeColors.applyAppThemeStrength(target, 140), target),
                "140 clamps to the target palette");

        int[] half = ArtworkThemeColors.applyAppThemeStrength(target, 50);
        for (int i = 0; i < 4; i++) {
            checkMid(a(half[i]), a(base[i]), a(target[i]), "50% alpha stop " + i);
            checkMid(r(half[i]), r(base[i]), r(target[i]), "50% red stop " + i);
            checkMid(g(half[i]), g(base[i]), g(target[i]), "50% green stop " + i);
            checkMid(b(half[i]), b(base[i]), b(target[i]), "50% blue stop " + i);
        }

        check(Arrays.equals(ArtworkThemeColors.applyAppThemeStrength(null, 100), base),
                "null palette falls back to the base palette");
        int[] shortPalette = {0xFF112233, 0xFF445566};
        int[] shortOut = ArtworkThemeColors.applyAppThemeStrength(shortPalette, 100);
        check(shortOut.length == 4, "short palette still yields 4 stops");
        check(shortOut[0] == 0xFF112233 && shortOut[1] == 0xFF445566,
                "short palette keeps its available stops");
        check(shortOut[2] == base[2] && shortOut[3] == base[3],
                "short palette fills the missing stops from base");
        check(Arrays.equals(ArtworkThemeColors.applyAppThemeStrength(shortPalette, 0), base),
                "short palette at 0% is the base palette");
    }

    private static void resolveAppThemeStrength() {
        // A stored preference always wins, whichever engine is installed.
        check(ArtworkThemeColors.resolveAppThemeStrength(false, true, 40, false) == 40,
                "stored strength wins for the legacy engine");
        check(ArtworkThemeColors.resolveAppThemeStrength(true, true, 40, false) == 40,
                "stored strength wins for the restored engine");
        check(ArtworkThemeColors.resolveAppThemeStrength(true, true, 140, false) == 100,
                "stored strength above 100 clamps to 100");
        check(ArtworkThemeColors.resolveAppThemeStrength(false, true, 140, false) == 100,
                "stored strength above 100 clamps to 100 for the legacy engine");
        check(ArtworkThemeColors.resolveAppThemeStrength(false, true, -5, false) == 0,
                "stored strength below 0 clamps to 0");
        check(ArtworkThemeColors.resolveAppThemeStrength(true, true, -5, true) == 0,
                "stored strength below 0 clamps to 0 for the restored engine");

        // Absent preference derives from the patch configuration.
        check(ArtworkThemeColors.resolveAppThemeStrength(true, false, 0, false) == 100,
                "absent strength + new engine defaults to full strength");
        check(ArtworkThemeColors.resolveAppThemeStrength(true, false, 0, true) == 100,
                "absent strength + new engine is full strength even with the legacy switch on");
        check(ArtworkThemeColors.resolveAppThemeStrength(false, false, 0, true) == 100,
                "absent strength + legacy engine with its switch on is full strength");
        check(ArtworkThemeColors.resolveAppThemeStrength(false, false, 0, false) == 0,
                "absent strength + legacy engine with its switch off stays off");
    }

    private static void blendLegacySurfaces() {
        int canvas100 = 0xFF123456;
        int raised100 = 0xFF3A3A3A;

        // 0% is the sentinel that makes the engine paint nothing at all.
        check(Arrays.equals(ArtworkThemeColors.blendLegacySurfaces(canvas100, raised100, 0),
                new int[]{0, 0, 0}), "0% returns the paint-nothing sentinel");
        check(Arrays.equals(ArtworkThemeColors.blendLegacySurfaces(canvas100, raised100, -30),
                new int[]{0, 0, 0}), "negative strength clamps to the paint-nothing sentinel");

        int[] full = ArtworkThemeColors.blendLegacySurfaces(canvas100, raised100, 100);
        check(full.length == 3, "blend yields canvas/chrome/raised");
        check(full[0] == canvas100, "100% keeps the canvas colour unchanged: " + hex(full[0]));
        check(full[2] == raised100, "100% keeps the raised colour unchanged: " + hex(full[2]));
        check(full[1] == expectedMidpoint(canvas100, raised100),
                "100% chrome is the per-channel midpoint: " + hex(full[1]));
        check(Arrays.equals(ArtworkThemeColors.blendLegacySurfaces(canvas100, raised100, 140), full),
                "140 clamps to the full-strength blend");

        int baseCanvas = ArtworkThemeColors.BASE_APP_PALETTE[0];
        int baseRaised = ArtworkThemeColors.BASE_APP_PALETTE[3];
        int canvasMid = ArtworkThemeColors.lerpArgb(baseCanvas, canvas100, 0.5f);
        int raisedMid = ArtworkThemeColors.lerpArgb(baseRaised, raised100, 0.5f);
        int[] half = ArtworkThemeColors.blendLegacySurfaces(canvas100, raised100, 50);
        checkNear(r(half[0]), r(canvasMid), "50% canvas red");
        checkNear(g(half[0]), g(canvasMid), "50% canvas green");
        checkNear(b(half[0]), b(canvasMid), "50% canvas blue");
        checkNear(r(half[2]), r(raisedMid), "50% raised red");
        checkNear(g(half[2]), g(raisedMid), "50% raised green");
        checkNear(b(half[2]), b(raisedMid), "50% raised blue");
        check(half[0] != half[2], "50% canvas and raised stay distinct: "
                + hex(half[0]) + " " + hex(half[2]));

        for (int strength : new int[]{1, 50}) {
            for (int color : ArtworkThemeColors.blendLegacySurfaces(canvas100, raised100, strength)) {
                check(a(color) == 0xFF, strength + "% blend keeps alpha at 0xFF: " + hex(color));
            }
        }

        // Role ordering: canvas < chrome (midpoint) < raised, all pairwise distinct.
        for (int strength : new int[]{1, 25, 50, 75, 100}) {
            int[] out = ArtworkThemeColors.blendLegacySurfaces(canvas100, raised100, strength);
            check(out[0] != out[1] && out[1] != out[2] && out[0] != out[2],
                    strength + "% roles are pairwise distinct: "
                            + hex(out[0]) + " " + hex(out[1]) + " " + hex(out[2]));
            double lc = luminance(out[0]);
            double lch = luminance(out[1]);
            double lr = luminance(out[2]);
            check(lc < lch && lch < lr, strength + "% luminance rises canvas < chrome < raised: "
                    + lc + " " + lch + " " + lr);
        }

        // Monotonic approach to the full-strength colours, so dragging the slider never jumps.
        int previousCanvas = 0; // the canvas starts from opaque black, so every channel only rises
        int previousRaisedDistance = Integer.MAX_VALUE;
        for (int strength = 1; strength <= 100; strength++) {
            int[] out = ArtworkThemeColors.blendLegacySurfaces(canvas100, raised100, strength);
            int canvas = out[0] & 0x00FFFFFF;
            check(canvas >= previousCanvas, "canvas only brightens towards 100% at " + strength + "%");
            previousCanvas = canvas;
            // The raised role starts at 0xFF1D1D1D, so check it only moves closer to its target.
            int distance = Math.abs(r(out[2]) - r(raised100)) + Math.abs(g(out[2]) - g(raised100))
                    + Math.abs(b(out[2]) - b(raised100));
            check(distance <= previousRaisedDistance,
                    "raised approaches its target at " + strength + "%");
            previousRaisedDistance = distance;
        }
        check(previousRaisedDistance == 0, "100% lands exactly on the raised target");

        // A near-black source must stay opaque black at 1%, never collapse into the 0 sentinel.
        int[] dark = ArtworkThemeColors.blendLegacySurfaces(0xFF080808, 0xFF202020, 1);
        check(dark[0] == 0xFF000000 && dark[2] != 0, "1% of a dark source stays opaque: "
                + hex(dark[0]) + " " + hex(dark[2]));
        int[] unset = ArtworkThemeColors.blendLegacySurfaces(0x00112233, 0x00445566, 100);
        check(a(unset[0]) == 0xFF && a(unset[2]) == 0xFF,
                "transparent inputs are forced opaque so the sentinel cannot leak back");
    }

    private static void lerpArgb() {
        int c0 = 0xFF102030;
        int c1 = 0xFFA0B0C0;
        check(ArtworkThemeColors.lerpArgb(c0, c1, 0f) == c0, "lerp t=0 returns c0");
        check(ArtworkThemeColors.lerpArgb(c0, c1, 1f) == c1, "lerp t=1 returns c1");
        check(ArtworkThemeColors.lerpArgb(c0, c1, -1f) == c0, "lerp t=-1 clamps to c0");
        check(ArtworkThemeColors.lerpArgb(c0, c1, 2f) == c1, "lerp t=2 clamps to c1");

        int mid = ArtworkThemeColors.lerpArgb(0x00112233, 0xFFAABBCC, 0.5f);
        checkMid(a(mid), 0x00, 0xFF, "lerp midpoint alpha");
        checkMid(r(mid), 0x11, 0xAA, "lerp midpoint red");
        checkMid(g(mid), 0x22, 0xBB, "lerp midpoint green");
        checkMid(b(mid), 0x33, 0xCC, "lerp midpoint blue");
    }

    private static void isDarkNeutralSurface() {
        check(ArtworkThemeColors.isDarkNeutralSurface(0xFF000000), "black is a dark neutral surface");
        check(ArtworkThemeColors.isDarkNeutralSurface(0xFF1D1D1D), "0x1D1D1D is a dark neutral surface");
        check(ArtworkThemeColors.isDarkNeutralSurface(0xFF282828), "0x282828 is the max dark neutral surface");
        check(!ArtworkThemeColors.isDarkNeutralSurface(0x80101010), "translucent surfaces are rejected");
        check(!ArtworkThemeColors.isDarkNeutralSurface(0xFF292929), "0x292929 exceeds the 0x28 cap");
        check(!ArtworkThemeColors.isDarkNeutralSurface(0xFFFFFFFF), "white is not a dark surface");
        check(!ArtworkThemeColors.isDarkNeutralSurface(0xFF200808), "chromatic dark surfaces are rejected");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void checkMid(int actual, int from, int to, String message) {
        double mid = (from + to) / 2.0;
        if (Math.abs(actual - mid) > 1.0) {
            throw new AssertionError(message + ": " + actual + " vs midpoint " + mid);
        }
    }

    private static void checkNear(int actual, int expected, String message) {
        if (Math.abs(actual - expected) > 1) {
            throw new AssertionError(message + ": " + actual + " vs " + expected);
        }
    }

    /** Per-channel midpoint computed independently of the production helper. */
    private static int expectedMidpoint(int a, int b) {
        int r = ((((a >>> 16) & 0xFF) + ((b >>> 16) & 0xFF)) >> 1) << 16;
        int g = ((((a >>> 8) & 0xFF) + ((b >>> 8) & 0xFF)) >> 1) << 8;
        int bl = ((a & 0xFF) + (b & 0xFF)) >> 1;
        return 0xFF000000 | r | g | bl;
    }

    /** Rec. 709 luminance on the 0..255 scale, for role ordering checks. */
    private static double luminance(int argb) {
        return 0.2126 * r(argb) + 0.7152 * g(argb) + 0.0722 * b(argb);
    }

    private static int a(int argb) {
        return (argb >>> 24) & 0xFF;
    }

    private static int r(int argb) {
        return (argb >>> 16) & 0xFF;
    }

    private static int g(int argb) {
        return (argb >>> 8) & 0xFF;
    }

    private static int b(int argb) {
        return argb & 0xFF;
    }

    private static int maxChannel(int argb) {
        return Math.max(r(argb), Math.max(g(argb), b(argb)));
    }

    private static int minChannel(int argb) {
        return Math.min(r(argb), Math.min(g(argb), b(argb)));
    }

    private static float value(int argb) {
        return maxChannel(argb) / 255f;
    }

    private static float saturation(int argb) {
        int max = maxChannel(argb);
        return max == 0 ? 0f : (max - minChannel(argb)) / (float) max;
    }

    private static String hex(int argb) {
        return "0x" + Integer.toHexString(argb).toUpperCase();
    }
}
