package com.rootterm.fm;

import java.util.ArrayList;
import java.util.List;

/**
 * 回收站工具类（纯静态、无 UI）。
 *
 * <p>把文件/目录移入 {@link #TRASH_DIR}，并写一份 .meta 记录原始绝对路径，
 * 支持列出、还原、彻底删除与清空。所有文件操作都通过
 * {@link Shell#execSync(String, int)} + {@link Shell#quote(String)} 拼命令执行，
 * 在 root 下运行；mv / rm 前加 {@code --} 防止路径以 {@code -} 开头被当成选项。</p>
 */
public final class TrashBin {

    public static final String TRASH_DIR = "/storage/emulated/0/.TFTrash";

    private static final int TIMEOUT_MS = 20000;
    private static final String TAG = "TRASH";

    private TrashBin() {
    }

    // ------------------------------------------------------------ 开关（停用回收站）

    private static final String PREF = "trash";

    /** 回收站是否启用；关掉后删除不再进回收站。 */
    public static boolean enabled(android.content.Context c) {
        if (c == null) {
            return true;
        }
        try {
            return c.getSharedPreferences(PREF, android.content.Context.MODE_PRIVATE)
                    .getBoolean("enabled", true);
        } catch (Throwable t) {
            return true;
        }
    }

    public static void setEnabled(android.content.Context c, boolean on) {
        if (c == null) {
            return;
        }
        try {
            c.getSharedPreferences(PREF, android.content.Context.MODE_PRIVATE)
                    .edit().putBoolean("enabled", on).apply();
        } catch (Throwable ignored) {
        }
    }

    /**
     * 把 path（文件或目录）移入回收站。
     *
     * @return 回收站内项目 id（{@code 时间戳_原文件名}）；失败返回 null
     */
    public static String trash(String path) {
        try {
            if (path == null || path.length() == 0) {
                AppLog.log(TAG, "trash: path 为空");
                return null;
            }
            String name = baseName(path);
            if (name.length() == 0) {
                AppLog.log(TAG, "trash: 无法解析文件名: " + path);
                return null;
            }
            String id = System.currentTimeMillis() + "_" + name;
            String dest = TRASH_DIR + "/" + id;
            String meta = dest + ".meta";

            if (!runOk("mkdir -p -- " + Shell.quote(TRASH_DIR))) {
                AppLog.log(TAG, "trash: 创建回收站目录失败: " + TRASH_DIR);
                return null;
            }
            if (!runOk("mv -- " + Shell.quote(path) + " " + Shell.quote(dest))) {
                AppLog.log(TAG, "trash: 移动失败: " + path);
                return null;
            }
            // meta 第一行写原始绝对路径；目录由 root 创建，meta 也必须用 shell 写
            if (!runOk("printf '%s\\n' " + Shell.quote(path) + " > " + Shell.quote(meta))) {
                AppLog.log(TAG, "trash: 写入 meta 失败: " + id);
                return null;
            }
            AppLog.log(TAG, "已移入回收站: " + path + " -> " + id);
            trimToLimit();
            return id;
        } catch (Throwable t) {
            AppLog.log(TAG, "trash 异常", t);
            return null;
        }
    }

