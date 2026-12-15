package com.rootterm.fm;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.miuix.ui.MiuixTheme;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 应用数据目录选择器（独立文件，避免在 FileBrowserPanel 内做大规模改动）。
 *
 * <p>用 {@link PackageManager} 枚举所有已安装应用（真实图标 + 应用名 + 包名），
 * 对每个应用探测其数据目录在哪些 user 下存在（0 / 10 / 999…），
 * 点选直达 {@code /data/user/<n>/<包名>}。</p>
 *
 * <p>与旧实现的区别：不做 shell 逐应用探测（那是卡死根源）——
 * user 列表与包名集合各用 <b>一次</b> shell 扫描，其余全是 Java 集合运算。</p>
 */
public final class AppDataPicker {

    /** 存在性探测结果的磁盘缓存文件名（位于 app.getCacheDir()）。 */
    private static final String EXIST_CACHE_NAME = "appdata-exist.cache";
    /** 缓存有效期：5 分钟内且应用总数一致时直接复用，跳过 shell 探测。 */
    private static final long EXIST_CACHE_TTL_MS = 300000L;

    /** 单个条目。 */
    public static final class Item {
        public final android.graphics.drawable.Drawable icon;
        public final String label;      // 应用名
        public final String pkg;        // 包名
        public final String path;       // 完整数据目录
        public final int user;          // android user id
        public final boolean system;    // 是否系统应用
        public final boolean noData;    // 数据目录不存在（只能看 APK 目录 / 运行库）
        public final String apkDir;     // APK 所在目录（/data/app/…），兜底
        public final String libDir;     // 运行库目录（lib/arm64），兜底

        Item(android.graphics.drawable.Drawable icon, String label, String pkg,
             String path, int user, boolean system,
             boolean noData, String apkDir, String libDir) {
            this.icon = icon;
            this.label = label;
            this.pkg = pkg;
            this.path = path;
            this.user = user;
            this.system = system;
            this.noData = noData;
            this.apkDir = apkDir;
            this.libDir = libDir;
        }
    }

    private AppDataPicker() {
    }

    // ------------------------------------------------------------ 数据

    public interface Callback {
        void onDone(List<Item> items);
    }

