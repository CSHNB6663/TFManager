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

                    // ---- 诊断设备真实数据布局（一次 shell，便宜，写入日志）----
                    try {
                        String dbg = Shell.execSync(
                                "echo USERS:[$(ls /data/user 2>/dev/null | tr '\n' ',')]; "
                                + "echo U0CNT=$(ls /data/user/0 2>/dev/null | wc -l); "
                                + "echo DDCNT=$(ls /data/data 2>/dev/null | wc -l); "
                                + "echo U0HEAD:[$(ls /data/user/0 2>/dev/null | head -5 | tr '\n' ',')]; "
                                + "echo DDHEAD:[$(ls /data/data 2>/dev/null | head -5 | tr '\n' ',')]; "
                                + "echo QQDIR:[$(dumpsys package com.tencent.mobileqq 2>/dev/null | grep -i -m1 dataDir | tr -d ' ')]", 15000);
                        if (dbg != null) {
                            AppLog.log("APPS", dbg.replace('\n', ' '));
                        }
                    } catch (Throwable dbgT) {
                        AppLog.log("APPS", "布局诊断失败", dbgT);
                    }

                    // ---- 全量列出所有已安装应用（PackageManager 是权威来源）----
                    // 之前的教训：
                    //  v6.4.78 只信 ls /data/user/0 扫描 → 这台设备只扫到 3 个目录，
                    //   列表只剩本应用（谷歌框架/小米AI服务因隐藏系统应用不可见）
                    //  v6.4.79 多来源 [ -d ] 探测 → 仍只有本应用命中，说明其它应用
                    //   数据目录确实不在 /data/user/0、/data/data 这两个常见位置。
                    // 先把列表恢复全量；路径直接用 PackageManager.dataDir，
                    // 点进去若不存在，点击时会有探测 + /data/data 备选兜底。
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
                        boolean isSys = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                        String path = (ai.dataDir == null || ai.dataDir.isEmpty())
                                ? "/data/user/0/" + ai.packageName
                                : ai.dataDir;
                        items.add(new Item(icon, label, ai.packageName, path, 0, isSys));
                    }
                    AppLog.log("APPS", "apps=" + apps.size() + " items=" + items.size());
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
                // 探测：不存在时自动尝试 /data/data/<pkg>
                String probe = Shell.execSync(
                        "ls " + Shell.quote(e.path) + " >/dev/null 2>&1 && echo __OK__ || echo __NO__",
                        10000);
                if (probe != null && probe.contains("__OK__")) {
                    panel.navigateTo(e.path);
                    return;
                }
                String alt = "/data/data/" + e.pkg;
                String altProbe = Shell.execSync(
                        "ls " + Shell.quote(alt) + " >/dev/null 2>&1 && echo __OK__ || echo __NO__",
                        10000);
                if (altProbe != null && altProbe.contains("__OK__")) {
                    android.widget.Toast.makeText(c,
                            "已切换到实际路径 " + alt,
                            android.widget.Toast.LENGTH_LONG).show();
                    panel.navigateTo(alt);
                    return;
                }
                android.widget.Toast.makeText(c,
                        "无法读取 " + e.path + "\n已尝试 " + alt,
                        android.widget.Toast.LENGTH_LONG).show();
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
