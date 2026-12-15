package com.rootterm.fm;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 纯静态压缩 / 解压工具类（无 UI）。
 *
 * <p>zip / unzip 优先使用纯 Java 实现；tar / untar 通过 {@link Shell} 调用系统 tar。</p>
 */
public final class Archiver {

    private static final int BUF_SIZE = 8192;
    private static final String TAG = "ARCH";

    private Archiver() {
    }

    // ---------------------------------------------------------------- zip

    /**
     * 把 sources 中的每个文件 / 目录打包进 destZipFile。
     *
     * <p>条目名以「源路径自身的名字」为根：源 {@code /a/b/c} 时，目录条目为
     * {@code c/}，其下文件为 {@code c/...}。空目录也会写入一个以 / 结尾的条目。</p>
     */
    /** 打包进度回调（0-100）。 */
    public interface Progress {
        void onProgress(int percent);
    }

    public static boolean zip(String[] sources, String destZipFile) {
        return zip(sources, destZipFile, null);
    }

    /**
     * 把 sources 中的每个文件 / 目录打包进 destZipFile；cb 非空时按文件数回调进度。
     */
    public static boolean zip(String[] sources, String destZipFile, Progress cb) {
        if (sources == null || sources.length == 0
                || destZipFile == null || destZipFile.length() == 0) {
            AppLog.log(TAG, "zip 参数无效");
            return false;
        }
        ZipOutputStream zos = null;
        try {
            // 先估文件总数（用于进度）
            int total = 0;
            for (int i = 0; i < sources.length; i++) {
                File f = new File(sources[i]);
                if (f.isDirectory()) {
                    List<File> tmp = new ArrayList<File>();
                    collectAll(f, tmp);
                    for (int j = 0; j < tmp.size(); j++) {
                        if (tmp.get(j).isFile()) {
                            total++;
                        }
                    }
                } else {
                    total++;
                }
            }
            if (total <= 0) {
                total = 1;
            }
            int done = 0;

            zos = new ZipOutputStream(new FileOutputStream(destZipFile));
            for (int i = 0; i < sources.length; i++) {
                File src = new File(sources[i]);
                if (!src.exists()) {
                    AppLog.log(TAG, "zip 源不存在: " + sources[i]);
                    return false;
                }
                String root = src.getName();
                if (root.length() == 0) {
                    AppLog.log(TAG, "zip 源名称为空: " + src.getAbsolutePath());
                    return false;
                }
                if (src.isDirectory()) {
                    addZipEntry(zos, new ZipEntry(root + "/"));
                    List<File> all = new ArrayList<File>();
                    collectAll(src, all);
                    for (int j = 0; j < all.size(); j++) {
                        File f = all.get(j);
                        String rel = relPath(f, src);
                        if (rel.length() == 0) {
                            continue;
                        }
                        String name = root + "/" + rel;
                        if (f.isDirectory()) {
                            name += "/";
                            addZipEntry(zos, new ZipEntry(name));
                        } else {
                            writeFileToZip(zos, f, new ZipEntry(name));
                            done++;
                            if (cb != null) {
                                cb.onProgress(done * 100 / total);
                            }
                        }
                    }
                } else {
                    writeFileToZip(zos, src, new ZipEntry(root));
                    done++;
                    if (cb != null) {
                        cb.onProgress(done * 100 / total);
                    }
                }
            }
            zos.close();
            zos = null;
            return true;
        } catch (Throwable t) {
            AppLog.log(TAG, "zip 失败: " + describe(t));
            return false;
        } finally {
            closeQuietly(zos);
        }
    }

    // ---------------------------------------------------------------- unzip

