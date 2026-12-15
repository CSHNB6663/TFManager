package com.rootterm.fm;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 全盘文件搜索面板（独立文件）。
 *
 * <p>顶部输入关键字，下方可选「内部存储」或「全盘」搜索范围，结果列表点选后
 * 通过 {@link Listener#onPick(String)} 返回绝对路径。</p>
 *
 * <p>搜索在后台上执行 {@code find ... -iname '*kw*' | head -200}，
 * 命令拼装前会去掉关键字里的单引号与换行，防止闭合引号注入额外命令。</p>
 */
public class SearchPanel extends LinearLayout {

    /** 点选结果回调，参数为选中文件的绝对路径。 */
    public interface Listener {
        void onPick(String path);
    }

    private static final int COLOR_TEXT = 0xFF16181C;
    private static final int COLOR_DIM = 0xFF8A9099;
    private static final int COLOR_ACCENT = 0xFF3482FF;
    private static final int COLOR_FIELD = 0xFFF2F3F5;
    private static final int COLOR_CHIP_OFF = 0xFFF1F3F5;
    private static final int COLOR_CHIP_OFF_TEXT = 0xFF42474E;

    private static final String SCOPE_INTERNAL = "/storage/emulated/0";
    private static final String SCOPE_FULL = "/";

    private final Listener mListener;
    private final EditText mInput;
    private final TextView mSearch;
    private final TextView mScopeInternal;
    private final TextView mScopeFull;
    private final TextView mStatus;
    private final ListView mList;
    private final List<String> mResults = new ArrayList<String>();
    private final ResultAdapter mAdapter;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private boolean mFullScope = false; // false=内部存储，true=全盘

    public SearchPanel(Context ctx, Listener listener) {
        super(ctx);
        mListener = listener;

        setOrientation(VERTICAL);
        setBackgroundColor(0xFFFFFFFF);
        setPadding(dp(14), dp(10), dp(14), dp(10));

        // ---------- 第一行：输入框 + 搜索按钮 ----------
        LinearLayout inputRow = new LinearLayout(ctx);
        inputRow.setOrientation(HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);

        mInput = new EditText(ctx);
        mInput.setSingleLine(true);
        mInput.setHint("搜索文件名…");
        mInput.setTextSize(14.5f);
        mInput.setTextColor(COLOR_TEXT);
        mInput.setHintTextColor(0xFFAAAAAA);
        mInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        mInput.setBackground(round(COLOR_FIELD, 12));
        mInput.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        inputRow.addView(mInput, ilp);

        mSearch = makePill("搜索", COLOR_ACCENT, 0xFFFFFFFF);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        slp.leftMargin = dp(8);
        inputRow.addView(mSearch, slp);

        mSearch.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                startSearch();
            }
        });
        mInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    startSearch();
                    return true;
                }
                return false;
            }
        });
        addView(inputRow);

        // ---------- 第二行：范围切换（二选一）+ 状态 ----------
        LinearLayout scopeRow = new LinearLayout(ctx);
        scopeRow.setOrientation(HORIZONTAL);
        scopeRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams scopeLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        scopeLp.topMargin = dp(10);
        scopeLp.bottomMargin = dp(6);

        mScopeInternal = makePill("内部存储", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        mScopeInternal.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                setScope(false);
            }
        });
        scopeRow.addView(mScopeInternal);

        mScopeFull = makePill("全盘", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        flp.leftMargin = dp(8);
        mScopeFull.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                setScope(true);
            }
        });
        scopeRow.addView(mScopeFull, flp);

        mStatus = new TextView(ctx);
        mStatus.setText("输入关键字后点搜索");
        mStatus.setTextSize(12f);
        mStatus.setTextColor(COLOR_DIM);
        mStatus.setGravity(Gravity.END);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(0,
                LayoutParams.WRAP_CONTENT, 1f);
        stlp.leftMargin = dp(8);
        scopeRow.addView(mStatus, stlp);

        setScope(false);
        addView(scopeRow);

        // ---------- 结果列表 ----------
        mList = new ListView(ctx);
        mList.setDivider(null);
        mList.setDividerHeight(0);
        mList.setCacheColorHint(0x00000000);
        mAdapter = new ResultAdapter();
        mList.setAdapter(mAdapter);
        mList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= mResults.size()) {
                    return;
                }
                String path = mResults.get(position);
                AppLog.log("SEARCH", "pick: " + path);
                if (mListener != null) {
                    mListener.onPick(path);
                }
            }
        });
        mList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view,
                                           int position, long id) {
                if (position < 0 || position >= mResults.size()) {
                    return false;
                }
                showLongPressMenu(mResults.get(position));
                return true;
            }
        });
        addView(mList, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));
    }

    /** 结果长按菜单：复制路径 / 跳转到所在目录。 */
    private void showLongPressMenu(final String path) {
        final android.app.Dialog d = new android.app.Dialog(getContext());
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(VERTICAL);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadius(dp(20));
        col.setBackground(bg);
        col.setPadding(dp(18), dp(14), dp(18), dp(10));

        TextView t = new TextView(getContext());
        t.setText(path);
        t.setTextSize(12.5f);
        t.setTextColor(COLOR_DIM);
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        col.addView(t);

        String[] opts = {"复制路径", "跳转到所在目录", "取消"};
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
                    if ("复制路径".equals(label)) {
                        try {
                            android.content.ClipboardManager cm =
                                    (android.content.ClipboardManager) getContext()
                                            .getSystemService(Context.CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("path", path));
                            android.widget.Toast.makeText(getContext(), "已复制路径",
                                    android.widget.Toast.LENGTH_SHORT).show();
                        } catch (Throwable ignored) {
                        }
                    } else if ("跳转到所在目录".equals(label)) {
                        if (mListener != null) {
                            mListener.onPick(path);
                        }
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

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** 圆角背景。 */
    private android.graphics.drawable.GradientDrawable round(int color, int radiusDp) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** 圆角胶囊按钮。 */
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

    /** 去掉单引号与换行，防止闭合 find 命令里的引号注入其它命令。 */
    private String sanitizeKeyword(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("'", "")
                .replace("\"", "")
                .replace("\n", " ")
                .replace("\r", " ")
                .trim();
    }

    private void setScope(boolean full) {
        mFullScope = full;
        styleToggle(mScopeInternal, !full);
        styleToggle(mScopeFull, full);
    }

    private void styleToggle(TextView b, boolean selected) {
        if (selected) {
            b.setBackground(round(COLOR_ACCENT, 14));
            b.setTextColor(0xFFFFFFFF);
        } else {
            b.setBackground(round(COLOR_CHIP_OFF, 14));
            b.setTextColor(COLOR_CHIP_OFF_TEXT);
        }
    }

    private void startSearch() {
        final String keyword = sanitizeKeyword(mInput.getText() == null
                ? "" : mInput.getText().toString());
        if (keyword.length() == 0) {
            mStatus.setText("请输入关键字");
            return;
        }

        mSearch.setEnabled(false);
        mSearch.setText("搜索中…");
        mSearch.setBackground(round(0xFFDDE3EA, 14));
        mSearch.setTextColor(COLOR_DIM);
        mScopeInternal.setEnabled(false);
        mScopeFull.setEnabled(false);
        mStatus.setText("正在搜索…");
        try {
            XiaomiIsland.show(getContext(), "search", "全盘搜索中…", keyword);
        } catch (Throwable ignored) {
        }
        mResults.clear();
        mAdapter.notifyDataSetChanged();

        final boolean full = mFullScope;
        final String base = full ? SCOPE_FULL : SCOPE_INTERNAL;
        final String cmd = "find " + base + " -iname '*" + keyword + "*' 2>/dev/null | head -200";
        AppLog.log("SEARCH", "start scope=" + (full ? "full" : "internal")
                + " kw='" + keyword + "'");

        new Thread(new Runnable() {
            @Override
            public void run() {
                String out = "";
                try {
                    out = Shell.execSync(cmd, 60000);
                } catch (Throwable t) {
                    AppLog.log("SEARCH", "exec failed: " + cmd, t);
                }
                final String resultOut = out == null ? "" : out;
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        onSearchDone(resultOut);
                    }
                });
            }
        }, "tf-search").start();
    }

    private void onSearchDone(String out) {
        mResults.clear();
        if (out != null && out.length() > 0) {
            String[] lines = out.split("\n");
            for (String line : lines) {
                String t = line == null ? "" : line.trim();
                if (t.length() > 0) {
                    mResults.add(t);
                }
            }
        }
        mAdapter.notifyDataSetChanged();

        mSearch.setEnabled(true);
        mSearch.setText("搜索");
        mSearch.setBackground(round(COLOR_ACCENT, 14));
        mSearch.setTextColor(0xFFFFFFFF);
        mScopeInternal.setEnabled(true);
        mScopeFull.setEnabled(true);

        if (mResults.isEmpty()) {
            mStatus.setText("无结果");
        } else {
            mStatus.setText("共 " + mResults.size() + " 条");
        }
        try {
            XiaomiIsland.hide(getContext(), "search");
        } catch (Throwable ignored) {
        }
        AppLog.log("SEARCH", "done count=" + mResults.size());
    }

    /** 结果列表适配器：每行一条绝对路径（带浅色分隔线）。 */
    private class ResultAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return mResults.size();
        }

        @Override
        public Object getItem(int position) {
            return mResults.get(position);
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
            if (convertView instanceof LinearLayout) {
                wrap = (LinearLayout) convertView;
                name = (TextView) wrap.getChildAt(0);
                dirView = (TextView) wrap.getChildAt(1);
            } else {
                wrap = new LinearLayout(getContext());
                wrap.setOrientation(VERTICAL);

                name = new TextView(getContext());
                name.setTextSize(14f);
                name.setTextColor(COLOR_TEXT);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                name.setPadding(dp(2), dp(9), dp(2), 0);
                wrap.addView(name, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

                dirView = new TextView(getContext());
                dirView.setTextSize(11f);
                dirView.setTextColor(COLOR_DIM);
                dirView.setSingleLine(true);
                dirView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                dirView.setPadding(dp(2), 0, dp(2), dp(9));
                wrap.addView(dirView, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

                View sep = new View(getContext());
                sep.setBackgroundColor(0x12000000);
                wrap.addView(sep, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
            }
            String p = mResults.get(position);
            int slash = p.lastIndexOf('/');
            name.setText(slash >= 0 ? p.substring(slash + 1) : p);
            dirView.setText(slash > 0 ? p.substring(0, slash) : "");
            return wrap;
        }
    }
}
