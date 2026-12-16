package com.rootterm.fm;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 存储分析面板：大文件排行 / 重复文件（MD5）/ 空目录清理。
 *
 * <p>扫描走 shell 的 {@code find -printf '%s %p\n'}，解析后 Java 端排序、按大小分组、
 * 再用 {@code md5sum} 确认重复。点条目可删除或跳到该文件所在目录。</p>
 */
public class StoragePanel extends LinearLayout {

    /** 跳转回调：参数是文件绝对路径。 */
    public interface Listener {
        void onPick(String path);
    }

    private static final String ROOT = "/storage/emulated/0";

    private static final int MODE_LARGE = 0;
    private static final int MODE_DUP = 1;
    private static final int MODE_EMPTY = 2;

    private static final int COLOR_TEXT = 0xFF16181C;
    private static final int COLOR_DIM = 0xFF8A9099;
    private static final int COLOR_ACCENT = 0xFF3482FF;
    private static final int COLOR_CHIP_OFF = 0xFFF1F3F5;
    private static final int COLOR_CHIP_OFF_TEXT = 0xFF42474E;

    private final Listener mListener;

    private final TextView mTabLarge;
    private final TextView mTabDup;
    private final TextView mTabEmpty;
    private final TextView mAction;
    private final TextView mStatus;
    private final TextView mClean;
    private final ListView mList;
    private final RowAdapter mAdapter;

    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private int mMode = MODE_LARGE;
    private boolean mBusy = false;

    /** 三份缓存结果（索引 = mode）。 */
    private final List<List<Row>> mCache = new ArrayList<List<Row>>();
    private final boolean[] mDone = new boolean[]{false, false, false};

    private static final class Row {
        String name;
        String dir;
        String path;
        long size;
        String extra;      // 重复文件：相同 ×N
        boolean dirEntry;  // 空目录
    }

