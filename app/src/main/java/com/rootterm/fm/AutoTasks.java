package com.rootterm.fm;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;

import java.util.Calendar;
import java.util.Locale;

/**
 * 常驻服务里的自动任务：
 * 1) 电量 / 温度上岛（超级岛 / 流体云）
 * 2) 每天凌晨 3:00 清理「缓存类」空目录
 * 3) 每天定时备份 APK（限前 20 个第三方应用）
 * 4) 每天定时重启 / 锁屏（root 命令）
 */
public final class AutoTasks {

    private static final String PREF = "auto_tasks";
    private static final String K_BATTERY = "battery_island";
    private static final String K_CLEAN = "daily_clean";
    private static final String K_LAST_CLEAN = "last_clean_day";

    private static final String K_APK_BACKUP = "apk_backup";
    private static final String K_APK_BACKUP_HOUR = "apk_backup_hour";
    private static final String K_LAST_APK_BACKUP = "last_apk_backup_day";
    private static final String K_REBOOT = "auto_reboot";
    private static final String K_REBOOT_HOUR = "auto_reboot_hour";
    private static final String K_LAST_REBOOT = "last_reboot_day";
    private static final String K_LOCK = "auto_lock";
    private static final String K_LOCK_HOUR = "auto_lock_hour";
    private static final String K_LAST_LOCK = "last_lock_day";

    public static final int APK_BACKUP_DEFAULT_HOUR = 4;
    public static final int APK_BACKUP_LIMIT = 20;
    public static final String APK_BACKUP_DIR = "/sdcard/Download/TF-APK备份";
    public static final int REBOOT_DEFAULT_HOUR = 5;
    public static final int LOCK_DEFAULT_HOUR = 23;

    private AutoTasks() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static boolean batteryIsland(Context c) {
        return sp(c).getBoolean(K_BATTERY, false);
    }

    public static void setBatteryIsland(Context c, boolean on) {
        sp(c).edit().putBoolean(K_BATTERY, on).apply();
    }

    public static boolean dailyClean(Context c) {
        return sp(c).getBoolean(K_CLEAN, false);
    }

    public static void setDailyClean(Context c, boolean on) {
        sp(c).edit().putBoolean(K_CLEAN, on).apply();
    }

    // ------------------------------------------------------- 定时 APK 备份

    public static boolean apkBackup(Context c) {
        return sp(c).getBoolean(K_APK_BACKUP, false);
    }

    public static void setApkBackup(Context c, boolean on) {
        sp(c).edit().putBoolean(K_APK_BACKUP, on).apply();
    }

    public static int apkBackupHour(Context c) {
        return sp(c).getInt(K_APK_BACKUP_HOUR, APK_BACKUP_DEFAULT_HOUR);
    }

    public static void setApkBackupHour(Context c, int hour) {
        sp(c).edit().putInt(K_APK_BACKUP_HOUR, normalizeHour(hour)).apply();
    }

    // ----------------------------------------------------------- 定时重启

    public static boolean autoReboot(Context c) {
        return sp(c).getBoolean(K_REBOOT, false);
    }

    public static void setAutoReboot(Context c, boolean on) {
        sp(c).edit().putBoolean(K_REBOOT, on).apply();
    }

    public static int autoRebootHour(Context c) {
        return sp(c).getInt(K_REBOOT_HOUR, REBOOT_DEFAULT_HOUR);
    }

    public static void setAutoRebootHour(Context c, int hour) {
        sp(c).edit().putInt(K_REBOOT_HOUR, normalizeHour(hour)).apply();
    }

    // ----------------------------------------------------------- 定时锁屏

    public static boolean autoLock(Context c) {
        return sp(c).getBoolean(K_LOCK, false);
    }

    public static void setAutoLock(Context c, boolean on) {
        sp(c).edit().putBoolean(K_LOCK, on).apply();
    }

    public static int autoLockHour(Context c) {
        return sp(c).getInt(K_LOCK_HOUR, LOCK_DEFAULT_HOUR);
    }

    public static void setAutoLockHour(Context c, int hour) {
        sp(c).edit().putInt(K_LOCK_HOUR, normalizeHour(hour)).apply();
    }

    private static int normalizeHour(int hour) {
        if (hour < 0) {
            return 0;
        }
        if (hour > 23) {
            return 23;
        }
        return hour;
    }

