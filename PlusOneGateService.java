package com.dulinhkho.v10;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class PlusOneGateService extends Service {

    public static final String PREFS = "plus_one_gate_prefs";
    public static final String KEY_ALL_DONE = "all_done";
    public static final String KEY_UNLOCK_UNTIL = "unlock_until_ms";
    public static final String KEY_LAST_TARGET_PKG = "last_target_pkg";

    private static final long HYSTERESIS_MS = 1500L;
    private static final long POLL_MS = 900L;
    private static final long RESCAN_INTERVAL_MS = 3_600_000L;
    private static final String CHANNEL_ID = "plus_one_gate_channel";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Set<String> top3Packages = new HashSet<>();
    private long lastScanMs = 0L;
    private String pendingPkg = null;
    private long pendingSinceMs = 0L;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            try {
                checkForegroundApp();
            } catch (Throwable ignored) {}
            handler.postDelayed(this, POLL_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        startAsForeground();
        refreshTop3(true);
        handler.post(ticker);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(ticker);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startAsForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "Plus One Bao Ve Tap Trung",
                NotificationManager.IMPORTANCE_MIN
            );
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL_ID)
            : new Notification.Builder(this);

        Notification notif = builder
            .setContentTitle("Plus One dang bao ve nhip hoc")
            .setContentText("Tu dong mo khoa sau khi hoan thanh 1 don vi")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .build();
        startForeground(101, notif);
    }

    private void refreshTop3(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && (now - lastScanMs) < RESCAN_INTERVAL_MS && !top3Packages.isEmpty()) return;
        lastScanMs = now;
        List<PlusOneHabitScanner.HabitAppScore> top = PlusOneHabitScanner.getTop3HabitApps(this);
        Set<String> next = new HashSet<>();
        for (PlusOneHabitScanner.HabitAppScore item : top) {
            next.add(item.packageName);
        }
        top3Packages = next;
    }

    private void checkForegroundApp() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) return;

        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (prefs.getBoolean(KEY_ALL_DONE, false)) return;

        long now = System.currentTimeMillis();
        if (now < prefs.getLong(KEY_UNLOCK_UNTIL, 0L)) return;

        refreshTop3(false);
        if (top3Packages.isEmpty()) return;

        String fgPkg = queryCurrentForegroundPackage(now);
        if (fgPkg == null || fgPkg.equals(getPackageName()) || !top3Packages.contains(fgPkg)) {
            pendingPkg = null;
            return;
        }

        if (!fgPkg.equals(pendingPkg)) {
            pendingPkg = fgPkg;
            pendingSinceMs = now;
            return;
        }
        if ((now - pendingSinceMs) < HYSTERESIS_MS) return;

        pendingPkg = null;
        prefs.edit().putString(KEY_LAST_TARGET_PKG, fgPkg).apply();

        Intent launch = new Intent(this, MainActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        launch.putExtra("plus_one_gate_triggered", true);
        launch.putExtra("target_package", fgPkg);
        startActivity(launch);
    }

    private String queryCurrentForegroundPackage(long now) {
        UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) return null;
        UsageEvents events = usm.queryEvents(now - 10_000L, now);
        UsageEvents.Event ev = new UsageEvents.Event();
        String latestPkg = null;
        while (events.hasNextEvent()) {
            events.getNextEvent(ev);
            if (ev.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) {
                latestPkg = ev.getPackageName();
            }
        }
        return latestPkg;
    }
}
