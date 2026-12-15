package com.rootterm.fm;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 应用管理器面板：枚举已安装应用，支持搜索、显示/隐藏系统应用，
 * 以及冻结/解冻、清数据、卸载。
 *
 * <p>只依赖 Android 标准控件 + {@link Shell} + {@link AppLog}，不依赖项目内其它 UI 类。</p>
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

    private final Context mCtx;
    private final PackageManager mPm;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private EditText mSearch;
    private Button mToggleSystem;
    private ListView mList;

    private final List<AppInfo> mAll = new ArrayList<AppInfo>();
    private final List<AppInfo> mVisible = new ArrayList<AppInfo>();
    private final BaseAdapter mAdapter;

    private boolean mShowSystem = false;
    private String mQuery = "";

    public AppManagerPanel(Context ctx) {
        super(ctx);
        mCtx = ctx;
        mPm = ctx.getPackageManager();

        setOrientation(LinearLayout.VERTICAL);

        mSearch = new EditText(ctx);
        mSearch.setHint("搜索应用名或包名");
        mSearch.setSingleLine(true);
        addView(mSearch, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mToggleSystem = new Button(ctx);
        mToggleSystem.setText("显示系统应用");
        mToggleSystem.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                mShowSystem = !mShowSystem;
                mToggleSystem.setText(mShowSystem ? "隐藏系统应用" : "显示系统应用");
                applyFilter();
            }
        });
        addView(mToggleSystem, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mList = new ListView(ctx);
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

                LinearLayout row = new LinearLayout(mCtx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(8), dp(6), dp(8), dp(6));

                ImageView icon = new ImageView(mCtx);
                icon.setImageDrawable(info.icon);
                LinearLayout.LayoutParams iconLp =
                        new LinearLayout.LayoutParams(dp(40), dp(40));
                row.addView(icon, iconLp);

                LinearLayout mid = new LinearLayout(mCtx);
                mid.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams midLp =
                        new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
                midLp.leftMargin = dp(10);
                midLp.rightMargin = dp(8);

                TextView label = new TextView(mCtx);
                label.setText(info.label);
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                label.setTextSize(15);
                mid.addView(label, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

                TextView pkg = new TextView(mCtx);
                pkg.setText(info.pkg);
                pkg.setSingleLine(true);
                pkg.setEllipsize(TextUtils.TruncateAt.END);
                pkg.setTextSize(12);
                pkg.setTextColor(0xFF888888);
                mid.addView(pkg, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

                row.addView(mid, midLp);

                LinearLayout ops = new LinearLayout(mCtx);
                ops.setOrientation(LinearLayout.HORIZONTAL);
                ops.setGravity(Gravity.CENTER_VERTICAL);

                Button freeze = makeSmallButton(info.enabled ? "冻结" : "解冻");
                freeze.setTag(info);
                freeze.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        AppInfo ai = (AppInfo) v.getTag();
                        if (ai.enabled) {
                            runAction(ai, "冻结",
                                    "pm disable-user --user 0 " + Shell.quote(ai.pkg));
                        } else {
                            runAction(ai, "解冻", "pm enable " + Shell.quote(ai.pkg));
                        }
                    }
                });
                ops.addView(freeze);

                Button clear = makeSmallButton("清数据");
                clear.setTag(info);
                clear.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        AppInfo ai = (AppInfo) v.getTag();
                        runAction(ai, "清数据", "pm clear " + Shell.quote(ai.pkg));
                    }
                });
                ops.addView(clear);

                Button uninstall = makeSmallButton("卸载");
                uninstall.setTag(info);
                uninstall.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        AppInfo ai = (AppInfo) v.getTag();
                        runAction(ai, "卸载", "pm uninstall --user 0 " + Shell.quote(ai.pkg));
                    }
                });
                ops.addView(uninstall);

                row.addView(ops, new LinearLayout.LayoutParams(
                        LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

                return row;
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

        loadApps();
    }

    private Button makeSmallButton(String text) {
        Button b = new Button(mCtx);
        b.setText(text);
        b.setTextSize(12);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setMinimumWidth(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(6), dp(4), dp(6), dp(4));
        return b;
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
