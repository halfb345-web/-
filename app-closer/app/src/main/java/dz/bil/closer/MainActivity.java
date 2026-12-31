package dz.bil.closer;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {
    private static final int GREEN = Color.rgb(12, 192, 127);
    private RamView ram;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ram = new RamView(this);
        root.addView(ram, new LinearLayout.LayoutParams(-1, dp(280)));
        button(root, "⚡ إغلاق الكل ومسح الكاش", true, () -> run(true, true));
        button(root, "إغلاق كل التطبيقات فقط", false, () -> run(true, false));
        button(root, "مسح الكاش فقط", false, () -> run(false, true));
        button(root, "القائمة البيضاء", false, this::whitelist);
        button(root, "ربط التطبيق (مرة وحدة)", false, this::pairHelp);
        ScrollView s = new ScrollView(this);
        s.addView(root);
        setContentView(s);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    @Override protected void onResume() { super.onResume(); ram.invalidate(); }

    private void run(boolean stop, boolean cache) {
        ArrayList<String> targets = new ArrayList<>();
        Set<String> keep = prefs().getStringSet("keep", new HashSet<>());
        if (stop) for (Map.Entry<String, ApplicationInfo> e : apps().entrySet()) {
            if (keep.contains(e.getKey())) continue;
            if ((e.getValue().flags & ApplicationInfo.FLAG_STOPPED) != 0) continue; // already closed
            targets.add(e.getKey());
        }
        if (targets.isEmpty() && !cache) { Toast.makeText(this, "ما كاين حتى تطبيق يخدم", Toast.LENGTH_SHORT).show(); return; }
        startForegroundService(new Intent(this, CleanService.class)
                .putStringArrayListExtra("targets", targets).putExtra("cache", cache));
        moveTaskToBack(true); // give the phone straight back to the user
    }

    private void pairHelp() {
        new AlertDialog.Builder(this)
                .setTitle("ربط التطبيق (مرة وحدة)")
                .setMessage("1. خيارات المطور: إذا ما عندكش، حول الهاتف ← اضغط 7 مرات على «رقم الإصدار».\n"
                        + "2. شعل Wi-Fi، ومن خيارات المطور شعل «تصحيح الأخطاء اللاسلكي».\n"
                        + "3. ادخل ليه واضغط «إقران الجهاز باستخدام رمز».\n"
                        + "4. بلا ما تغلق النافذة، نزل الإشعارات واكتب الرمز في إشعارنا.")
                .setPositiveButton("ابدا", (d, w) -> {
                    if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {
                        Toast.makeText(this, "فعل الإشعارات للتطبيق أولا", Toast.LENGTH_LONG).show();
                        return;
                    }
                    CleanService.askCode(this);
                    try { startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)); }
                    catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    /** Apps with an icon, minus the ones the phone cannot do without. */
    private Map<String, ApplicationInfo> apps() {
        PackageManager pm = getPackageManager();
        Set<String> skip = new HashSet<>();
        skip.add(getPackageName());
        skip.add("com.android.settings");
        ResolveInfo home = pm.resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        if (home != null) skip.add(home.activityInfo.packageName);
        for (InputMethodInfo k : getSystemService(InputMethodManager.class).getEnabledInputMethodList()) skip.add(k.getPackageName());

        Map<String, ApplicationInfo> out = new LinkedHashMap<>();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo r : pm.queryIntentActivities(launcher, 0)) {
            String p = r.activityInfo.packageName;
            if (!skip.contains(p)) out.put(p, r.activityInfo.applicationInfo);
        }
        return out;
    }

    private void whitelist() {
        PackageManager pm = getPackageManager();
        List<Map.Entry<String, ApplicationInfo>> list = new ArrayList<>(apps().entrySet());
        String[] names = new String[list.size()];
        boolean[] checked = new boolean[list.size()];
        Set<String> keep = new HashSet<>(prefs().getStringSet("keep", new HashSet<>()));
        list.sort((a, b) -> a.getValue().loadLabel(pm).toString().compareToIgnoreCase(b.getValue().loadLabel(pm).toString()));
        for (int i = 0; i < names.length; i++) {
            names[i] = list.get(i).getValue().loadLabel(pm).toString();
            checked[i] = keep.contains(list.get(i).getKey());
        }
        new AlertDialog.Builder(this)
                .setTitle("تطبيقات ما تتغلقش")
                .setMultiChoiceItems(names, checked, (d, i, on) -> {
                    if (on) keep.add(list.get(i).getKey()); else keep.remove(list.get(i).getKey());
                })
                .setPositiveButton("حفظ", (d, w) -> prefs().edit().putStringSet("keep", keep).apply())
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private SharedPreferences prefs() { return getSharedPreferences("closer", MODE_PRIVATE); }

    private void button(LinearLayout root, String text, boolean main, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(17);
        b.setTextColor(main ? Color.WHITE : Color.DKGRAY);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(main ? GREEN : Color.WHITE);
        bg.setStroke(dp(1), GREEN);
        b.setBackground(bg);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(64));
        p.setMargins(dp(16), dp(14), dp(16), 0);
        root.addView(b, p);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /** The RAM circle. */
    private class RamView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        RamView(Context c) { super(c); setBackgroundColor(GREEN); }

        @Override protected void onDraw(Canvas c) {
            ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
            getSystemService(ActivityManager.class).getMemoryInfo(m);
            long used = m.totalMem - m.availMem;
            float x = getWidth() / 2f, y = getHeight() / 2f;
            p.setColor(Color.argb(200, 255, 255, 255));
            c.drawCircle(x, y, dp(105), p);
            p.setColor(GREEN);
            c.drawCircle(x, y, dp(85), p);
            p.setColor(Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(dp(20));
            c.drawText("RAM", x, y - dp(40), p);
            p.setTextSize(dp(60));
            c.drawText(Math.round(used * 100f / m.totalMem) + "%", x, y + dp(20), p);
            p.setTextSize(dp(16));
            double gb = 1024.0 * 1024 * 1024;
            c.drawText(String.format(java.util.Locale.US, "%.1f / %.1f GB", used / gb, m.totalMem / gb), x, y + dp(50), p);
        }
    }
}
