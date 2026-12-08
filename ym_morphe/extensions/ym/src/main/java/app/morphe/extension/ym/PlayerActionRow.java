package app.morphe.extension.ym;

import android.content.Context;
import android.graphics.Canvas;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * The player's action-button row, optionally collapsed without touching the stock views.
 *
 * <p>The row never reparents, clones, hides or re-registers a native action. Collapsing only
 * changes how this container measures, draws and routes input, so the host keeps owning its
 * listeners, visibility and layout params.
 */
public final class PlayerActionRow extends FrameLayout {
    private Runnable invalidationListener;
    private boolean invalidating;
    private boolean collapsed;
    private int contentHeight;
    // IMPORTANT_FOR_ACCESSIBILITY_AUTO; remembered even while the actual mode is overridden.
    private int requestedImportantForAccessibility;

    public PlayerActionRow(Context context, AttributeSet attrs) {
        super(context, attrs);
        requestedImportantForAccessibility = getImportantForAccessibility();
    }

    /**
     * Reports whether any descendant of this row is a visible, enabled native action target.
     * Only direct children and their descendants are inspected, never the row itself.
     */
    boolean hasActions() {
        for (int i = 0; i < getChildCount(); i++) {
            if (hasAction(getChildAt(i))) return true;
        }
        return false;
    }

    void setCollapsed(boolean value) {
        if (collapsed == value) return;
        collapsed = value;
        if (value) {
            View focused = getFocusedChild();
            if (focused != null) focused.clearFocus();
            if (isFocused()) clearFocus();
            super.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        } else {
            super.setImportantForAccessibility(requestedImportantForAccessibility);
        }
        requestLayout();
        invalidate();
    }

    boolean isCollapsed() {
        return collapsed;
    }

    void setInvalidationListener(Runnable listener) {
        invalidationListener = listener;
    }

    @Override public void removeAllViews() {
        notifyInvalidation();
        super.removeAllViews();
    }

    @Override protected void onDetachedFromWindow() {
        notifyInvalidation();
        super.onDetachedFromWindow();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE) notifyInvalidation();
    }

    @Override public void setVisibility(int visibility) {
        if (visibility != getVisibility() && visibility != VISIBLE) notifyInvalidation();
        super.setVisibility(visibility);
    }

    @Override public void setImportantForAccessibility(int mode) {
        requestedImportantForAccessibility = mode;
        super.setImportantForAccessibility(
                collapsed ? IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : mode);
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        contentHeight = getMeasuredHeight();
        // Keep the stock subtree measured at the current size (including after a resize), but
        // consume no space in the parent while access is through the overflow.
        if (collapsed) setMeasuredDimension(getMeasuredWidthAndState(), 0);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, collapsed ? top + contentHeight : bottom);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (!collapsed) super.dispatchDraw(canvas);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        return !collapsed && super.dispatchTouchEvent(event);
    }

    @Override public void addFocusables(ArrayList<View> views, int direction, int focusableMode) {
        if (!collapsed) super.addFocusables(views, direction, focusableMode);
    }

    @Override public void addTouchables(ArrayList<View> views) {
        if (!collapsed) super.addTouchables(views);
    }

    @Override public boolean hasFocusable() {
        return !collapsed && super.hasFocusable();
    }

    private void notifyInvalidation() {
        Runnable listener = invalidationListener;
        if (listener == null || invalidating) return;
        invalidating = true;
        try {
            listener.run();
        } catch (RuntimeException ignored) {
            // Host callbacks must not prevent removeAllViews/detach from reaching the superclass.
        } finally {
            invalidating = false;
        }
    }

    private static boolean hasAction(View view) {
        if (view == null || view.getVisibility() != VISIBLE) return false;
        if (isNativeActionTarget(view)) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasAction(group.getChildAt(i))) return true;
            }
        }
        return false;
    }

    private static boolean isNativeActionTarget(View view) {
        if (!view.isEnabled()) return false;
        if (view.hasOnClickListeners()) return true;
        if (!view.isClickable()) return false;
        if (!TextUtils.isEmpty(view.getContentDescription())) return true;
        if (view instanceof TextView) {
            return !TextUtils.isEmpty(((TextView) view).getText());
        }
        return false;
    }
}
