package com.rootterm.fm;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * 应用管理器面板：枚举已安装应用，支持搜索、显示/隐藏系统应用，
 * 以及冻结/解冻、清数据、卸载、提取 APK。
 *
 * <p>另有「备份模式」构造器 {@link #AppManagerPanel(Context, boolean)}：
 * 每行带勾选框，底部「全选 / 备份选中」，用于按需备份 APK（不再一键全备）。</p>
 */
public class AppManagerPanel extends LinearLayout {

    /** 一行应用数据。 */
    private static final class AppInfo {
        Drawable icon;
        String label;
        String pkg;
        boolean system;
        boolean enabled;
    }

    private static final int C_TEXT = 0xFF16181C;
    private static final int C_DIM = 0xFF8A9099;
    private static final int C_ACCENT = 0xFF3482FF;
    private static final int C_DIVIDER = 0x12000000;

    private final Context mCtx;
    private final PackageManager mPm;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private EditText mSearch;
    private TextView mToggleSystem;
    private ListView mList;

    private final List<AppInfo> mAll = new ArrayList<AppInfo>();
    private final List<AppInfo> mVisible = new ArrayList<AppInfo>();
    private BaseAdapter mAdapter;

    private boolean mShowSystem = false;
    private String mQuery = "";

    /** 备份模式：行前带勾选框，底部「全选 / 备份选中」。 */
    private final boolean mBackupMode;
    /** 冻结模式：行前带勾选框，底部「全选 / 冻结所选 / 解冻所选」。 */
    private final boolean mFreezeMode;
    private TextView mBtnFreeze;
    private final HashSet<String> mChecked = new HashSet<String>();
    private TextView mBtnAll;
    private TextView mBtnBackup;
    private TextView mCountText;

    /** 行动作菜单回调（普通模式用）。 */
    private void showActions(final AppInfo info) {
        final String[] items = new String[]{
                info.enabled ? "冻结应用" : "解冻应用",
                "清除数据",
                "提取 APK",
                "卸载应用"
        };
        final android.app.Dialog d = new android.app.Dialog(mCtx);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

        LinearLayout col = new LinearLayout(mCtx);
        col.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadius(dp(20));
        col.setBackground(bg);
        col.setPadding(dp(18), dp(16), dp(18), dp(10));

        TextView title = new TextView(mCtx);
        title.setText(info.label);
        title.setTextColor(C_TEXT);
        title.setTextSize(16);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title);

        TextView sub = new TextView(mCtx);
        sub.setText(info.pkg);
        sub.setTextColor(C_DIM);
        sub.setTextSize(11.5f);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        col.addView(sub);

        for (int i = 0; i < items.length; i++) {
            final String label = items[i];
            TextView row = new TextView(mCtx);
            row.setText(label);
            row.setTextSize(15f);
            row.setTextColor("卸载应用".equals(label) ? 0xFFE53935 : C_TEXT);
            row.setPadding(dp(2), dp(12), dp(2), dp(12));
            row.setClickable(true);
            row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    if ("冻结应用".equals(label)) {
                        runAction(info, "冻结", "pm disable-user --user 0 " + Shell.quote(info.pkg));
                    } else if ("解冻应用".equals(label)) {
                        runAction(info, "解冻", "pm enable " + Shell.quote(info.pkg));
                    } else if ("清除数据".equals(label)) {
                        runAction(info, "清数据", "pm clear " + Shell.quote(info.pkg));
                    } else if ("卸载应用".equals(label)) {
                        runAction(info, "卸载", "pm uninstall --user 0 " + Shell.quote(info.pkg));
                    } else if ("提取 APK".equals(label)) {
                        extractApk(info);
                    }
                }
            });
            col.addView(row);
            View sep = new View(mCtx);
            sep.setBackgroundColor(C_DIVIDER);
            col.addView(sep, new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        }

        TextView cancel = new TextView(mCtx);
        cancel.setText("取消");
        cancel.setTextSize(15f);
        cancel.setTextColor(C_ACCENT);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dp(12), 0, dp(6));
        cancel.setClickable(true);
        cancel.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        col.addView(cancel);

        d.setContentView(col);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            w.setLayout((int) (mCtx.getResources().getDisplayMetrics().widthPixels * 0.82f),
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        }
        d.show();
    }

    /** 提取单个应用的 APK 到下载目录。 */
    private void extractApk(final AppInfo info) {
        toast("正在提取 " + info.label + " …");
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                final String saved = ApkBackup.backup(mCtx, info.pkg,
                        "/sdcard/Download/TF-APK备份");
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        toast(saved == null ? "提取失败" : "已保存：" + saved);
                    }
                });
            }
        }, "apkmgr-extract");
        t.setDaemon(true);
        t.start();
    }

    private void toast(String s) {
        try {
            Toast.makeText(mCtx, s, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
        }
    }

    public AppManagerPanel(Context ctx) {
        this(ctx, false, false);
    }

    /**
     * @param backupMode true = 备份模式（勾选应用 → 备份选中），false = 管理模式
     */
    public AppManagerPanel(Context ctx, boolean backupMode) {
        this(ctx, backupMode, false);
    }

    /** @param freezeMode true = 冻结模式（勾选 → 冻结 / 解冻） */
    public AppManagerPanel(Context ctx, boolean backupMode, boolean freezeMode) {
        super(ctx);
        mCtx = ctx;
        mBackupMode = backupMode;
        mFreezeMode = freezeMode;
        mPm = ctx.getPackageManager();

        setOrientation(LinearLayout.VERTICAL);
        setBackgroundColor(0xFFFFFFFF);
        setPadding(dp(14), dp(8), dp(14), dp(10));

        // ---- 搜索框 ----
        mSearch = new EditText(ctx);
        mSearch.setHint("搜索应用名 / 包名");
        mSearch.setSingleLine(true);
        mSearch.setTextSize(14.5f);
        mSearch.setTextColor(C_TEXT);
        mSearch.setHintTextColor(0xFFAAAAAA);
        GradientDrawable fbg = new GradientDrawable();
        fbg.setColor(0xFFF2F3F5);
        fbg.setCornerRadius(dp(12));
        mSearch.setBackground(fbg);
        mSearch.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(4);
        addView(mSearch, slp);

        // ---- 第二行：系统应用开关（+ 备份模式的全选/备份按钮）----
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(8);
        blp.bottomMargin = dp(4);

        mToggleSystem = makePill("显示系统应用", 0xFFEAF1FF, C_ACCENT);
        mToggleSystem.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                mShowSystem = !mShowSystem;
                mToggleSystem.setText(mShowSystem ? "隐藏系统应用" : "显示系统应用");
                applyFilter();
            }
        });
        bar.addView(mToggleSystem);

        mCountText = new TextView(ctx);
        mCountText.setTextSize(11.5f);
        mCountText.setTextColor(C_DIM);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(10);
        bar.addView(mCountText, clp);

        if (!backupMode && !freezeMode) {
            TextView apkBtn = makePill("APK 备份", 0xFFEAF1FF, C_ACCENT);
            apkBtn.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    showBackupDialog();
                }
            });
            bar.addView(apkBtn);
        }

        LinearLayout bar2 = null;
        if (backupMode || freezeMode) {
            bar2 = new LinearLayout(ctx);
            bar2.setOrientation(LinearLayout.HORIZONTAL);
            bar2.setGravity(Gravity.CENTER_VERTICAL);
        }
        if (backupMode) {
            mBtnAll = makePill("全选", 0xFFF1F3F5, C_TEXT);
            mBtnAll.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean allChecked = mChecked.size() >= mVisible.size();
                    mChecked.clear();
                    if (!allChecked) {
                        for (AppInfo a : mVisible) {
                            mChecked.add(a.pkg);
                        }
                    }
                    updateBackupBar();
                    mAdapter.notifyDataSetChanged();
                }
            });
            bar2.addView(mBtnAll);

            mBtnBackup = makePill("备份选中", C_ACCENT, 0xFFFFFFFF);
            mBtnBackup.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    doBackupChecked();
                }
            });
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            bp.leftMargin = dp(8);
            bar2.addView(mBtnBackup, bp);
        }
        if (freezeMode) {
            mBtnAll = makePill("全选", 0xFFF1F3F5, C_TEXT);
            mBtnAll.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean allChecked = mChecked.size() >= mVisible.size();
                    mChecked.clear();
                    if (!allChecked) {
                        for (AppInfo a : mVisible) {
                            mChecked.add(a.pkg);
                        }
                    }
                    updateBackupBar();
                    mAdapter.notifyDataSetChanged();
                }
            });
            bar2.addView(mBtnAll);

            mBtnBackup = makePill("冻结所选", C_ACCENT, 0xFFFFFFFF);
            mBtnBackup.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    doFreezeChecked(true);
                }
            });
            LinearLayout.LayoutParams fbp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            fbp.leftMargin = dp(8);
            bar2.addView(mBtnBackup, fbp);

            mBtnFreeze = makePill("解冻所选", 0xFFEAF1FF, C_ACCENT);
            mBtnFreeze.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    doFreezeChecked(false);
                }
            });
            LinearLayout.LayoutParams ffp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            ffp.leftMargin = dp(6);
            bar2.addView(mBtnFreeze, ffp);
        }
        addView(bar, blp);
        if (bar2 != null) {
            LinearLayout.LayoutParams b2lp = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            b2lp.topMargin = dp(6);
            b2lp.bottomMargin = dp(4);
            addView(bar2, b2lp);
        }

        // ---- 列表 ----
        mList = new ListView(ctx);
        mList.setDivider(null);
        mList.setDividerHeight(0);
        mList.setCacheColorHint(0);
        addView(mList, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));

        mAdapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return mVisible.size();
            }

            @Override
            public Object getItem(int position) {
                return mVisible.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, android.view.ViewGroup parent) {
                final AppInfo info = mVisible.get(position);

                LinearLayout wrap = new LinearLayout(mCtx);
                wrap.setOrientation(LinearLayout.VERTICAL);

                LinearLayout row = new LinearLayout(mCtx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(2), dp(8), dp(2), dp(8));

                if (mBackupMode || mFreezeMode) {
                    final TextView box = new TextView(mCtx);
                    boolean on = mChecked.contains(info.pkg);
                    box.setText(on ? "☑" : "☐");
                    box.setTextSize(20);
                    box.setTextColor(on ? C_ACCENT : 0xFFB9BEC5);
                    box.setPadding(0, 0, dp(6), 0);
                    row.addView(box);
                }

                ImageView icon = new ImageView(mCtx);
                icon.setImageDrawable(info.icon);
                row.addView(icon, new LinearLayout.LayoutParams(dp(38), dp(38)));

                LinearLayout mid = new LinearLayout(mCtx);
                mid.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams midLp =
                        new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
                midLp.leftMargin = dp(12);
                midLp.rightMargin = dp(8);

                TextView label = new TextView(mCtx);
                label.setText(info.label);
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                label.setTextSize(15f);
                label.setTextColor(C_TEXT);
                mid.addView(label, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

                TextView pkg = new TextView(mCtx);
                pkg.setText(info.enabled ? info.pkg : info.pkg + "  · 已冻结");
                pkg.setSingleLine(true);
                pkg.setEllipsize(TextUtils.TruncateAt.END);
                pkg.setTextSize(11.5f);
                pkg.setTextColor(C_DIM);
                mid.addView(pkg, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

                row.addView(mid, midLp);

                if (mBackupMode || mFreezeMode) {
                    row.setClickable(true);
                    row.setOnClickListener(new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (mChecked.contains(info.pkg)) {
                                mChecked.remove(info.pkg);
                            } else {
                                mChecked.add(info.pkg);
                            }
                            updateBackupBar();
                            mAdapter.notifyDataSetChanged();
                        }
                    });
                } else {
                    TextView ops = makePill("操作", 0xFFF1F3F5, C_TEXT);
                    ops.setOnClickListener(new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            showActions(info);
                        }
                    });
                    row.addView(ops);
                }

                wrap.addView(row);

                View sep = new View(mCtx);
                sep.setBackgroundColor(C_DIVIDER);
                wrap.addView(sep, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
                return wrap;
            }
        };
        mList.setAdapter(mAdapter);

        mSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                mQuery = s == null ? "" : s.toString().trim();
                applyFilter();
            }
        });

        updateBackupBar();
        loadApps();
    }

    /** 打开「选择要备份的应用」弹窗（备份模式面板）。 */
    private void showBackupDialog() {
        final android.app.Dialog d = new android.app.Dialog(mCtx);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout col = new LinearLayout(mCtx);
        col.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadius(dp(24));
        col.setBackground(bg);
        col.setClipToOutline(true);
        col.setPadding(dp(14), dp(16), dp(14), dp(10));

        TextView t = new TextView(mCtx);
        t.setText("选择要备份的应用");
        t.setTextSize(17f);
        t.setTextColor(C_TEXT);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        col.addView(t);

        AppManagerPanel panel = new AppManagerPanel(mCtx, true);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, dp(420));
        plp.topMargin = dp(8);
        col.addView(panel, plp);

        TextView close = new TextView(mCtx);
        close.setText("关闭");
        close.setTextSize(15f);
        close.setTextColor(C_ACCENT);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(10), 0, dp(4));
        close.setClickable(true);
        close.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        col.addView(close);

        d.setContentView(col);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            w.setLayout((int) (mCtx.getResources().getDisplayMetrics().widthPixels * 0.92f),
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        }
        d.show();
    }

    /** 圆角小胶囊按钮。 */
    private TextView makePill(String text, int bgColor, int textColor) {
        TextView tv = new TextView(mCtx);
        tv.setText(text);
        tv.setTextSize(12.5f);
        tv.setTextColor(textColor);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bgColor);
        g.setCornerRadius(dp(14));
        tv.setBackground(g);
        tv.setPadding(dp(12), dp(6), dp(12), dp(6));
        tv.setClickable(true);
        return tv;
    }

    /** 备份模式底部状态更新：全选按钮文字 + 计数 + 备份按钮可用性。 */
    private void updateBackupBar() {
        if (!mBackupMode && !mFreezeMode) {
            return;
        }
        int n = mChecked.size();
        if (mBtnAll != null) {
            mBtnAll.setText(n >= mVisible.size() && mVisible.size() > 0 ? "取消全选" : "全选");
        }
        if (mBtnBackup != null) {
            if (mFreezeMode) {
                mBtnBackup.setText(n > 0 ? "冻结所选 (" + n + ")" : "冻结所选");
            } else {
                mBtnBackup.setText(n > 0 ? "备份选中 (" + n + ")" : "备份选中");
            }
            mBtnBackup.setAlpha(n > 0 ? 1f : 0.45f);
        }
        if (mBtnFreeze != null) {
            mBtnFreeze.setAlpha(n > 0 ? 1f : 0.45f);
        }
    }

    /** 冻结 / 解冻勾选的应用（pm disable-user / pm enable）。 */
    private void doFreezeChecked(final boolean freeze) {
        if (mChecked.isEmpty()) {
            toast("请先勾选应用");
            return;
        }
        final List<String> pkgs = new ArrayList<String>(mChecked);
        toast(freeze ? "正在冻结 " + pkgs.size() + " 个应用…" : "正在解冻 " + pkgs.size() + " 个应用…");
        try {
            XiaomiIsland.show(mCtx, "apk", freeze ? "冻结应用中…" : "解冻应用中…",
                    pkgs.size() + " 个");
        } catch (Throwable ignored) {
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                int ok = 0;
                for (int i = 0; i < pkgs.size(); i++) {
                    String p = pkgs.get(i);
                    String cmd = freeze
                            ? "pm disable-user --user 0 " + Shell.quote(p)
                            : "pm enable " + Shell.quote(p);
                    try {
                        String out = Shell.execSync(cmd, 30000);
                        if (out != null && out.contains("new state")) {
                            ok++;
                        } else {
                            AppLog.log("APPMGR", "冻结失败: " + p + " → " + out);
                        }
                    } catch (Throwable e) {
                        AppLog.log("APPMGR", "冻结异常: " + p, e);
                    }
                }
                final int n = ok;
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        toast((freeze ? "已冻结 " : "已解冻 ") + n + "/" + pkgs.size());
                        mChecked.clear();
                        updateBackupBar();
                        loadApps();
                        try {
                            XiaomiIsland.hide(mCtx, "apk");
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }
        }, "appmgr-freeze");
        t.setDaemon(true);
        t.start();
    }

    /** 备份选中的 APK 到下载目录。 */
    private void doBackupChecked() {
        if (mChecked.isEmpty()) {
            toast("请先勾选应用");
            return;
        }
        final List<String> pkgs = new ArrayList<String>(mChecked);
        toast("开始备份 " + pkgs.size() + " 个 APK…");
        try {
            XiaomiIsland.show(mCtx, "apk", "APK 备份中…", "共 " + pkgs.size() + " 个");
        } catch (Throwable ignored) {
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                int ok = 0;
                for (int i = 0; i < pkgs.size(); i++) {
                    String p = pkgs.get(i);
                    try {
                        String saved = ApkBackup.backup(mCtx, p,
                                "/sdcard/Download/TF-APK备份");
                        if (saved != null) {
                            ok++;
                        }
                    } catch (Throwable e) {
                        AppLog.log("APKMGR", "备份失败: " + p, e);
                    }
                    try {
                        int pct = (i + 1) * 100 / pkgs.size();
                        XiaomiIsland.show(mCtx, "apk", "APK 备份中 " + (i + 1) + "/" + pkgs.size(),
                                p, pct);
                    } catch (Throwable ignored) {
                    }
                }
                final int done = ok;
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        toast("已备份 " + done + "/" + pkgs.size()
                                + " → /sdcard/Download/TF-APK备份");
                        try {
                            XiaomiIsland.hide(mCtx, "apk");
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }
        }, "apkmgr-backup");
        t.setDaemon(true);
        t.start();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 后台枚举全部已安装应用并缓存，完成后刷新列表。 */
    private void loadApps() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppInfo> loaded = new ArrayList<AppInfo>();
                try {
                    List<ApplicationInfo> apps = mPm.getInstalledApplications(0);
                    for (ApplicationInfo ai : apps) {
                        AppInfo info = new AppInfo();
                        info.pkg = ai.packageName;
                        info.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                        info.enabled = ai.enabled;
                        try {
                            info.icon = mPm.getApplicationIcon(ai);
                        } catch (Throwable ignored) {
                            info.icon = null;
                        }
                        CharSequence lb = null;
                        try {
                            lb = mPm.getApplicationLabel(ai);
                        } catch (Throwable ignored) {
                            lb = null;
                        }
                        info.label = lb == null ? "" : String.valueOf(lb);
                        if (info.label.trim().length() == 0) {
                            info.label = info.pkg;
                        }
                        loaded.add(info);
                    }
                } catch (Throwable e) {
                    AppLog.log("APPMGR", "枚举应用失败", e);
                }

                final Collator collator = Collator.getInstance(Locale.CHINA);
                Collections.sort(loaded, new Comparator<AppInfo>() {
                    @Override
                    public int compare(AppInfo a, AppInfo b) {
                        int c = collator.compare(a.label, b.label);
                        if (c != 0) {
                            return c;
                        }
                        return a.pkg.compareToIgnoreCase(b.pkg);
                    }
                });

                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        mAll.clear();
                        mAll.addAll(loaded);
                        applyFilter();
                        AppLog.log("APPMGR", "已加载 " + mAll.size() + " 个应用");
                    }
                });
            }
        }, "appmgr-load");
        t.setDaemon(true);
        t.start();
    }

    /** 按搜索词 + 系统应用开关重建可见列表。必须在主线程调用。 */
    private void applyFilter() {
        mVisible.clear();
        String q = mQuery.toLowerCase(Locale.US);
        for (AppInfo info : mAll) {
            if (!mShowSystem && info.system) {
                continue;
            }
            if (q.length() > 0) {
                boolean hit = info.label.toLowerCase(Locale.US).contains(q)
                        || info.pkg.toLowerCase(Locale.US).contains(q);
                if (!hit) {
                    continue;
                }
            }
            mVisible.add(info);
        }
        if (mCountText != null) {
            mCountText.setText("共 " + mVisible.size() + " 个");
        }
        updateBackupBar();
        mAdapter.notifyDataSetChanged();
    }

    /** 后台执行一条 pm 命令，完成后 Toast 首行结果并刷新该应用状态。 */
    private void runAction(final AppInfo app, final String what, final String cmd) {
        AppLog.log("APPMGR", what + " 开始: " + cmd);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                String out = null;
                try {
                    out = Shell.execSync(cmd, 60000);
                } catch (Throwable e) {
                    out = "[错误] " + e.getClass().getSimpleName() + ": " + e.getMessage();
                }
                final String first = firstLine(out);
                AppLog.log("APPMGR", what + " " + app.pkg + " -> " + first);
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(mCtx, first, Toast.LENGTH_LONG).show();
                    }
                });
                refreshApp(app);
            }
        }, "appmgr-action");
        t.setDaemon(true);
        t.start();
    }

    /** 取输出首行并 trim（pm 输出可能含中文）。 */
    private String firstLine(String out) {
        if (out == null) {
            return "（无输出）";
        }
        String s = out.trim();
        if (s.length() == 0) {
            return "（无输出）";
        }
        int idx = s.indexOf('\n');
        if (idx >= 0) {
            s = s.substring(0, idx);
        }
        return s.trim();
    }

    /** 操作后重新读取该应用状态；已卸载则从列表移除。 */
    private void refreshApp(final AppInfo app) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final ApplicationInfo ai = mPm.getApplicationInfo(app.pkg, 0);
                    final boolean enabled = ai.enabled;
                    final boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    final Drawable icon = mPm.getApplicationIcon(ai);
                    CharSequence lb = mPm.getApplicationLabel(ai);
                    final String label = lb == null ? app.label : String.valueOf(lb);
                    mHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            app.enabled = enabled;
                            app.system = system;
                            app.icon = icon;
                            app.label = label;
                            applyFilter();
                        }
                    });
                } catch (PackageManager.NameNotFoundException e) {
                    mHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            mAll.remove(app);
                            applyFilter();
                        }
                    });
                } catch (Throwable e) {
                    AppLog.log("APPMGR", "刷新状态失败: " + app.pkg, e);
                }
            }
        }, "appmgr-refresh");
        t.setDaemon(true);
        t.start();
    }
}
