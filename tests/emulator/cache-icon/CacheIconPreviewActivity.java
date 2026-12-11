package app.morphe.extension.ym;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Emulator check for the player's cache download icon, without the ARM-only YouTube Music APK.
 *
 * <p>The rows mirror the 9.30.53 top controls layout (48dp collapse button, 48dp spacer, the
 * weighted audio/video pill container, the 48dp cast container and the 48dp three-dot button), and
 * the check asks the production {@link CacheSavedIndicator} where it would put its glyph (private
 * constructor plus {@code glyphBounds} through reflection), then draws that same drawable there.
 *
 * <p>Covered cases: the stock row with the pill visible and an empty cast slot, the same row with a
 * visible cast icon, a row where the neighbouring button's drawn icon would be covered (must refuse)
 * and a row where the three-dot sits too close to the page edge (must refuse).
 */
public final class CacheIconPreviewActivity extends Activity {
    private static final String TAG = "YmCacheIconPreview";
    /** The stock contextual-menu id the indicator resolves in the player page. */
    private static final int MENU_ID = 0x7f0b02db;
    private static final int TARGET_DP = 48;
    private static final int ICON_DP = 24;
    private static final int ROW_DP = 80;

    private final List<Row> rows = new ArrayList<>();
    private TextView status;

    /** One preview row: the page, the three-dot view and the expected outcome. */
    private static final class Row {
        FrameLayout page;
        View menu;
        boolean expectedPlaced;
        String caption;
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        float density = getResources().getDisplayMetrics().density;
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(0xFF202124);
        int pad = Math.round(12 * density);
        column.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("キャッシュのダウンロードアイコン（三点ボタンの左 24dp）");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(15);
        column.addView(title);

        addStockRow(column, "標準の行（ピル表示・キャスト空き）", CastMode.EMPTY, true, true);
        addStockRow(column, "標準の行（キャストのアイコン表示中）", CastMode.ICON, true, true);
        addStockRow(column, "隣のボタンが行より小さい行（保守的に描かない）", CastMode.SHORT, false, true);
        addEdgeMenu(column, "三点ボタンが画面左端に近い行（描かない）");

        status = new TextView(this);
        status.setTextColor(0xFF80CBC4);
        status.setTextSize(14);
        column.addView(status);

        setContentView(column);
        column.post(this::check);
    }

    private enum CastMode { EMPTY, ICON, SHORT }

