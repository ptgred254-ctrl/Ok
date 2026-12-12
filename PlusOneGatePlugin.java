package com.dulinhkho.v10;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.util.List;

@CapacitorPlugin(name = "PlusOneGate")
public class PlusOneGatePlugin extends Plugin {

    @PluginMethod
    public void ensurePermissions(PluginCall call) {
        Context ctx = getContext();
        boolean hasUsage = hasUsageStatsPermission(ctx);
        boolean hasOverlay = Settings.canDrawOverlays(ctx);

        if (!hasUsage) {
            Intent i = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } else if (!hasOverlay) {
            Intent i = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + ctx.getPackageName())
            );
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } else {
            startMonitorService();
        }

        JSObject res = new JSObject();
        res.put("usageAccess", hasUsage);
        res.put("overlay", hasOverlay);
        res.put("ready", hasUsage && hasOverlay);
        call.resolve(res);
    }

    @PluginMethod
    public void syncStudyState(PluginCall call) {
        boolean allDone = Boolean.TRUE.equals(call.getBoolean("allDone", false));
        Context ctx = getContext();
        SharedPreferences prefs = ctx.getSharedPreferences(PlusOneGateService.PREFS, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(PlusOneGateService.KEY_ALL_DONE, allDone).apply();
        if (hasUsageStatsPermission(ctx) && Settings.canDrawOverlays(ctx)) {
            startMonitorService();
        }
        call.resolve();
    }

    @PluginMethod
    public void notifyUnitCompleted(PluginCall call) {
        int rawMinutes = call.getInt("unlockMinutes", 15);
        int minutes = Math.max(5, Math.min(60, rawMinutes));
        long unlockUntil = System.currentTimeMillis() + minutes * 60_000L;

        Context ctx = getContext();
        SharedPreferences prefs = ctx.getSharedPreferences(PlusOneGateService.PREFS, Context.MODE_PRIVATE);
        String targetPkg = prefs.getString(PlusOneGateService.KEY_LAST_TARGET_PKG, null);
        prefs.edit()
            .putLong(PlusOneGateService.KEY_UNLOCK_UNTIL, unlockUntil)
            .remove(PlusOneGateService.KEY_LAST_TARGET_PKG)
            .apply();

        if (targetPkg != null && !targetPkg.isEmpty()) {
            Intent launchIntent = ctx.getPackageManager().getLaunchIntentForPackage(targetPkg);
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(launchIntent);
            }
        }

        JSObject res = new JSObject();
        res.put("unlockUntilMs", unlockUntil);
        call.resolve(res);
    }

    @PluginMethod
    public void getTopHabitApps(PluginCall call) {
        List<PlusOneHabitScanner.HabitAppScore> list = PlusOneHabitScanner.getTop3HabitApps(getContext());
        JSArray arr = new JSArray();
        for (PlusOneHabitScanner.HabitAppScore item : list) {
            JSObject obj = new JSObject();
            obj.put("packageName", item.packageName);
            obj.put("score", item.score);
            obj.put("ewmaMinutes", item.ewmaMinutes);
            obj.put("unlockReflexCount", item.unlockReflexCount);
            obj.put("compulsiveReopenCount", item.compulsiveReopenCount);
            arr.put(obj);
        }
        JSObject res = new JSObject();
        res.put("apps", arr);
        call.resolve(res);
    }

    private void startMonitorService() {
        Context ctx = getContext();
        Intent intent = new Intent(ctx, PlusOneGateService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(intent);
        } else {
            ctx.startService(intent);
        }
    }

    private boolean hasUsageStatsPermission(Context ctx) {
        AppOpsManager appOps = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
        if (appOps == null) return false;
        int mode;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            mode = appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.getPackageName());
        } else {
            mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.getPackageName());
        }
        return mode == AppOpsManager.MODE_ALLOWED;
    }
}