    /** NotifyService 每 20 秒调一次。 */
    public static void tick(final Context c) {
        try {
            tickBattery(c);
        } catch (Throwable t) {
            AppLog.log("AUTO", "电量上岛失败", t);
        }
        try {
            tickClean(c);
        } catch (Throwable t) {
            AppLog.log("AUTO", "定时清理失败", t);
        }
        try {
            tickApkBackup(c);
        } catch (Throwable t) {
            AppLog.log("AUTO", "定时备份 APK 失败", t);
        }
        try {
            tickReboot(c);
        } catch (Throwable t) {
            AppLog.log("AUTO", "定时重启失败", t);
        }
        try {
            tickLock(c);
        } catch (Throwable t) {
            AppLog.log("AUTO", "定时锁屏失败", t);
        }
    }

    // ---------------------------------------------------------------- 电量上岛

    private static void tickBattery(Context c) {
        if (!batteryIsland(c)) {
            return;
        }
        if (XiaomiIsland.isBusy()) {
            return;   // 音乐 / 备份 正在用岛，不抢
        }
        Intent i = null;
        try {
            i = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        } catch (Throwable ignored) {
        }
        if (i == null) {
            return;
        }
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int pct = (level >= 0 && scale > 0) ? (int) (level * 100f / scale) : -1;
        int temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
        int st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        // EXTRA_CURRENT_NOW 是隐藏常量，本工程 SDK stub 里没有；其值就是 "current_now"
        int current = i.getIntExtra("current_now", Integer.MIN_VALUE);
        int voltage = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, Integer.MIN_VALUE);
        boolean charging = st == BatteryManager.BATTERY_STATUS_CHARGING
                || st == BatteryManager.BATTERY_STATUS_FULL;
        StringBuilder sb = new StringBuilder();
        if (charging) {
            sb.append("充电中 ");
        }
        sb.append(pct >= 0 ? pct + "%" : "电量 ?");
        if (temp != Integer.MIN_VALUE) {
            sb.append(String.format(Locale.US, " · %.1f°C", temp / 10f));
        }
        if (current != Integer.MIN_VALUE) {
            sb.append(String.format(Locale.US, " · %d mA", current));
        }
        if (voltage != Integer.MIN_VALUE) {
            sb.append(String.format(Locale.US, " · %d mV", voltage));
        }
        String title = charging ? "充电中" : "电池";
        int progress = (charging && pct >= 0) ? pct : -1;
        XiaomiIsland.show(c, "battery", title, sb.toString(), progress);
    }

    // ---------------------------------------------------------------- 定时清理

    private static void tickClean(final Context c) {
        if (!dailyClean(c)) {
            return;
        }
        java.util.Calendar cal = java.util.Calendar.getInstance();
        if (cal.get(java.util.Calendar.HOUR_OF_DAY) != 3) {
            return;
        }
        final String today = String.format(Locale.US, "%04d-%02d-%02d",
                cal.get(java.util.Calendar.YEAR),
                cal.get(java.util.Calendar.MONTH) + 1,
                cal.get(java.util.Calendar.DAY_OF_MONTH));
        if (today.equals(sp(c).getString(K_LAST_CLEAN, ""))) {
            return;
        }
        sp(c).edit().putString(K_LAST_CLEAN, today).apply();
        new Thread(new Runnable() {
            @Override
            public void run() {
                int n = cleanEmptyCacheDirs();
                AppLog.log("AUTO", "定时清理空目录 " + n + " 个");
            }
        }, "tf-auto-clean").start();
    }

    /** 只删「缓存类」空目录（名字/路径像 cache/tmp/log 的），其它一概不动。 */
    private static int cleanEmptyCacheDirs() {
        int n = 0;
        String out = null;
        try {
            out = Shell.execSync(
                    "find /storage/emulated/0 -type d -empty 2>/dev/null", 25000);
        } catch (Throwable ignored) {
        }
        if (out == null || out.length() == 0) {
            return 0;
        }
        String[] lines = out.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String p = lines[i].trim();
            if (p.length() < 2 || !p.startsWith("/")) {
                continue;
            }
            if (!isCachePath(p)) {
                continue;
            }
            try {
                String r = Shell.execSync("rmdir " + Shell.quote(p) + " 2>/dev/null", 4000);
                if (r != null && r.trim().length() == 0) {
                    n++;
                }
            } catch (Throwable ignored) {
            }
        }
        return n;
    }

    private static boolean isCachePath(String path) {
        if (path == null) {
            return false;
        }
        String lp = path.toLowerCase(Locale.US);
        if (lp.contains("/cache/") || lp.contains("/.cache/") || lp.contains("/tmp/")
                || lp.contains("/.thumbnails/") || lp.contains("/temp/")
                || lp.contains("/logs/") || lp.contains("/log/")) {
            return true;
        }
        int slash = lp.lastIndexOf('/');
        String name = slash >= 0 ? lp.substring(slash + 1) : lp;
        return name.equals("cache") || name.equals(".cache") || name.equals("tmp")
                || name.equals("temp") || name.equals(".thumbnails") || name.equals("logs");
    }

    // ------------------------------------------------------- 新定时任务公共逻辑

    /** 当前小时与配置一致、且当天尚未执行过；返回今天日期，否则返回 null。 */
    private static String dueToday(Context c, int hour, String lastKey) {
        Calendar cal = Calendar.getInstance();
        if (cal.get(Calendar.HOUR_OF_DAY) != hour) {
            return null;
        }
        String today = String.format(Locale.US, "%04d-%02d-%02d",
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH));
        if (today.equals(sp(c).getString(lastKey, ""))) {
            return null;
        }
        return today;
    }

    private static void markDone(Context c, String lastKey, String today) {
        sp(c).edit().putString(lastKey, today).apply();
    }

    private static String hourLabel(int hour) {
        return String.format(Locale.US, "%02d:00", normalizeHour(hour));
    }

    /** 设置页展示用的执行时刻文案，例如「每天 04:00」。 */
    public static String apkBackupTimeText(Context c) {
        return hourLabel(apkBackupHour(c));
    }

    public static String autoRebootTimeText(Context c) {
        return hourLabel(autoRebootHour(c));
    }

    public static String autoLockTimeText(Context c) {
        return hourLabel(autoLockHour(c));
    }

    // ---------------------------------------------------------- 定时备份 APK

    private static void tickApkBackup(final Context c) {
        if (!apkBackup(c)) {
            return;
        }
        final String today = dueToday(c, apkBackupHour(c), K_LAST_APK_BACKUP);
        if (today == null) {
            return;
        }
        markDone(c, K_LAST_APK_BACKUP, today);
        new Thread(new Runnable() {
            @Override
            public void run() {
                int n = backupThirdPartyApks(c, APK_BACKUP_DIR, APK_BACKUP_LIMIT);
                AppLog.log("AUTO", "定时备份 APK " + n + " 个 -> " + APK_BACKUP_DIR);
            }
        }, "tf-auto-apkbak").start();
    }

    /** 扫描第三方应用，只备份前 limit 个，避免一次跑太久卡住服务。 */
    private static int backupThirdPartyApks(Context ctx, String destDir, int limit) {
        int ok = 0;
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            java.util.List<android.content.pm.ApplicationInfo> apps =
                    pm.getInstalledApplications(0);
            if (apps == null) {
                return 0;
            }
            for (android.content.pm.ApplicationInfo ai : apps) {
                if (ok >= limit) {
                    break;
                }
                if (ai == null || ai.packageName == null) {
                    continue;
                }
                boolean system = (ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
                if (system) {
                    continue;
                }
                if (ApkBackup.backup(ctx, ai.packageName, destDir) != null) {
                    ok++;
                }
            }
        } catch (Throwable t) {
            AppLog.log("AUTO", "扫描 APK 失败", t);
        }
        return ok;
    }

    // ------------------------------------------------------------ 定时重启

    private static void tickReboot(Context c) {
        if (!autoReboot(c)) {
            return;
        }
        String today = dueToday(c, autoRebootHour(c), K_LAST_REBOOT);
        if (today == null) {
            return;
        }
        markDone(c, K_LAST_REBOOT, today);
        AppLog.log("AUTO", "定时重启触发");
        try {
            Shell.execSync("reboot", 5000);
        } catch (Throwable t) {
            AppLog.log("AUTO", "reboot 命令失败", t);
        }
    }

    // ------------------------------------------------------------ 定时锁屏

    private static void tickLock(Context c) {
        if (!autoLock(c)) {
            return;
        }
        String today = dueToday(c, autoLockHour(c), K_LAST_LOCK);
        if (today == null) {
            return;
        }
        markDone(c, K_LAST_LOCK, today);
        AppLog.log("AUTO", "定时锁屏触发");
        try {
            Shell.execSync("input keyevent 26", 5000);
        } catch (Throwable t) {
            AppLog.log("AUTO", "锁屏命令失败", t);
        }
    }
}