    private void addStockRow(LinearLayout column, String caption, CastMode cast,
            boolean expectedPlaced, boolean visible) {
        float density = getResources().getDisplayMetrics().density;
        TextView label = new TextView(this);
        label.setText(caption);
        label.setTextColor(0xFFBDBDBD);
        label.setTextSize(12);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = Math.round(12 * density);
        column.addView(label, labelParams);

        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(0xFF35363A);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int target = Math.round(TARGET_DP * density);

        View collapse = new StockIconView(this);
        row.addView(collapse, new LinearLayout.LayoutParams(target, target));
        row.addView(new View(this), new LinearLayout.LayoutParams(target, target));
        // The weighted spacer that also hosts the song/video pill.
        FrameLayout pill = new FrameLayout(this);
        row.addView(pill, new LinearLayout.LayoutParams(0, target, 1f));
        if (visible) {
            View pillBody = new View(this);
            pillBody.setBackgroundColor(0xFF263238);
            int pillWidth = Math.round(150 * density);
            int pillHeight = Math.round(40 * density);
            pill.addView(pillBody, new FrameLayout.LayoutParams(pillWidth, pillHeight,
                    Gravity.CENTER));
        }
        FrameLayout castContainer = new FrameLayout(this);
        int castHeight = cast == CastMode.SHORT ? Math.round(40 * density) : target;
        row.addView(castContainer, new LinearLayout.LayoutParams(target, castHeight));
        if (cast == CastMode.ICON) {
            castContainer.addView(new StockIconView(this),
                    new FrameLayout.LayoutParams(target, target, Gravity.CENTER));
        }
        View menu = new StockIconView(this);
        menu.setId(MENU_ID);
        row.addView(menu, new LinearLayout.LayoutParams(target, target));

        page.addView(row, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                Math.round(ROW_DP * density), Gravity.CENTER_VERTICAL));
        column.addView(page, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.round(ROW_DP * density)));

        Row entry = new Row();
        entry.page = page;
        entry.menu = menu;
        entry.expectedPlaced = expectedPlaced;
        entry.caption = caption;
        rows.add(entry);
    }

    /** Three-dot too close to the page's left edge: the glyph would leave the page. */
    private void addEdgeMenu(LinearLayout column, String caption) {
        float density = getResources().getDisplayMetrics().density;
        TextView label = new TextView(this);
        label.setText(caption);
        label.setTextColor(0xFFBDBDBD);
        label.setTextSize(12);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = Math.round(12 * density);
        column.addView(label, labelParams);

        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(0xFF35363A);
        View menu = new StockIconView(this);
        menu.setId(MENU_ID);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                Math.round(TARGET_DP * density), Math.round(TARGET_DP * density));
        params.leftMargin = Math.round(4 * density);
        page.addView(menu, params);
        column.addView(page, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.round(ROW_DP * density)));

        Row entry = new Row();
        entry.page = page;
        entry.menu = menu;
        entry.expectedPlaced = false;
        entry.caption = caption;
        rows.add(entry);
    }

    private void check() {
        float density = getResources().getDisplayMetrics().density;
        int icon = Math.round(ICON_DP * density);
        boolean failed = false;
        String firstFailure = null;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            try {
                if (!row.expectedPlaced) {
                    require(!placed(row), "expected the glyph to be skipped");
                    Log.i(TAG, "row " + i + ": skipped as expected (" + row.caption + ")");
                    continue;
                }
                int[] menuPosition = new int[2];
                int[] pagePosition = new int[2];
                row.menu.getLocationInWindow(menuPosition);
                row.page.getLocationInWindow(pagePosition);
                int menuLeft = menuPosition[0] - pagePosition[0];
                int menuTop = menuPosition[1] - pagePosition[1];

                android.graphics.Rect bounds = place(row);
                require(bounds.width() == icon, "width " + bounds.width() + " != " + icon);
                require(bounds.height() == icon, "height " + bounds.height() + " != " + icon);
                // Same symmetric rounding as the production glyphBounds.
                int expectedLeft = menuLeft
                        + Math.round((row.menu.getWidth() - 3f * icon) / 2f);
                int expectedTop = menuTop
                        + Math.round((row.menu.getHeight() - icon) / 2f);
                require(bounds.left == expectedLeft, "left " + bounds.left
                        + " != " + expectedLeft);
                require(bounds.top == expectedTop, "top " + bounds.top + " != " + expectedTop);
                int menuIconLeft = menuLeft + Math.round((row.menu.getWidth() - icon) / 2f);
                require(bounds.right <= menuIconLeft, "overlaps the three-dot icon box");
                Log.i(TAG, "row " + i + ": glyph " + bounds + " at density "
                        + density + " (menu " + menuLeft + "/" + menuTop + ", "
                        + row.caption + ")");
            } catch (Throwable throwable) {
                Throwable cause = throwable.getCause() != null ? throwable.getCause() : throwable;
                if (!failed) {
                    failed = true;
                    firstFailure = row.caption + ": " + cause;
                }
                Log.e(TAG, "row " + i + ": FAILED: " + cause);
            }
        }
        status.setText(failed
                ? "FAIL: " + firstFailure
                : "PASS: 24dp・三点アイコンと同じ白、そのアイコン枠の左、描けない行は描かない");
        require(!failed, String.valueOf(firstFailure));
    }

    /** One production indicator instance for this preview row, via its private constructor. */
    private Object indicator(Row row) throws Exception {
        Class<?> type = Class.forName("app.morphe.extension.ym.CacheSavedIndicator");
        Constructor<?> constructor = type.getDeclaredConstructor(View.class);
        constructor.setAccessible(true);
        return constructor.newInstance(row.page);
    }

    /** True when the production indicator agrees it can place its glyph on this row. */
    private boolean placed(Row row) throws Exception {
        Class<?> type = Class.forName("app.morphe.extension.ym.CacheSavedIndicator");
        Method glyphBounds = type.getDeclaredMethod("glyphBounds", View.class);
        glyphBounds.setAccessible(true);
        return (Boolean) glyphBounds.invoke(indicator(row), row.menu);
    }

    /** Asks the production indicator for its bounds and draws its own drawable there. */
    private android.graphics.Rect place(Row row) throws Exception {
        Class<?> type = Class.forName("app.morphe.extension.ym.CacheSavedIndicator");
        Object indicator = indicator(row);
        Method glyphBounds = type.getDeclaredMethod("glyphBounds", View.class);
        glyphBounds.setAccessible(true);
        require((Boolean) glyphBounds.invoke(indicator, row.menu), "glyphBounds refused to place");
        Field visible = type.getDeclaredField("visible");
        visible.setAccessible(true);
        android.graphics.Rect bounds = (android.graphics.Rect) visible.get(indicator);
        Field drawableField = type.getDeclaredField("drawable");
        drawableField.setAccessible(true);
        Drawable drawable = (Drawable) drawableField.get(indicator);
        drawable.setBounds(bounds);
        row.page.getOverlay().add(drawable);
        return new android.graphics.Rect(bounds);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    /** Draws YouTube Music's stock three-dot glyph (three 4dp dots at y=6/12/18dp). */
    private static final class StockIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;

        StockIconView(android.content.Context context) {
            super(context);
            density = context.getResources().getDisplayMetrics().density;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
        }

        @Override protected void onDraw(Canvas canvas) {
            float box = 24f * density;
            float left = (getWidth() - box) / 2f;
            float top = (getHeight() - box) / 2f;
            float radius = 2f * density;
            float centerX = left + 12f * density;
            for (int i = 0; i < 3; i++) {
                canvas.drawCircle(centerX, top + (6f + 6f * i) * density, radius, paint);
            }
        }
    }
}
