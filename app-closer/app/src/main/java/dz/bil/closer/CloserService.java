package dz.bil.closer;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class CloserService extends AccessibilityService {
    static CloserService instance;

    private enum Step { FORCE_STOP, CONFIRM, STORAGE, CLEAR_CACHE }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::tick;
    private List<String> queue;
    private int index, stopped, cleared;
    private boolean doStop, doCache;
    private Step step;
    private long stepStart;
    private Button overlay;
    private List<String> forceStop, ok, storage, clearCache;

    @Override protected void onServiceConnected() { instance = this; }
    @Override public boolean onUnbind(Intent i) { finish(false); instance = null; return false; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() { finish(false); }

    void start(List<String> packages, boolean stop, boolean cache) {
        if (queue != null || packages.isEmpty()) return;
        forceStop = labels(Labels.FORCE_STOP, "force_stop");
        ok = labels(Labels.OK, "dlg_ok");
        storage = labels(Labels.STORAGE, "storage_settings_for_app", "storage_label", "storage_settings");
        clearCache = labels(Labels.CLEAR_CACHE, "clear_cache_btn_text");
        queue = packages; index = -1; stopped = 0; cleared = 0; doStop = stop; doCache = cache;
        showOverlay();
        next();
    }

    /** Known texts plus whatever this phone's Settings app really calls them. */
    private List<String> labels(String[] known, String... names) {
        List<String> out = new ArrayList<>(Arrays.asList(known));
        try {
            Resources r = getPackageManager().getResourcesForApplication("com.android.settings");
            for (String n : names) {
                int id = r.getIdentifier(n, "string", "com.android.settings");
                if (id != 0) out.add(r.getString(id));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private void next() {
        handler.removeCallbacks(tick);
        if (++index >= queue.size()) { finish(true); return; }
        overlay.setText("إيقاف  ✕   (" + (index + 1) + "/" + queue.size() + ")");
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", queue.get(index), null));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK
                | Intent.FLAG_ACTIVITY_NO_HISTORY | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try { startActivity(i); } catch (Exception e) { next(); return; }
        go(doStop ? Step.FORCE_STOP : Step.STORAGE, 700);
    }

    private void go(Step s, long delay) {
        step = s;
        stepStart = SystemClock.uptimeMillis();
        handler.postDelayed(tick, delay);
    }

    private void tick() {
        if (queue == null) return;
        boolean late = SystemClock.uptimeMillis() - stepStart > 3000;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        // never click anything outside the Settings app
        boolean inSettings = root != null && String.valueOf(root.getPackageName()).contains("settings");
        AccessibilityNodeInfo node = null;
        if (inSettings) {
            if (step == Step.FORCE_STOP) node = find(root, forceStop);
            else if (step == Step.CONFIRM) node = confirmButton(root);
            else if (step == Step.STORAGE) node = find(root, storage);
            else node = find(root, clearCache);
        }
        if (node != null) {
            AccessibilityNodeInfo target = clickable(node);
            boolean clicked = target != null && target.isEnabled() && node.isEnabled()
                    && target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            switch (step) {
                case FORCE_STOP:
                    if (clicked) go(Step.CONFIRM, 400); else afterStop(); // disabled = already stopped
                    return;
                case CONFIRM:
                    if (clicked) { stopped++; afterStop(); return; }
                    break;
                case STORAGE:
                    if (clicked) { go(Step.CLEAR_CACHE, 800); return; }
                    break;
                case CLEAR_CACHE:
                    if (clicked) cleared++; // disabled = cache already empty
                    handler.postDelayed(this::next, 300);
                    return;
            }
        } else if (inSettings && step == Step.STORAGE) {
            scroll(root);
        }
        if (!late) handler.postDelayed(tick, 300);
        else if (step == Step.FORCE_STOP || step == Step.CONFIRM) afterStop();
        else next();
    }

    private void afterStop() {
        if (doCache) go(Step.STORAGE, 500); else next();
    }

    private AccessibilityNodeInfo confirmButton(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByViewId("android:id/button1");
        if (!l.isEmpty()) return l.get(0);
        // only treat it as a dialog if a Cancel button is there too
        return root.findAccessibilityNodeInfosByViewId("android:id/button2").isEmpty() ? null : find(root, ok);
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo n, List<String> labels) {
        if (n == null) return null;
        if (Labels.matches(n.getText(), labels) || Labels.matches(n.getContentDescription(), labels)) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = find(n.getChild(i), labels);
            if (f != null) return f;
        }
        return null;
    }

    private static AccessibilityNodeInfo clickable(AccessibilityNodeInfo n) {
        while (n != null && !n.isClickable()) n = n.getParent();
        return n;
    }

    private static boolean scroll(AccessibilityNodeInfo n) {
        if (n == null) return false;
        if (n.isScrollable()) return n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
        for (int i = 0; i < n.getChildCount(); i++) if (scroll(n.getChild(i))) return true;
        return false;
    }

    private void showOverlay() {
        overlay = new Button(this);
        overlay.setOnClickListener(v -> finish(true));
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        getSystemService(WindowManager.class).addView(overlay, p);
    }

    private void finish(boolean report) {
        if (queue == null) return;
        queue = null;
        handler.removeCallbacksAndMessages(null);
        getSystemService(WindowManager.class).removeView(overlay);
        if (!report) return;
        startActivity(new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("result", "تم إيقاف " + stopped + " تطبيق، ومسح كاش " + cleared));
    }
}