    public StoragePanel(Context ctx, Listener listener) {
        super(ctx);
        mListener = listener;
        for (int i = 0; i < 3; i++) {
            mCache.add(new ArrayList<Row>());
        }

        setOrientation(VERTICAL);
        setBackgroundColor(0xFFFFFFFF);
        setPadding(dp(14), dp(10), dp(14), dp(10));

        // ---------- 顶行：三个 tab + 重新扫描 ----------
        LinearLayout tabRow = new LinearLayout(ctx);
        tabRow.setOrientation(HORIZONTAL);
        tabRow.setGravity(Gravity.CENTER_VERTICAL);

        mTabLarge = makePill("大文件", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        mTabDup = makePill("重复文件", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        mTabEmpty = makePill("空目录", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        tabRow.addView(mTabLarge);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(6);
        tabRow.addView(mTabDup, lp);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp2.leftMargin = dp(6);
        tabRow.addView(mTabEmpty, lp2);

        View spacer = new View(ctx);
        tabRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        mAction = makePill("重新扫描", COLOR_ACCENT, 0xFFFFFFFF);
        tabRow.addView(mAction);
        addView(tabRow);

        mTabLarge.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                switchMode(MODE_LARGE);
            }
        });
        mTabDup.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                switchMode(MODE_DUP);
            }
        });
        mTabEmpty.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                switchMode(MODE_EMPTY);
            }
        });
        mAction.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mBusy) {
                    return;
                }
                mDone[mMode] = false;
                startScan(mMode);
            }
        });

        // ---------- 状态行（右侧：一键清理可删空目录） ----------
        LinearLayout statusRow = new LinearLayout(ctx);
        statusRow.setOrientation(HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);

        mStatus = new TextView(ctx);
        mStatus.setText("点「重新扫描」开始");
        mStatus.setTextSize(12f);
        mStatus.setTextColor(COLOR_DIM);
        mStatus.setPadding(dp(2), dp(8), dp(2), dp(4));
        statusRow.addView(mStatus, new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f));

        mClean = makePill("清理可删空目录", COLOR_ACCENT, 0xFFFFFFFF);
        mClean.setVisibility(GONE);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(6);
        // 和上一行的「重新扫描」贴太紧了，加点上边距，别再叠在一起
        clp.topMargin = dp(10);
        clp.bottomMargin = dp(2);
        statusRow.addView(mClean, clp);
        mClean.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmCleanEmpty();
            }
        });
        addView(statusRow);

        // ---------- 列表 ----------
        mList = new ListView(ctx);
        mList.setDivider(null);
        mList.setDividerHeight(0);
        mList.setCacheColorHint(0x00000000);
        mAdapter = new RowAdapter();
        mList.setAdapter(mAdapter);
        mList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= mCache.get(mMode).size()) {
                    return;
                }
                showRowMenu(mCache.get(mMode).get(position));
            }
        });
        addView(mList, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));

        styleTabs();
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                startScan(MODE_LARGE);
            }
        });
    }

    // ------------------------------------------------------------ 切换 tab

    private void switchMode(int mode) {
        if (mMode == mode && mDone[mode]) {
            return;
        }
        mMode = mode;
        styleTabs();
        mAdapter.notifyDataSetChanged();
        if (mDone[mode]) {
            updateStatus();
        } else if (!mBusy) {
            startScan(mode);
        }
    }

    private void styleTabs() {
        if (mClean != null) {
            mClean.setVisibility(mMode == MODE_EMPTY ? VISIBLE : GONE);
        }
        stylePill(mTabLarge, mMode == MODE_LARGE);
        stylePill(mTabDup, mMode == MODE_DUP);
        stylePill(mTabEmpty, mMode == MODE_EMPTY);
    }

    private void stylePill(TextView b, boolean on) {
        if (on) {
            b.setBackground(round(COLOR_ACCENT, 14));
            b.setTextColor(0xFFFFFFFF);
        } else {
            b.setBackground(round(COLOR_CHIP_OFF, 14));
            b.setTextColor(COLOR_CHIP_OFF_TEXT);
        }
    }

    // ------------------------------------------------------------ 扫描

    private void startScan(final int mode) {
        if (mBusy) {
            return;
        }
        mBusy = true;
        mStatus.setText("正在扫描…");
        mAction.setEnabled(false);
        mAction.setAlpha(0.5f);
        try {
            XiaomiIsland.show(getContext(), "storage", "存储分析中…", modeName(mode));
        } catch (Throwable ignored) {
        }

        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Row> rows = new ArrayList<Row>();
                String status = "";
                try {
                    if (mode == MODE_EMPTY) {
                        String out = Shell.execSync(
                                "find " + ROOT + " -type d -empty 2>/dev/null | head -300",
                                60000);
                        String[] lines = out == null ? new String[0] : out.split("\n");
                        for (int i = 0; i < lines.length; i++) {
                            String p = lines[i] == null ? "" : lines[i].trim();
                            if (p.length() == 0) {
                                continue;
                            }
                            Row r = new Row();
                            r.path = p;
                            r.dirEntry = true;
                            int slash = p.lastIndexOf('/');
                            r.name = slash >= 0 ? p.substring(slash + 1) : p;
                            r.dir = slash > 0 ? p.substring(0, slash) : "";
                            rows.add(r);
                        }
                        int erasable = 0;
                        for (int i = 0; i < rows.size(); i++) {
                            if (canDelete(rows.get(i))) {
                                erasable++;
                            }
                        }
                        status = rows.isEmpty() ? "没有空目录"
                                : "空目录 " + rows.size() + " 个 · 可清理 " + erasable + " 个（其余受保护）";
                    } else {
                        String out = Shell.execSync(
                                "find " + ROOT + " -type f -printf '%s %p\\n' 2>/dev/null",
                                180000);
                        String[] lines = out == null ? new String[0] : out.split("\n");
                        List<String> paths = new ArrayList<String>();
                        List<Long> sizes = new ArrayList<Long>();
                        for (int i = 0; i < lines.length; i++) {
                            String line = lines[i];
                            if (line == null || line.length() < 3) {
                                continue;
                            }
                            int sp = line.indexOf(' ');
                            if (sp <= 0) {
                                continue;
                            }
                            try {
                                long sz = Long.parseLong(line.substring(0, sp));
                                paths.add(line.substring(sp + 1));
                                sizes.add(Long.valueOf(sz));
                            } catch (Throwable ignored) {
                            }
                        }
                        if (mode == MODE_LARGE) {
                            rows = buildLarge(paths, sizes);
                            long total = 0;
                            for (int i = 0; i < rows.size(); i++) {
                                total += rows.get(i).size;
                            }
                            status = rows.isEmpty() ? "没有找到文件"
                                    : "最大 " + rows.size() + " 个 · 共 " + fmtSize(total);
                        } else {
                            rows = buildDup(paths, sizes);
                            long total = 0;
                            for (int i = 0; i < rows.size(); i++) {
                                total += rows.get(i).size;
                            }
                            status = rows.isEmpty() ? "没有发现重复文件"
                                    : "重复 " + rows.size() + " 个文件 · 可省 " + fmtSize(total);
                        }
                    }
                } catch (Throwable t) {
                    AppLog.log("STORAGE", "扫描失败", t);
                    status = "扫描失败：" + t.getMessage();
                }

                final List<Row> fr = rows;
                final String fs = status;
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        onScanDone(mode, fr, fs);
                    }
                });
            }
        }, "tf-storage").start();
    }

    private void onScanDone(int mode, List<Row> rows, String status) {
        mBusy = false;
        mAction.setEnabled(true);
        mAction.setAlpha(1f);
        mCache.set(mode, rows);
        mDone[mode] = true;
        if (mMode == mode) {
            mAdapter.notifyDataSetChanged();
            mStatus.setText(status);
        }
        try {
            XiaomiIsland.hide(getContext(), "storage");
        } catch (Throwable ignored) {
        }
        AppLog.log("STORAGE", "done mode=" + mode + " n=" + rows.size());
    }

    /** 大文件：按大小取前 100。 */
    private List<Row> buildLarge(List<String> paths, List<Long> sizes) {
        List<Integer> idx = new ArrayList<Integer>();
        for (int i = 0; i < paths.size(); i++) {
            if (sizes.get(i).longValue() > 0) {
                idx.add(Integer.valueOf(i));
            }
        }
        Collections.sort(idx, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return Long.compare(sizes.get(b).longValue(), sizes.get(a).longValue());
            }
        });
        List<Row> rows = new ArrayList<Row>();
        int n = Math.min(idx.size(), 100);
        for (int k = 0; k < n; k++) {
            int i = idx.get(k).intValue();
            rows.add(mkRow(paths.get(i), sizes.get(i).longValue(), null, false));
        }
        return rows;
    }

    /** 重复文件：同大小分组 → md5sum 确认 → 只留重复的。 */
    private List<Row> buildDup(List<String> paths, List<Long> sizes) {
        Map<Long, List<Integer>> bySize = new HashMap<Long, List<Integer>>();
        for (int i = 0; i < paths.size(); i++) {
            long sz = sizes.get(i).longValue();
            if (sz < 64 * 1024) {
                continue;   // 小文件忽略
            }
            Long key = Long.valueOf(sz);
            List<Integer> l = bySize.get(key);
            if (l == null) {
                l = new ArrayList<Integer>();
                bySize.put(key, l);
            }
            l.add(Integer.valueOf(i));
        }

        List<Long> dupSizes = new ArrayList<Long>();
        for (Map.Entry<Long, List<Integer>> e : bySize.entrySet()) {
            if (e.getValue().size() >= 2) {
                dupSizes.add(e.getKey());
            }
        }
        Collections.sort(dupSizes, Collections.reverseOrder());

        List<Row> rows = new ArrayList<Row>();
        int groups = 0;
        for (int gi = 0; gi < dupSizes.size() && groups < 60; gi++) {
            List<Integer> group = bySize.get(dupSizes.get(gi));
            if (group == null || group.size() < 2) {
                continue;
            }
            List<Integer> sub = group.size() > 8 ? group.subList(0, 8) : group;
            StringBuilder cmd = new StringBuilder("md5sum");
            for (int i = 0; i < sub.size(); i++) {
                cmd.append(' ').append(Shell.quote(paths.get(sub.get(i).intValue())));
            }
            String out;
            try {
                out = Shell.execSync(cmd.toString(), 60000);
            } catch (Throwable t) {
                continue;
            }
            String[] lines = out == null ? new String[0] : out.split("\n");
            Map<String, List<Integer>> byHash = new HashMap<String, List<Integer>>();
            int li = 0;
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                if (line == null || line.length() < 32) {
                    continue;
                }
                if (li >= sub.size()) {
                    break;
                }
                String h = line.substring(0, 32);
                List<Integer> l = byHash.get(h);
                if (l == null) {
                    l = new ArrayList<Integer>();
                    byHash.put(h, l);
                }
                l.add(sub.get(li));
                li++;
            }
            for (Map.Entry<String, List<Integer>> e : byHash.entrySet()) {
                List<Integer> g = e.getValue();
                if (g.size() < 2) {
                    continue;
                }
                groups++;
                String extra = "相同 ×" + g.size();
                for (int i = 0; i < g.size(); i++) {
                    int idx = g.get(i).intValue();
                    rows.add(mkRow(paths.get(idx), sizes.get(idx).longValue(), extra, false));
                }
            }
        }
        return rows;
    }

    private Row mkRow(String path, long size, String extra, boolean dir) {
        Row r = new Row();
        r.path = path;
        r.size = size;
        r.extra = extra;
        r.dirEntry = dir;
        int slash = path.lastIndexOf('/');
        r.name = slash >= 0 ? path.substring(slash + 1) : path;
        r.dir = slash > 0 ? path.substring(0, slash) : "";
        return r;
    }

    private static String modeName(int mode) {
        if (mode == MODE_DUP) {
            return "查找重复文件";
        }
        if (mode == MODE_EMPTY) {
            return "查找空目录";
        }
        return "大文件排行";
    }

    private void updateStatus() {
        List<Row> rows = mCache.get(mMode);
        if (mMode == MODE_EMPTY) {
            int erasable = 0;
            for (int i = 0; i < rows.size(); i++) {
                if (canDelete(rows.get(i))) {
                    erasable++;
                }
            }
            mStatus.setText(rows.isEmpty() ? "没有空目录"
                    : "空目录 " + rows.size() + " 个 · 可清理 " + erasable + " 个");
        } else if (mMode == MODE_DUP) {
            mStatus.setText(rows.isEmpty() ? "没有发现重复文件" : "重复 " + rows.size() + " 个文件");
        } else {
            long total = 0;
            for (int i = 0; i < rows.size(); i++) {
                total += rows.get(i).size;
            }
            mStatus.setText(rows.isEmpty() ? "没有找到文件"
                    : "最大 " + rows.size() + " 个 · 共 " + fmtSize(total));
        }
    }

    /** 是否属于缓存/临时文件（只有这类才允许删）。 */
    private static boolean isCachePath(String path) {
        if (path == null) {
            return false;
        }
        String lp = path.toLowerCase();
        if (lp.contains("/cache/") || lp.contains("/.cache/") || lp.contains("/tmp/")
                || lp.contains("/.thumbnails/") || lp.contains("/temp/")
                || lp.contains("/logs/") || lp.contains("/log/")) {
            return true;
        }
        int slash = lp.lastIndexOf('/');
        String name = slash >= 0 ? lp.substring(slash + 1) : lp;
        if (name.equals("cache") || name.equals(".cache") || name.equals("tmp")
                || name.equals("temp") || name.equals(".thumbnails") || name.equals("logs")) {
            return true;
        }
        return lp.endsWith(".tmp") || lp.endsWith(".temp") || lp.endsWith(".log");
    }

    /** 该条目是否允许删除：缓存文件，或「缓存类」空目录。 */
    private static boolean canDelete(Row r) {
        if (r == null) {
            return false;
        }
        return isCachePath(r.path);
    }

    // ------------------------------------------------------------ 条目操作

    private void showRowMenu(final Row r) {
        final String[] opts;
        final boolean del = canDelete(r);
        if (r.dirEntry) {
            opts = del
                    ? new String[]{"跳转到所在目录", "删除空目录", "取消"}
                    : new String[]{"跳转到所在目录", "取消"};
        } else {
            opts = del
                    ? new String[]{"跳转到所在目录", "删除文件", "取消"}
                    : new String[]{"跳转到所在目录", "取消"};
        }

        final android.app.Dialog d = new android.app.Dialog(getContext());
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(VERTICAL);
        col.setBackground(round(0xFFFFFFFF, 20));
        col.setPadding(dp(18), dp(14), dp(18), dp(10));

        TextView head = new TextView(getContext());
        head.setText(r.name + "\n" + r.dir);
        head.setTextSize(12.5f);
        head.setTextColor(COLOR_DIM);
        head.setMaxLines(3);
        head.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        col.addView(head);

        TextView sz = new TextView(getContext());
        sz.setText((r.dirEntry ? "空目录" : (fmtSize(r.size)
                + (r.extra == null ? "" : " · " + r.extra)))
                + (canDelete(r) ? " · 可删（缓存）" : " · 受保护，不可删"));
        sz.setTextSize(13f);
        sz.setTextColor(COLOR_TEXT);
        sz.setPadding(0, dp(4), 0, dp(2));
        col.addView(sz);

        for (int i = 0; i < opts.length; i++) {
            final String label = opts[i];
            TextView row = new TextView(getContext());
            row.setText(label);
            row.setTextSize(15f);
            row.setTextColor("取消".equals(label) ? COLOR_DIM : COLOR_TEXT);
            row.setPadding(0, dp(12), 0, dp(12));
            row.setClickable(true);
            row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    if ("跳转到所在目录".equals(label)) {
                        if (mListener != null) {
                            mListener.onPick(r.path);
                        }
                    } else if ("删除文件".equals(label) || "删除空目录".equals(label)) {
                        confirmDelete(r);
                    }
                }
            });
            col.addView(row);
            if (i < opts.length - 1) {
                View sep = new View(getContext());
                sep.setBackgroundColor(0x12000000);
                col.addView(sep, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
            }
        }

        d.setContentView(col);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        }
        d.show();
    }

    private void confirmDelete(final Row r) {
        final String cmd = r.dirEntry
                ? "rmdir " + Shell.quote(r.path) + " 2>&1"
                : "rm -f " + Shell.quote(r.path) + " 2>&1";
        new android.app.AlertDialog.Builder(getContext())
                .setTitle(r.dirEntry ? "删除空目录" : "删除缓存文件")
                .setMessage(r.path + "\n\n" + fmtSize(r.size)
                        + "\n删除后无法恢复（本工具只删缓存文件和空目录）")
                .setPositiveButton("删除", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        doDelete(r, cmd);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doDelete(final Row r, final String cmd) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String out;
                try {
                    out = Shell.execSync(cmd, 30000);
                } catch (Throwable t) {
                    AppLog.log("STORAGE", "删除失败: " + r.path, t);
                    mHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            mStatus.setText("删除失败：" + r.name);
                        }
                    });
                    return;
                }
                final boolean gone = !new java.io.File(r.path).exists();
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gone) {
                            List<Row> rows = mCache.get(mMode);
                            rows.remove(r);
                            mAdapter.notifyDataSetChanged();
                            updateStatus();
                            AppLog.log("STORAGE", "已删除: " + r.path);
                            android.widget.Toast.makeText(getContext(), "已删除",
                                    android.widget.Toast.LENGTH_SHORT).show();
                        } else {
                            String msg = out == null ? "" : out.trim();
                            mStatus.setText("删除失败：" + (msg.length() > 60
                                    ? msg.substring(0, 60) : msg));
                        }
                    }
                });
            }
        }, "tf-storage-del").start();
    }

    /** 一键清理「可删」的空目录（缓存类），受保护的目录不动。 */
    private void confirmCleanEmpty() {
        final List<Row> list = new ArrayList<Row>();
        List<Row> all = mCache.get(MODE_EMPTY);
        for (int i = 0; i < all.size(); i++) {
            Row r = all.get(i);
            if (canDelete(r) && new java.io.File(r.path).isDirectory()) {
                list.add(r);
            }
        }
        if (list.isEmpty()) {
            android.widget.Toast.makeText(getContext(), "没有可清理的空目录",
                    android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        new android.app.AlertDialog.Builder(getContext())
                .setTitle("清理可删空目录")
                .setMessage("将删除 " + list.size() + " 个缓存类空目录\n"
                        + "其余受保护的目录不会动")
                .setPositiveButton("清理", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        cleanEmpty(list);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void cleanEmpty(final List<Row> list) {
        mStatus.setText("正在清理 " + list.size() + " 个空目录…");
        mClean.setEnabled(false);
        mClean.setAlpha(0.5f);
        new Thread(new Runnable() {
            @Override
            public void run() {
                int batch = 40;
                for (int from = 0; from < list.size(); from += batch) {
                    int to = Math.min(list.size(), from + batch);
                    StringBuilder cmd = new StringBuilder("rmdir");
                    for (int i = from; i < to; i++) {
                        cmd.append(' ').append(Shell.quote(list.get(i).path));
                    }
                    cmd.append(" 2>/dev/null");
                    try {
                        Shell.execSync(cmd.toString(), 30000);
                    } catch (Throwable t) {
                        AppLog.log("STORAGE", "清理空目录失败", t);
                    }
                }
                int ok = 0;
                for (int i = 0; i < list.size(); i++) {
                    if (!new java.io.File(list.get(i).path).exists()) {
                        ok++;
                    }
                }
                final int fok = ok;
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        mClean.setEnabled(true);
                        mClean.setAlpha(1f);
                        android.widget.Toast.makeText(getContext(),
                                "已清理 " + fok + " 个空目录",
                                android.widget.Toast.LENGTH_SHORT).show();
                        AppLog.log("STORAGE", "清理空目录: " + fok + "/" + list.size());
                        mDone[MODE_EMPTY] = false;
                        if (!mBusy) {
                            startScan(MODE_EMPTY);
                        }
                    }
                });
            }
        }, "tf-storage-clean").start();
    }

    // ------------------------------------------------------------ 工具

    private static String fmtSize(long b) {
        if (b < 1024) {
            return b + " B";
        }
        double k = b / 1024.0;
        if (k < 1024) {
            return String.format("%.1f KB", k);
        }
        double m = k / 1024.0;
        if (m < 1024) {
            return String.format("%.1f MB", m);
        }
        return String.format("%.2f GB", m / 1024.0);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private android.graphics.drawable.GradientDrawable round(int color, int radiusDp) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView makePill(String text, int bgColor, int textColor) {
        TextView tv = new TextView(getContext());
        tv.setText(text);
        tv.setTextSize(13f);
        tv.setTextColor(textColor);
        tv.setBackground(round(bgColor, 14));
        tv.setPadding(dp(12), dp(7), dp(12), dp(7));
        tv.setClickable(true);
        return tv;
    }

    /** 列表适配器：名字 + 目录 + 大小。 */
    private class RowAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return mCache.get(mMode).size();
        }

        @Override
        public Object getItem(int position) {
            return mCache.get(mMode).get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout wrap;
            TextView name;
            TextView dirView;
            TextView sizeView;
            if (convertView instanceof LinearLayout) {
                wrap = (LinearLayout) convertView;
                name = (TextView) wrap.getChildAt(0);
                dirView = (TextView) wrap.getChildAt(1);
                sizeView = (TextView) wrap.getChildAt(2);
            } else {
                wrap = new LinearLayout(getContext());
                wrap.setOrientation(VERTICAL);

                name = new TextView(getContext());
                name.setTextSize(14f);
                name.setTextColor(COLOR_TEXT);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                name.setPadding(dp(2), dp(9), dp(2), 0);
                wrap.addView(name, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

                dirView = new TextView(getContext());
                dirView.setTextSize(11f);
                dirView.setTextColor(COLOR_DIM);
                dirView.setSingleLine(true);
                dirView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                wrap.addView(dirView, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

                sizeView = new TextView(getContext());
                sizeView.setTextSize(11.5f);
                sizeView.setTextColor(COLOR_DIM);
                sizeView.setPadding(dp(2), 0, dp(2), dp(8));
                wrap.addView(sizeView, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

                View sep = new View(getContext());
                sep.setBackgroundColor(0x12000000);
                wrap.addView(sep, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
            }

            Row r = mCache.get(mMode).get(position);
            name.setText(r.name);
            dirView.setText(r.dir);
            if (r.dirEntry) {
                sizeView.setText(canDelete(r) ? "空目录 · 可清理" : "空目录 · 受保护");
            } else if (r.extra != null) {
                sizeView.setText(fmtSize(r.size) + " · " + r.extra
                        + (canDelete(r) ? " · 可删" : ""));
            } else {
                sizeView.setText(fmtSize(r.size) + (canDelete(r) ? " · 可删（缓存）" : ""));
            }
            return wrap;
        }
    }
}
