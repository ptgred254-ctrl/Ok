package com.dulinhkho.v10;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Quet Top 3 ung dung gay xao nhang theo 4 quy luat thoi quen:
 * 1) Thoi gian su dung EWMA 7 ngay
 * 2) Phan xa mo app ngay sau mo khoa man hinh (< 15s)
 * 3) Tan suat tu mo lai trong < 10 phut (compulsive re-open)
 * 4) Loc he thong/tien ich & uu tien nhom Social/Video/Game
 */
public final class PlusOneHabitScanner {

    private static final long DAY_MS = 86_400_000L;
    private static final long WINDOW_DAYS = 7L;
    private static final long UNLOCK_REFLEX_MS = 15_000L;
    private static final long COMPULSIVE_REOPEN_MS = 600_000L;

    private static final Set<String> EXCLUDED_PACKAGES = new HashSet<>(Arrays.asList(
        "com.dulinhkho.v10",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.android.mms",
        "com.google.android.apps.messaging",
        "com.android.camera",
        "com.android.camera2",
        "com.google.android.apps.maps",
        "com.android.vending"
    ));

    public static final class HabitAppScore {
        public final String packageName;
        public final double score;
        public final double ewmaMinutes;
        public final int unlockReflexCount;
        public final int compulsiveReopenCount;

        public HabitAppScore(String packageName, double score, double ewmaMinutes, int unlockReflexCount, int compulsiveReopenCount) {
            this.packageName = packageName;
            this.score = score;
            this.ewmaMinutes = ewmaMinutes;
            this.unlockReflexCount = unlockReflexCount;
            this.compulsiveReopenCount = compulsiveReopenCount;
        }
    }

    private PlusOneHabitScanner() {}

    public static List<HabitAppScore> getTop3HabitApps(Context context) {
        UsageStatsManager usm = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) return Collections.emptyList();

        PackageManager pm = context.getPackageManager();
        Set<String> launcherPkgs = getLauncherPackages(pm);
        long now = System.currentTimeMillis();
        long start = now - WINDOW_DAYS * DAY_MS;

        Map<String, Double> ewmaMs = new HashMap<>();
        Map<String, Integer> reflexCount = new HashMap<>();
        Map<String, Integer> reopenCount = new HashMap<>();
        Map<String, Long> activeStartMs = new HashMap<>();
        Map<String, Long> lastCloseMs = new HashMap<>();

        long lastUnlockMs = 0L;
        UsageEvents events = usm.queryEvents(start, now);
        UsageEvents.Event ev = new UsageEvents.Event();

        while (events.hasNextEvent()) {
            events.getNextEvent(ev);
            String pkg = ev.getPackageName();
            if (pkg == null) continue;
            long ts = ev.getTimeStamp();
            int type = ev.getEventType();

            if (type == UsageEvents.Event.KEYGUARD_HIDDEN || type == UsageEvents.Event.SCREEN_INTERACTIVE) {
                lastUnlockMs = ts;
            } else if (type == UsageEvents.Event.ACTIVITY_RESUMED) {
                if (isCandidateApp(pm, pkg, launcherPkgs)) {
                    activeStartMs.put(pkg, ts);
                    if (lastUnlockMs > 0L && (ts - lastUnlockMs) >= 0L && (ts - lastUnlockMs) <= UNLOCK_REFLEX_MS) {
                        reflexCount.put(pkg, getInt(reflexCount, pkg) + 1);
                        lastUnlockMs = 0L;
                    }
                    Long prevClose = lastCloseMs.get(pkg);
                    if (prevClose != null && prevClose > 0L && (ts - prevClose) >= 15_000L && (ts - prevClose) <= COMPULSIVE_REOPEN_MS) {
                        reopenCount.put(pkg, getInt(reopenCount, pkg) + 1);
                    }
                }
            } else if (type == UsageEvents.Event.ACTIVITY_PAUSED || type == UsageEvents.Event.ACTIVITY_STOPPED) {
                Long began = activeStartMs.remove(pkg);
                if (began != null && ts > began) {
                    long dur = Math.min(ts - began, 4L * 3_600_000L);
                    double ageDays = Math.max(0L, now - ts) / (double) DAY_MS;
                    double weight = Math.exp(-0.33 * ageDays);
                    ewmaMs.put(pkg, getDouble(ewmaMs, pkg) + dur * weight);
                }
                if (isCandidateApp(pm, pkg, launcherPkgs)) {
                    lastCloseMs.put(pkg, ts);
                }
            }
        }

        Set<String> allPkgs = new HashSet<>();
        allPkgs.addAll(ewmaMs.keySet());
        allPkgs.addAll(reflexCount.keySet());
        allPkgs.addAll(reopenCount.keySet());

        List<HabitAppScore> scored = new ArrayList<>();
        for (String pkg : allPkgs) {
            double mins = getDouble(ewmaMs, pkg) / 60_000.0;
            int rfx = getInt(reflexCount, pkg);
            int reo = getInt(reopenCount, pkg);
            if (mins < 2.0 && rfx < 3) continue;

            double catMult = categoryMultiplier(pm, pkg);
            double score = (mins * 1.0 + rfx * 4.5 + reo * 6.0) * catMult;
            scored.add(new HabitAppScore(pkg, score, mins, rfx, reo));
        }

        Collections.sort(scored, new Comparator<HabitAppScore>() {
            @Override
            public int compare(HabitAppScore a, HabitAppScore b) {
                return Double.compare(b.score, a.score);
            }
        });

        return scored.size() > 3 ? scored.subList(0, 3) : scored;
    }

    private static int getInt(Map<String, Integer> map, String key) {
        Integer v = map.get(key);
        return v == null ? 0 : v;
    }

    private static double getDouble(Map<String, Double> map, String key) {
        Double v = map.get(key);
        return v == null ? 0.0 : v;
    }

    private static Set<String> getLauncherPackages(PackageManager pm) {
        Set<String> set = new HashSet<>();
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> list = pm.queryIntentActivities(intent, 0);
        if (list != null) {
            for (ResolveInfo ri : list) {
                if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                    set.add(ri.activityInfo.packageName);
                }
            }
        }
        return set;
    }

    private static boolean isCandidateApp(PackageManager pm, String pkg, Set<String> launchers) {
        if (EXCLUDED_PACKAGES.contains(pkg) || launchers.contains(pkg)) return false;
        try {
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            boolean isSystemOnly = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                && (info.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            if (isSystemOnly) {
                return pkg.contains("youtube") || pkg.contains("chrome");
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static double categoryMultiplier(PackageManager pm, String pkg) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return 1.0;
        try {
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            if (info.category == ApplicationInfo.CATEGORY_SOCIAL
                || info.category == ApplicationInfo.CATEGORY_VIDEO
                || info.category == ApplicationInfo.CATEGORY_GAME) {
                return 1.35;
            }
            if (info.category == ApplicationInfo.CATEGORY_PRODUCTIVITY
                || info.category == ApplicationInfo.CATEGORY_MAPS) {
                return 0.35;
            }
            return 1.0;
        } catch (Exception e) {
            return 1.0;
        }
    }
}
