package com.rootterm.fm;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 提取应用面板（首页·工具）：从已安装应用里
 *  · 复制包名
 *  · 保存应用图标到 /sdcard/Download
 *  · 提取 APK 到 /sdcard/Download/TF-APK备份
 * 全部免 root。
 */
public class AppExtractorPanel extends LinearLayout {

    private static final int COLOR_TEXT = 0xFF16181C;
    private static final int COLOR_DIM = 0xFF8A9099;
    private static final int COLOR_ACCENT = 0xFF3482FF;
    private static final int COLOR_BG = 0xFFF2F4F6;
    private static final String APK_DIR = "/sdcard/Download/TF-APK备份";

    private final PackageManager mPm;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final EditText mSearch;
    private final TextView mCount;
    private final ListView mList;
    private final AppAdapter mAdapter;
    private final List<App> mAll = new ArrayList<App>();
    private final List<App> mShown = new ArrayList<App>();

    private static class App {
        String label;
        String pkg;
        Drawable icon;
    }

    public AppExtractorPanel(Context ctx) {
        super(ctx);
        mPm = ctx.getPackageManager();
        setOrientation(VERTICAL);
        setBackgroundColor(0xFFFFFFFF);
        setPadding(dp(14), dp(10), dp(14), dp(10));

        TextView hint = new TextView(ctx);
        hint.setText("点一个应用：复制包名 / 保存图标 / 提取 APK（都免 root）");
        hint.setTextSize(12.5f);
        hint.setTextColor(COLOR_DIM);
        hint.setPadding(dp(2), dp(2), dp(2), dp(8));
        addView(hint, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mSearch = new EditText(ctx);
        mSearch.setHint("搜索应用名或包名…");
        mSearch.setSingleLine(true);
        mSearch.setTextSize(14f);
        mSearch.setBackgroundColor(COLOR_BG);
        mSearch.setPadding(dp(12), dp(10), dp(12), dp(10));
        addView(mSearch, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        mSearch.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { applyFilter(); }
            public void afterTextChanged(android.text.Editable s) {}
        });

        mCount = new TextView(ctx);
        mCount.setTextSize(12f);
        mCount.setTextColor(COLOR_DIM);
        mCount.setPadding(dp(2), dp(8), dp(2), dp(4));
        addView(mCount, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mAdapter = new AppAdapter();
        mList = new ListView(ctx);
        mList.setDivider(null);
        mList.setCacheColorHint(0);
        mList.setAdapter(mAdapter);
        mList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos >= 0 && pos < mShown.size()) {
                    showAppMenu(mShown.get(pos));
                }
            }
        });
        addView(mList, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));

        loadApps();
    }

    private void loadApps() {
        new Thread(new Runnable() {
            public void run() {
                final List<App> apps = new ArrayList<App>();
                try {
                    List<ApplicationInfo> infos = mPm.getInstalledApplications(0);
                    for (ApplicationInfo ai : infos) {
                        App a = new App();
                        a.pkg = ai.packageName;
                        try {
                            a.label = String.valueOf(mPm.getApplicationLabel(ai));
                        } catch (Throwable t) {
                            a.label = a.pkg;
                        }
                        try {
                            a.icon = mPm.getApplicationIcon(ai);
                        } catch (Throwable ignored) {
                            a.icon = null;
                        }
                        apps.add(a);
                    }
                } catch (Throwable ignored) {
                }
                Collections.sort(apps, new Comparator<App>() {
                    public int compare(App a, App b) {
                        return a.label.compareToIgnoreCase(b.label);
                    }
                });
                mHandler.post(new Runnable() {
                    public void run() {
                        mAll.clear();
                        mAll.addAll(apps);
                        applyFilter();
                    }
                });
            }
        }, "extractor-load").start();
    }

    private void applyFilter() {
        String q = mSearch.getText().toString().trim().toLowerCase(Locale.US);
        mShown.clear();
        for (App a : mAll) {
            if (q.length() == 0 || a.label.toLowerCase(Locale.US).contains(q)
                    || a.pkg.toLowerCase(Locale.US).contains(q)) {
                mShown.add(a);
            }
        }
        mCount.setText("共 " + mShown.size() + " 个应用");
        mAdapter.notifyDataSetChanged();
    }

    private class AppAdapter extends BaseAdapter {
        public int getCount() { return mShown.size(); }
        public Object getItem(int i) { return mShown.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int pos, View cv, ViewGroup parent) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            App a = mShown.get(pos);

            ImageView iv = new ImageView(getContext());
            if (a.icon != null) {
                iv.setImageDrawable(a.icon);
            } else {
                iv.setImageResource(android.R.drawable.ic_menu_agenda);
            }
            row.addView(iv, new LinearLayout.LayoutParams(dp(34), dp(34)));

            LinearLayout texts = new LinearLayout(getContext());
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView name = new TextView(getContext());
            name.setText(a.label);
            name.setTextSize(14f);
            name.setTextColor(COLOR_TEXT);
            name.setSingleLine(true);
            TextView pkg = new TextView(getContext());
            pkg.setText(a.pkg);
            pkg.setTextSize(10.5f);
            pkg.setTextColor(COLOR_DIM);
            pkg.setSingleLine(true);
            texts.addView(name);
            texts.addView(pkg);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    0, LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = dp(10);
            row.addView(texts, tlp);
            return row;
        }
    }

    private void showAppMenu(final App app) {
        android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(getContext());
        b.setTitle(app.label);
        String[] items = {"复制包名", "保存图标到下载目录", "提取 APK 到下载目录"};
        b.setItems(items, new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int which) {
                if (which == 0) {
                    copyText(app.pkg);
                } else if (which == 1) {
                    saveIcon(app);
                } else {
                    extractApk(app);
                }
            }
        });
        b.setNegativeButton("取消", null);
        b.show();
    }

    private void copyText(String s) {
        try {
            ClipboardManager cm = (ClipboardManager) getContext()
                    .getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("package", s));
            toast("已复制包名：" + s);
        } catch (Throwable t) {
            toast("复制失败：" + t.getMessage());
        }
    }

    private void saveIcon(final App app) {
        new Thread(new Runnable() {
            public void run() {
                String path = null;
                try {
                    Drawable d = app.icon;
                    if (d == null) {
                        postToast("这个应用没有可读取的图标");
                        return;
                    }
                    Bitmap bm;
                    if (d instanceof BitmapDrawable) {
                        bm = ((BitmapDrawable) d).getBitmap();
                    } else {
                        int w = d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : 192;
                        int h = d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : 192;
                        bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                        Canvas c = new Canvas(bm);
                        d.setBounds(0, 0, w, h);
                        d.draw(c);
                    }
                    File dir = new File("/sdcard/Download");
                    String safe = safeName(app.label);
                    File f = new File(dir, "图标-" + safe + ".png");
                    FileOutputStream fo = new FileOutputStream(f);
                    bm.compress(Bitmap.CompressFormat.PNG, 100, fo);
                    fo.close();
                    path = f.getAbsolutePath();
                } catch (Throwable t) {
                    postToast("保存失败：" + t.getMessage());
                    return;
                }
                final String p = path;
                postToast("图标已保存：" + p);
            }
        }, "extractor-icon").start();
    }

    private void extractApk(final App app) {
        postToast("正在提取 " + app.label + " 的 APK…");
        new Thread(new Runnable() {
            public void run() {
                try {
                    String out = ApkBackup.backup(getContext(), app.pkg, APK_DIR);
                    if (out != null) {
                        postToast("已提取：" + out);
                    } else {
                        postToast("提取失败（系统应用可能没有可读取的 APK）");
                    }
                } catch (Throwable t) {
                    postToast("提取失败：" + t.getMessage());
                }
            }
        }, "extractor-apk").start();
    }

    private static String safeName(String s) {
        if (s == null) return "app";
        return s.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
    }

    private void postToast(String s) {
        mHandler.post(new Runnable() {
            public void run() { toast(s); }
        });
    }

    private void toast(String s) {
        Toast.makeText(getContext(), s, Toast.LENGTH_SHORT).show();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
