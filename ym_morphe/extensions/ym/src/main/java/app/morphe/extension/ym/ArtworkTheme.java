package app.morphe.extension.ym;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Window;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** Process-local palette for the currently playing item. Views/drawables are never retained. */
public final class ArtworkTheme {
    static final String ENABLED = "artwork_app_theme";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final WeakHashMap<Drawable, Boolean> SURFACES = new WeakHashMap<>();
    private static final WeakHashMap<Drawable, Integer> LITHO_TINTS = new WeakHashMap<>();
    private static final WeakHashMap<Activity, WindowStock> ACTIVITIES = new WeakHashMap<>();
    private static final SharedPreferences.OnSharedPreferenceChangeListener PREFERENCE_LISTENER =
            (preferences, key) -> {
                if (key == null
                        || GradientSettingsActivity.APP_THEME_STRENGTH.equals(key)
                        || ENABLED.equals(key)) {
                    applyPreference(preferences);
                }
            };
    private static final Runnable APPLY = ArtworkTheme::apply;
    private static SharedPreferences preferences;
    private static Context appContext;
    private static boolean lifecycleRegistered;
    private static boolean pending;
    private static int strength;
    private static boolean hasArtwork;
    private static int first;
    private static int second;
    private static WeakReference<Object> playbackLoader = new WeakReference<>(null);
    private static WeakReference<Bitmap> sampled = new WeakReference<>(null);
    private static int sampledGeneration;
    private static int sampledSeed;
    private static boolean metadataArtwork;
    private static Bitmap albumTile;
    private static final int TILE_SIZE = 32;
    private static int canvas;
    private static int chrome;
    private static int raised;

    /** The colors a window had before the theme replaced them, so they can be restored. */
    private static final class WindowStock {
        Drawable background;
        boolean wrapped;
        int statusBar = Integer.MIN_VALUE;
        int navigationBar = Integer.MIN_VALUE;
    }

    private static final Application.ActivityLifecycleCallbacks LIFECYCLE =
            new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityCreated(Activity activity, Bundle state) {
                    if (themeable(activity)) putActivity(activity);
                }

