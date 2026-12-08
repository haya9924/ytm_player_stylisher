package app.morphe.extension.ym;

import android.graphics.Rect;
import android.view.Menu;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.PopupMenu;

/** Connects the stock fullscreen overflow listener to the live, original action row. */
public final class PlayerActionMenu implements View.OnAttachStateChangeListener {
    private static final int PLAYER_PAGE = 0x7f0b08fc;
    private static final int ACTION_BAR = 0x7f0b0df2;
    private static final int MENU_ORIGINAL = 1;
    private static final int MENU_TRACK = 2;

    private final View anchor;
    private final PlayerActionRow row;
    private final View.OnClickListener original;
    private final Rect bounds = new Rect();
    private final ViewTreeObserver.OnPreDrawListener onPreDraw = this::update;
    private ViewTreeObserver observer;
    private PopupMenu popup;
    private long generation;
    private boolean expanded;

    private PlayerActionMenu(View anchor, PlayerActionRow row, View.OnClickListener original) {
        this.anchor = anchor;
        this.row = row;
        this.original = original;
    }

    /** Replaces the exact stock contextual_menu listener registration on 9.30.53. */
    public static void bind(View anchor, View.OnClickListener original) {
        View page = anchor;
        while (page.getId() != PLAYER_PAGE) {
            ViewParent parent = page.getParent();
            if (!(parent instanceof View)) {
                anchor.setOnClickListener(original);
                return;
            }
            page = (View) parent;
        }
        View view = page.findViewById(ACTION_BAR);
        if (original == null || !(view instanceof PlayerActionRow)) {
            anchor.setOnClickListener(original);
            return;
        }
        PlayerActionMenu menu = new PlayerActionMenu(anchor, (PlayerActionRow) view, original);
        anchor.setOnClickListener(menu::onClick);
        anchor.addOnAttachStateChangeListener(menu);
        menu.row.setInvalidationListener(menu::invalidate);
        if (anchor.isAttachedToWindow()) menu.onViewAttachedToWindow(anchor);
    }

    @Override
    public void onViewAttachedToWindow(View view) {
        observer = view.getViewTreeObserver();
        observer.addOnPreDrawListener(onPreDraw);
    }

    @Override
    public void onViewDetachedFromWindow(View view) {
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(onPreDraw);
        observer = null;
        invalidate();
    }

    /** Native renderer is clearing/replacing these chips, or the player is leaving the screen. */
    private void invalidate() {
        generation++;
        expanded = false;
        if (popup != null) popup.dismiss();
        row.setCollapsed(false);
    }

    private boolean available() {
        if (!anchor.isAttachedToWindow() || anchor.getWindowVisibility() != View.VISIBLE
                || !anchor.isShown() || !anchor.isEnabled() || !anchor.getGlobalVisibleRect(bounds)
                || !row.isAttachedToWindow() || !row.isShown()) return false;
        for (View view = anchor; view != null; ) {
            if (view.getAlpha() <= 0.01f) return false;
            ViewParent parent = view.getParent();
            view = parent instanceof View ? (View) parent : null;
        }
        return row.hasActions();
    }

    private boolean update() {
        if (!available()) {
            if (expanded || popup != null || row.isCollapsed()) invalidate();
            return true;
        }
        boolean wasCollapsed = row.isCollapsed();
        row.setCollapsed(!expanded);
        // Don't draw a frame with the previous row geometry when actions first mount.
        return wasCollapsed == row.isCollapsed();
    }

    private void onClick(View view) {
        if (available() && showMenu()) return;
        original.onClick(view);
    }

    private boolean showMenu() {
        if (popup != null) return true;
        try {
            boolean japanese = "ja".equals(anchor.getResources().getConfiguration().getLocales().get(0).getLanguage());
            PopupMenu next = new PopupMenu(anchor.getContext(), anchor);
            long openedFor = generation;
            next.getMenu().add(Menu.NONE, MENU_ORIGINAL, Menu.NONE, japanese ? "標準メニュー" : "Standard menu");
            next.getMenu().add(Menu.NONE, MENU_TRACK, Menu.NONE, expanded
                    ? (japanese ? "操作ボタンを閉じる" : "Close action buttons")
                    : (japanese ? "曲の操作" : "Track actions"));
            next.setOnMenuItemClickListener(item -> {
                if (openedFor != generation || !available()) return true;
                if (item.getItemId() == MENU_ORIGINAL) {
                    original.onClick(anchor);
                    return true;
                }
                if (item.getItemId() == MENU_TRACK) {
                    expanded = !expanded;
                    row.setCollapsed(!expanded);
                    return true;
                }
                return false;
            });
            next.setOnDismissListener(ignored -> {
                if (popup == next) popup = null;
            });
            popup = next;
            next.show();
            return true;
        } catch (RuntimeException popupUnavailable) {
            // Leave the original chips reachable if the window cannot display the overflow.
            invalidate();
            expanded = true;
            return false;
        }
    }
}
