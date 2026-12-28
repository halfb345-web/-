package dz.bil.istighfar;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.net.TrafficStats;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.time.LocalDate;
import java.util.Locale;

/**
 * One service for both features. An accessibility overlay is the window type
 * a normal app can draw above the status bar.
 */
public class BarService extends AccessibilityService
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final String CHANNEL = "speed";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TickerView ticker;
    private long lastBytes;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateSpeed();
            handler.postDelayed(this, 1000);
        }
    };

    @Override protected void onServiceConnected() {
        ticker = new TickerView(this);
        getSystemService(WindowManager.class).addView(ticker, layout());
        Prefs.of(this).registerOnSharedPreferenceChangeListener(this);
        apply();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "سرعة الأنترنت", NotificationManager.IMPORTANCE_LOW));
        lastBytes = bytes();
        handler.post(tick);
    }

    private WindowManager.LayoutParams layout() {
        SharedPreferences p = Prefs.of(this);
        int screen = getResources().getDisplayMetrics().widthPixels;
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        int height = id > 0 ? getResources().getDimensionPixelSize(id)
                : (int) (28 * getResources().getDisplayMetrics().density);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                screen * p.getInt("width", 38) / 100, height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.x = screen * p.getInt("x", 33) / 100;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        return lp;
    }

    private void apply() {
        SharedPreferences p = Prefs.of(this);
        ticker.set(p.getString("text", Prefs.TEXT), p.getInt("speed", 40));
        getSystemService(WindowManager.class).updateViewLayout(ticker, layout());
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        // "day" and "used" change every second; only look settings touch the overlay.
        if (ticker != null && key != null && !key.equals("day") && !key.equals("used")) apply();
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (ticker != null) apply();
    }

    private static long bytes() {
        return TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes();
    }

    private void updateSpeed() {
        long now = bytes();
        long delta = Math.max(0, now - lastBytes);
        lastBytes = now;
        SharedPreferences p = Prefs.of(this);
        String today = LocalDate.now().toString();
        long used = (today.equals(p.getString("day", "")) ? p.getLong("used", 0) : 0) + delta;
        p.edit().putString("day", today).putLong("used", used).apply();

        boolean mega = delta >= 1000 * 1024;
        String value = mega ? String.format(Locale.US, "%.1f", delta / 1048576f) : String.valueOf(delta / 1024);
        String unit = mega ? "MB/s" : "KB/s";

        Bitmap icon = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(icon);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xFFFFFFFF);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(52);
        c.drawText(value, 48, 50, paint);
        paint.setTextSize(34);
        c.drawText(unit, 48, 90, paint);

        String total = used >= 1L << 30
                ? String.format(Locale.US, "%.2f GB", used / 1073741824f)
                : used / 1048576 + " MB";
        getSystemService(NotificationManager.class).notify(1, new Notification.Builder(this, CHANNEL)
                .setSmallIcon(Icon.createWithBitmap(icon))
                .setContentTitle(value + " " + unit)
                .setContentText("استهلاك اليوم: " + total)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build());
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(tick);
        if (ticker != null) {
            Prefs.of(this).unregisterOnSharedPreferenceChangeListener(this);
            getSystemService(WindowManager.class).removeView(ticker);
            ticker = null;
        }
        getSystemService(NotificationManager.class).cancel(1);
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { }
}
