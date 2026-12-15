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

    /** 单个条目。 */
    public static final class Item {
        public final android.graphics.drawable.Drawable icon;
        public final String label;      // 应用名
        public final String pkg;        // 包名
        public final String path;       // 完整数据目录
        public final int user;          // android user id
        public final boolean system;    // 是否系统应用

        Item(android.graphics.drawable.Drawable icon, String label, String pkg,
             String path, int user, boolean system) {
            this.icon = icon;
            this.label = label;
            this.pkg = pkg;
            this.path = path;
            this.user = user;
            this.system = system;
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

                    // ---- 先拿 user 列表（一次 shell）----
                    List<String> users = new ArrayList<String>();
                    String usersOut = Shell.execSync("ls /data/user 2>/dev/null", 8000);
                    if (usersOut != null) {
                        for (String uRaw : usersOut.trim().split("\\s+")) {
                            if (!uRaw.isEmpty()) {
                                users.add(uRaw);
                            }
                        }
                    }
                    if (users.isEmpty()) {
                        users.add("0");
                    }

                    // ---- 收集应用信息 + 候选路径 ----
                    // 之前的教训：
                    //  1) 只信 PackageManager.dataDir → 有些包目录从未创建（com.xiaomi.scanner）
                    //  2) 只信 ls /data/user/0 → 这台设备 root 下只扫到 3 个目录，
                    //     其余应用数据其实在别处（/data/data/<pkg> 或其它 user）
                    // 正确做法：候选路径全部列出，一次 shell 批量 [ -d ] 探测存在性，
                    // 三个来源取交集：PackageManager + /data/data + /data/user/*
                    final List<String> recLabel = new ArrayList<String>();
                    final List<String> recPkg = new ArrayList<String>();
                    final List<String> recDataDir = new ArrayList<String>();
                    final List<android.graphics.drawable.Drawable> recIcon =
                            new ArrayList<android.graphics.drawable.Drawable>();
                    final List<Boolean> recSys = new ArrayList<Boolean>();

                    // path -> 应用序号（候选去重）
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
                        int idx = recLabel.size();
                        recLabel.add(label);
                        recPkg.add(ai.packageName);
                        recDataDir.add(dataDir);
                        recIcon.add(icon);
                        recSys.add((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0);

                        if (!dataDir.isEmpty() && !candMap.containsKey(dataDir)) {
                            candMap.put(dataDir, idx);
                        }
                        String dd = "/data/data/" + ai.packageName;
                        if (!candMap.containsKey(dd)) {
                            candMap.put(dd, idx);
                        }
                        for (String u : users) {
                            String up = "/data/user/" + u + "/" + ai.packageName;
                            if (!candMap.containsKey(up)) {
                                candMap.put(up, idx);
                            }
                        }
                    }

                    // ---- 写候选清单到缓存文件，一次 shell 批量探测存在性 ----
                    java.util.HashSet<String> existing = new java.util.HashSet<String>();
                    try {
                        java.io.File candFile = new java.io.File(
                                app.getCacheDir(), "appdata-cand.txt");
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
                                        + Shell.quote(candFile.getAbsolutePath()), 25000);
                        if (probe != null) {
                            for (String p2 : probe.trim().split("\n")) {
                                if (!p2.trim().isEmpty()) {
                                    existing.add(p2.trim());
                                }
                            }
                        }
                        candFile.delete();
                    } catch (Throwable t2) {
                        AppLog.log("APPS", "批量探测失败", t2);
                    }

                    // ---- 生成条目：优先 dataDir，其次 /data/user/0/<pkg>，再 /data/data/<pkg> ----
                    for (int idx = 0; idx < recPkg.size(); idx++) {
                        String pkg = recPkg.get(idx);
                        String dataDir = recDataDir.get(idx);
                        String label = recLabel.get(idx);
                        android.graphics.drawable.Drawable icon = recIcon.get(idx);
                        boolean isSys = recSys.get(idx).booleanValue();

                        String primary = null;
                        if (!dataDir.isEmpty() && existing.contains(dataDir)) {
                            primary = dataDir;
                        }
                        String u0 = "/data/user/0/" + pkg;
                        if (primary == null && existing.contains(u0)) {
                            primary = u0;
                        }
                        String dd = "/data/data/" + pkg;
                        if (primary == null && existing.contains(dd)) {
                            primary = dd;
                        }
                        if (primary == null) {
                            continue;   // 没有任何真实数据目录，不列
                        }
                        items.add(new Item(icon, label, pkg, primary, 0, isSys));
                        for (String u : users) {
                            if ("0".equals(u)) {
                                continue;
                            }
                            String up = "/data/user/" + u + "/" + pkg;
                            if (existing.contains(up)) {
                                items.add(new Item(icon, label, pkg, up,
                                        Integer.parseInt(u), isSys));
                            }
                        }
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
                panel.navigateTo(e.path);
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
        TextView pkg = UiConfig.text(c, e.pkg, 10.5f, 0xFFAAAAAA);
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

    private static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