    /**
     * 后台枚举：所有已安装应用 × 存在数据目录的 user。
     * 完成后在主线程回调。
     */
    public static void loadAsync(Context ctx, final Callback cb) {
        final Context app = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Item> items = new ArrayList<Item>();
                try {
                    PackageManager pm = app.getPackageManager();
                    List<ApplicationInfo> apps = pm.getInstalledApplications(0);

                    // ---- 磁盘缓存：应用总数一致且 5 分钟内有效时直接复用探测结果，
                    //      跳过下面的布局诊断与批量 shell 探测（su 启动约 2 秒）----
                    java.util.HashSet<String> existing = readExistingCache(app, apps.size());
                    boolean cacheHit = existing != null;

                    if (!cacheHit) {
                        // ---- 诊断设备真实数据布局（一次 shell，便宜，写入日志）----
                        try {
                            String dbg = Shell.execSync(
                                    "echo USERS:[$(ls /data/user 2>/dev/null | tr '\n' ',')]; "
                                    + "echo U0CNT=$(ls /data/user/0 2>/dev/null | wc -l); "
                                    + "echo DDCNT=$(ls /data/data 2>/dev/null | wc -l); "
                                    + "echo U0HEAD:[$(ls /data/user/0 2>/dev/null | head -5 | tr '\n' ',')]; "
                                    + "echo DDHEAD:[$(ls /data/data 2>/dev/null | head -5 | tr '\n' ',')]; "
                                    + "echo EXTCNT=$(ls /storage/emulated/0/Android/data 2>/dev/null | wc -l); "
                                    + "echo QQDIR:[$(dumpsys package com.tencent.mobileqq 2>/dev/null | grep -i -m1 dataDir | tr -d ' ')]", 15000);
                            if (dbg != null) {
                                AppLog.log("APPS", dbg.replace('\n', ' '));
                            }
                        } catch (Throwable dbgT) {
                            AppLog.log("APPS", "布局诊断失败", dbgT);
                        }
                    }

                    // ---- 每应用候选路径：内部 dataDir + /data/data + 外部 Android/data ----
                    // 日志证实：这台设备 /data/user/0 与 /data/data 都只有 3 个目录，
                    // 而 PackageManager 却报 434 个应用、QQ dataDir=/data/user/0/...（不存在）。
                    // 说明内部数据目录对 root 不可见（疑似 HyperOS 数据隔离），
                    // 真正能打开的是外部目录 /storage/emulated/0/Android/data/<pkg>。
                    final List<String> recLabel = new ArrayList<String>();
                    final List<String> recPkg = new ArrayList<String>();
                    final List<String> recDataDir = new ArrayList<String>();
                    final List<android.graphics.drawable.Drawable> recIcon =
                            new ArrayList<android.graphics.drawable.Drawable>();
                    final List<Boolean> recSys = new ArrayList<Boolean>();
                    final List<List<String>> candsPerApp = new ArrayList<List<String>>();
                    final List<String> recApkDir = new ArrayList<String>();
                    final List<String> recLibDir = new ArrayList<String>();
                    java.util.LinkedHashMap<String, Integer> candMap =
                            new java.util.LinkedHashMap<String, Integer>();

                    for (ApplicationInfo ai : apps) {
                        String label;
                        try {
                            label = pm.getApplicationLabel(ai).toString();
                        } catch (Throwable ignored) {
                            label = ai.packageName;
                        }
                        android.graphics.drawable.Drawable icon;
                        try {
                            icon = pm.getApplicationIcon(ai);
                        } catch (Throwable ignored) {
                            icon = pm.getApplicationIcon("android");
                        }
                        String dataDir = ai.dataDir == null ? "" : ai.dataDir;
                        String apkDir = "";
                        try {
                            String sd = ai.sourceDir;
                            if (sd != null) {
                                int sl = sd.lastIndexOf('/');
                                if (sl > 0) {
                                    apkDir = sd.substring(0, sl);
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                        String libDir = ai.nativeLibraryDir == null ? "" : ai.nativeLibraryDir;
                        recApkDir.add(apkDir);
                        recLibDir.add(libDir);
                        int idx = recLabel.size();
                        recLabel.add(label);
                        recPkg.add(ai.packageName);
                        recDataDir.add(dataDir);
                        recIcon.add(icon);
                        recSys.add((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0);

                        java.util.ArrayList<String> cands = new java.util.ArrayList<String>();
                        if (!dataDir.isEmpty() && !cands.contains(dataDir)) {
                            cands.add(dataDir);
                        }
                        String u0 = "/data/user/0/" + ai.packageName;
                        if (!cands.contains(u0)) {
                            cands.add(u0);
                        }
                        String dd = "/data/data/" + ai.packageName;
                        if (!cands.contains(dd)) {
                            cands.add(dd);
                        }
                        String ext = "/storage/emulated/0/Android/data/" + ai.packageName;
                        if (!cands.contains(ext)) {
                            cands.add(ext);
                        }
                        candsPerApp.add(cands);
                        for (String c : cands) {
                            if (!candMap.containsKey(c)) {
                                candMap.put(c, idx);
                            }
                        }
                    }

                    // ---- 一次 shell 批量探测存在性（未命中缓存时才执行）----
                    if (!cacheHit) {
                        existing = new java.util.HashSet<String>();
                        try {
                            // 每次枚举用独立临时文件，避免快速连点两次选择器时
                            // 两个线程共用同一个文件互相截断（日志里 exist=110 与 exist=1 交替出现）
                            java.io.File candFile = new java.io.File(
                                    app.getCacheDir(),
                                    "appdata-cand-" + System.nanoTime() + ".txt");
                            java.io.FileWriter fw = new java.io.FileWriter(candFile);
                            try {
                                for (String cp : candMap.keySet()) {
                                    fw.write(cp);
                                    fw.write("\n");
                                }
                            } finally {
                                fw.close();
                            }
                            String probe = Shell.execSync(
                                    "while IFS= read -r p; do [ -d \"$p\" ] && echo \"$p\"; done < "
                                            + Shell.quote(candFile.getAbsolutePath()), 30000);
                            if (probe != null) {
                                for (String p2 : probe.trim().split("\n")) {
                                    if (!p2.trim().isEmpty()) {
                                        existing.add(p2.trim());
                                    }
                                }
                            }
                            candFile.delete();
                            // 探测成功（无错误/超时标记）才刷新缓存；
                            // 失败时宁可下次重扫，也不能把残缺结果缓存 5 分钟。
                            if (probe != null
                                    && !probe.contains("[错误]")
                                    && !probe.contains("[超时]")
                                    && !existing.isEmpty()) {
                                writeExistingCache(app, apps.size(), existing);
                            }
                        } catch (Throwable t2) {
                            AppLog.log("APPS", "批量探测失败", t2);
                        }
                    }

                    // ---- 生成条目：内部优先，外部兜底；都不存在仍列出（点击时提示）----
                    for (int idx = 0; idx < recPkg.size(); idx++) {
                        String pkg = recPkg.get(idx);
                        String label = recLabel.get(idx);
                        android.graphics.drawable.Drawable icon = recIcon.get(idx);
                        boolean isSys = recSys.get(idx).booleanValue();
                        List<String> cands = candsPerApp.get(idx);

                        String path = recDataDir.get(idx);
                        if (path.isEmpty()) {
                            path = "/data/user/0/" + pkg;
                        }
                        boolean found = false;
                        for (String c : cands) {
                            if (existing.contains(c)) {
                                path = c;
                                found = true;
                                break;
                            }
                        }
                        items.add(new Item(icon, label, pkg, path, 0, isSys,
                                !found, recApkDir.get(idx), recLibDir.get(idx)));
                    }
                    AppLog.log("APPS", "apps=" + recPkg.size()
                            + " cand=" + candMap.size()
                            + " exist=" + existing.size()
                            + " items=" + items.size());

                } catch (Throwable t) {
                    AppLog.log("APPS", "枚举失败", t);
                }
                Collections.sort(items, new Comparator<Item>() {
                    @Override
                    public int compare(Item a, Item b) {
                        int c = a.label.compareToIgnoreCase(b.label);
                        return c != 0 ? c : Integer.compare(a.user, b.user);
                    }
                });
                final List<Item> result = items;
                android.os.Handler main = new android.os.Handler(
                        android.os.Looper.getMainLooper());
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (cb != null) {
                            cb.onDone(result);
                        }
                    }
                });
            }
        }, "appdata-enum").start();
    }

    // ------------------------------------------------------------ 缓存

    /** 读回磁盘缓存；应用总数不一致、超过 5 分钟或格式损坏一律返回 null（触发重扫）。 */
    private static java.util.HashSet<String> readExistingCache(Context app, int appCount) {
        java.io.File f = new java.io.File(app.getCacheDir(), EXIST_CACHE_NAME);
        if (!f.isFile()) {
            return null;
        }
        java.io.BufferedReader br = null;
        try {
            br = new java.io.BufferedReader(new java.io.FileReader(f));
            String tsLine = br.readLine();
            String cntLine = br.readLine();
            if (tsLine == null || cntLine == null) {
                return null;
            }
            long ts;
            int cnt;
            try {
                ts = Long.parseLong(tsLine.trim());
                cnt = Integer.parseInt(cntLine.trim());
            } catch (NumberFormatException nfe) {
                return null;
            }
            long now = System.currentTimeMillis();
            if (ts <= 0L || ts > now || cnt != appCount) {
                return null;
            }
            if (now - ts >= EXIST_CACHE_TTL_MS) {
                return null;
            }
            java.util.HashSet<String> existing = new java.util.HashSet<String>();
            String line;
            while ((line = br.readLine()) != null) {
                String p = line.trim();
                if (!p.isEmpty()) {
                    existing.add(p);
                }
            }
            // 空集合视为未命中：真实设备至少本应用与外部目录存在，
            // 空结果几乎总是探测失败，不能当作有效缓存
            return existing.isEmpty() ? null : existing;
        } catch (Throwable t) {
            AppLog.log("APPS", "读存在性缓存失败，将重扫", t);
            return null;
        } finally {
            if (br != null) {
                try {
                    br.close();
                } catch (java.io.IOException ignored) {
                }
            }
        }
    }

    /** 刷新磁盘缓存：第一行时间戳、第二行应用总数、之后每行一个存在的路径。 */
    private static void writeExistingCache(Context app, int appCount,
                                           java.util.Collection<String> existing) {
        java.io.File dir = app.getCacheDir();
        // 独立临时文件 + rename：并发写入时互不截断，rename 原子替换旧缓存。
        java.io.File tmp = new java.io.File(dir,
                EXIST_CACHE_NAME + ".tmp-" + System.nanoTime());
        java.io.FileWriter fw = null;
        try {
            fw = new java.io.FileWriter(tmp);
            fw.write(String.valueOf(System.currentTimeMillis()));
            fw.write("\n");
            fw.write(String.valueOf(appCount));
            fw.write("\n");
            for (String p : existing) {
                fw.write(p);
                fw.write("\n");
            }
            fw.close();
            fw = null;
            java.io.File dst = new java.io.File(dir, EXIST_CACHE_NAME);
            if (!tmp.renameTo(dst)) {
                dst.delete();
                if (!tmp.renameTo(dst)) {
                    tmp.delete();
                }
            }
        } catch (Throwable t) {
            AppLog.log("APPS", "写存在性缓存失败", t);
        } finally {
            if (fw != null) {
                try {
                    fw.close();
                } catch (java.io.IOException ignored) {
                }
            }
        }
    }

    // ------------------------------------------------------------ 弹窗

    /** 弹出选择器（搜索 + 图标列表），选中后跳转到双栏的当前激活栏。 */
    public static void show(final FileBrowserPanel panel) {
        final Context c = panel.getContext();
        loadAsync(c, new Callback() {
            @Override
            public void onDone(final List<Item> all) {
                final android.app.Dialog d = new android.app.Dialog(c);
                d.requestWindowFeature(Window.FEATURE_NO_TITLE);

                LinearLayout col = new LinearLayout(c);
                col.setOrientation(LinearLayout.VERTICAL);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xFFFFFFFF);
                bg.setCornerRadius(dp(c, 24));
                col.setBackground(bg);
                col.setPadding(dp(c, 24), dp(c, 20), dp(c, 24), dp(c, 16));
                col.setClipToOutline(true);

                LinearLayout head = new LinearLayout(c);
                head.setOrientation(LinearLayout.HORIZONTAL);
                head.setGravity(Gravity.CENTER_VERTICAL);
                TextView t = UiConfig.text(c, "应用数据", 17f, 0xFF111111);
                t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                head.addView(t, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                final TextView sysToggle = UiConfig.text(c, "显示系统应用", 12.5f, 0xFF3482FF);
                sysToggle.setClickable(true);
                head.addView(sysToggle);
                col.addView(head);

                final boolean[] showSystem = {false};

                final EditText et = new EditText(c);
                et.setSingleLine(true);
                et.setHint("搜索应用名 / 包名…");
                et.setTextColor(0xFF222222);
                et.setHintTextColor(0xFFAAAAAA);
                GradientDrawable fbg = new GradientDrawable();
                fbg.setColor(0xFFF2F3F5);
                fbg.setCornerRadius(dp(c, 10));
                et.setBackground(fbg);
                et.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                elp.topMargin = dp(c, 10);
                col.addView(et, elp);

                ScrollView sv = new ScrollView(c);
                final LinearLayout list = new LinearLayout(c);
                list.setOrientation(LinearLayout.VERTICAL);
                sv.addView(list, new ScrollView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 400));
                slp.topMargin = dp(c, 8);
                col.addView(sv, slp);

                final Runnable[] rebuildRef = new Runnable[1];
                rebuildRef[0] = new Runnable() {
                    @Override
                    public void run() {
                        list.removeAllViews();
                        String kw = et.getText() == null ? ""
                                : et.getText().toString().toLowerCase(Locale.US).trim();
                        int shown = 0;
                        int matched = 0;
                        for (final Item e : all) {
                            if (!showSystem[0] && e.system) {
                                continue;
                            }
                            if (!kw.isEmpty()
                                    && !e.label.toLowerCase(Locale.US).contains(kw)
                                    && !e.pkg.toLowerCase(Locale.US).contains(kw)) {
                                continue;
                            }
                            matched++;
                            list.addView(row(c, d, e, panel));
                            View sep = new View(c);
                            sep.setBackgroundColor(0x0F000000);
                            list.addView(sep, new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1)));
                            shown++;
                            if (shown >= 300) {
                                break;
                            }
                        }
                        t.setText("应用数据（" + matched + "）");
                        if (shown == 0) {
                            list.addView(UiConfig.text(c,
                                    showSystem[0] ? "无匹配" : "无匹配（系统应用已隐藏，点右上角显示）",
                                    13f, 0xFFAAAAAA));
                        }
                    }
                };
                rebuildRef[0].run();
                et.addTextChangedListener(new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int a, int b, int c2) {
                    }

                    @Override
                    public void onTextChanged(CharSequence s, int a, int b, int c2) {
                    }

                    @Override
                    public void afterTextChanged(Editable s) {
                        rebuildRef[0].run();
                    }
                });

                sysToggle.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showSystem[0] = !showSystem[0];
                        sysToggle.setText(showSystem[0] ? "隐藏系统应用" : "显示系统应用");
                        rebuildRef[0].run();
                    }
                });

                TextView close = UiConfig.text(c, "关闭", 15.5f, 0xFF3482FF);
                close.setGravity(Gravity.END);
                close.setPadding(0, dp(c, 12), 0, 0);
                close.setClickable(true);
                close.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                    }
                });
                col.addView(close);

                d.setContentView(col);
                d.setCanceledOnTouchOutside(true);
                d.setCancelable(true);
                Window w = d.getWindow();
                if (w != null) {
                    w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                            android.graphics.Color.TRANSPARENT));
                    w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                    WindowManager.LayoutParams lp = w.getAttributes();
                    lp.width = (int) (c.getResources().getDisplayMetrics().widthPixels * 0.9f);
                    lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
                    lp.dimAmount = 0.30f;
                    w.setAttributes(lp);
                }
                com.rootterm.fm.Motion.dialogEnter(col);
                d.show();
            }
        });
    }

    /** 一行：图标 + 应用名（含 user 标记）+ 包名小字。 */
    private static View row(final Context c, final android.app.Dialog d,
                            final Item e, final FileBrowserPanel panel) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(c, 8), 0, dp(c, 8));
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                // 探测放后台线程，别卡 UI
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final String target = pickJumpTarget(e);
                        android.os.Handler h =
                                new android.os.Handler(android.os.Looper.getMainLooper());
                        h.post(new Runnable() {
                            @Override
                            public void run() {
                                if (target == null) {
                                    android.widget.Toast.makeText(c,
                                            "读不到 " + e.label + " 的数据目录\n"
                                                    + "已试：" + e.path + "\n"
                                                    + "（这台设备的应用数据可能被隔离了）",
                                            android.widget.Toast.LENGTH_LONG).show();
                                    return;
                                }
                                if (!target.equals(e.path)) {
                                    android.widget.Toast.makeText(c,
                                            "该应用没开放数据目录，已跳到 " + target,
                                            android.widget.Toast.LENGTH_LONG).show();
                                }
                                panel.navigateTo(target);
                            }
                        });
                    }
                }, "appdata-jump").start();
            }
        });

        ImageView icon = new ImageView(c);
        icon.setImageDrawable(e.icon);
        row.addView(icon, new LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)));

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        String title = e.label + (e.user == 0 ? "" : "  · u" + e.user);
        TextView name = UiConfig.text(c, title, 13.5f, 0xFF222222);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        texts.addView(name);
        TextView pkg = UiConfig.text(c,
                e.noData ? e.pkg + "  · 无数据目录（可看 APK / lib）" : e.pkg,
                10.5f, 0xFFAAAAAA);
        pkg.setSingleLine(true);
        pkg.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        texts.addView(pkg);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.leftMargin = dp(c, 12);
        row.addView(texts, tl);

        TextView arrow = UiConfig.text(c, "›", 15f, 0xFFAAAAAA);
        row.addView(arrow);
        return row;
    }

    /** 依次试：数据目录 → /data/data/<pkg> → APK 目录 → 运行库目录。 */
    private static String pickJumpTarget(Item e) {
        if (dirReadable(e.path)) {
            return e.path;
        }
        String alt = "/data/data/" + e.pkg;
        if (dirReadable(alt)) {
            return alt;
        }
        if (dirReadable(e.apkDir)) {
            return e.apkDir;
        }
        if (dirReadable(e.libDir)) {
            return e.libDir;
        }
        return null;
    }

    private static boolean dirReadable(String p) {
        if (p == null || p.length() == 0) {
            return false;
        }
        String r = Shell.execSync(
                "ls " + Shell.quote(p) + " >/dev/null 2>&1 && echo __OK__ || echo __NO__",
                8000);
        return r != null && r.contains("__OK__");
    }

    private static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