    /**
     * 解压 zipFile 到 destDir。逐个条目做 zip-slip 防护：
     * 条目名含 {@code ..} 或规范化后的目标路径不在 destDir 之下时跳过。
     */
    public static boolean unzip(String zipFile, String destDir) {
        if (zipFile == null || zipFile.length() == 0
                || destDir == null || destDir.length() == 0) {
            AppLog.log(TAG, "unzip 参数无效");
            return false;
        }
        File dest = new File(destDir);
        if (!dest.exists() && !dest.mkdirs()) {
            AppLog.log(TAG, "unzip 无法创建目标目录: " + destDir);
            return false;
        }
        ZipInputStream zin = null;
        try {
            zin = new ZipInputStream(new FileInputStream(zipFile));
            String canonDest = dest.getCanonicalPath();
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                String name = entry.getName();
                if (name == null || name.length() == 0) {
                    continue;
                }
                // 防 zip-slip：条目名含 .. 一律跳过
                if (name.contains("..")) {
                    AppLog.log(TAG, "unzip 跳过含 .. 的条目: " + name);
                    continue;
                }
                // 防绝对路径条目
                if (name.startsWith("/")) {
                    AppLog.log(TAG, "unzip 跳过绝对路径条目: " + name);
                    continue;
                }
                File target = new File(dest, name);
                String canonTarget = target.getCanonicalPath();
                if (!canonTarget.equals(canonDest)
                        && !canonTarget.startsWith(canonDest + File.separator)) {
                    AppLog.log(TAG, "unzip 跳过越界条目: " + name);
                    continue;
                }
                if (entry.isDirectory()) {
                    target.mkdirs();
                    continue;
                }
                File parent = target.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                OutputStream out = null;
                try {
                    out = new FileOutputStream(target);
                    byte[] buf = new byte[BUF_SIZE];
                    int n;
                    while ((n = zin.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                } finally {
                    closeQuietly(out);
                }
            }
            return true;
        } catch (Throwable t) {
            AppLog.log(TAG, "unzip 失败: " + describe(t));
            return false;
        } finally {
            closeQuietly(zin);
        }
    }

    // ---------------------------------------------------------------- tar

    /**
     * 用系统 tar 打包：先 cd 到各 source 的公共父目录，再
     * {@code tar -cf <dest> <basename>...}。所有 source 必须位于同一父目录。
     */
    public static boolean tar(String[] sources, String destTarFile) {
        if (sources == null || sources.length == 0
                || destTarFile == null || destTarFile.length() == 0) {
            AppLog.log(TAG, "tar 参数无效");
            return false;
        }
        try {
            File common = null;
            String[] names = new String[sources.length];
            for (int i = 0; i < sources.length; i++) {
                File f = new File(sources[i]);
                if (!f.exists()) {
                    AppLog.log(TAG, "tar 源不存在: " + sources[i]);
                    return false;
                }
                File p = f.getParentFile();
                if (p == null) {
                    p = f.getAbsoluteFile().getParentFile();
                }
                if (p == null) {
                    AppLog.log(TAG, "tar 无法确定父目录: " + sources[i]);
                    return false;
                }
                if (common == null) {
                    common = p;
                } else if (!common.getAbsolutePath().equals(p.getAbsolutePath())) {
                    AppLog.log(TAG, "tar 源必须位于同一父目录");
                    return false;
                }
                names[i] = f.getName();
            }
            StringBuilder cmd = new StringBuilder();
            cmd.append("cd ").append(Shell.quote(common.getAbsolutePath()))
                    .append(" && tar -cf ")
                    .append(Shell.quote(new File(destTarFile).getAbsolutePath()));
            for (int i = 0; i < names.length; i++) {
                cmd.append(' ').append(Shell.quote(names[i]));
            }
            String out = Shell.execSync(cmd.toString(), 180000);
            if (out == null || out.contains("tar:") || out.contains("[错误]")
                    || out.contains("[超时]")) {
                AppLog.log(TAG, "tar 失败: " + out);
                return false;
            }
            return true;
        } catch (Throwable t) {
            AppLog.log(TAG, "tar 失败: " + describe(t));
            return false;
        }
    }

    /** 用系统 tar 解包到 destDir：{@code mkdir -p dest && tar -xf <tar> -C <dest>}。 */
    public static boolean untar(String tarFile, String destDir) {
        if (tarFile == null || tarFile.length() == 0
                || destDir == null || destDir.length() == 0) {
            AppLog.log(TAG, "untar 参数无效");
            return false;
        }
        try {
            String cmd = "mkdir -p " + Shell.quote(destDir)
                    + " && tar -xf " + Shell.quote(new File(tarFile).getAbsolutePath())
                    + " -C " + Shell.quote(new File(destDir).getAbsolutePath());
            String out = Shell.execSync(cmd, 180000);
            if (out == null || out.contains("tar:") || out.contains("[错误]")
                    || out.contains("[超时]")) {
                AppLog.log(TAG, "untar 失败: " + out);
                return false;
            }
            return true;
        } catch (Throwable t) {
            AppLog.log(TAG, "untar 失败: " + describe(t));
            return false;
        }
    }

    // ---------------------------------------------------------------- 辅助

    /** 递归列目录：先加入直接子项，目录则继续深入。 */
    private static void collectAll(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (int i = 0; i < children.length; i++) {
            File c = children[i];
            out.add(c);
            if (c.isDirectory()) {
                collectAll(c, out);
            }
        }
    }

    /** file 相对 base 的路径，统一用正斜杠。 */
    private static String relPath(File file, File base) {
        String b = base.getAbsolutePath();
        String f = file.getAbsolutePath();
        if (f.equals(b)) {
            return "";
        }
        if (f.startsWith(b)) {
            String r = f.substring(b.length());
            while (r.startsWith(File.separator)) {
                r = r.substring(1);
            }
            return r.replace(File.separatorChar, '/');
        }
        return file.getName();
    }

    private static void addZipEntry(ZipOutputStream zos, ZipEntry entry) throws IOException {
        zos.putNextEntry(entry);
        zos.closeEntry();
    }

    private static void writeFileToZip(ZipOutputStream zos, File file, ZipEntry entry)
            throws IOException {
        zos.putNextEntry(entry);
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            byte[] buf = new byte[BUF_SIZE];
            int n;
            while ((n = in.read(buf)) > 0) {
                zos.write(buf, 0, n);
            }
        } finally {
            closeQuietly(in);
        }
        zos.closeEntry();
    }

    private static void closeQuietly(Closeable c) {
        if (c == null) {
            return;
        }
        try {
            c.close();
        } catch (Throwable ignored) {
        }
    }

    private static String describe(Throwable t) {
        String msg = t.getMessage();
        return t.getClass().getSimpleName() + (msg == null ? "" : ": " + msg);
    }
}
