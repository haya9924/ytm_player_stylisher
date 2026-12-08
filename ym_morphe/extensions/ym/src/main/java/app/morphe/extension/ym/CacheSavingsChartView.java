package app.morphe.extension.ym;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import java.util.Locale;

/**
 * Canvas-only visualisation of the estimated monthly data savings shown in the cache settings
 * preview card.
 *
 * <p>Two charts are drawn:
 * <ol>
 *   <li>stacked horizontal comparison bars for "標準（保持なし）" versus "現在の設定";</li>
 *   <li>a budget-capacity comparison across the 128/256/512/1024 MB presets (plus the active
 *       effective budget when it is not one of them), highlighting the selected budget.</li>
 * </ol>
 *
 * <p>The view is purely presentational: it holds no Android framework dependency beyond
 * {@link View}/{@link Canvas}/{@link Paint}/{@link RectF}, never performs I/O and never mutates
 * anything outside its own drawing state.
 */
final class CacheSavingsChartView extends View {
    private static final int TEAL = 0xFF26A69A;
    private static final int TEAL_LIGHT = 0xFF4DB6AC;
    private static final int AMBER = 0xFFFFB74D;
    private static final int SLATE = 0x44FFFFFF;
    private static final int ACCENT = 0xFF8CC8FF;
    private static final int TEXT_PRIMARY = 0xFFE6EFF6;
    private static final int TEXT_SECONDARY = 0xFFB0BEC5;

    private static final long MIB = 1024L * 1024L;
    private static final int MAX_BUDGET_BARS = 8;
    private static final String PLACEHOLDER =
            "有効な数値を入力すると、ここに月間削減量のグラフが表示されます。";

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint measurePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private boolean hasData;
    private String placeholder = PLACEHOLDER;
    private long baselineBytes;
    private long standardSavedBytes;
    private long plainLruSavedBytes;
    private long retentionBonusBytes;
    private long activeBudgetBytes;
    private boolean retentionEnabled;
    private int[] budgetsMiB = new int[0];
    private long[] budgetSavedBytes = new long[0];

    public CacheSavingsChartView(Context context) {
        super(context);
        initialize();
    }

