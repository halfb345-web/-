package dz.bil.istighfar;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/** An accessibility overlay is the window type a normal app can draw above the status bar. */
public class BarService extends AccessibilityService
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    private TickerView ticker;

    @Override protected void onServiceConnected() {
        ticker = new TickerView(this);
        getSystemService(WindowManager.class).addView(ticker, layout());
        Prefs.of(this).registerOnSharedPreferenceChangeListener(this);
        apply();
    }

    private WindowManager.LayoutParams layout() {
        SharedPreferences p = Prefs.of(this);
        int screen = getResources().getDisplayMetrics().widthPixels;
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        int height = id > 0 ? getResources().getDimensionPixelSize(id)
                : (int) (28 * getResources().getDisplayMetrics().density);
        int start = p.getInt("x2", 35);
        int width = Math.max(5, p.getInt("end", 83) - start);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                screen * width / 100, height * 5 / 4, // spare room under the text
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.x = screen * start / 100;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        return lp;
    }

    private void apply() {
        SharedPreferences p = Prefs.of(this);
        ticker.set(p.getString("text2", Prefs.TEXT), p.getInt("speed2", 25));
        getSystemService(WindowManager.class).updateViewLayout(ticker, layout());
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (ticker != null) apply();
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (ticker != null) apply();
    }

    @Override public void onDestroy() {
        if (ticker != null) {
            Prefs.of(this).unregisterOnSharedPreferenceChangeListener(this);
            getSystemService(WindowManager.class).removeView(ticker);
            ticker = null;
        }
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { }
}
