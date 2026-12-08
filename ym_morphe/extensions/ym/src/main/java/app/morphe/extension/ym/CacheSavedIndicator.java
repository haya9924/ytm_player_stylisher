package app.morphe.extension.ym;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Non-interactive "this track is kept in the cache" hint in the fullscreen player's upper-right area.
 *
 * <p>It is a {@link Drawable} in the player page's {@link View#getOverlay() overlay}, which means
 * nothing in the native hierarchy is reparented, resized, reordered, restyled, or made clickable,
 * and no native listener, drawable or visibility is touched. The drawing sits on the same line as,
 * and immediately left of, the stock three-dot button, in the gap before the cast button, so the
 * row's height, order and tap targets stay exactly as the app laid them out.
 *
 * <p>The glyph only follows {@link NativeCacheRetention#retentionSnapshot()}: the track is preferred
 * for the playing account, the cache the player is currently using (account-scoped or the
 * device-wide shared one) recently answered for it as an audio-only entry, and nothing has evicted
 * it since. A track that merely came out of the cache without that preference stays hidden, and
 * the hint blinks a few times when retention for the track has just started. It is not an offline
 * download, not a whole track and not a measured byte saving.
 */
public final class CacheSavedIndicator implements Runnable, View.OnAttachStateChangeListener,
        ViewTreeObserver.OnPreDrawListener {
    /** The stock three-dot button on 9.30.53, the same id the action-row patch pins. */
    private static final int CONTEXTUAL_MENU = 0x7f0b02db;
    private static final long POLL_MS = 500L;
    /** Three quick dim-and-brighten pulses when retention for the track has just started. */
    private static final int BLINK_MAX_ALPHA = 0xFF;
    private static final int BLINK_MIN_ALPHA = 0x33;
    private static final long BLINK_HALF_CYCLE_MS = 280L;
    private static final int BLINK_REPEAT_COUNT = 5;
    /** Slower loop while no retained track can exist yet (retention off, or nothing preferred). */
    private static final long IDLE_POLL_MS = 2_000L;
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
    private ValueAnimator blink;
    private long lastBlinkToken;
    private ViewTreeObserver observer;

    private CacheSavedIndicator(View page) {
        this.page = page;
    }

    /**
     * Attaches at most one indicator per player page. Repeated binds reuse the live one, so a
     * rebuilt player page still gets a single hint; its anchor is re-checked on the next pre-draw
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
            // The hint is optional; the native player keeps working untouched.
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
                    refresh(state, NativeCacheRetention.snapshotToken(snapshot));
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
        long snapshot = retentionSnapshot();
        refresh(NativeCacheRetention.snapshotState(snapshot),
                NativeCacheRetention.snapshotToken(snapshot));
    }

    private void refresh(int state, long token) {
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
            syncBlink(state, token);
            return;
        }
        // Only a real move redraws: this runs inside onPreDraw, so an unconditional invalidation
        // here would keep the player rendering every frame while the glyph sits still.
        if (!visible.equals(drawable.getBounds())) {
            drawable.setBounds(visible);
            drawable.invalidateSelf();
        }
        syncBlink(state, token);
    }

    /** True for both retained states, so the glyph is shown while retention holds. */
    private static boolean isRetained(int state) {
        return state == NativeCacheRetention.RETENTION_ACTIVE
                || state == NativeCacheRetention.RETENTION_JUST_STARTED;
    }

    /**
     * Blinks once per retention start: three short pulses, then it stays steady and never touches
     * the glyph again, so a static player keeps drawing nothing.
     */
    private void syncBlink(int state, long token) {
        // A different retained track must not inherit the previous one's blink.
        if (blink != null && token != lastBlinkToken) stopBlink();
        if (state != NativeCacheRetention.RETENTION_JUST_STARTED || !overlayAdded) return;
        if (token == 0L || token == lastBlinkToken) return;
        lastBlinkToken = token;
        try {
            stopBlink();
            ValueAnimator animator = ValueAnimator.ofInt(BLINK_MAX_ALPHA, BLINK_MIN_ALPHA);
            animator.setDuration(BLINK_HALF_CYCLE_MS);
            animator.setRepeatMode(ValueAnimator.REVERSE);
            animator.setRepeatCount(BLINK_REPEAT_COUNT);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(animation -> {
                if (!overlayAdded) return;
                Object value = animation.getAnimatedValue();
                if (value instanceof Integer) drawable.setAlpha((Integer) value);
            });
            animator.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    if (blink == animation) settleBlink();
                }
                @Override public void onAnimationCancel(Animator animation) {
                    if (blink == animation) settleBlink();
                }
            });
            blink = animator;
            animator.start();
        } catch (RuntimeException | LinkageError ignored) {
            // A failing animation must leave the hint visible at full strength.
            settleBlink();
        }
    }

    private void settleBlink() {
        blink = null;
        try {
            drawable.setAlpha(BLINK_MAX_ALPHA);
        } catch (RuntimeException ignored) {
            // The drawable is already detached; nothing to restore.
        }
    }

    private void stopBlink() {
        ValueAnimator running = blink;
        blink = null;
        if (running == null) return;
        try {
            running.cancel();
        } catch (RuntimeException ignored) {
            // Cancelling is best effort; alpha is restored below.
        }
        try {
            drawable.setAlpha(BLINK_MAX_ALPHA);
        } catch (RuntimeException ignored) {
            // The drawable is already detached; nothing to restore.
        }
    }

    /** Fixed-string diagnostic so a device check can tell the signal apart from the layout. */
    private void report(int state) {
        if (lastReported == state) return;
        lastReported = state;
        try {
            DataSavingDiagnostics.onCacheIndicator(state);
        } catch (RuntimeException | LinkageError ignored) {
            // A missing diagnostics class must not affect the hint.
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
     * Returns 0 when the row can carry the hint, otherwise the classification of the first
     * condition that fails. The hint is advisory, so any doubt means "do not draw".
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
     * Places the glyph on the same line as the three-dot button and the collapse chevron,
     * immediately to its left, so the row keeps its height and nothing moves.
     * Returns false when there is no room, leaving {@link #visible} undefined.
     */
    private boolean glyphBounds(View menu) {
        int size = dp(20);
        menu.getLocationInWindow(menuPosition);
        page.getLocationInWindow(pagePosition);
        int pageX = pagePosition[0];
        int pageY = pagePosition[1];
        // The touch target is much wider than the three dots it draws, so the glyph is placed from
        // the centre of that target and kept clear of the drawn dots and of the button beside it.
        int centerX = menuPosition[0] - pageX + menu.getWidth() / 2;
        int centerY = menuPosition[1] - pageY + menu.getHeight() / 2;
        int dotsHalfWidth = dp(9);
        int left = centerX - dotsHalfWidth - dp(4) - size;
        int top = centerY - size / 2;
        if (left < 0 || top < 0) return false;
        if (left + size > page.getWidth() || top + size > page.getHeight()) return false;
        // Refuse rather than cover a stock button: the row must keep its look and its taps.
        if (overlapsSibling(menu, left, top, left + size, top + size, pageX, pageY)) return false;
        visible.set(left, top, left + size, top + size);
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
            // smaller side is the most a drawn glyph can reach.
            int inset = Math.min(child.getWidth(), child.getHeight()) / 4;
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
        stopBlink();
        if (!overlayAdded) return;
        overlayAdded = false;
        try {
            page.getOverlay().remove(drawable);
        } catch (RuntimeException ignored) {
            // The overlay may already be gone with the window; the reference is dropped here.
        }
    }

    /**
     * YouTube Music's own "downloaded" mark: the filled circle with a check cut out, from the
     * app's {@code yt_fill_downloaded_vd_theme_24} vector (same 24 unit viewport and path data),
     * drawn in the same plain white as the neighbouring three-dot and cast icons.
     */
    private static final class IndicatorDrawable extends Drawable {
        /** The vector's viewport width and height. */
        private static final float VIEWPORT = 24f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path badge = new Path();
        private int alpha = 0xFF;

        IndicatorDrawable() {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            // Circle: M12,2C6.5,2 2,6.5 2,12c0,5.5 4.5,10 10,10s10,-4.5 10,-10C22,6.5 17.5,2 12,2z
            badge.moveTo(12f, 2f);
            badge.cubicTo(6.5f, 2f, 2f, 6.5f, 2f, 12f);
            badge.cubicTo(2f, 17.5f, 6.5f, 22f, 12f, 22f);
            badge.cubicTo(17.5f, 22f, 22f, 17.5f, 22f, 12f);
            badge.cubicTo(22f, 6.5f, 17.5f, 2f, 12f, 2f);
            badge.close();
            // Check, cut out of the circle: M9.8,16.9l-3.3,-3.3l1.4,-1.4l1.9,1.9l6.3,-6.3l1.4,1.4L9.8,16.9z
            badge.moveTo(9.8f, 16.9f);
            badge.lineTo(6.5f, 13.6f);
            badge.lineTo(7.9f, 12.2f);
            badge.lineTo(9.8f, 14.1f);
            badge.lineTo(16.1f, 7.8f);
            badge.lineTo(17.5f, 9.2f);
            badge.close();
            badge.setFillType(Path.FillType.EVEN_ODD);
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            int width = bounds.width();
            int height = bounds.height();
            if (width <= 0 || height <= 0) return;
            int save = canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.scale(width / VIEWPORT, height / VIEWPORT);
            canvas.drawPath(badge, paint);
            canvas.restoreToCount(save);
        }

        /** Scales the drawn alpha, so the hint can fade or blink without touching the geometry. */
        @Override public void setAlpha(int alpha) {
            int clamped = Math.max(0, Math.min(0xFF, alpha));
            if (this.alpha == clamped) return;
            this.alpha = clamped;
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
