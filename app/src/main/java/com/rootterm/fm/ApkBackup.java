package com.rootterm.fm;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import java.io.File;
import java.util.List;

/**
 * APK 提取 / 备份工具类（纯静态，无 UI）。
 *
 * <p>依赖 {@link Shell#execSync(String, int)} 与 {@link Shell#quote(String)}，
 * 通过 {@code pm path} 找到 APK 真实路径后复制到目标目录。</p>
 */
public final class ApkBackup {

    private static final String TAG = "APKBAK";
    private static final String DEFAULT_DEST = "/sdcard/Download";

    private ApkBackup() {
    }

    /**
     * 查询指定包名的 APK 真实路径。
     *
     * @return 例如 {@code /data/app/.../base.apk}；失败返回 null
     */
    private static String apkPath(String pkg) {
        try {
            String out = Shell.execSync("pm path " + Shell.quote(pkg), 20000);
            if (out == null || out.length() == 0) {
                return null;
            }
            String[] lines = out.split("\n");
            for (String line : lines) {
                String t = line == null ? "" : line.trim();
                int idx = t.indexOf("package:");
                if (idx >= 0) {
                    String path = t.substring(idx + "package:".length()).trim();
                    if (path.length() > 0 && path.startsWith("/")) {
                        return path;
                    }
                }
            }
            return null;
        } catch (Throwable t) {
            AppLog.log(TAG, "pm path 失败: " + pkg, t);
            return null;
        }
    }

    /**
     * 备份单个应用为 APK。
     *
     * @return 保存的 APK 绝对路径；失败返回 null
     */
    public static String backup(Context ctx, String pkg, String destDir) {
        if (ctx == null || pkg == null || pkg.trim().length() == 0) {
            AppLog.log(TAG, "backup 参数无效: pkg=" + pkg);
            return null;
        }
        pkg = pkg.trim();
        if (destDir == null || destDir.trim().length() == 0) {
            destDir = DEFAULT_DEST;
        }
        try {
            PackageManager pm = ctx.getPackageManager();

            String label = pkg;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                CharSequence cs = pm.getApplicationLabel(ai);
                if (cs != null && cs.toString().trim().length() > 0) {
                    label = cs.toString();
                }
            } catch (Throwable ignored) {
                // label 拿不到就用包名
            }

            String versionName = "unknown";
            try {
                PackageInfo pi = pm.getPackageInfo(pkg, 0);
                if (pi != null && pi.versionName != null && pi.versionName.length() > 0) {
                    versionName = pi.versionName;
                }
            } catch (Throwable ignored) {
                // versionName 拿不到就用 unknown
            }

            String apkPath = apkPath(pkg);
            if (apkPath == null || apkPath.length() == 0) {
                AppLog.log(TAG, "拿不到 APK 路径: " + pkg);
                return null;
            }

            String safeName = label.replaceAll("[\\\\/:*?\"<>|]", "_");
            if (safeName == null || safeName.trim().length() == 0) {
                safeName = pkg;
            }
            String finalName = safeName + "_" + pkg + "_v" + versionName + ".apk";

            Shell.execSync("mkdir -p " + Shell.quote(destDir), 20000);
            File dest = new File(destDir);
            if (!dest.isDirectory()) {
                AppLog.log(TAG, "创建目录失败: " + destDir);
                return null;
            }

            Shell.execSync("cp -- " + Shell.quote(apkPath)
                    + " " + Shell.quote(destDir + "/" + finalName), 20000);
            File saved = new File(destDir, finalName);
            if (saved.isFile() && saved.length() > 0) {
                return saved.getAbsolutePath();
            }
            AppLog.log(TAG, "复制失败: " + pkg + " -> " + finalName);
            return null;
        } catch (Throwable t) {
            AppLog.log(TAG, "备份失败: " + pkg, t);
            return null;
        }
    }

    /**
     * 遍历所有已安装应用逐个备份。
     *
     * @return 成功备份的数量（单个失败继续，不影响统计）
     */
    public static int backupAll(Context ctx, String destDir) {
        if (ctx == null) {
            return 0;
        }
        if (destDir == null || destDir.trim().length() == 0) {
            destDir = DEFAULT_DEST;
        }
        int ok = 0;
        try {
            PackageManager pm = ctx.getPackageManager();
            List<ApplicationInfo> apps = pm.getInstalledApplications(0);
            if (apps == null) {
                return 0;
            }
            for (ApplicationInfo ai : apps) {
                if (ai == null || ai.packageName == null) {
                    continue;
                }
                if (backup(ctx, ai.packageName, destDir) != null) {
                    ok++;
                }
            }
        } catch (Throwable t) {
            AppLog.log(TAG, "backupAll 失败", t);
        }
        return ok;
    }
}