    /**
     * 扫描 TRASH_DIR 下所有 *.meta。
     *
     * @return {@code List<String[]>{id, 原始路径, 回收站内项目路径}}，按 meta
     *         修改时间倒序（最新在前）；失败返回 null
     */
    public static List<String[]> list() {
        List<String[]> result = new ArrayList<String[]>();
        try {
            // ls -1t：一行一个条目，按修改时间倒序；路径是常量，无需 -- 前缀
            String out = Shell.execSync("ls -1t " + Shell.quote(TRASH_DIR), TIMEOUT_MS);
            if (out == null || out.contains("[错误]") || out.contains("[超时]")) {
                return result;
            }
            String[] lines = out.split("\n");
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                if (line.endsWith("\r")) {
                    line = line.substring(0, line.length() - 1);
                }
                if (!line.endsWith(".meta") || line.length() <= 5) {
                    continue;
                }
                String id = line.substring(0, line.length() - 5);
                String original = readFirstLine(TRASH_DIR + "/" + line);
                if (original == null) {
                    original = "";
                }
                result.add(new String[]{id, original, TRASH_DIR + "/" + id});
            }
            return result;
        } catch (Throwable t) {
            AppLog.log(TAG, "list 异常", t);
            return null;
        }
    }

    /** 回收站最多保留的条目数，超出后自动删除最旧的。 */
    public static final int MAX_ITEMS = 200;

    /** 超出上限时删除最旧条目（list 按时间倒序，末尾最旧）。 */
    private static void trimToLimit() {
        try {
            List<String[]> all = list();
            if (all == null || all.size() <= MAX_ITEMS) {
                return;
            }
            int removed = 0;
            for (int i = MAX_ITEMS; i < all.size(); i++) {
                if (deletePermanently(all.get(i)[0])) {
                    removed++;
                }
            }
            if (removed > 0) {
                AppLog.log(TAG, "回收站超出上限，已清理最旧 " + removed + " 项");
            }
        } catch (Throwable t) {
            AppLog.log(TAG, "trimToLimit 异常", t);
        }
    }

    /** 恢复最近一次误删（回收站里最新的一项）。 */
    public static String restoreLatest() {
        try {
            List<String[]> all = list();
            if (all == null || all.isEmpty()) {
                return null;
            }
            String id = all.get(0)[0];
            if (restore(id)) {
                return all.get(0)[1];
            }
            return null;
        } catch (Throwable t) {
            AppLog.log(TAG, "restoreLatest 异常", t);
            return null;
        }
    }

    /**
     * 还原：读 meta 得到原始路径，重建父目录后把项目移回去，成功后删除 meta。
     */
    public static boolean restore(String id) {
        try {
            if (!validId(id)) {
                AppLog.log(TAG, "restore: 非法 id: " + id);
                return false;
            }
            String item = TRASH_DIR + "/" + id;
            String meta = item + ".meta";
            String original = readFirstLine(meta);
            if (original == null || original.length() == 0) {
                AppLog.log(TAG, "restore: 读取 meta 失败: " + id);
                return false;
            }
            String parent = parentDir(original);
            if (!runOk("mkdir -p -- " + Shell.quote(parent))) {
                AppLog.log(TAG, "restore: 创建父目录失败: " + parent);
                return false;
            }
            if (!runOk("mv -- " + Shell.quote(item) + " " + Shell.quote(original))) {
                AppLog.log(TAG, "restore: 移动失败: " + id);
                return false;
            }
            if (!runOk("rm -f -- " + Shell.quote(meta))) {
                AppLog.log(TAG, "restore: 删除 meta 失败: " + id);
                return false;
            }
            AppLog.log(TAG, "已还原: " + original);
            return true;
        } catch (Throwable t) {
            AppLog.log(TAG, "restore 异常", t);
            return false;
        }
    }

    /**
     * 彻底删除：rm -rf 回收站内的项目与对应 meta。
     */
    public static boolean deletePermanently(String id) {
        try {
            if (!validId(id)) {
                AppLog.log(TAG, "deletePermanently: 非法 id: " + id);
                return false;
            }
            String item = TRASH_DIR + "/" + id;
            String meta = item + ".meta";
            if (!runOk("rm -rf -- " + Shell.quote(item) + " " + Shell.quote(meta))) {
                AppLog.log(TAG, "deletePermanently: 删除失败: " + id);
                return false;
            }
            AppLog.log(TAG, "已彻底删除: " + id);
            return true;
        } catch (Throwable t) {
            AppLog.log(TAG, "deletePermanently 异常", t);
            return false;
        }
    }

    /**
     * 清空回收站，返回删除的 meta 数量。
     */
    public static int emptyAll() {
        try {
            int count = countMetas();
            if (!runOk("rm -rf -- " + Shell.quote(TRASH_DIR))) {
                AppLog.log(TAG, "emptyAll: 清空失败");
                return 0;
            }
            // 重建空目录，失败仅记录（内容已删除）
            if (!runOk("mkdir -p -- " + Shell.quote(TRASH_DIR))) {
                AppLog.log(TAG, "emptyAll: 重建回收站目录失败: " + TRASH_DIR);
            }
            AppLog.log(TAG, "已清空回收站: " + count + " 项");
            return count;
        } catch (Throwable t) {
            AppLog.log(TAG, "emptyAll 异常", t);
            return 0;
        }
    }

    // ---------------------------------------------------------------- 内部工具

    /** 执行一条无输出的 shell 命令；输出为空且无错误标记视为成功。 */
    private static boolean runOk(String cmd) {
        try {
            String out = Shell.execSync(cmd, TIMEOUT_MS);
            if (out == null) {
                return false;
            }
            if (out.contains("[错误]") || out.contains("[超时]")) {
                return false;
            }
            return out.trim().length() == 0;
        } catch (Throwable t) {
            AppLog.log(TAG, "命令执行失败: " + cmd, t);
            return false;
        }
    }

    /** 用 shell 读取文件第一行（不 trim，保留路径首尾空格）。 */
    private static String readFirstLine(String filePath) {
        try {
            String out = Shell.execSync("cat " + Shell.quote(filePath), TIMEOUT_MS);
            if (out == null || out.contains("[错误]") || out.contains("[超时]")) {
                return null;
            }
            int idx = out.indexOf('\n');
            String line = idx >= 0 ? out.substring(0, idx) : out;
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            return line;
        } catch (Throwable t) {
            AppLog.log(TAG, "读取失败: " + filePath, t);
            return null;
        }
    }

    private static int countMetas() {
        try {
            String out = Shell.execSync("ls -1 " + Shell.quote(TRASH_DIR), TIMEOUT_MS);
            if (out == null || out.contains("[错误]") || out.contains("[超时]")) {
                return 0;
            }
            int n = 0;
            String[] lines = out.split("\n");
            for (int i = 0; i < lines.length; i++) {
                if (lines[i].endsWith(".meta")) {
                    n++;
                }
            }
            return n;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 取绝对路径的父目录；"/" 返回 "/"。 */
    private static String parentDir(String path) {
        if (path == null || path.length() == 0) {
            return "/";
        }
        String p = path;
        while (p.length() > 1 && p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        int idx = p.lastIndexOf('/');
        if (idx < 0) {
            return ".";
        }
        if (idx == 0) {
            return "/";
        }
        return p.substring(0, idx);
    }

    /** 取路径最后一段；去掉末尾的 '/'。 */
    private static String baseName(String path) {
        if (path == null || path.length() == 0) {
            return "";
        }
        String p = path;
        while (p.length() > 1 && p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        int idx = p.lastIndexOf('/');
        return idx < 0 ? p : p.substring(idx + 1);
    }

    /** id 只允许是 TRASH_DIR 下的普通文件名。 */
    private static boolean validId(String id) {
        if (id == null || id.length() == 0 || id.contains("/")) {
            return false;
        }
        if (".".equals(id) || "..".equals(id)) {
            return false;
        }
        return true;
    }
}
