package dz.bil.closer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.app.Service;
import android.content.pm.PackageManager;
import android.content.Context;
import android.content.Intent;
import android.os.Environment;
import android.os.IBinder;
import android.provider.Settings;
import android.os.StatFs;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import io.github.muntashirakon.adb.AdbPairingRequiredException;
import io.github.muntashirakon.adb.android.AdbMdns;

/** Does the whole job in the background; the only thing on screen is its notification. */
public class CleanService extends Service {
    private static final int PROGRESS = 1, DONE = 2, PAIR = 3;
    private NotificationManager notes;
    private volatile boolean running;

    @Override public IBinder onBind(Intent i) { return null; }

    /** Notification with a text box: the pairing code is typed without leaving the Settings dialog. */
    static void askCode(Context c) {
        NotificationManager n = c.getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel("work", "حالة العملية", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent reply = PendingIntent.getForegroundService(c, 0,
                new Intent(c, CleanService.class).setAction("pair"),
                PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
        Notification.Action type = new Notification.Action.Builder(null, "اكتب الرمز", reply)
                .addRemoteInput(new RemoteInput.Builder("code").setLabel("رمز الإقران").build())
                .build();
        n.notify(PAIR, new Notification.Builder(c, "work")
                .setSmallIcon(android.R.drawable.ic_menu_delete)
                .setContentTitle("ربط التطبيق")
                .setContentText("خلي نافذة رمز الإقران محلولة، واكتب الرمز هنا")
                .addAction(type)
                .build());
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        notes = getSystemService(NotificationManager.class);
        notes.createNotificationChannel(new NotificationChannel("work", "حالة العملية", NotificationManager.IMPORTANCE_HIGH));
        startForeground(PROGRESS, progress("⚡ راه يخدم...", 0, 0));
        if (running || intent == null) return START_NOT_STICKY;
        running = true;

        if ("pair".equals(intent.getAction())) {
            CharSequence code = RemoteInput.getResultsFromIntent(intent).getCharSequence("code");
            notes.cancel(PAIR);
            new Thread(() -> pair(String.valueOf(code).trim())).start();
        } else {
            ArrayList<String> targets = intent.getStringArrayListExtra("targets");
            boolean cache = intent.getBooleanExtra("cache", false);
            new Thread(() -> work(targets, cache)).start();
        }
        return START_NOT_STICKY;
    }

    private void pair(String code) {
        AtomicReference<InetAddress> host = new AtomicReference<>();
        AtomicInteger port = new AtomicInteger(-1);
        CountDownLatch found = new CountDownLatch(1);
        AdbMdns mdns = new AdbMdns(this, AdbMdns.SERVICE_TYPE_TLS_PAIRING, (h, p) -> {
            if (h == null || p < 0) return;
            host.set(h);
            port.set(p);
            found.countDown();
        });
        mdns.start();
        try {
            if (!found.await(15, TimeUnit.SECONDS)) {
                done("ما لقيتش نافذة الإقران. خليها محلولة وعاود");
            } else if (Adb.get(this).pair(host.get().getHostAddress(), port.get(), code)) {
                done("تم الربط. ارجع للتطبيق واضغط الزر");
            } else {
                done("الربط فشل، عاود");
            }
        } catch (Exception e) {
            done("الرمز غلط ولا النافذة تغلقت، عاود");
        } finally {
            mdns.stop();
        }
    }

    private boolean canToggleDebugging() {
        return checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
    }

    private void wirelessDebugging(boolean on) {
        Settings.Global.putInt(getContentResolver(), "adb_wifi_enabled", on ? 1 : 0);
    }

    private void work(ArrayList<String> targets, boolean cache) {
        int stopped = 0;
        long before = free();
        boolean trimmed = false;
        boolean turnedOn = false;
        Adb adb = null;
        try {
            // after the first time we can switch Wireless debugging on by ourselves, and off again
            if (canToggleDebugging() && Settings.Global.getInt(getContentResolver(), "adb_wifi_enabled", 0) == 0) {
                wirelessDebugging(true);
                turnedOn = true;
                Thread.sleep(2000);
            }
            adb = Adb.get(this);
            if (!adb.isConnected()) adb.connectTls(this, 10000);
            adb.run("pm grant " + getPackageName() + " android.permission.WRITE_SECURE_SETTINGS");
            for (int i = 0; i < targets.size(); i++) {
                String pkg = targets.get(i);
                notes.notify(PROGRESS, progress("⚡ يغلق في التطبيقات", i + 1, targets.size()));
                if (Shell.onScreen(adb.run(Shell.RESUMED), pkg)) continue;
                if (adb.run("am force-stop " + pkg) != null) stopped++;
            }
            if (cache) {
                notes.notify(PROGRESS, progress("🧹 يمسح في الكاش", 0, 0));
                trimmed = adb.run("pm trim-caches 999999999999999") != null;
            }
            StringBuilder result = new StringBuilder();
            if (!targets.isEmpty()) result.append("تم إغلاق ").append(stopped).append(" تطبيق. ");
            if (cache) result.append(trimmed
                    ? "تمسح الكاش (" + Math.max(0, (free() - before) >> 20) + " MB)"
                    : "التيليفون رفض مسح الكاش");
            done(result.toString());
        } catch (AdbPairingRequiredException e) {
            done("التطبيق ماشي مربوط. حلو واضغط «ربط التطبيق»");
        } catch (Exception e) {
            done("ما قدرتش نتصل. تأكد من Wi-Fi ومن «تصحيح الأخطاء اللاسلكي»");
        } finally {
            try { if (adb != null) adb.disconnect(); } catch (Exception ignored) {}
            if (turnedOn) wirelessDebugging(false);
        }
    }

    private static long free() { return new StatFs(Environment.getDataDirectory().getPath()).getAvailableBytes(); }

    private Notification progress(String text, int done, int total) {
        Notification.Builder b = new Notification.Builder(this, "work")
                .setSmallIcon(android.R.drawable.ic_menu_delete)
                .setContentTitle(text)
                .setProgress(total, done, total == 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (total > 0) b.setContentText(done + "/" + total);
        if (android.os.Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    private void done(String text) {
        stopForeground(STOP_FOREGROUND_REMOVE);
        notes.notify(DONE, new Notification.Builder(this, "work")
                .setSmallIcon(android.R.drawable.ic_menu_delete)
                .setContentTitle("إغلاق التطبيقات ✅")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .build());
        stopSelf();
    }

    // Android's time limit for short services
    @Override public void onTimeout(int startId) { stopSelf(); }

    @Override public void onDestroy() { running = false; }
}
