package app.morphe.extension.ym;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.AdapterView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Paints the app-wide surfaces (root background, navigation bar, browse header, app bar, tabs)
 * with a palette extracted from the current artwork.
 *
 * <p>The host app has no runtime styling hook for these views - they are plain XML
 * {@code android:background} colors - so this controller walks the live hierarchy after every
 * relevant change, records the original background of every view it touches, and restores it when
 * the user sets the strength back to 0%. Everything is keyed by {@link WeakHashMap} and the
 * {@link View#getTag()} is never touched, so the host app's own tagging keeps working.
 *
 * <p>State is process-local: the controller only keeps weak references to activities and views (the
 * {@link ActivityHolder} maps are {@link WeakHashMap}s), so nothing outlives the host hierarchy.
 * Every mutating entry point runs on the main thread; calls from other threads are posted there.
 */
public final class AppThemeController {
    static final String KEY_TOP = "last_theme_top_color";
    static final String KEY_MID = "last_theme_mid_color";
    static final String KEY_BOTTOM = "last_theme_bottom_color";
    static final String KEY_NAV = "last_theme_nav_color";

    /** Minimum delay between two hierarchy-triggered refreshes. */
    private static final long DEBOUNCE_MS = 120L;
    /** Deepest level of the view hierarchy that is inspected for tintable surfaces. */
    private static final int MAX_DEPTH = 14;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<Activity, ActivityHolder> HOLDERS = new WeakHashMap<>();
    /** Resolved resource ids, keyed by name. */
    private static final Map<String, Integer> ID_CACHE = new HashMap<>();
    private static final Runnable REFRESH_ALL = new Runnable() {
        @Override public void run() {
            refreshAllNow();
        }
    };
    private static final Runnable DEFERRED_REFRESH = new Runnable() {
        @Override public void run() {
            deferredAt = 0L;
            refreshAllNow();
        }
    };

    private static int[] rawPalette;
    private static boolean callbacksRegistered;
    private static long deferredAt;
    /** True once the host activity has been wired up at least once in this process. */
    private static volatile boolean installed;

    private AppThemeController() {}

    // ------------------------------------------------------------------------------------
    // Public entry points
    // ------------------------------------------------------------------------------------

    /**
     * Wires the controller to the running activity. Safe to call repeatedly (for example from
     * every {@code MusicActivity.onCreate}); the lifecycle callbacks and hierarchy listeners are
     * registered exactly once per activity.
     */
    public static void attach(Activity activity) {
        if (activity == null) return;
        installed = true;
        if (!callbacksRegistered && activity.getApplication() != null) {
            activity.getApplication().registerActivityLifecycleCallbacks(new Lifecycle());
            callbacksRegistered = true;
        }
        ActivityHolder holder = holder(activity);
        holder.contentDirty = true;
        installHierarchyListener(activity, holder);
        if (rawPalette == null) rawPalette = loadPalette(activity);
        refreshActivity(activity, holder);
    }

    /**
     * Publishes a new artwork palette. Cheap to call from the player's 500 ms poll: the palette is
     * compared before anything is persisted or repainted.
     */
    public static void updatePalette(Context context, int[] palette) {
        if (context == null || palette == null || palette.length < 4) return;
        int[] copy = {palette[0], palette[1], palette[2], palette[3]};
        if (samePalette(rawPalette, copy)) return;
        rawPalette = copy;
        persist(context.getApplicationContext(), copy);
        refreshAll();
    }

    /** Repaints every live activity on the main thread. */
    public static void refreshAll() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            refreshAllNow();
        } else {
            MAIN.removeCallbacks(REFRESH_ALL);
            MAIN.post(REFRESH_ALL);
        }
    }

    /**
     * Re-applies the theme chrome after the host app overwrites the bottom tab bar background
     * ({@code Llmv;.r()V}) or the navigation bar color ({@code Lqhb;.d()V}) after {@code onCreate}.
     *
     * <p>The {@code lastSignature} short-circuit is deliberately bypassed: those host methods
     * repaint the chrome with their own grey color without telling the controller, so only an
     * unconditional re-tint guarantees the theme color survives.
     */
    public static void reapplyChrome() {
        if (HOLDERS.isEmpty() || rawPalette == null) return;
        List<Activity> live = new ArrayList<>();
        for (Map.Entry<Activity, ActivityHolder> entry : HOLDERS.entrySet()) {
            Activity activity = entry.getKey();
            if (activity == null || activity.isFinishing()) continue;
            live.add(activity);
        }
        for (Activity activity : live) {
            ActivityHolder holder = HOLDERS.get(activity);
            if (holder == null) continue;
            int strength = getStrength(activity);
            if (strength <= 0) continue;
            int[] effective = ArtworkThemeColors.applyAppThemeStrength(rawPalette, strength);
            tintPivotBar(activity, holder, true, effective);
        }
    }

    /** True when the user asked for any app-wide artwork tint. */
    public static boolean isEnabled(Context context) {
        return getStrength(context) > 0;
    }

    /** Marks the controller as installed, so other features can back off from their own theming. */
    public static void markInstalled() {
        installed = true;
    }

    /** True once the controller was attached to a host activity in this process. */
    public static boolean installed() {
        return installed;
    }

    static int getStrength(Context context) {
        if (context == null) return GradientSettingsActivity.DEFAULT_APP_THEME_STRENGTH;
        int value = context.getSharedPreferences(GradientSettingsActivity.PREFS, Context.MODE_PRIVATE)
                .getInt(GradientSettingsActivity.APP_THEME_STRENGTH,
                        GradientSettingsActivity.DEFAULT_APP_THEME_STRENGTH);
        return Math.max(0, Math.min(100, value));
    }

    // ------------------------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------------------------

    private static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityCreated(Activity activity, Bundle state) {}

        @Override public void onActivityStarted(Activity activity) {}

        @Override public void onActivityResumed(Activity activity) {
            attach(activity);
        }

        @Override public void onActivityPaused(Activity activity) {}

        @Override public void onActivityStopped(Activity activity) {}

        @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}

        @Override public void onActivityDestroyed(Activity activity) {
            HOLDERS.remove(activity);
        }
    }

    // ------------------------------------------------------------------------------------
    // Hierarchy hooks
    // ------------------------------------------------------------------------------------

    private static void installHierarchyListener(final Activity activity, final ActivityHolder holder) {
        if (activity.getWindow() == null) return;
        // The fragment host is preferred; older builds only expose the outer wrapper, so migrate
        // the listener to `fragment_container` as soon as it shows up.
        View container = findById(activity, "fragment_container");
        View target = container instanceof ViewGroup
                ? container : findById(activity, "watch_while_layout_wrapper");
        if (!(target instanceof ViewGroup)) return;
        if (holder.hierarchyTarget != target) {
            if (holder.hierarchyTarget instanceof ViewGroup) {
                ((ViewGroup) holder.hierarchyTarget).setOnHierarchyChangeListener(null);
            }
            ((ViewGroup) target).setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                @Override public void onChildViewAdded(View parent, View child) {
                    holder.contentDirty = true;
                    scheduleDeferred();
                }

                @Override public void onChildViewRemoved(View parent, View child) {
                    holder.contentDirty = true;
                    scheduleDeferred();
                }
            });
            holder.hierarchyTarget = target;
        }
        if (holder.layoutInstalled) return;
        View root = activity.getWindow().getDecorView();
        if (root == null) return;
        root.getViewTreeObserver().addOnGlobalLayoutListener(
                new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() {
                long now = SystemClock.uptimeMillis();
                // Layouts can burst; only rescan while a theme is actually applied.
                if (now - holder.lastLayoutScanAt < 180L) return;
                if ((rawPalette != null && getStrength(activity) > 0)
                        || !holder.savedBackgrounds.isEmpty()
                        || !holder.savedAlphas.isEmpty()) {
                    holder.lastLayoutScanAt = now;
                    holder.contentDirty = true;
                    scheduleDeferred();
                }
            }
        });
        holder.layoutInstalled = true;
    }

    /** Coalesces bursts of fragment transactions into one refresh. */
    private static void scheduleDeferred() {
        for (ActivityHolder holder : HOLDERS.values()) holder.contentDirty = true;
        long now = SystemClock.uptimeMillis();
        if (deferredAt != 0L && now - deferredAt < DEBOUNCE_MS) return;
        deferredAt = now;
        MAIN.removeCallbacks(DEFERRED_REFRESH);
        MAIN.postDelayed(DEFERRED_REFRESH, DEBOUNCE_MS);
    }

    // ------------------------------------------------------------------------------------
    // Refresh
    // ------------------------------------------------------------------------------------

    private static void refreshAllNow() {
        if (HOLDERS.isEmpty()) return;
        List<Activity> live = new ArrayList<>();
        for (Map.Entry<Activity, ActivityHolder> entry : HOLDERS.entrySet()) {
            Activity activity = entry.getKey();
            if (activity == null || activity.isFinishing()) continue;
            live.add(activity);
        }
        for (Activity activity : live) {
            ActivityHolder holder = HOLDERS.get(activity);
            if (holder != null) refreshActivity(activity, holder);
        }
    }

    private static void refreshActivity(Activity activity, ActivityHolder holder) {
        if (activity == null || holder == null) return;
        int strength = getStrength(activity);
        if (rawPalette == null) rawPalette = loadPalette(activity);
        int[] effective = rawPalette == null
                ? null : ArtworkThemeColors.applyAppThemeStrength(rawPalette, strength);
        // Skip work only when the palette is unchanged AND no fragment transaction happened.
        if (!holder.contentDirty && holder.lastSignature != null && effective != null
                && holder.matches(effective, strength)) {
            return;
        }
        int[] signature = new int[5];
        if (effective != null) {
            signature[0] = effective[0];
            signature[1] = effective[1];
            signature[2] = effective[2];
            signature[3] = effective[3];
        }
        signature[4] = strength;
        holder.lastSignature = signature;

        boolean tinted = strength > 0 && effective != null;
        tintRootBackground(activity, holder, tinted, effective);
        tintPivotBar(activity, holder, tinted, effective);
        tintContent(activity, holder, tinted, effective, strength);
        holder.contentDirty = false;
    }

    // ------------------------------------------------------------------------------------
    // Surfaces
    // ------------------------------------------------------------------------------------

    private static void tintRootBackground(Activity activity, ActivityHolder holder,
                                           boolean tinted, int[] effective) {
        View wrapper = findById(activity, "watch_while_layout_wrapper");
        if (wrapper == null) return;
        if (!tinted) { restore(holder, wrapper); return; }
        setBackground(holder, wrapper, vertical(effective[0], effective[1], effective[2]));
    }

    @SuppressWarnings("deprecation") // Navigation bar tinting has no non-deprecated equivalent.
    private static void tintPivotBar(Activity activity, ActivityHolder holder,
                                     boolean tinted, int[] effective) {
        View pivot = findById(activity, "pivot_bar");
        if (pivot != null) {
            if (tinted) {
                // The host resets the TabLayout background/tint after onCreate. Drop the tint
                // while tinted, but remember it so 0% can restore the original chrome exactly.
                if (!holder.savedTints.containsKey(pivot)) {
                    holder.savedTints.put(pivot, pivot.getBackgroundTintList());
                }
                pivot.setBackgroundTintList(null);
                setBackground(holder, pivot, new ColorDrawable(effective[3]));
            } else {
                restore(holder, pivot);
                if (holder.savedTints.containsKey(pivot)) {
                    pivot.setBackgroundTintList(holder.savedTints.remove(pivot));
                }
            }
        }
        if (activity.getWindow() == null) return;
        if (tinted) {
            if (!holder.navBarSaved) {
                holder.savedNavBarColor = activity.getWindow().getNavigationBarColor();
                holder.navBarSaved = true;
            }
            activity.getWindow().setNavigationBarColor(effective[3]);
        } else if (holder.navBarSaved) {
            activity.getWindow().setNavigationBarColor(holder.savedNavBarColor);
            holder.navBarSaved = false;
        }
    }

    /**
     * Walks the browse hierarchy exactly once and tints every known surface it finds, so
     * fragments that are already attached (or added later) are all handled in a single pass.
     *
     * <p>{@code app_bar} / {@code toolbar} / {@code tabs} are only tinted when they were already
     * tinted or still carry the app's flat dark chrome, which keeps transparent Home headers
     * transparent instead of painting an opaque bar over the artwork gradient.
     */
    private static void tintContent(Activity activity, ActivityHolder holder,
                                    boolean tinted, int[] effective, int strength) {
        View container = findById(activity, "fragment_container");
        if (container == null) {
            // Fall back to the wrapper, and try the hierarchy listener again now that the
            // fragment container is expected to exist.
            installHierarchyListener(activity, holder);
            container = findById(activity, "watch_while_layout_wrapper");
        }
        if (container == null) return;
        List<View> fullSurfaces = new ArrayList<>();
        List<View> clearSurfaces = new ArrayList<>();
        List<View> chromeTargets = new ArrayList<>();
        walkContent(activity, holder, container, 0, tinted, effective, strength,
                container.getWidth(), container.getHeight(),
                fullSurfaces, clearSurfaces, chromeTargets);
        // Wide, tall surfaces become the artwork gradient; smaller ones are cleared so the
        // gradient of the wrapper shows through instead of doubling up.
        for (View view : fullSurfaces) {
            if (chromeTargets.contains(view)) continue;
            if (tinted) setBackground(holder, view, vertical(effective[0], effective[1], effective[2]));
            else restore(holder, view);
        }
        for (View view : clearSurfaces) {
            if (chromeTargets.contains(view)) continue;
            if (tinted) setBackground(holder, view, new ColorDrawable(0));
            else restore(holder, view);
        }
    }

    /**
     * One recursive pass over the live fragment tree. Adapter-driven containers are inspected but
     * never descended into: their children are recycled and must keep their own styling.
     */
    private static void walkContent(Activity activity, ActivityHolder holder, View view, int depth,
                                    boolean tinted, int[] effective, int strength,
                                    int containerWidth, int containerHeight,
                                    List<View> fullSurfaces, List<View> clearSurfaces,
                                    List<View> chromeTargets) {
        if (view == null || depth > MAX_DEPTH) return;
        if (view instanceof AdapterView) return;
        int id = view.getId();
        boolean chromeHandled = false;

        if (id != 0 && id == idOf(activity, "background_scrim")) {
            if (tinted) setBackground(holder, view, new ColorDrawable(effective[0]));
            else restore(holder, view);
            return;
        }
        if (id != 0 && (id == idOf(activity, "background_image")
                || id == idOf(activity, "background_elements")
                || id == idOf(activity, "background_overlay_gradient"))) {
            // Fading (instead of recoloring) the ambient art removes the clashing image patch
            // and the hard horizontal seam below the mood chips at 100%.
            if (tinted) {
                if (!holder.savedAlphas.containsKey(view)) {
                    holder.savedAlphas.put(view, view.getAlpha());
                }
                if (id == idOf(activity, "background_overlay_gradient")) {
                    // Earlier builds replaced this drawable with a theme gradient; undo that.
                    restore(holder, view);
                }
                view.setAlpha((100 - strength) / 100f);
                return;
            }
            Float original = holder.savedAlphas.remove(view);
            if (original != null) view.setAlpha(original);
            if (id == idOf(activity, "background_overlay_gradient")) {
                restore(holder, view);
                return;
            }
            return;
        }
        if (id != 0 && id == idOf(activity, "tabbed_view")) {
            View target = firstTintable(view, 2, holder);
            if (target != null) {
                if (tinted) setBackground(holder, target, new ColorDrawable(effective[3]));
                else restore(holder, target);
                chromeTargets.add(target);
            }
            chromeHandled = true;
        }
        if (id != 0 && (id == idOf(activity, "toolbar")
                || id == idOf(activity, "search_toolbar")
                || id == idOf(activity, "search_result_toolbar")
                || id == idOf(activity, "detail_page_toolbar")
                || id == idOf(activity, "tabs"))) {
            // Transparent headers must stay transparent; only tint real chrome surfaces.
            if (holder.isTinted(view) || isTintableSurface(view)) {
                if (tinted) setBackground(holder, view, new ColorDrawable(effective[0]));
                else restore(holder, view);
                return;
            }
            return;
        }
        if (id != 0 && (id == idOf(activity, "app_bar")
                || id == idOf(activity, "detail_page_app_bar")
                || id == idOf(activity, "detail_page_collapsing_toolbar"))) {
            if (holder.isTinted(view) || isTintableSurface(view)) {
                if (tinted) setBackground(holder, view, new ColorDrawable(effective[0]));
                else restore(holder, view);
            }
            chromeHandled = true;
        }
        if (id != 0 && (id == idOf(activity, "header_info_container")
                || id == idOf(activity, "entity_header_scrim")
                || id == idOf(activity, "elements_header_scrim")
                || id == idOf(activity, "alert_container"))) {
            // Header scrims and the alert sheet are cleared so the theme gradient shows through;
            // an opaque theme color would hide the header artwork entirely.
            if (holder.isTinted(view) || isTintableSurface(view)) {
                if (tinted) setBackground(holder, view, new ColorDrawable(0));
                else restore(holder, view);
            }
            chromeHandled = true;
        }
        if (id != 0 && (id == idOf(activity, "player_page")
                || id == idOf(activity, "pivot_bar")
                || id == idOf(activity, "floating_layout")
                || id == idOf(activity, "slim_bar_container"))) {
            // Player and floating chrome are themed by their own screen-specific code.
            return;
        }

        if (!chromeHandled && (holder.isTinted(view) || isTintableSurface(view))) {
            int w = view.getWidth();
            if (w == 0 || containerWidth == 0 || w >= (containerWidth * 9) / 10) {
                int h = view.getHeight();
                if (h == 0 || containerHeight == 0 || h >= (containerHeight * 85) / 100) {
                    fullSurfaces.add(view);
                } else {
                    clearSurfaces.add(view);
                }
            }
        }

        if (isRecycler(view)) return;
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            walkContent(activity, holder, group.getChildAt(i), depth + 1, tinted, effective,
                    strength, containerWidth, containerHeight,
                    fullSurfaces, clearSurfaces, chromeTargets);
        }
    }

    /** Resource-id lookup with a tiny cache to keep the per-frame walk allocation free. */
    private static int idOf(Activity activity, String name) {
        int cached = ID_CACHE.getOrDefault(name, 0);
        if (cached != 0) return cached;
        int id = activity.getResources().getIdentifier(name, "id", activity.getPackageName());
        if (id != 0) ID_CACHE.put(name, id);
        return id;
    }

    // ------------------------------------------------------------------------------------
    // Hierarchy walking
    // ------------------------------------------------------------------------------------

    /** True for flat dark chrome backgrounds (the app's own opaque near-black surfaces). */
    private static boolean isTintableSurface(View view) {
        return view.getBackground() instanceof ColorDrawable
                && ArtworkThemeColors.isDarkNeutralSurface(((ColorDrawable) view.getBackground()).getColor());
    }

    private static View firstTintable(View root, int maxDepth, ActivityHolder holder) {
        if (root == null) return null;
        if (holder.isTinted(root)) return root;
        if (root.getBackground() instanceof ColorDrawable
                && ArtworkThemeColors.isDarkNeutralSurface(
                        ((ColorDrawable) root.getBackground()).getColor())) {
            return root;
        }
        if (maxDepth <= 0 || !(root instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            View found = firstTintable(group.getChildAt(i), maxDepth - 1, holder);
            if (found != null) return found;
        }
        return null;
    }

    private static boolean isRecycler(View view) {
        String name = view.getClass().getName();
        return name.endsWith("RecyclerView");
    }

    private static GradientDrawable vertical(int top, int mid, int bottom) {
        GradientDrawable drawable = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[] {top, mid, bottom});
        return drawable;
    }

    // ------------------------------------------------------------------------------------
    // Background bookkeeping
    // ------------------------------------------------------------------------------------

    private static void setBackground(ActivityHolder holder, View view, Drawable drawable) {
        if (!holder.savedBackgrounds.containsKey(view)) {
            holder.savedBackgrounds.put(view, view.getBackground());
        }
        view.setBackground(drawable);
    }

    private static void restore(ActivityHolder holder, View view) {
        if (!holder.savedBackgrounds.containsKey(view)) return;
        view.setBackground(holder.savedBackgrounds.remove(view));
    }

    // ------------------------------------------------------------------------------------
    // Lookup helpers
    // ------------------------------------------------------------------------------------

    private static View findById(Activity activity, String name) {
        int id = activity.getResources().getIdentifier(name, "id", activity.getPackageName());
        if (id == 0) return null;
        try {
            return activity.findViewById(id);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static ActivityHolder holder(Activity activity) {
        ActivityHolder holder = HOLDERS.get(activity);
        if (holder == null) {
            holder = new ActivityHolder();
            HOLDERS.put(activity, holder);
        }
        return holder;
    }

    // ------------------------------------------------------------------------------------
    // Persistence
    // ------------------------------------------------------------------------------------

    private static void persist(Context context, int[] palette) {
        try {
            SharedPreferences.Editor editor = context
                    .getSharedPreferences(GradientSettingsActivity.PREFS, Context.MODE_PRIVATE).edit();
            editor.putInt(KEY_TOP, palette[0]);
            editor.putInt(KEY_MID, palette[1]);
            editor.putInt(KEY_BOTTOM, palette[2]);
            editor.putInt(KEY_NAV, palette[3]);
            editor.apply();
        } catch (RuntimeException ignored) {
            // Storage failures must never break playback.
        }
    }

    private static int[] loadPalette(Context context) {
        try {
            SharedPreferences prefs = context
                    .getSharedPreferences(GradientSettingsActivity.PREFS, Context.MODE_PRIVATE);
            if (!prefs.contains(KEY_TOP)) return null;
            return new int[] {
                prefs.getInt(KEY_TOP, 0xFF1A1A1A),
                prefs.getInt(KEY_MID, 0xFF121212),
                prefs.getInt(KEY_BOTTOM, 0xFF0C0C0C),
                prefs.getInt(KEY_NAV, 0xFF1D1D1D)
            };
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static boolean samePalette(int[] a, int[] b) {
        if (a == null || b == null) return a == b;
        return a[0] == b[0] && a[1] == b[1] && a[2] == b[2] && a[3] == b[3];
    }

    /** Per-activity state: original backgrounds, original nav bar color, last applied palette. */
    private static final class ActivityHolder {
        final WeakHashMap<View, Drawable> savedBackgrounds = new WeakHashMap<>();
        final WeakHashMap<View, Float> savedAlphas = new WeakHashMap<>();
        final WeakHashMap<View, ColorStateList> savedTints = new WeakHashMap<>();
        /** View group currently carrying the hierarchy change listener. */
        View hierarchyTarget;
        /** True once the global layout listener was attached to the decor view. */
        boolean layoutInstalled;
        /** Uptime of the last global-layout rescan, throttled to 180 ms. */
        long lastLayoutScanAt;
        boolean navBarSaved;
        int savedNavBarColor;
        int[] lastSignature;
        /** Fragments/inflated views changed since the last full walk. */
        boolean contentDirty = true;

        boolean isTinted(View view) {
            return savedBackgrounds.containsKey(view);
        }

        boolean matches(int[] effective, int strength) {
            return lastSignature[0] == effective[0]
                    && lastSignature[1] == effective[1]
                    && lastSignature[2] == effective[2]
                    && lastSignature[3] == effective[3]
                    && lastSignature[4] == strength;
        }
    }
}
