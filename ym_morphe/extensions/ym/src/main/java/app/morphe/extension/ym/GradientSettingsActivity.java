package app.morphe.extension.ym;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Switch;

/** A small standalone settings screen; does not depend on Morphe's shared extension. */
public final class GradientSettingsActivity extends Activity {
    static final String PREFS = "ym_morphe_settings";
    static final String STRENGTH = "artwork_color_strength";
    static final int DEFAULT_STRENGTH = 100;
    static final String APP_THEME_STRENGTH = "app_theme_color_strength";
    static final int DEFAULT_APP_THEME_STRENGTH = 100;

    /** Called before the host starts a preference intent; keep all other intents untouched. */
    public static void routeIntent(Activity activity, Intent intent) {
        if (activity != null && intent != null
                && "app.morphe.extension.ym.GRADIENT_SETTINGS".equals(intent.getAction())) {
            intent.setClass(activity, GradientSettingsActivity.class);
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (24 * density + 0.5f);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setFocusableInTouchMode(true);
        layout.setPadding(pad, pad, pad, pad);
        TextView title = new TextView(this);
        title.setText("グラデーションのジャケット色への寄せ具合");
        title.setTextSize(20);
        layout.addView(title);
        TextView value = new TextView(this);
        value.setPadding(0, pad / 2, 0, 0);
        layout.addView(value);
        SeekBar seek = new SeekBar(this);
        seek.setMax(100);
        int initial = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(STRENGTH, DEFAULT_STRENGTH);
        seek.setProgress(Math.max(0, Math.min(100, initial)));
        value.setText(seek.getProgress() + "%");
        seek.setContentDescription("ジャケット色への寄せ具合");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                value.setText(progress + "%");
                if (fromUser) getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(STRENGTH, progress).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        layout.addView(seek);
        TextView explanation = new TextView(this);
        explanation.setText("0%：テーマの背景色　100%：ぼかしたジャケット画像。文字が読めるよう明るさを調整します。");
        layout.addView(explanation);
        ArtworkTheme.initialize(this);
        addAppThemeStrengthSlider(layout, pad);
        Switch pills = new Switch(this);
        pills.setText("音声・動画の切り替えボタンを非表示");
        pills.setPadding(0, pad, 0, 0);
        pills.setChecked(getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(AudioVideoPill.ENABLED, false));
        pills.setOnCheckedChangeListener((button, checked) ->
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putBoolean(AudioVideoPill.ENABLED, checked).apply());
        layout.addView(pills);
        TextView pillsDescription = new TextView(this);
        pillsDescription.setText("プレイヤー上部の切り替えボタンだけを隠します。変更後はアプリを再起動してください。");
        layout.addView(pillsDescription);
        Button close = new Button(this);
        close.setText("閉じる");
        close.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(-2, -2);
        buttonParams.gravity = Gravity.END;
        layout.addView(close, buttonParams);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(ArtworkTheme.background(new android.graphics.drawable.ColorDrawable(
                android.graphics.Color.TRANSPARENT), ArtworkSurfaceDrawable.CANVAS));
        scroll.addView(layout);
        setContentView(scroll);
        if (state == null) layout.requestFocus();
    }

    /**
     * 0–100% strength slider shared by both app-wide theme engines.
     *
     * <p>Dragging it applies the new strength immediately, so no restart is needed. The stored
     * preference is the only value written; each engine derives its own default when it is still
     * absent (the legacy engine keeps its switch semantics, the restored engine stays at 100%).
     */
    private void addAppThemeStrengthSlider(LinearLayout layout, int pad) {
        TextView heading = new TextView(this);
        heading.setText("アプリ全体のテーマへのジャケット色反映度");
        heading.setPadding(0, pad, 0, 0);
        layout.addView(heading);
        TextView value = new TextView(this);
        value.setPadding(0, pad / 2, 0, 0);
        layout.addView(value);
        SeekBar seek = new SeekBar(this);
        seek.setMax(100);
        int initial = AppThemeController.installed()
                ? AppThemeController.getStrength(this)
                : ArtworkTheme.getStrength(this);
        seek.setProgress(Math.max(0, Math.min(100, initial)));
        value.setText(seek.getProgress() + "%");
        seek.setContentDescription("アプリ全体のテーマへのジャケット色反映度");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                value.setText(progress + "%");
                if (!fromUser) return;
                // The legacy engine reacts to the preference change notification on its own.
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putInt(APP_THEME_STRENGTH, progress).apply();
                if (AppThemeController.installed()) AppThemeController.refreshAllLater();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        layout.addView(seek);
        TextView explanation = new TextView(this);
        explanation.setText("0%：標準の黒背景　100%：ホーム・ナビバー・アプリ全体にジャケット色を反映します。再起動は不要です。");
        layout.addView(explanation);
    }
}