    public CacheSavingsChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        initialize();
    }

    private void initialize() {
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
        text.setStyle(Paint.Style.FILL);
    }

    /**
     * Publishes the estimate and the per-budget comparison bars. Invalid or mismatched input falls
     * back to the friendly placeholder instead of leaving stale bars on screen.
     *
     * @param estimate current estimate, or {@code null} to clear
     * @param comparisonBudgetsMiB budget presets compared in chart 2, in MiB
     * @param comparisonSavedBytes estimated monthly savings for each preset, same length
     * @param retentionEnabled whether priority retention is on (drives the legend and stacking)
     */
    void setChartData(CacheSavingsEstimator.Estimate estimate, int[] comparisonBudgetsMiB,
            long[] comparisonSavedBytes, boolean retentionEnabled) {
        if (estimate == null || comparisonBudgetsMiB == null || comparisonSavedBytes == null
                || comparisonBudgetsMiB.length == 0
                || comparisonBudgetsMiB.length != comparisonSavedBytes.length) {
            clearData(null);
            return;
        }
        int count = Math.min(comparisonBudgetsMiB.length, MAX_BUDGET_BARS);
        int[] budgets = new int[count];
        long[] saved = new long[count];
        for (int i = 0; i < count; i++) {
            budgets[i] = Math.max(0, comparisonBudgetsMiB[i]);
            saved[i] = Math.max(0L, comparisonSavedBytes[i]);
        }
        this.budgetsMiB = budgets;
        this.budgetSavedBytes = saved;
        this.baselineBytes = Math.max(estimate.monthlyTotalSavedBytes,
                Math.max(0L, estimate.monthlyBaselineBytes));
        this.standardSavedBytes = Math.max(0L, estimate.monthlyStandardSavedBytes);
        this.plainLruSavedBytes = Math.max(0L, estimate.monthlyPlainLruSavedBytes);
        this.retentionBonusBytes = retentionEnabled
                ? Math.max(0L, estimate.monthlyRetentionBonusBytes) : 0L;
        this.activeBudgetBytes = estimate.effectiveBudgetBytes;
        this.retentionEnabled = retentionEnabled;
        this.hasData = true;
        this.placeholder = PLACEHOLDER;
        setContentDescription(describe(estimate));
        requestLayout();
        invalidate();
    }

    /** Restores the placeholder state with the default prompt. */
    void clearData() {
        clearData(null);
    }

    /** Restores the placeholder state, optionally with a caller-supplied friendly message. */
    void clearData(String message) {
        hasData = false;
        budgetsMiB = new int[0];
        budgetSavedBytes = new long[0];
        baselineBytes = 0L;
        standardSavedBytes = 0L;
        plainLruSavedBytes = 0L;
        retentionBonusBytes = 0L;
        activeBudgetBytes = 0L;
        retentionEnabled = false;
        placeholder = message == null || message.trim().isEmpty() ? PLACEHOLDER : message;
        setContentDescription(placeholder);
        requestLayout();
        invalidate();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthSize = MeasureSpec.getSize(widthMeasureSpec);
        int widthMode = MeasureSpec.getMode(widthMeasureSpec);
        int resolvedWidth = widthMode == MeasureSpec.UNSPECIFIED
                ? Math.round(320 * density()) : widthSize;
        int desiredHeight = hasData
                ? dataHeightPx() : placeholderHeightPx(resolvedWidth - 2 * dp(2));
        int heightMode = MeasureSpec.getMode(heightMeasureSpec);
        int resolvedHeight;
        if (heightMode == MeasureSpec.EXACTLY) {
            resolvedHeight = MeasureSpec.getSize(heightMeasureSpec);
        } else if (heightMode == MeasureSpec.AT_MOST) {
            resolvedHeight = Math.min(desiredHeight, MeasureSpec.getSize(heightMeasureSpec));
        } else {
            resolvedHeight = desiredHeight;
        }
        setMeasuredDimension(resolveSize(resolvedWidth, widthMeasureSpec), resolvedHeight);
    }

    private int dataHeightPx() {
        // base + chart-1 title + two (label + bar + caption) rows + legend + chart-2 title
        // + value band + bar area + MB labels + descender tail. Keep the tail > 13dp so the
        // bottom MB label baseline and its descenders stay inside the measured height.
        return Math.round(dp(2) + dp(18) + 2 * (dp(16) + dp(2) + dp(14) + dp(11) + dp(9))
                + dp(22) + dp(10) + dp(18) + dp(14) + dp(76) + dp(20) + dp(14));
    }

    private int placeholderHeightPx(float availableWidth) {
        int lines = splitLines(placeholder, Math.max(0f, availableWidth)).length;
        return Math.round(Math.max(dp(56), lines * dp(16) + dp(16)));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = dp(2);
        float right = getWidth() - dp(2);
        if (right <= left) return;
        if (!hasData) {
            drawPlaceholder(canvas, left, right);
            return;
        }
        float y = dp(2);
        y = drawComparisonChart(canvas, left, right, y);
        drawBudgetChart(canvas, left, right, y);
    }

    private void drawPlaceholder(Canvas canvas, float left, float right) {
        text.setColor(TEXT_SECONDARY);
        text.setTextSize(dp(11));
        String[] lines = splitLines(placeholder, right - left);
        float lineHeight = dp(16);
        float y = Math.max(dp(16), (getHeight() - lines.length * lineHeight) / 2f + dp(10));
        for (String line : lines) {
            canvas.drawText(line, left, y, text);
            y += lineHeight;
        }
    }

    /** Chart 1: stacked comparison bars for the standard budget and the current setting. */
    private float drawComparisonChart(Canvas canvas, float left, float right, float y) {
        text.setTextSize(dp(12));
        text.setFakeBoldText(true);
        text.setColor(TEXT_PRIMARY);
        canvas.drawText("月間データ削減量の比較（推測）", left, y + dp(13), text);
        text.setFakeBoldText(false);
        y += dp(18);

        long stackedCurrent = plainLruSavedBytes + retentionBonusBytes;
        y = drawStackedRow(canvas, left, right, y, "標準（保持なし）",
                standardSavedBytes, 0L, standardSavedBytes);
        y = drawStackedRow(canvas, left, right, y, retentionEnabled ? "現在の設定（優先保持あり）"
                : "現在の設定（優先保持オフ）", plainLruSavedBytes, retentionBonusBytes,
                stackedCurrent);

        // Legend: squares plus labels, measured so they never collide on narrow widths.
        text.setTextSize(dp(10));
        float square = dp(8);
        String[] labels = retentionEnabled
                ? new String[] {"基本キャッシュ", "優先保持", "通信目安"}
                : new String[] {"基本キャッシュ", "通信目安"};
        int[] colors = retentionEnabled
                ? new int[] {TEAL, AMBER, SLATE} : new int[] {TEAL, SLATE};
        // Shrink the legend text (never below 9dp) before it can overlap the card edge.
        float gap = dp(8);
        float needed = 0f;
        for (String label : labels) {
            needed += square + dp(4) + text.measureText(label) + gap;
        }
        if (needed > right - left) text.setTextSize(dp(9));
        float x = left;
        for (int i = 0; i < labels.length; i++) {
            if (i > 0) x += dp(8);
            if (x >= right) break;
            x = drawLegendItem(canvas, x, y + dp(7), square, colors[i], labels[i]);
        }
        return y + dp(22) + dp(10);
    }

    private float drawStackedRow(Canvas canvas, float left, float right, float y, String label,
            long primaryBytes, long bonusBytes, long totalBytes) {
        text.setTextSize(dp(11));
        text.setColor(TEXT_PRIMARY);
        float baseline = y + dp(12);
        String valueText = formatMiB(totalBytes) + " / 月";
        text.setFakeBoldText(true);
        float valueWidth = text.measureText(valueText);
        text.setFakeBoldText(false);
        canvas.drawText(fitLabel(label, Math.max(0f, right - left - valueWidth - dp(8))),
                left, baseline, text);
        text.setFakeBoldText(true);
        text.setColor(ACCENT);
        drawRightAligned(canvas, valueText, right, baseline);
        text.setFakeBoldText(false);
        y += dp(16) + dp(2);

        float barTop = y;
        float barBottom = y + dp(14);
        float barWidth = right - left;
        long scaleBytes = Math.max(this.baselineBytes, Math.max(totalBytes, primaryBytes + bonusBytes));
        rect.set(left, barTop, right, barBottom);
        fill.setColor(SLATE);
        canvas.drawRoundRect(rect, dp(7), dp(7), fill);

        if (scaleBytes > 0L && barWidth > 0f) {
            float cursor = left;
            float primaryWidth = barWidth * clampFraction(primaryBytes, scaleBytes);
            if (primaryWidth > 0f) {
                drawSegment(canvas, cursor, cursor + primaryWidth, barTop, barBottom, TEAL);
                cursor += primaryWidth;
            }
            float bonusWidth = barWidth * clampFraction(bonusBytes, scaleBytes);
            if (bonusWidth > 0f) {
                drawSegment(canvas, cursor, Math.min(right, cursor + bonusWidth), barTop, barBottom,
                        retentionEnabled ? AMBER : TEAL_LIGHT);
            }
        }
        // Exact per-segment MB caption right under the bar.
        y += dp(14) + dp(11);
        text.setTextSize(dp(9));
        text.setFakeBoldText(false);
        StringBuilder caption = new StringBuilder("基本 ").append(formatMiB(primaryBytes));
        if (bonusBytes > 0L) {
            caption.append(" ＋ 優先保持 ").append(formatMiB(bonusBytes));
        }
        caption.append(" ＝ 合計 ").append(formatMiB(primaryBytes + bonusBytes));
        canvas.drawText(fitLabel(caption.toString(), barWidth), left, y, text);
        return y + dp(9);
    }

    /** Draws one stacked segment with a small rounded cap inside its slot. */
    private void drawSegment(Canvas canvas, float left, float right, float top, float bottom,
            int color) {
        if (right <= left) return;
        float radius = Math.min(dp(3), (right - left) * 0.5f);
        fill.setColor(color);
        rect.set(left, top, right, bottom);
        canvas.drawRoundRect(rect, radius, radius, fill);
    }

    private float drawLegendItem(Canvas canvas, float x, float centerY, float square, int color,
            String label) {
        fill.setColor(color);
        rect.set(x, centerY - square * 0.5f, x + square, centerY + square * 0.5f);
        canvas.drawRoundRect(rect, dp(2), dp(2), fill);
        text.setColor(TEXT_SECONDARY);
        canvas.drawText(label, x + square + dp(4), centerY + dp(3), text);
        return x + square + dp(4) + text.measureText(label);
    }

    /** Chart 2: per-budget savings bars with the active effective budget highlighted. */
    private void drawBudgetChart(Canvas canvas, float left, float right, float y) {
        text.setTextSize(dp(12));
        text.setFakeBoldText(true);
        text.setColor(TEXT_PRIMARY);
        canvas.drawText("キャッシュ上限別の月間節約目安", left, y + dp(13), text);
        text.setFakeBoldText(false);
        y += dp(18);

        int count = budgetsMiB.length;
        if (count == 0) return;
        // Reserve a band above the bars for the exact MB value labels.
        y += dp(14);
        float chartHeight = dp(76);
        float slotWidth = (right - left) / count;
        long maxSaved = 1L;
        for (long saved : budgetSavedBytes) maxSaved = Math.max(maxSaved, saved);
        long activeMiB = Math.round(activeBudgetBytes / (double) MIB);

        for (int i = 0; i < count; i++) {
            float slotLeft = left + i * slotWidth;
            float centerX = slotLeft + slotWidth * 0.5f;
            float barWidth = Math.max(dp(8), slotWidth * 0.52f);
            float barLeft = centerX - barWidth * 0.5f;
            float barRight = centerX + barWidth * 0.5f;
            float fraction = clampFraction(budgetSavedBytes[i], maxSaved);
            float barHeight = Math.max(dp(2), chartHeight * fraction);
            float barTop = y + chartHeight - barHeight;
            boolean selected = budgetsMiB[i] == activeMiB;
            rect.set(barLeft, barTop, barRight, y + chartHeight);
            fill.setColor(selected ? ACCENT : TEAL_LIGHT);
            canvas.drawRoundRect(rect, dp(3), dp(3), fill);

            text.setTextSize(dp(9));
            text.setColor(selected ? ACCENT : TEXT_PRIMARY);
            text.setFakeBoldText(selected);
            drawCenteredFitted(canvas, formatMiB(budgetSavedBytes[i]), centerX,
                    barTop - dp(3), slotWidth - dp(2), dp(7), selected);
            text.setFakeBoldText(false);
            text.setColor(selected ? ACCENT : TEXT_SECONDARY);
            drawCenteredFitted(canvas, budgetsMiB[i] + "MB", centerX, y + chartHeight + dp(13),
                    slotWidth - dp(2), dp(7), selected);
        }
        // Baseline under the bars keeps every column visually grounded.
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1f, dp(1)));
        stroke.setColor(0x55FFFFFF);
        canvas.drawLine(left, y + chartHeight, right, y + chartHeight, stroke);
    }

    private void drawRightAligned(Canvas canvas, String value, float right, float baseline) {
        canvas.drawText(value, right - text.measureText(value), baseline, text);
    }

    private void drawCentered(Canvas canvas, String value, float centerX, float baseline) {
        canvas.drawText(value, centerX - text.measureText(value) * 0.5f, baseline, text);
    }

    /**
     * Draws {@code value} centered in its slot, shrinking the paint down to {@code minSize} and
     * finally clipping the slot so adjacent budget labels can never overlap.
     */
    private void drawCenteredFitted(Canvas canvas, String value, float centerX, float baseline,
            float maxWidth, float minSize, boolean bold) {
        if (maxWidth <= 0f) return;
        int save = canvas.save();
        canvas.clipRect(centerX - maxWidth * 0.5f, baseline - dp(12),
                centerX + maxWidth * 0.5f, baseline + dp(4));
        text.setFakeBoldText(bold);
        float size = text.getTextSize();
        while (size > minSize && text.measureText(value) > maxWidth) {
            size = Math.max(minSize, size - dp(0.5f));
            text.setTextSize(size);
        }
        drawCentered(canvas, value, centerX, baseline);
        text.setFakeBoldText(false);
        text.setTextSize(dp(9));
        canvas.restoreToCount(save);
    }

    private static float clampFraction(long value, long total) {
        if (value <= 0L || total <= 0L) return 0f;
        return Math.min(1f, (float) ((double) value / (double) total));
    }

    private String[] splitLines(String value, float maxWidth) {
        Paint measure = measurePaint;
        measure.setTextSize(dp(11));
        float limit = Math.max(dp(8), maxWidth);
        java.util.ArrayList<String> lines = new java.util.ArrayList<>();
        for (String paragraph : value.split("\n", -1)) {
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < paragraph.length(); i++) {
                char c = paragraph.charAt(i);
                line.append(c);
                if (measure.measureText(line.toString()) > limit && line.length() > 1) {
                    // Character-level wrap keeps long Japanese runs inside the card.
                    line.setLength(line.length() - 1);
                    lines.add(line.toString());
                    line.setLength(0);
                    line.append(c);
                }
            }
            if (line.length() > 0) lines.add(line.toString());
        }
        return lines.isEmpty() ? new String[] {value} : lines.toArray(new String[0]);
    }

    /** Ellipsizes a row label so it cannot run into the right-aligned value. */
    private String fitLabel(String label, float maxWidth) {
        Paint measure = measurePaint;
        measure.setTextSize(dp(11));
        if (measure.measureText(label) <= maxWidth) return label;
        String ellipsis = "…";
        StringBuilder fitted = new StringBuilder();
        for (int i = 0; i < label.length(); i++) {
            fitted.append(label.charAt(i));
            if (measure.measureText(fitted.toString() + ellipsis) > maxWidth) {
                fitted.setLength(Math.max(0, fitted.length() - 1));
                break;
            }
        }
        return fitted + ellipsis;
    }

    private String describe(CacheSavingsEstimator.Estimate estimate) {
        return String.format(Locale.ROOT,
                "月間削減量のグラフ。標準 %s、現在の設定 %s（基本 %s、優先保持 %s）、上限 %s。",
                formatMiB(estimate.monthlyStandardSavedBytes),
                formatMiB(estimate.monthlyTotalSavedBytes),
                formatMiB(estimate.monthlyPlainLruSavedBytes),
                formatMiB(estimate.monthlyRetentionBonusBytes),
                formatMiB(estimate.effectiveBudgetBytes));
    }

    /** MiB formatting shared with the settings preview text. */
    private static String formatMiB(long bytes) {
        return GradientSettingsActivity.formatMiB(bytes);
    }

    private float density() {
        return getResources().getDisplayMetrics().density;
    }

    private float dp(float value) {
        return value * density();
    }
}
