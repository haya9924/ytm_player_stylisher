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
import android.view.ViewOverlay;
import android.view.ViewTreeObserver;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Draws a small, non-interactive download badge next to the player overflow anchor while the
 * currently playing track is cached and preferred by the retention policy.
 *
 * <p>The badge is an overlay drawable, so it never changes the anchor's own drawable,
 * visibility, layout params, children, click listener, accessibility properties or the parent
 * layout. It is added to the parent's {@link ViewOverlay} (or the anchor's own overlay as a
 * fallback) and the exact overlay it was added to is tracked so it is always removed again.
 */
final class OverflowCacheBadge implements Runnable, View.OnLayoutChangeListener,
        View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
    private static final long POLL_MS = 750L;
    /** Badge edge in dp: the LTR bounds are anchor.left - 10dp .. anchor.left + 8dp. */
    private static final int BADGE_DP = 18;
    private static final Map<View, WeakReference<OverflowCacheBadge>> badges = new WeakHashMap<>();

    private final View anchor;
    private final BadgeDrawable drawable = new BadgeDrawable();
    private boolean listening;
    private boolean active;
    private boolean scheduled;
    private boolean overlayAdded;
    private ViewTreeObserver observer;
    /** Parent whose overlay currently owns {@link #drawable}, or {@code null} for the fallback. */
    private ViewGroup overlayOwner;
    /** The exact overlay {@link #drawable} was added to; null while hidden. */
    private ViewOverlay activeOverlay;

    private OverflowCacheBadge(View anchor) {
        this.anchor = anchor;
    }

    /** Attaches at most one badge to an anchor; repeated binds reuse the live badge. */
    static void attach(View anchor) {
        if (anchor == null) return;
        try {
            OverflowCacheBadge existing;
            synchronized (badges) {
                WeakReference<OverflowCacheBadge> reference = badges.get(anchor);
                existing = reference == null ? null : reference.get();
            }
            if (existing != null) {
                existing.start();
                return;
            }
            OverflowCacheBadge badge = new OverflowCacheBadge(anchor);
            synchronized (badges) {
                badges.put(anchor, new WeakReference<>(badge));
            }
            badge.start();
        } catch (RuntimeException ignored) {
            // An overlay is optional; the original listener and the row stay untouched.
        }
    }

    private void start() {
        if (!listening) {
            listening = true;
            anchor.addOnAttachStateChangeListener(this);
        }
        if (anchor.isAttachedToWindow()) activate();
    }

    private void activate() {
        if (active) return;
        active = true;
        anchor.addOnLayoutChangeListener(this);
        observer = anchor.getViewTreeObserver();
        if (observer.isAlive()) observer.addOnPreDrawListener(this);
        updateBounds();
        refreshEvidence();
        if (shown()) schedule();
    }

    /** Removes all callbacks, listeners registered here and the overlay drawable. */
    private void deactivate() {
        scheduled = false;
        anchor.removeCallbacks(this);
        if (active) {
            anchor.removeOnLayoutChangeListener(this);
            if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
            observer = null;
            active = false;
        }
        hideBadge();
    }

    private boolean shown() {
        return anchor.isAttachedToWindow() && anchor.isShown()
                && anchor.getWindowVisibility() == View.VISIBLE
                && anchor.getWidth() > 0 && anchor.getHeight() > 0;
    }

    private void schedule() {
        if (scheduled || !shown() || (!overlayAdded && !NativeCacheRetention.badgeMayBeActive())) return;
        scheduled = anchor.postDelayed(this, POLL_MS);
    }

    @Override public void run() {
        scheduled = false;
        if (!anchor.isAttachedToWindow()) {
            deactivate();
            return;
        }
        try {
            updateBounds();
            refreshEvidence();
        } catch (RuntimeException ignored) {
            hideBadge();
        }
        if (shown()) schedule();
        else hideBadge();
    }

    @Override public void onViewAttachedToWindow(View view) {
        activate();
    }

    @Override public void onViewDetachedFromWindow(View view) {
        deactivate();
    }

    @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
            int oldLeft, int oldTop, int oldRight, int oldBottom) {
        try {
            updateBounds();
        } catch (RuntimeException ignored) {
            hideBadge();
        }
        if (shown()) schedule();
    }

    @Override public boolean onPreDraw() {
        // Covers layout-direction changes, parent changes and player window reappearance.
        if (anchor.isAttachedToWindow()) {
            try {
                updateBounds();
            } catch (RuntimeException ignored) {
                hideBadge();
            }
            if (shown()) schedule();
        }
        return true;
    }

    /**
     * Keeps the icon visible for the entire time a retained, cached track plays. The 5s
     * eviction-confirmation window is only one of the retention probes, never the sole one.
     */
    private void refreshEvidence() {
        if (!shown() || !currentTrackRetained()) {
            hideBadge();
            return;
        }
        ViewGroup parent = anchor.getParent() instanceof ViewGroup
                ? (ViewGroup) anchor.getParent() : null;
        ViewOverlay target = parent != null ? parent.getOverlay() : anchor.getOverlay();
        if (overlayAdded && activeOverlay == target) {
            updateBounds();
            return;
        }
        // The parent (and therefore its overlay) can change or the view can be recycled.
        hideBadge();
        try {
            target.add(drawable);
            overlayOwner = parent;
            activeOverlay = target;
            overlayAdded = true;
        } catch (RuntimeException ignored) {
            overlayOwner = null;
            activeOverlay = null;
            overlayAdded = false;
        }
        updateBounds();
    }

    private static boolean currentTrackRetained() {
        try {
            return NativeCacheRetention.currentTrackRetained();
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private void updateBounds() {
        int width = anchor.getWidth();
        int height = anchor.getHeight();
        if (width <= 0 || height <= 0) {
            hideBadge();
            return;
        }
        ViewGroup parent = overlayAdded ? overlayOwner : null;
        int left;
        int top;
        int right;
        int bottom;
        if (parent != null) {
            // Parent coordinates: the 24dp gap left of the centered three-dot glyph.
            int badgeWidth = dp(BADGE_DP);
            int parentWidth = parent.getWidth();
            boolean rtl = anchor.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            if (rtl) {
                left = anchor.getRight() - dp(8);
                right = left + badgeWidth;
            } else {
                left = anchor.getLeft() - dp(10);
                right = left + badgeWidth;
            }
            if (parentWidth > 0) {
                if (left < 0) {
                    right -= left;
                    left = 0;
                }
                if (right > parentWidth) {
                    left -= right - parentWidth;
                    right = parentWidth;
                    if (left < 0) left = 0;
                }
            }
            // The badge is vertically centered on the 48dp anchor, so it always fits its slot.
            top = anchor.getTop() + (height - dp(BADGE_DP)) / 2;
            bottom = top + dp(BADGE_DP);
            int parentHeight = parent.getHeight();
            if (parentHeight > 0) {
                if (top < 0) {
                    bottom -= top;
                    top = 0;
                }
                if (bottom > parentHeight) {
                    top -= bottom - parentHeight;
                    bottom = parentHeight;
                    if (top < 0) top = 0;
                }
            }
        } else {
            // Fallback: the anchor's own overlay draws in anchor-local coordinates.
            int size = Math.min(dp(BADGE_DP), Math.max(0, Math.min(width - 2 * dp(2), height)));
            if (size <= 0) {
                hideBadge();
                return;
            }
            boolean rtl = anchor.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            left = rtl ? width - dp(2) - size : dp(2);
            right = left + size;
            top = Math.max(0, (height - size) / 2);
            bottom = top + size;
        }
        if (right <= left || bottom <= top) {
            hideBadge();
            return;
        }
        Rect current = drawable.getBounds();
        if (current.left == left && current.top == top
                && current.right == right && current.bottom == bottom) return;
        drawable.setBounds(left, top, right, bottom);
        drawable.invalidateSelf();
    }

    private int dp(int value) {
        return Math.round(value * anchor.getResources().getDisplayMetrics().density);
    }

    /** Removes the drawable from the exact overlay it was added to, even after a parent change. */
    private void hideBadge() {
        ViewOverlay overlay = activeOverlay;
        boolean added = overlayAdded;
        activeOverlay = null;
        overlayOwner = null;
        overlayAdded = false;
        if (!added || overlay == null) return;
        try {
            overlay.remove(drawable);
        } catch (RuntimeException ignored) {
            // The overlay may already be detached; the drawable reference is dropped locally.
        }
    }

    /**
     * A high-contrast Canvas-drawn Material download icon: a white arrow dropping into a tray,
     * backed by a subtle dark translucent pill so it stays readable on light or dark artwork.
     */
    private static final class BadgeDrawable extends Drawable {
        private static final int HALO = 0x77000000;
        private static final int OUTLINE = 0x66FFFFFF;
        private static final int GLYPH = Color.WHITE;

        private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tray = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();

        BadgeDrawable() {
            halo.setStyle(Paint.Style.FILL);
            halo.setColor(HALO);
            outline.setStyle(Paint.Style.STROKE);
            outline.setColor(OUTLINE);
            glyph.setStyle(Paint.Style.FILL);
            glyph.setColor(GLYPH);
            tray.setStyle(Paint.Style.STROKE);
            tray.setColor(GLYPH);
            tray.setStrokeCap(Paint.Cap.ROUND);
            tray.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            int width = bounds.width();
            int height = bounds.height();
            if (width <= 0 || height <= 0) return;
            final float size = Math.min(width, height);
            final float radius = size * 0.24f;
            // Subtle dark halo plus a light rim: readable over both light and dark artwork.
            canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom,
                    radius, radius, halo);
            float inset = Math.max(1f, size * 0.05f) / 2f;
            outline.setStrokeWidth(Math.max(1f, size * 0.05f));
            canvas.drawRoundRect(bounds.left + inset, bounds.top + inset,
                    bounds.right - inset, bounds.bottom - inset, radius, radius, outline);

            final float cx = bounds.left + width * 0.5f;
            final float stemTop = bounds.top + height * 0.22f;
            final float stemBottom = bounds.top + height * 0.51f;
            final float stemHalf = width * 0.055f;
            final float headHalf = width * 0.20f;
            final float headBottom = bounds.top + height * 0.64f;

            // Downward arrow: a short stem with a solid triangular head.
            canvas.drawRect(cx - stemHalf, stemTop, cx + stemHalf, stemBottom, glyph);
            arrow.reset();
            arrow.moveTo(cx - headHalf, stemBottom - height * 0.02f);
            arrow.lineTo(cx, headBottom);
            arrow.lineTo(cx + headHalf, stemBottom - height * 0.02f);
            arrow.close();
            canvas.drawPath(arrow, glyph);

            // Tray bracket: a U-shaped receptacle the arrow drops into.
            tray.setStrokeWidth(Math.max(1f, size * 0.075f));
            float trayLeft = bounds.left + width * 0.21f;
            float trayRight = bounds.right - width * 0.21f;
            float trayTop = bounds.top + height * 0.66f;
            float trayBottom = bounds.top + height * 0.80f;
            arrow.reset();
            arrow.moveTo(trayLeft, trayTop);
            arrow.lineTo(trayLeft, trayBottom);
            arrow.lineTo(trayRight, trayBottom);
            arrow.lineTo(trayRight, trayTop);
            canvas.drawPath(arrow, tray);
        }

        @Override public void setAlpha(int alpha) {
            halo.setAlpha(alpha);
            outline.setAlpha(alpha);
            glyph.setAlpha(alpha);
            tray.setAlpha(alpha);
            invalidateSelf();
        }

        @Override public void setColorFilter(ColorFilter colorFilter) {
            halo.setColorFilter(colorFilter);
            outline.setColorFilter(colorFilter);
            glyph.setColorFilter(colorFilter);
            tray.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
