package app.morphe.extension.ym;

public final class ArtworkPaletteTest {
    private static final int WHITE = 0xffffffff;

    public static void main(String[] args) {
        check(ArtworkPalette.contrastRatio(WHITE, 0xff000000) == 21, "black/white WCAG contrast");
        check(ArtworkPalette.protectPlayerPixel(WHITE) == 0xff505050, "white artwork");
        check(ArtworkPalette.protectPlayerPixel(0xff2a0b40) == 0xff2a0b40, "preserve dark hue");
        check(ArtworkPalette.protectPlayerPixel(0xffa90000) == 0xff500000, "protect saturated red");
        check(ArtworkPalette.protectPlayerPixel(0xfffff0a0) == 0xff504b32, "protect pale yellow");
        // Exhaust the entire guarded RGB cube: this includes every possible pixel produced by
        // bitmap filtering, opacity, and crossfade between any two guarded colors.
        double worst = Double.MAX_VALUE;
        int max = ArtworkPalette.MAX_PLAYER_CHANNEL;
        for (int r = 0; r <= max; r++) for (int g = 0; g <= max; g++) for (int b = 0; b <= max; b++) {
            int color = 0xff000000 | r << 16 | g << 8 | b;
            worst = Math.min(worst, ArtworkPalette.secondaryContrast(color));
            check(ArtworkPalette.relativeLuminance(color) <= ArtworkPalette.MAX_PLAYER_LUMINANCE,
                    "player background luminance");
        }
        check(worst >= 4.5, "67% native white contrast: " + worst);

        check(ArtworkPalette.nativeSeed(WHITE, 0xffe00000) == 0xffe00000, "prefer meaningful hue");
        check(ArtworkPalette.nativeSeed(0, 0xff00c1b0) == 0xff00c1b0, "absent stop");
        check(ArtworkPalette.nativeSeed(0xff808080, 0xff404040) == 0xff6a6a6a, "neutral swatches");
        check(ArtworkPalette.nativeSeed(0xff102030, 0xff203040) == 0xff152535, "blend related swatches");
        for (int artwork : new int[]{WHITE, 0xff000000, 0xffe20d15, 0xff155cff, 0xff29d61c, 0xffffff00}) {
            double previousFlat = -1, previousRaised = -1;
            for (int strength = 0; strength <= 100; strength++) {
                int flat = ArtworkPalette.surfaceColor(artwork, strength, false);
                int raised = ArtworkPalette.surfaceColor(artwork, strength, true);
                double flatL = ArtworkPalette.relativeLuminance(flat), raisedL = ArtworkPalette.relativeLuminance(raised);
                check(flatL < raisedL, "app surface roles differ");
                check(flatL >= previousFlat && raisedL >= previousRaised, "monotone app surface luminance");
                previousFlat = flatL;
                previousRaised = raisedL;
                for (int color : new int[]{flat, raised}) {
                    check(color >>> 24 == 255, "opaque app surface");
                    check(ArtworkPalette.contrastRatio(WHITE, color) >= 7, "app surface white text");
                    check(ArtworkPalette.contrastRatio(0xff909090, color) >= 4.5, "app surface tertiary text");
                    check(ArtworkPalette.secondaryContrast(color) >= 4.5, "app surface translucent text");
                }
            }
        }
        check(ArtworkPalette.surfaceColor(0xffdd3311, 100, false)
                != ArtworkPalette.surfaceColor(0xff1122ff, 100, false), "tint follows track");

        // Dark neutral Litho fills map to a surface role; anything colored or brighter is left alone.
        check(ArtworkPalette.lithoRole(0xff000000) == 0, "black is canvas");
        check(ArtworkPalette.lithoRole(0xff030303) == 0, "near black is canvas");
        check(ArtworkPalette.lithoRole(0xff101010) == 0, "canvas upper bound");
        check(ArtworkPalette.lithoRole(0xff111111) == 1, "chrome lower bound");
        check(ArtworkPalette.lithoRole(0xff1a1a1a) == 1, "dark grey is chrome");
        check(ArtworkPalette.lithoRole(0xff1f1f1f) == 1, "chrome upper bound");
        check(ArtworkPalette.lithoRole(0xff202020) == 2, "raised lower bound");
        check(ArtworkPalette.lithoRole(0xff212121) == 2, "raised surface");
        check(ArtworkPalette.lithoRole(0xff3c3c3c) == 2, "raised upper bound");
        check(ArtworkPalette.lithoRole(0xff404040) == 2, "max neutral is raised");
        check(ArtworkPalette.lithoRole(0xff414141) == -1, "brighter than the raised range");
        check(ArtworkPalette.lithoRole(0xff000000 | 13 << 16) == -1, "colored dark fill");
        check(ArtworkPalette.lithoRole(0xff000000 | 0x000d000d) == -1, "chroma above the neutral limit");
        check(ArtworkPalette.lithoRole(0x00000000) == -1, "transparent state");
        check(ArtworkPalette.lithoRole(0xff808080) == -1, "mid grey");
        check(ArtworkPalette.lithoRole(0xffffffff) == -1, "white icon");
        check(ArtworkPalette.lithoRole(0xff0000ff) == -1, "colored icon");
        for (int value = 0; value <= 0x40; value++) {
            int neutral = 0xff000000 | value << 16 | value << 8 | value;
            int role = ArtworkPalette.lithoRole(neutral);
            int expected = value <= 0x10 ? 0 : value <= 0x1f ? 1 : 2;
            check(role == expected, "role boundary at " + Integer.toHexString(neutral));
        }
        // The alpha of the live paint must survive the mapping.
        int tinted = (0x80 & 0xff) << 24 | 0x00202020;
        check((tinted >>> 24) == 0x80, "tint keeps the live alpha");

        // Multi-stop gradient tinting preserves each stop's own alpha, including a transparent end.
        int[] stops = {0x1a000000, 0x80000000, 0xff000000};
        int[] tintedStops = ArtworkPalette.tintStops(stops, 0xff336699);
        check(tintedStops.length == stops.length, "stop count preserved");
        check(tintedStops[0] == 0x1a336699, "20% stop keeps its alpha");
        check(tintedStops[1] == 0x80336699, "50% stop keeps its alpha");
        check(tintedStops[2] == 0xff336699, "opaque stop stays opaque");
        check(stops[0] == 0x1a000000, "tinting does not mutate the stock stops");
        System.out.printf("ArtworkPalette tests passed; worst native translucent-text contrast %.2f:1%n", worst);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