                @Override public void onActivityStarted(Activity activity) {}
                @Override public void onActivityPaused(Activity activity) {}
                @Override public void onActivityStopped(Activity activity) {}
                @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}

                @Override public void onActivityResumed(Activity activity) {
                    if (!themeable(activity)) return;
                    putActivity(activity);
                    // A new Activity needs the current palette even when the colors did not change.
                    scheduleApply();
                }

                @Override public void onActivityDestroyed(Activity activity) {
                    synchronized (ArtworkTheme.class) { ACTIVITIES.remove(activity); }
                }
            };

    private ArtworkTheme() {}

    /** Application startup hook. Keep the preference listener alive for this process. */
    public static synchronized void initialize(Context context) {
        Context application = context.getApplicationContext();
        appContext = application;
        if (preferences == null) {
            preferences = application.getSharedPreferences(GradientSettingsActivity.PREFS, Context.MODE_PRIVATE);
            preferences.registerOnSharedPreferenceChangeListener(PREFERENCE_LISTENER);
            applyPreference(preferences);
        }
        if (!lifecycleRegistered && application instanceof Application) {
            lifecycleRegistered = true;
            ((Application) application).registerActivityLifecycleCallbacks(LIFECYCLE);
        }
    }

    // Called by the same publisher that delivers the album palette to the native player.
    public static synchronized void onNativePalette(int primary, int secondary) {
        if (hasArtwork && primary == first && secondary == second) return;
        first = primary;
        second = secondary;
        hasArtwork = true;
        scheduleApply();
    }

    public static synchronized void onNativePaletteUnavailable() {
        if (!hasArtwork) return;
        hasArtwork = false;
        scheduleApply();
    }

    public static synchronized void bindPlaybackArtwork(Object loader) {
        if (loader == playbackLoader.get()) return;
        playbackLoader = new WeakReference<>(loader);
        clearSampledArtwork();
        hasArtwork = false;
    }

    public static synchronized void onPlaybackArtwork(Object loader, Bitmap large, Bitmap small) {
        if (Looper.myLooper() != Looper.getMainLooper() || loader != playbackLoader.get()) return;
        boolean largeUsable = usable(large);
        boolean smallUsable = usable(small);
        if (!largeUsable && !smallUsable) {
            clearSampledArtwork();
            return;
        }
        Bitmap preferred = smallUsable ? small : large;
        if (sampleArtwork(preferred)) {
            metadataArtwork = true;
            return;
        }
        Bitmap other = preferred == large ? small : large;
        if (other != preferred && usable(other) && sampleArtwork(other)) {
            metadataArtwork = true;
            return;
        }
        clearSampledArtwork();
    }

    /** Full-player callback uses the host's current artwork, never a nearby pager item. */
    public static synchronized void onPlayerArtwork(Bitmap bitmap) {
        if (Looper.myLooper() != Looper.getMainLooper() || metadataArtwork) return;
        // A null or unusable frame is transient on teardown; keep the last valid tile.
        // A failed sample of a real bitmap must not leave the stale tile behind.
        if (!usable(bitmap)) return;
        if (!sampleArtwork(bitmap)) clearSampledArtwork();
    }

    /** Drop the sampled tile only; the native palette stays valid until its owner replaces it. */
    private static void clearSampledArtwork() {
        metadataArtwork = false;
        albumTile = null;
        sampled.clear();
        sampledGeneration = 0;
        sampledSeed = 0;
        // The blurred player backdrop is derived from the same artwork, so it must not outlive it.
        ArtworkGradientView.dropCachedPlaybackArtwork();
        scheduleApply();
    }

    private static boolean usable(Bitmap bitmap) {
        return bitmap != null && !bitmap.isRecycled() && bitmap.getWidth() >= 8 && bitmap.getHeight() >= 8;
    }

    private static boolean sampleArtwork(Bitmap bitmap) {
        int generation = bitmap.getGenerationId();
        if (bitmap == sampled.get() && generation == sampledGeneration && albumTile != null) return true;
        Bitmap source = bitmap;
        try {
            if (bitmap.getConfig() == Bitmap.Config.HARDWARE) {
                if ((long) bitmap.getWidth() * bitmap.getHeight() > 4_000_000L) return false;
                source = bitmap.copy(Bitmap.Config.ARGB_8888, false);
                if (source == null) return false;
            }
            Bitmap tile = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(tile);
            canvas.drawBitmap(source, null, new Rect(0, 0, TILE_SIZE, TILE_SIZE), new Paint(Paint.FILTER_BITMAP_FLAG));
            int[] pixels = new int[TILE_SIZE * TILE_SIZE];
            tile.getPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE);
            int seed = ArtworkPalette.imageSeed(pixels);
            if (seed == 0) return false;
            if (AppThemeController.installed() && appContext != null) {
                AppThemeController.updatePalette(appContext, ArtworkThemeColors.extractAppPalette(pixels));
            }
            int[] soft = ArtworkBlur.blur(pixels, TILE_SIZE, 4, 3);
            for (int i = 0; i < soft.length; i++) soft[i] = ArtworkPalette.protectPlayerPixel(soft[i]);
            tile.setPixels(soft, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE);
            sampled = new WeakReference<>(bitmap);
            sampledGeneration = generation;
            albumTile = tile;
            sampledSeed = seed;
            scheduleApply();
            return true;
        } catch (RuntimeException ignored) {
            return false;
        } finally {
            if (source != null && source != bitmap) source.recycle();
        }
    }

    static synchronized Bitmap playbackTile() { return albumTile; }

    /** Current app-wide theme strength (0..100) for the legacy engine. Read-only. */
    static int getStrength(Context context) {
        if (context == null) return 0;
        return readStrength(context.getSharedPreferences(GradientSettingsActivity.PREFS, Context.MODE_PRIVATE));
    }

    /**
     * Resolves the strength without ever writing back: a stored {@code app_theme_color_strength}
     * wins, otherwise the legacy boolean switch decides (on -> 100, off/absent -> 0), so an update
     * never enables the theme for someone who had it off.
     */
    private static int readStrength(SharedPreferences preferences) {
        try {
            if (preferences.contains(GradientSettingsActivity.APP_THEME_STRENGTH)) {
                return ArtworkThemeColors.resolveAppThemeStrength(false, true,
                        preferences.getInt(GradientSettingsActivity.APP_THEME_STRENGTH, 0), false);
            }
            boolean legacy = preferences.getBoolean(ENABLED, false);
            return ArtworkThemeColors.resolveAppThemeStrength(false, false, 0, legacy);
        } catch (ClassCastException ignored) {
            // A corrupted value must not crash startup; behave as if it were absent.
            return 0;
        }
    }

    private static synchronized void applyPreference(SharedPreferences preferences) {
        int next = readStrength(preferences);
        if (strength == next) return;
        strength = next;
        scheduleApply();
    }

    private static void scheduleApply() {
        if (pending) return;
        pending = true;
        MAIN.post(APPLY);
    }

    private static void apply() {
        int seed = 0;
        boolean active;
        int appliedStrength;
        synchronized (ArtworkTheme.class) {
            pending = false;
            appliedStrength = strength;
            active = !AppThemeController.installed() && appliedStrength > 0 && (albumTile != null || hasArtwork);
            if (active) seed = albumTile != null ? sampledSeed : ArtworkPalette.nativeSeed(first, second);
        }
        int base = 0;
        int upper = 0;
        int bar = 0;
        if (active) {
            int[] blended = ArtworkThemeColors.blendLegacySurfaces(
                    ArtworkPalette.surfaceColor(seed, 100, false),
                    ArtworkPalette.surfaceColor(seed, 100, true),
                    appliedStrength);
            base = blended[0];
            bar = blended[1];
            upper = blended[2];
        }
        boolean changed = base != canvas || upper != raised || bar != chrome;
        canvas = base;
        raised = upper;
        chrome = bar;
        if (changed) {
            // Drawables in a hardware display list must invalidate their owning View on change.
            // Snapshot first: invalidating a callback must not interrupt weak-map iteration.
            for (Drawable drawable : SURFACES.keySet().toArray(new Drawable[0])) {
                if (drawable != null) drawable.invalidateSelf();
            }
        }
        applyActivityWindows(active);
    }

    // Main-thread drawing only. 0 denotes that the stock drawable should draw unchanged.
    static int color(Drawable owner, int role) {
        track(owner);
        return role == 0 ? canvas : role == 1 ? chrome : raised;
    }

    private static void track(Drawable owner) {
        if (!SURFACES.containsKey(owner)) SURFACES.put(owner, Boolean.TRUE);
    }

    /** The known dark neutral Litho fills; do not touch the transparent pressed/focused state. */
    public static void updateLithoPaint(Drawable owner, Paint paint, int original) {
        if (Looper.myLooper() != Looper.getMainLooper()) return;
        int live = paint.getColor();
        Integer previous = LITHO_TINTS.get(owner);
        int role = ArtworkPalette.lithoRole(original);
        if (role < 0) {
            // A colored or translucent state is not one of our surfaces: restore the untouched paint.
            if (previous != null) {
                LITHO_TINTS.remove(owner);
                int restored = (live & 0xff000000) | (original & 0xffffff);
                if (restored != live) paint.setColor(restored);
            }
            return;
        }
        // Only the paint of this fill, or of a tint we installed, may be changed.
        if ((live >>> 24) == 0 || ((live & 0xffffff) != (original & 0xffffff)
                && (previous == null || (live & 0xffffff) != (previous & 0xffffff)))) return;
        // Track the fill even while the theme is off, so enabling it invalidates this drawable.
        track(owner);
        int next = role == 0 ? canvas : role == 1 ? chrome : raised;
        if (next == 0) {
            if (previous != null) {
                LITHO_TINTS.remove(owner);
                int restored = (live & 0xff000000) | (original & 0xffffff);
                if (restored != live) paint.setColor(restored);
            }
            return;
        }
        if (previous == null || previous != next) LITHO_TINTS.put(owner, next);
        // Preserve the alpha the host set for the current state (for example a pressed fill).
        int tinted = (live & 0xff000000) | (next & 0xffffff);
        if (tinted != live) paint.setColor(tinted);
    }

    /** Preserve transparent native states while protecting visible white player controls. */
    public static int readablePlayerBackground(int color) {
        return (color & 0xff000000) | (ArtworkPalette.protectPlayerPixel(color) & 0xffffff);
    }

    public static void protectPlayerStops(int[] colors) {
        for (int i = 0; i < colors.length; i++) {
            colors[i] = readablePlayerBackground(colors[i]);
        }
    }

    /** Wrap a runtime background assignment so the palette still reaches it.
     * A transparent stock strip is installed as-is so player sheets stay transparent. */
    public static void applySurfaceBackground(View view, int stockColor, int role) {
        if (view == null) return;
        if ((stockColor >>> 24) == 0) {
            Drawable current = view.getBackground();
            if (current instanceof ColorDrawable && ((ColorDrawable) current).getColor() == stockColor) return;
            view.setBackground(new ColorDrawable(stockColor));
            return;
        }
        Drawable current = view.getBackground();
        if (current instanceof ArtworkSurfaceDrawable
                && ((ArtworkSurfaceDrawable) current).matches(stockColor, role)) return;
        view.setBackground(background(new ColorDrawable(stockColor), role));
    }

    /** Role-1 convenience for call sites without a spare Dalvik register. */
    public static void applyChromeSurfaceBackground(View view, int stockColor) {
        applySurfaceBackground(view, stockColor, ArtworkSurfaceDrawable.CHROME);
    }

    static ArtworkSurfaceDrawable background(Drawable stock, int role) {
        return new ArtworkSurfaceDrawable(stock, role);
    }

    private static boolean themeable(Activity activity) {
        if (activity == null) return false;
        String name = activity.getClass().getName();
        // Our own settings screen paints itself, and the diagnostic Activity is not part of the app.
        return !name.equals(GradientSettingsActivity.class.getName())
                && !name.endsWith("ArtworkThemeCheckActivity");
    }

    private static synchronized void putActivity(Activity activity) {
        if (!ACTIVITIES.containsKey(activity)) ACTIVITIES.put(activity, new WindowStock());
    }

    /** Keep every live Activity window on the current palette; restore stock colors when off. */
    private static void applyActivityWindows(boolean active) {
        Activity[] activities;
        synchronized (ArtworkTheme.class) {
            activities = ACTIVITIES.keySet().toArray(new Activity[0]);
        }
        for (Activity activity : activities) {
            if (activity == null || activity.isFinishing()) continue;
            Window window;
            try {
                window = activity.getWindow();
            } catch (RuntimeException ignored) {
                continue;
            }
            if (window == null) continue;
            applyWindowBackground(activity, window, active);
            applyWindowBars(activity, window, active);
        }
    }

    private static void applyWindowBackground(Activity activity, Window window, boolean active) {
        View decor = window.peekDecorView();
        Drawable current = null;
        if (decor != null) {
            try {
                current = decor.getBackground();
            } catch (RuntimeException ignored) {
                // Fall back to the theme attribute below.
            }
        }
        if (current == null) current = themeWindowBackground(activity);
        synchronized (ArtworkTheme.class) {
            WindowStock recorded = ACTIVITIES.get(activity);
            if (recorded == null) return;
            if (current instanceof ArtworkSurfaceDrawable) {
                if (active) return;
                // Theme off: put the stock drawable back exactly once.
                if (!recorded.wrapped) return;
                recorded.wrapped = false;
                if (recorded.background != null) {
                    try {
                        window.setBackgroundDrawable(recorded.background);
                    } catch (RuntimeException ignored) {
                        // Leaving the wrapper installed is harmless; it draws the stock colors.
                    }
                }
                return;
            }
            // Remember the stock background before wrapping, so it can be restored.
            if (recorded.background == null && current != null) recorded.background = current;
            if (!active || recorded.wrapped || current == null) return;
            // Never fill a transparent (floating/dialog) window with an opaque theme color.
            if (current instanceof ColorDrawable && ((ColorDrawable) current).getColor() >>> 24 == 0) return;
            recorded.wrapped = true;
        }
        Drawable stock = current;
        try {
            window.setBackgroundDrawable(new ArtworkSurfaceDrawable(stock, ArtworkSurfaceDrawable.CANVAS));
        } catch (RuntimeException ignored) {
            // The window may reject a background change once it is attached; its content still themes.
            synchronized (ArtworkTheme.class) {
                WindowStock recorded = ACTIVITIES.get(activity);
                if (recorded != null) recorded.wrapped = false;
            }
        }
    }

    /** The window background a theme resolves to, or null when the theme does not declare one. */
    private static Drawable themeWindowBackground(Activity activity) {
        try {
            android.util.TypedValue value = new android.util.TypedValue();
            if (!activity.getTheme().resolveAttribute(android.R.attr.windowBackground, value, true)) return null;
            if (value.resourceId != 0) return activity.getDrawable(value.resourceId);
            if (value.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT
                    && value.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) {
                return new ColorDrawable(value.data);
            }
        } catch (RuntimeException ignored) {
            // A missing or unusual window background simply leaves the window alone.
        }
        return null;
    }

    private static void applyWindowBars(Activity activity, Window window, boolean active) {
        WindowStock stock;
        synchronized (ArtworkTheme.class) {
            stock = ACTIVITIES.get(activity);
        }
        if (stock == null) return;
        try {
            int status = window.getStatusBarColor();
            if (status >>> 24 != 0) {
                if (stock.statusBar == Integer.MIN_VALUE) stock.statusBar = status;
                window.setStatusBarColor(active ? canvas : stock.statusBar);
            }
            int navigation = window.getNavigationBarColor();
            if (navigation >>> 24 != 0) {
                if (stock.navigationBar == Integer.MIN_VALUE) stock.navigationBar = navigation;
                window.setNavigationBarColor(active ? canvas : stock.navigationBar);
            }
        } catch (RuntimeException ignored) {
            // Bar APIs are best effort; the app content is themed regardless.
        }
    }
}
