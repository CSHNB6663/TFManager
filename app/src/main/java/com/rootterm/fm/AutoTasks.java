package com.rootterm.fm;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;

import java.util.Locale;

/**
 * 常驻服务里的自动任务：
 * 1) 电量 / 温度上岛（超级岛 / 流体云）
 * 2) 每天凌晨 3:00 清理「缓存类」空目录
 */
public final class AutoTasks {

    private static final String PREF = "auto_tasks";
    private static final String K_BATTERY = "battery_island";
    private static final String K_CLEAN = "daily_clean";
    private static final String K_LAST_CLEAN = "last_clean_day";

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
        boolean charging = st == BatteryManager.BATTERY_STATUS_CHARGING
                || st == BatteryManager.BATTERY_STATUS_FULL;
        StringBuilder sb = new StringBuilder();
        if (charging) {
            sb.append("充电中 · ");
        }
        sb.append(pct >= 0 ? pct + "%" : "电量 ?");
        if (temp != Integer.MIN_VALUE) {
            sb.append(String.format(Locale.US, " · %.1f°C", temp / 10f));
        }
        XiaomiIsland.show(c, "battery", "电池", sb.toString());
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
}
