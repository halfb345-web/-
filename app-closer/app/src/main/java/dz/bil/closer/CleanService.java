package dz.bil.closer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Environment;
import android.os.IBinder;
import android.os.StatFs;

import java.util.ArrayList;

import rikka.shizuku.Shizuku;

/** Does the whole job in the background; the only thing on screen is its notification. */
public class CleanService extends Service {
    private static final int PROGRESS = 1, DONE = 2;
    private NotificationManager notes;
    private Shizuku.UserServiceArgs args;
    private ServiceConnection connection;
    private volatile boolean running;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        notes = getSystemService(NotificationManager.class);
        notes.createNotificationChannel(new NotificationChannel("work", "حالة العملية", NotificationManager.IMPORTANCE_HIGH));
        startForeground(PROGRESS, progress("⚡ راه يخدم...", 0, 0));
        if (running || intent == null) return START_NOT_STICKY;
        running = true;

        ArrayList<String> targets = intent.getStringArrayListExtra("targets");
        boolean cache = intent.getBooleanExtra("cache", false);
        args = new Shizuku.UserServiceArgs(new ComponentName(this, ShellService.class))
                .daemon(false).processNameSuffix("shell").version(1);
        connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, IBinder binder) {
                new Thread(() -> work(IShell.Stub.asInterface(binder), targets, cache)).start();
            }
            @Override public void onServiceDisconnected(ComponentName n) {}
        };
        try {
            Shizuku.bindUserService(args, connection);
        } catch (Exception e) {
            done("Shizuku ما راهوش يخدم");
        }
        return START_NOT_STICKY;
    }

    private void work(IShell shell, ArrayList<String> targets, boolean cache) {
        int stopped = 0;
        long before = free();
        boolean trimmed = false;
        try {
            for (int i = 0; i < targets.size(); i++) {
                String pkg = targets.get(i);
                notes.notify(PROGRESS, progress("⚡ يغلق في التطبيقات", i + 1, targets.size()));
                if (Shell.onScreen(shell.run(Shell.RESUMED), pkg)) continue;
                if (shell.run("am force-stop " + pkg) != null) stopped++;
            }
            if (cache) {
                notes.notify(PROGRESS, progress("🧹 يمسح في الكاش", 0, 0));
                trimmed = shell.run("pm trim-caches 999999999999999") != null;
            }
        } catch (Exception e) {
            done("العملية تحبست: Shizuku طفى");
            return;
        }
        StringBuilder result = new StringBuilder();
        if (!targets.isEmpty()) result.append("تم إغلاق ").append(stopped).append(" تطبيق. ");
        if (cache) result.append(trimmed
                ? "تمسح الكاش (" + Math.max(0, (free() - before) >> 20) + " MB)"
                : "التيليفون رفض مسح الكاش");
        done(result.toString());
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

    @Override public void onDestroy() {
        running = false;
        if (connection != null) try { Shizuku.unbindUserService(args, connection, true); } catch (Exception ignored) {}
    }
}
