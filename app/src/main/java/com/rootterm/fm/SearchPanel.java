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
import android.widget.Button;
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

    private static final int COLOR_TEXT = 0xFFE6EDF3;
    private static final int COLOR_DIM = 0xFF8B949E;
    private static final int COLOR_ACCENT = 0xFF3FB950;
    private static final int COLOR_BUTTON_OFF = 0xFF30363D;
    private static final int COLOR_BUTTON_DISABLED = 0xFF21262D;

    private static final String SCOPE_INTERNAL = "/storage/emulated/0";
    private static final String SCOPE_FULL = "/";

    private final Listener mListener;
    private final EditText mInput;
    private final Button mSearch;
    private final Button mScopeInternal;
    private final Button mScopeFull;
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
        setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setBackgroundColor(0xFF0D1117);

        int pad = dp(12);

        // ---------- 第一行：输入框 + 搜索按钮 ----------
        LinearLayout inputRow = new LinearLayout(ctx);
        inputRow.setOrientation(HORIZONTAL);
        LinearLayout.LayoutParams inputRowLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        inputRowLp.setMargins(pad, pad, pad, 0);
        inputRow.setLayoutParams(inputRowLp);

        mInput = new EditText(ctx);
        mInput.setSingleLine(true);
        mInput.setHint("搜索文件名…");
        mInput.setTextColor(COLOR_TEXT);
        mInput.setHintTextColor(COLOR_DIM);
        mInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        mInput.setLayoutParams(new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        inputRow.addView(mInput);

        mSearch = new Button(ctx);
        mSearch.setText("搜索");
        mSearch.setAllCaps(false);
        mSearch.setTextColor(0xFF0D1117);
        mSearch.setBackgroundColor(COLOR_ACCENT);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        searchLp.setMargins(dp(8), 0, 0, 0);
        searchLp.gravity = Gravity.CENTER_VERTICAL;
        inputRow.addView(mSearch, searchLp);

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

        // ---------- 第二行：范围切换（二选一） ----------
        LinearLayout scopeRow = new LinearLayout(ctx);
        scopeRow.setOrientation(HORIZONTAL);
        LinearLayout.LayoutParams scopeRowLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        scopeRowLp.setMargins(pad, dp(8), pad, 0);
        scopeRow.setLayoutParams(scopeRowLp);

        mScopeInternal = new Button(ctx);
        mScopeInternal.setText("内部存储");
        mScopeInternal.setAllCaps(false);
        mScopeInternal.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                setScope(false);
            }
        });
        LinearLayout.LayoutParams internalLp = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        scopeRow.addView(mScopeInternal, internalLp);

        mScopeFull = new Button(ctx);
        mScopeFull.setText("全盘");
        mScopeFull.setAllCaps(false);
        mScopeFull.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                setScope(true);
            }
        });
        LinearLayout.LayoutParams fullLp = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        fullLp.setMargins(dp(8), 0, 0, 0);
        scopeRow.addView(mScopeFull, fullLp);

        setScope(false);
        addView(scopeRow);

        // ---------- 状态行 ----------
        mStatus = new TextView(ctx);
        mStatus.setText("输入关键字后点搜索");
        mStatus.setTextSize(12.5f);
        mStatus.setTextColor(COLOR_DIM);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        statusLp.setMargins(pad, dp(8), pad, 0);
        mStatus.setLayoutParams(statusLp);
        addView(mStatus);

        // ---------- 结果列表 ----------
        mList = new ListView(ctx);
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
        addView(mList, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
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

    private void styleToggle(Button b, boolean selected) {
        if (selected) {
            b.setBackgroundColor(COLOR_ACCENT);
            b.setTextColor(0xFF0D1117);
        } else {
            b.setBackgroundColor(COLOR_BUTTON_OFF);
            b.setTextColor(COLOR_TEXT);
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
        mSearch.setBackgroundColor(COLOR_BUTTON_DISABLED);
        mSearch.setTextColor(COLOR_DIM);
        mScopeInternal.setEnabled(false);
        mScopeFull.setEnabled(false);
        mStatus.setText("正在搜索…");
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
        mSearch.setBackgroundColor(COLOR_ACCENT);
        mSearch.setTextColor(0xFF0D1117);
        mScopeInternal.setEnabled(true);
        mScopeFull.setEnabled(true);

        if (mResults.isEmpty()) {
            mStatus.setText("无结果");
        } else {
            mStatus.setText("共 " + mResults.size() + " 条");
        }
        AppLog.log("SEARCH", "done count=" + mResults.size());
    }

    /** 结果列表适配器：每行一条绝对路径。 */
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
            TextView tv;
            if (convertView instanceof TextView) {
                tv = (TextView) convertView;
            } else {
                tv = new TextView(getContext());
                tv.setTextSize(13.5f);
                tv.setTextColor(COLOR_TEXT);
                tv.setTypeface(Typeface.MONOSPACE);
                tv.setPadding(dp(14), dp(12), dp(14), dp(12));
                tv.setSingleLine(true);
                tv.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            }
            tv.setText(mResults.get(position));
            return tv;
        }
    }
}
