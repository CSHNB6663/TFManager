package com.rootterm.fm;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 应用日志 + 崩溃捕获。
 *
 * <p>日志写到 {@code /sdcard/Download/TF管理终端-日志/}（无权限时回退到应用私有目录）：</p>
 * <ul>
 *   <li>{@code app.log} —— 运行日志（自动截断，最大约 256KB）</li>
 *   <li>{@code crash-<时间>.txt} —— 未捕获异常堆栈 + 设备信息</li>
 * </ul>
 *
 * <p>所有方法内部吞掉异常，日志本身绝不导致崩溃。</p>
 */
public final class AppLog {

    private static final Object LOCK = new Object();
    private static final long MAX_BYTES = 256 * 1024L;
    /** 启动时自动清理：app.log 超过该大小即轮转。 */
    private static final long AUTO_APP_LOG_MAX = 512 * 1024L;
    /** 轮转失败时截断保留的尾部大小。 */
    private static final long AUTO_TRUNCATE_KEEP = 128 * 1024L;
    /** 崩溃文件与导出日志各自保留的数量。 */
    private static final int AUTO_KEEP_CRASH = 10;
    private static final int AUTO_KEEP_EXPORT = 10;
    /** 导出日志文件名前缀（导出路径 /sdcard/Download/）。 */
    private static final String EXPORT_NAME_PREFIX = "TF管理终端-日志-";
    private static final SimpleDateFormat TS =
            new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
    private static final SimpleDateFormat FILE_TS =
            new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);

    private static File sDir;
    /** 复用的输出流：避免每行日志都 open/close 一次文件。 */
    private static FileOutputStream sOut;
    private static File sOutFile;
    private static long sWritten;
    private static volatile boolean sInited;

    private AppLog() {
    }

    /** 在 Application/Activity 最早时机调用。 */
    public static void init(Context ctx) {
        if (sInited) {
            return;
        }
        sInited = true;
        try {
            sDir = resolveDir(ctx);
            installCrashHandler();
            log("APP", "==== 启动 v" + AppVersion.NAME + " (" + AppVersion.CODE + ") ====");
            log("APP", "设备: " + Build.MANUFACTURER + " " + Build.MODEL
                    + " · Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
            log("APP", "日志目录: " + (sDir == null ? "不可用" : sDir.getAbsolutePath()));
        } catch (Throwable ignored) {
        }
    }

    /** 日志目录（可能为 null）。 */
    public static File dir(Context ctx) {
        if (sDir == null) {
            sDir = resolveDir(ctx);
        }
        return sDir;
    }

    private static File resolveDir(Context ctx) {
        // 放应用私有目录：日志里可能含带签名的下载地址等敏感信息，
        // 不能落在公共存储让任何有存储权限的 App 读走。
        // 用户仍可在「设置 → 日志 → 查看运行日志」里看，也可在这里导出。
        try {
            File d = new File(ctx.getFilesDir(), "logs");
            d.mkdirs();
            return d;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 脱敏：URL 只保留 scheme://host/文件名，去掉查询串里的签名参数。 */
    public static String scrub(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        try {
            int q = s.indexOf('?');
            if (q < 0) {
                return s;
            }
            // 只对看起来像 URL 的片段处理
            if (!s.contains("://")) {
                return s;
            }
            String head = s.substring(0, q);
            String tail = s.substring(q);
            // 查询串里若有 Key/Tim/token 之类，整体丢弃
            String low = tail.toLowerCase();
            if (low.contains("key=") || low.contains("tim=") || low.contains("token=")
                    || low.contains("session") || low.contains("auth") || low.contains("sign")) {
                return head + "?<已隐藏>";
            }
            return head;
        } catch (Throwable ignored) {
            return s;
        }
    }

    /** 写一行日志。 */
    public static void log(String tag, String msg) {
        msg = scrub(msg);
        if (sDir == null) {
            return;
        }
        synchronized (LOCK) {
            try {
                File f = new File(sDir, "app.log");
                String line = TS.format(new Date()) + " [" + tag + "] " + msg + "\n";
                byte[] bytes = line.getBytes("UTF-8");

                // 打开（或复用）输出流：之前每行都 new FileOutputStream 并 close，
                // 终端频繁输出时开销明显
                if (sOut == null || sOutFile == null || !sOutFile.equals(f)) {
                    closeQuietly();
                    sOut = new FileOutputStream(f, true);
                    sOutFile = f;
                    sWritten = f.length();
                }
                sOut.write(bytes);
                sOut.flush();
                sWritten += bytes.length;

                // 只在累计写入较多时才检查轮转，避免每行 stat 一次
                if (sWritten > MAX_BYTES) {
                    rotate(f);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** 简单轮转：保留后半段。 */
    private static void rotate(File f) {
        try {
            closeQuietly();
            long len = f.length();
            if (len <= MAX_BYTES) {
                return;
            }
            byte[] keep = new byte[(int) (MAX_BYTES / 2)];
            RandomAccessFile raf = new RandomAccessFile(f, "r");
            try {
                raf.seek(len - keep.length);
                raf.readFully(keep);
            } finally {
                try {
                    raf.close();
                } catch (Throwable ignored) {
                }
            }
            FileOutputStream fo = new FileOutputStream(f, false);
            try {
                fo.write("--- 日志已轮转 ---\n".getBytes("UTF-8"));
                fo.write(keep);
            } finally {
                try {
                    fo.close();
                } catch (Throwable ignored) {
                }
            }
            sWritten = f.length();
        } catch (Throwable ignored) {
        }
    }

    private static void closeQuietly() {
        if (sOut != null) {
            try {
                sOut.close();
            } catch (Throwable ignored) {
            }
        }
        sOut = null;
        sOutFile = null;
    }

    /** 记录异常。 */
    public static void log(String tag, String msg, Throwable t) {
        StringBuilder sb = new StringBuilder(msg == null ? "" : msg);
        if (t != null) {
            sb.append(" | ").append(t.getClass().getSimpleName())
                    .append(": ").append(t.getMessage());
        }
        log(tag, sb.toString());
    }

    /** 读取最近 maxLines 行。 */
    public static String tail(int maxLines) {
        if (sDir == null) {
            return "（日志目录不可用）";
        }
        File f = new File(sDir, "app.log");
        if (!f.isFile()) {
            return "（暂无日志）";
        }
        try {
            java.util.ArrayList<String> lines = new java.util.ArrayList<String>();
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(
                            new java.io.FileInputStream(f), "UTF-8"));
            try {
                String l;
                while ((l = br.readLine()) != null) {
                    lines.add(l);
                    if (lines.size() > maxLines * 4) {
                        // 防止超大文件占内存
                        lines.subList(0, lines.size() - maxLines).clear();
                    }
                }
            } finally {
                try {
                    br.close();
                } catch (Throwable ignored) {
                }
            }
            int from = Math.max(0, lines.size() - maxLines);
            StringBuilder sb = new StringBuilder();
            for (int i = from; i < lines.size(); i++) {
                sb.append(lines.get(i)).append('\n');
            }
            return sb.length() == 0 ? "（暂无日志）" : sb.toString();
        } catch (Throwable t) {
            return "（读取失败：" + t.getMessage() + "）";
        }
    }

    /** 崩溃文件列表（最新在前）。 */
    /**
     * 导出全部日志（app.log + 崩溃文件）到下载目录。
     *
     * @return 导出文件绝对路径；失败返回 null
     */
    public static String exportTo(Context ctx) {
        try {
            File src = dir(ctx);
            if (src == null) {
                return null;
            }
            File outDir = new File("/sdcard/Download");
            if (!outDir.exists() && !outDir.mkdirs()) {
                return null;
            }
            String ts = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",
                    java.util.Locale.US).format(new java.util.Date());
            File out = new File(outDir, "TF管理终端-日志-" + ts + ".log");

            StringBuilder sb = new StringBuilder();
            sb.append("TF管理终端 日志导出\n")
              .append("时间: ").append(ts).append("\n")
              .append("版本: ").append(com.rootterm.fm.AppVersion.NAME)
              .append(" (").append(com.rootterm.fm.AppVersion.CODE).append(")\n")
              .append("\n===== app.log =====\n");
            File f = new File(src, "app.log");
            if (f.isFile()) {
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                try {
                    byte[] buf = new byte[8192];
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        sb.append(new String(buf, 0, r, "UTF-8"));
                    }
                } finally {
                    try {
                        in.close();
                    } catch (Throwable ignored) {
                    }
                }
            } else {
                sb.append("(无 app.log)\n");
            }
            // 崩溃文件
            File[] fs = src.listFiles();
            if (fs != null) {
                for (File cf : fs) {
                    if (cf.getName().startsWith("crash-")) {
                        sb.append("\n===== ").append(cf.getName()).append(" =====\n");
                        java.io.FileInputStream in = new java.io.FileInputStream(cf);
                        try {
                            byte[] buf = new byte[8192];
                            int r;
                            while ((r = in.read(buf)) > 0) {
                                sb.append(new String(buf, 0, r, "UTF-8"));
                            }
                        } finally {
                            try {
                                in.close();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
            }
            java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
            try {
                fo.write(sb.toString().getBytes("UTF-8"));
            } finally {
                try {
                    fo.close();
                } catch (Throwable ignored) {
                }
            }
            return out.getAbsolutePath();
        } catch (Throwable t) {
            AppLog.log("LOG", "导出失败", t);
            return null;
        }
    }

    public static String crashSummary() {
        if (sDir == null) {
            return "";
        }
        try {
            File[] fs = sDir.listFiles();
            if (fs == null) {
                return "";
            }
            java.util.ArrayList<File> list = new java.util.ArrayList<File>();
            for (File f : fs) {
                if (f.getName().startsWith("crash-")) {
                    list.add(f);
                }
            }
            if (list.isEmpty()) {
                return "（无崩溃记录）";
            }
            java.util.Collections.sort(list, new java.util.Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(b.lastModified(), a.lastModified());
                }
            });
            StringBuilder sb = new StringBuilder();
            int n = Math.min(10, list.size());
            for (int i = 0; i < n; i++) {
                File f = list.get(i);
                sb.append(f.getName()).append("  (").append(f.length()).append(" B)\n");
            }
            if (list.size() > n) {
                sb.append("… 共 ").append(list.size()).append(" 个\n");
            }
            return sb.toString();
        } catch (Throwable t) {
            return "（读取失败）";
        }
    }

    /** 最新崩溃内容。 */
    public static String latestCrash() {
        if (sDir == null) {
            return "";
        }
        try {
            File[] fs = sDir.listFiles();
            if (fs == null) {
                return "";
            }
            File best = null;
            for (File f : fs) {
                if (f.getName().startsWith("crash-")
                        && (best == null || f.lastModified() > best.lastModified())) {
                    best = f;
                }
            }
            if (best == null) {
                return "";
            }
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(
                            new java.io.FileInputStream(best), "UTF-8"));
            try {
                StringBuilder sb = new StringBuilder();
                String l;
                int n = 0;
                while ((l = br.readLine()) != null && n < 120) {
                    sb.append(l).append('\n');
                    n++;
                }
                return sb.toString();
            } finally {
                try {
                    br.close();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable t) {
            return "";
        }
    }

    /** 清空日志与崩溃文件。 */
    public static void clear() {
        if (sDir == null) {
            return;
        }
        try {
            File[] fs = sDir.listFiles();
            if (fs != null) {
                for (File f : fs) {
                    if (f.getName().endsWith(".log") || f.getName().startsWith("crash-")) {
                        f.delete();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        log("APP", "日志已清空");
    }

    /**
     * 启动时自动清理，避免日志无限堆积。全程吞掉异常，绝不影响启动。
     *
     * <ul>
     *   <li>{@code app.log} 超过 512KB：改名为 {@code app.log.1}（旧的先删），
     *       改名失败则截断保留最后 128KB；</li>
     *   <li>{@code crash-*} 崩溃文件只保留最新 10 个；</li>
     *   <li>{@code /sdcard/Download/TF管理终端-日志-*.log} 只保留最新 10 个。</li>
     * </ul>
     */
    public static void autoClean(Context ctx) {
        cleanAppLog(ctx);
        cleanCrashFiles(ctx);
        cleanExportLogs();
        try {
            log("LOG", "日志自动清理完成");
        } catch (Throwable ignored) {
        }
    }

    /** app.log 过大时轮转到 app.log.1（旧的先删）；轮转失败退回截断尾部。 */
    private static void cleanAppLog(Context ctx) {
        try {
            File dir = dir(ctx);
            if (dir == null) {
                return;
            }
            File f = new File(dir, "app.log");
            synchronized (LOCK) {
                if (!f.isFile() || f.length() <= AUTO_APP_LOG_MAX) {
                    return;
                }
                // 关掉复用的输出流，否则 rename 可能失败
                closeQuietly();
                File bak = new File(dir, "app.log.1");
                if (bak.exists()) {
                    bak.delete();
                }
                if (f.renameTo(bak)) {
                    return;
                }
                // 极少数 ROM 上 rename 失败：退回截断，保留最后 128KB
                truncateTail(f, AUTO_TRUNCATE_KEEP);
            }
        } catch (Throwable t) {
            try {
                AppLog.log("LOG", "app.log 自动清理失败", t);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 只保留最新 10 个崩溃文件。 */
    private static void cleanCrashFiles(Context ctx) {
        try {
            File dir = dir(ctx);
            if (dir == null) {
                return;
            }
            File[] fs = dir.listFiles();
            if (fs == null) {
                return;
            }
            java.util.ArrayList<File> list = new java.util.ArrayList<File>();
            for (File f : fs) {
                if (f.isFile() && f.getName().startsWith("crash-")) {
                    list.add(f);
                }
            }
            int n = list.size();
            if (n <= AUTO_KEEP_CRASH) {
                return;
            }
            sortByLastModifiedDesc(list);
            for (int i = AUTO_KEEP_CRASH; i < n; i++) {
                File f = list.get(i);
                if (f.exists()) {
                    f.delete();
                }
            }
        } catch (Throwable t) {
            try {
                AppLog.log("LOG", "崩溃文件自动清理失败", t);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 只保留 /sdcard/Download 下最新 10 个导出日志。 */
    private static void cleanExportLogs() {
        try {
            File outDir = new File("/sdcard/Download");
            if (!outDir.isDirectory()) {
                return;
            }
            File[] fs = outDir.listFiles();
            if (fs == null) {
                return;
            }
            java.util.ArrayList<File> list = new java.util.ArrayList<File>();
            for (File f : fs) {
                if (f.isFile()) {
                    String name = f.getName();
                    if (name.startsWith(EXPORT_NAME_PREFIX) && name.endsWith(".log")) {
                        list.add(f);
                    }
                }
            }
            int n = list.size();
            if (n <= AUTO_KEEP_EXPORT) {
                return;
            }
            sortByLastModifiedDesc(list);
            for (int i = AUTO_KEEP_EXPORT; i < n; i++) {
                File f = list.get(i);
                if (f.exists()) {
                    f.delete();
                }
            }
        } catch (Throwable t) {
            try {
                AppLog.log("LOG", "导出日志自动清理失败", t);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 按修改时间降序（最新在前）。 */
    private static void sortByLastModifiedDesc(java.util.List<File> list) {
        java.util.Collections.sort(list, new java.util.Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
    }

    /** 截断文件，只保留最后 keep 字节（失败静默）。 */
    private static void truncateTail(File f, long keep) {
        try {
            long len = f.length();
            if (len <= keep) {
                return;
            }
            byte[] buf = new byte[(int) keep];
            RandomAccessFile raf = new RandomAccessFile(f, "r");
            try {
                raf.seek(len - buf.length);
                raf.readFully(buf);
            } finally {
                try {
                    raf.close();
                } catch (Throwable ignored) {
                }
            }
            FileOutputStream fo = new FileOutputStream(f, false);
            try {
                fo.write("--- 日志已截断 ---\n".getBytes("UTF-8"));
                fo.write(buf);
            } finally {
                try {
                    fo.close();
                } catch (Throwable ignored) {
                }
            }
            sWritten = f.length();
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- 崩溃捕获

    private static void installCrashHandler() {
        final Thread.UncaughtExceptionHandler prev =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread th, Throwable ex) {
                try {
                    writeCrash(th, ex);
                } catch (Throwable ignored) {
                }
                if (prev != null) {
                    prev.uncaughtException(th, ex);
                }
            }
        });
    }

    private static void writeCrash(Thread th, Throwable ex) throws Exception {
        if (sDir == null) {
            return;
        }
        String name = "crash-" + FILE_TS.format(new Date()) + ".txt";
        File f = new File(sDir, name);
        StringBuilder sb = new StringBuilder();
        sb.append("时间: ").append(TS.format(new Date())).append('\n');
        sb.append("版本: v").append(AppVersion.NAME)
                .append(" (").append(AppVersion.CODE).append(")\n");
        sb.append("设备: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        sb.append("系统: Android ").append(Build.VERSION.RELEASE)
                .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("线程: ").append(th == null ? "?" : th.getName()).append('\n');
        sb.append("---- 堆栈 ----\n");
        java.io.StringWriter sw = new java.io.StringWriter();
        ex.printStackTrace(new java.io.PrintWriter(sw));
        sb.append(sw.toString()).append('\n');
        FileOutputStream fo = new FileOutputStream(f);
        try {
            fo.write(sb.toString().getBytes("UTF-8"));
        } finally {
            try {
                fo.close();
            } catch (Throwable ignored) {
            }
        }
        log("CRASH", "已记录崩溃: " + name);
    }
}
