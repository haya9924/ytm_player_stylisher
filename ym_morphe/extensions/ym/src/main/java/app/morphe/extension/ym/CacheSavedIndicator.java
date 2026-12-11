package app.morphe.extension.ym;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Non-interactive "this track is kept in the cache" download icon in the fullscreen player's
 * upper-right area.
 *
 * <p>It is a {@link Drawable} in the player page's {@link View#getOverlay() overlay}, which means
 * nothing in the native hierarchy is reparented, resized, reordered, restyled, or made clickable,
 * and no native listener, drawable or visibility is touched. The icon is a plain white glyph in a
 * stock 24dp icon box, drawn just left of the three-dot button's own icon box, so it lines up with
 * the neighbouring row icons (three-dot, cast, chevron) at their own size and weight instead of
 * introducing a badge, pill or background.
 *
 * <p>The glyph is YouTube Music's own download vector ({@code yt_fill_download_vd_theme_24},
 * drawn from the same 24 unit path data in the same plain white), not the "downloaded" circle with
 * a check. It is static: there is no fade, pulse or blink, and the same glyph is drawn for as long
 * as the track is retained.
 *
 * <p>The glyph only follows {@link NativeCacheRetention#retentionSnapshot()}: the track is preferred
 * for the playing account, the cache the player is currently using (account-scoped or the
 * device-wide shared one) recently answered for it as an audio-only entry, and nothing has evicted
 * it since. A track that merely came out of the cache without that preference stays hidden. It is
 * not an offline download, not a whole track and not a measured byte saving.
 */
public final class CacheSavedIndicator implements Runnable, View.OnAttachStateChangeListener,
        ViewTreeObserver.OnPreDrawListener {
    /** The stock three-dot button on 9.30.53, the same id the action-row patch pins. */
    private static final int CONTEXTUAL_MENU = 0x7f0b02db;
    private static final long POLL_MS = 500L;
    /** Slower loop while no retained track can exist yet (retention off, or nothing preferred). */
    private static final long IDLE_POLL_MS = 2_000L;
    /** The icon box: the same 24dp a stock row icon draws into. */
    private static final int ICON_DP = 24;
    /**
     * Diagnostic-only classifications reported when the signal exists but cannot be drawn.
     * Package-private so {@link DataSavingDiagnostics} can name them instead of duplicating them.
     */
    static final int LAYOUT_NO_SPACE = 4;
    static final int LAYOUT_MENU_MISSING = 5;
    static final int LAYOUT_MENU_HIDDEN = 6;
    static final int LAYOUT_MENU_ALPHA = 7;
    static final int LAYOUT_MENU_CLIPPED = 8;
    static final int LAYOUT_PAGE_HIDDEN = 9;
    private static final Map<View, WeakReference<CacheSavedIndicator>> indicators =
            new WeakHashMap<>();

    private final View page;
    private final IndicatorDrawable drawable = new IndicatorDrawable();
    /**
     * Reused scratch: this runs on every pre-draw while the player page is attached,
     * so it must not allocate or walk the view tree unless a fresh observation exists.
     */
    private final Rect visible = new Rect();
    private final int[] menuPosition = new int[2];
    private final int[] pagePosition = new int[2];
    private final int[] childPosition = new int[2];
    private WeakReference<View> menu = new WeakReference<>(null);
    private boolean listening;
    private boolean active;
    private boolean scheduled;
    private boolean overlayAdded;
    private int lastReported = -1;
    private ViewTreeObserver observer;

    private CacheSavedIndicator(View page) {
        this.page = page;
    }

    /**
     * Attaches at most one indicator per player page. Repeated binds reuse the live one, so a
     * rebuilt player page still gets a single icon; its anchor is re-checked on the next pre-draw
     * or poll.
     */
    public static void attach(View page) {
        if (page == null) return;
        try {
            CacheSavedIndicator indicator;
            synchronized (indicators) {
                WeakReference<CacheSavedIndicator> reference = indicators.get(page);
                indicator = reference == null ? null : reference.get();
                if (indicator == null) {
                    indicator = new CacheSavedIndicator(page);
                    indicators.put(page, new WeakReference<>(indicator));
                }
            }
            indicator.start();
        } catch (RuntimeException ignored) {
            // The icon is optional; the native player keeps working untouched.
        }
    }

    private void start() {
        if (!listening) {
            listening = true;
            page.addOnAttachStateChangeListener(this);
        }
        if (page.isAttachedToWindow()) activate();
    }

    private void activate() {
        if (active) return;
        active = true;
        observer = page.getViewTreeObserver();
        if (observer.isAlive()) observer.addOnPreDrawListener(this);
        try {
            refresh();
        } catch (RuntimeException ignored) {
            removeOverlay();
        }
        schedule();
    }

    private void deactivate() {
        scheduled = false;
        page.removeCallbacks(this);
        if (active) {
            ViewTreeObserver current = observer != null && observer.isAlive()
                    ? observer : page.getViewTreeObserver();
            if (current.isAlive()) current.removeOnPreDrawListener(this);
            observer = null;
            active = false;
        }
        removeOverlay();
    }

    @Override public void run() {
        scheduled = false;
        if (!page.isAttachedToWindow()) {
            deactivate();
            return;
        }
        try {
            refresh();
        } catch (RuntimeException ignored) {
            removeOverlay();
        }
        schedule();
    }

    @Override public void onViewAttachedToWindow(View view) {
        activate();
    }

    @Override public void onViewDetachedFromWindow(View view) {
        deactivate();
    }

    @Override public boolean onPreDraw() {
        // Cheap early-out: without a fresh observation there is nothing to reposition, so the
        // draw pass only needs the view tree when the glyph is actually on screen.
        if (page.isAttachedToWindow()) {
            long snapshot = retentionSnapshot();
            int state = NativeCacheRetention.snapshotState(snapshot);
            if (overlayAdded || isRetained(state)) {
                try {
                    refresh(state);
                } catch (RuntimeException ignored) {
                    removeOverlay();
                }
                schedule();
            }
        }
        return true;
    }

    private void schedule() {
        if (scheduled || !page.isAttachedToWindow()) return;
        // Draw quickly while a retained track can exist; keep the idle loop slow otherwise.
        boolean warm = overlayAdded || retentionPossible();
        scheduled = page.postDelayed(this, warm ? POLL_MS : IDLE_POLL_MS);
    }

    /** Shows the glyph only for a confirmed current track while the native button row is visible. */
    private void refresh() {
        refresh(NativeCacheRetention.snapshotState(retentionSnapshot()));
    }

    private void refresh(int state) {
        // The signal is checked before the view tree is touched: this also runs on every pre-draw.
        if (!isRetained(state)) {
            report(state);
            removeOverlay();
            return;
        }
        View anchor = nativeMenu();
        int layout = anchor == null ? LAYOUT_MENU_MISSING : rowState(anchor);
        if (layout != 0) {
            report(layout);
            removeOverlay();
            return;
        }
        if (!glyphBounds(anchor)) {
            report(LAYOUT_NO_SPACE);
            removeOverlay();
            return;
        }
        report(state);
        if (!overlayAdded) {
            // Set the bounds before adding, so the overlay's first draw is already correct.
            drawable.setBounds(visible);
            try {
                page.getOverlay().add(drawable);
                overlayAdded = true;
            } catch (RuntimeException ignored) {
                overlayAdded = false;
            }
            return;
        }
        // Only a real move redraws: this runs inside onPreDraw, so an unconditional invalidation
        // here would keep the player rendering every frame while the glyph sits still.
        if (!visible.equals(drawable.getBounds())) {
            drawable.setBounds(visible);
            drawable.invalidateSelf();
        }
    }

    /** True for both retained states; the same static glyph is drawn for either one. */
    private static boolean isRetained(int state) {
        return state == NativeCacheRetention.RETENTION_ACTIVE
                || state == NativeCacheRetention.RETENTION_JUST_STARTED;
    }

    /** Fixed-string diagnostic so a device check can tell the signal apart from the layout. */
    private void report(int state) {
        if (lastReported == state) return;
        lastReported = state;
        try {
            DataSavingDiagnostics.onCacheIndicator(state);
        } catch (RuntimeException | LinkageError ignored) {
            // A missing diagnostics class must not affect the icon.
        }
    }

    private static long retentionSnapshot() {
        try {
            return NativeCacheRetention.retentionSnapshot();
        } catch (RuntimeException | LinkageError ignored) {
            return NativeCacheRetention.RETENTION_INACTIVE;
        }
    }

    private static boolean retentionPossible() {
        try {
            return NativeCacheRetention.retentionPossible();
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    /** Resolves the stock three-dot button once and only re-resolves it after it goes away. */
    private View nativeMenu() {
        View cached = menu.get();
        if (cached != null && cached.isAttachedToWindow()) return cached;
        try {
            View found = page.findViewById(CONTEXTUAL_MENU);
            menu = new WeakReference<>(found);
            return found;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Returns 0 when the row can carry the icon, otherwise the classification of the first
     * condition that fails. The icon is advisory, so any doubt means "do not draw".
     */
    private int rowState(View menu) {
        if (!page.isShown() || page.getWindowVisibility() != View.VISIBLE) return LAYOUT_PAGE_HIDDEN;
        if (!menu.isAttachedToWindow() || !menu.isShown()) return LAYOUT_MENU_HIDDEN;
        if (menu.getWidth() <= 0 || menu.getHeight() <= 0) return LAYOUT_MENU_HIDDEN;
        for (View view = menu; view != null; ) {
            if (view.getAlpha() <= 0.01f) return LAYOUT_MENU_ALPHA;
            if (view == page) break;
            ViewParent parent = view.getParent();
            if (!(parent instanceof View)) break;
            view = (View) parent;
        }
        return menu.getGlobalVisibleRect(visible) ? 0 : LAYOUT_MENU_CLIPPED;
    }

    /**
     * Places the glyph in a stock 24dp icon box on the same line as the three-dot button,
     * immediately left of that button's own 24dp icon box, so it reads as one more row icon at the
     * size of the row's other icons rather than as a separate badge squeezed between buttons.
     *
     * <p>The slot is measured from the three-dot's icon centre, not from its wider touch target, so
     * the 9.30.53 top row (collapse button, spacer, audio/video pill, cast, three-dot) leaves the
     * glyph in the gap between the cast and three-dot icons without any layout change. If the stock
     * cast button is present, its own 24dp icon box still stays clear of the glyph.
     *
     * <p>Returns false when the glyph would leave the page or cover another button's drawn icon,
     * leaving {@link #visible} undefined.
     */
    private boolean glyphBounds(View menu) {
        menu.getLocationInWindow(menuPosition);
        page.getLocationInWindow(pagePosition);
        int pageX = pagePosition[0];
        int pageY = pagePosition[1];
        int size = dp(ICON_DP);
        int menuLeft = menuPosition[0] - pageX;
        int menuTop = menuPosition[1] - pageY;
        // The glyph fills the 24dp gap between the neighbouring icon box and the three-dot's own
        // 24dp icon box, which is the only free room the 9.30.53 row has at stock icon sizes. The
        // rounding is symmetric so odd pixel sizes at fractional densities (450dpi, 410dpi, ...)
        // stay centred instead of drifting a pixel into the neighbour.
        int left = menuLeft + Math.round((menu.getWidth() - 3f * size) / 2f);
        int right = left + size;
        int top = menuTop + Math.round((menu.getHeight() - size) / 2f);
        if (left < 0 || top < 0 || right > page.getWidth() || top + size > page.getHeight()) {
            return false;
        }
        // Refuse rather than cover a stock button: the row must keep its look and its taps.
        if (overlapsSibling(menu, left, top, right, top + size, pageX, pageY)) return false;
        visible.set(left, top, right, top + size);
        return true;
    }

    /**
     * True when the candidate rect would cover the drawn part of another button on the same line.
     * A view's icon is centred in its touch target, so only the inner box is searched.
     */
    private boolean overlapsSibling(View menu, int left, int top, int right, int bottom,
            int pageX, int pageY) {
        ViewParent parent = menu.getParent();
        if (!(parent instanceof ViewGroup)) return false;
        ViewGroup row = (ViewGroup) parent;
        int count = Math.min(row.getChildCount(), 32);
        for (int i = 0; i < count; i++) {
            View child = row.getChildAt(i);
            if (child == null || child == menu || !child.isShown() || child.getWidth() <= 0
                    || child.getHeight() <= 0 || child.getAlpha() <= 0.01f) continue;
            child.getLocationInWindow(childPosition);
            int childLeft = childPosition[0] - pageX;
            int childTop = childPosition[1] - pageY;
            // A standard 24 dp icon sits in the middle of a 48 dp target, so a quarter of the
            // smaller side is the most a drawn glyph can reach. Rounded, so odd pixel sizes at
            // fractional densities do not drift a pixel into the candidate rect.
            int inset = Math.round(Math.min(child.getWidth(), child.getHeight()) / 4f);
            int iconLeft = childLeft + inset;
            int iconRight = childLeft + child.getWidth() - inset;
            int iconTop = childTop + inset;
            int iconBottom = childTop + child.getHeight() - inset;
            if (iconRight <= left || iconLeft >= right) continue;
            if (iconBottom <= top || iconTop >= bottom) continue;
            return true;
        }
        return false;
    }

    private int dp(int value) {
        return Math.round(value * page.getResources().getDisplayMetrics().density);
    }

    private void removeOverlay() {
        if (!overlayAdded) return;
        overlayAdded = false;
        try {
            page.getOverlay().remove(drawable);
        } catch (RuntimeException ignored) {
            // The overlay may already be gone with the window; the reference is dropped here.
        }
    }

    /**
     * YouTube Music's own download icon: the app's {@code yt_fill_download_vd_theme_24} vector,
     * drawn from the same 24 unit viewport and the same path data (a solid down-arrow above a short
     * base bar) in the same plain white as the neighbouring three-dot and cast icons. It is drawn
     * at a stock 24dp icon size and never animated, so it matches the row instead of standing out.
     */
    private static final class IndicatorDrawable extends Drawable {
        /** The vector's viewport width and height. */
        private static final float VIEWPORT = 24f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path glyph = new Path();

        IndicatorDrawable() {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            // Base bar: M18,18v2L6,20v-2h12z
            glyph.moveTo(18f, 18f);
            glyph.lineTo(18f, 20f);
            glyph.lineTo(6f, 20f);
            glyph.lineTo(6f, 18f);
            glyph.close();
            // Down-arrow: M17.4,11.7L16,10.3l-3,2.9L13,4h-2v9.2l-3,-2.9 -1.4,1.4 5.4,5.4 5.4,-5.4z
            glyph.moveTo(17.4f, 11.7f);
            glyph.lineTo(16f, 10.3f);
            glyph.lineTo(13f, 13.2f);
            glyph.lineTo(13f, 4f);
            glyph.lineTo(11f, 4f);
            glyph.lineTo(11f, 13.2f);
            glyph.lineTo(8f, 10.3f);
            glyph.lineTo(6.6f, 11.7f);
            glyph.lineTo(12f, 17.1f);
            glyph.lineTo(17.4f, 11.7f);
            glyph.close();
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            int width = bounds.width();
            int height = bounds.height();
            if (width <= 0 || height <= 0) return;
            int save = canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.scale(width / VIEWPORT, height / VIEWPORT);
            canvas.drawPath(glyph, paint);
            canvas.restoreToCount(save);
        }

        /** Keeps the Drawable contract; the icon is drawn at full strength while it is placed. */
        @Override public void setAlpha(int alpha) {
            int clamped = Math.max(0, Math.min(0xFF, alpha));
            if (paint.getAlpha() == clamped) return;
            paint.setAlpha(clamped);
            invalidateSelf();
        }

        @Override public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
