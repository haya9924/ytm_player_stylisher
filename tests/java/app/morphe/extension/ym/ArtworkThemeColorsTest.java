package app.morphe.extension.ym;

import java.util.Arrays;

/**
 * Pure-JVM checks for {@link ArtworkThemeColors}. No Android dependencies, no randomness.
 */
public final class ArtworkThemeColorsTest {
    public static void main(String[] args) {
        extractAppPalette();
        applyAppThemeStrength();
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
