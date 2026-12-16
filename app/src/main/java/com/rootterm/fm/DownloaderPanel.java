package com.rootterm.fm;

import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 多线程下载器面板：粘贴直链 → 选线程数 → HTTP Range 分片并发下载到 /sdcard/Download。
 *
 * <p>内核用 {@link MultiDownloader#downloadAny}（探测 Accept-Ranges，不支持就回退单线程）。</p>
 */
public class DownloaderPanel extends LinearLayout {

    /** 下载结束回调（成功/失败都会调，成功时 path 非空）。 */
    public interface Listener {
        void onFinished(String path, boolean ok);
    }

    private static final int COLOR_TEXT = 0xFF16181C;
    private static final int COLOR_DIM = 0xFF8A9099;
    private static final int COLOR_ACCENT = 0xFF3482FF;
    private static final int COLOR_CHIP_OFF = 0xFFF1F3F5;
    private static final int COLOR_CHIP_OFF_TEXT = 0xFF42474E;

    private static final String DIR = "/sdcard/Download";

    private final Listener mListener;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private final EditText mUrl;
    private final TextView mPath;
    private final TextView mStatus;
    private final ProgressBar mBar;
    private final TextView mStart;
    private final TextView mCancel;
    private final TextView mPause;
    private final TextView mQueueText;
    private final EditText mLimit;
    private final List<String> mQueue = new ArrayList<String>();
    private volatile boolean mPaused;
    private volatile boolean mCancelCurrent;
    private final TextView[] mChips = new TextView[4];
    private final int[] mChipN = {1, 4, 8, 16};

    private int mThreads = 8;
    private boolean mRunning;
    private long mLastBytes;
    private long mLastTime;
    private long mStartTime;

    public DownloaderPanel(Context ctx, Listener listener) {
        super(ctx);
        mListener = listener;

        setOrientation(VERTICAL);
        setBackgroundColor(0xFFFFFFFF);
        setPadding(dp(14), dp(10), dp(14), dp(10));

        // ---------- 链接输入 ----------
        TextView lab1 = new TextView(ctx);
        lab1.setText("下载链接（http / https 直链）");
        lab1.setTextSize(12f);
        lab1.setTextColor(COLOR_DIM);
        lab1.setPadding(dp(2), 0, dp(2), dp(6));
        addView(lab1);

        mUrl = new EditText(ctx);
        mUrl.setHint("粘贴文件直链，例如 https://…/file.zip");
        mUrl.setTextSize(14f);
        mUrl.setTextColor(COLOR_TEXT);
        mUrl.setHintTextColor(0xFFB0B6BE);
        mUrl.setSingleLine(true);
        mUrl.setBackground(round(0xFFF2F4F6, 12));
        mUrl.setPadding(dp(12), dp(10), dp(12), dp(10));
        addView(mUrl, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // ---------- 粘贴 / 清空 ----------
        LinearLayout pasteRow = new LinearLayout(ctx);
        pasteRow.setOrientation(HORIZONTAL);
        pasteRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView paste = makePill("从剪贴板粘贴", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        pasteRow.addView(paste);
        TextView clear = makePill("清空", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(6);
        pasteRow.addView(clear, clp);
        LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        prlp.topMargin = dp(8);
        addView(pasteRow, prlp);

        paste.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    ClipboardManager cm = (ClipboardManager) getContext()
                            .getSystemService(Context.CLIPBOARD_SERVICE);
                    CharSequence cs = cm == null ? null : cm.getText();
                    if (cs != null && cs.length() > 0) {
                        mUrl.setText(cs.toString().trim());
                        mUrl.setSelection(mUrl.getText().length());
                        setStatus("已从剪贴板填入链接");
                    } else {
                        setStatus("剪贴板是空的");
                    }
                } catch (Throwable t) {
                    setStatus("读剪贴板失败：" + t.getMessage());
                }
            }
        });
        clear.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                mUrl.setText("");
                setStatus("");
            }
        });

        // ---------- 线程数 ----------
        LinearLayout tabs = new LinearLayout(ctx);
        tabs.setOrientation(HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        TextView lab2 = new TextView(ctx);
        lab2.setText("线程数");
        lab2.setTextSize(12f);
        lab2.setTextColor(COLOR_DIM);
        tabs.addView(lab2);
        for (int i = 0; i < mChipN.length; i++) {
            final int n = mChipN[i];
            TextView chip = makePill(String.valueOf(n), COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(6);
            tabs.addView(chip, lp);
            mChips[i] = chip;
            chip.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!mRunning) {
                        mThreads = n;
                        styleChips();
                    }
                }
            });
        }
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(10);
        addView(tabs, tlp);
        styleChips();

        // ---------- 开始 / 取消 ----------
        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        mStart = makePill("开始下载", COLOR_ACCENT, 0xFFFFFFFF);
        btnRow.addView(mStart);
        mCancel = makePill("取消", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        mCancel.setVisibility(GONE);
        LinearLayout.LayoutParams cnlp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        cnlp.leftMargin = dp(8);
        btnRow.addView(mCancel, cnlp);
        mPause = makePill("暂停", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        mPause.setVisibility(GONE);
        LinearLayout.LayoutParams pnlp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        pnlp.leftMargin = dp(8);
        btnRow.addView(mPause, pnlp);
        TextView enqueue = makePill("+ 队列", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        elp.leftMargin = dp(8);
        btnRow.addView(enqueue, elp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(10);
        addView(btnRow, blp);

        // 限速输入 + 队列显示
        LinearLayout optRow = new LinearLayout(ctx);
        optRow.setOrientation(HORIZONTAL);
        optRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView limLab = new TextView(ctx);
        limLab.setText("限速 KB/s（0=不限）");
        limLab.setTextSize(12f);
        limLab.setTextColor(COLOR_DIM);
        optRow.addView(limLab);
        mLimit = new EditText(ctx);
        mLimit.setHint("0");
        mLimit.setSingleLine(true);
        mLimit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        mLimit.setTextSize(13f);
        mLimit.setBackgroundColor(0xFFF2F4F6);
        mLimit.setPadding(dp(8), dp(4), dp(8), dp(4));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(90), LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = dp(8);
        optRow.addView(mLimit, mlp);
        LinearLayout.LayoutParams orlp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        orlp.topMargin = dp(8);
        addView(optRow, orlp);

        mQueueText = new TextView(ctx);
        mQueueText.setTextSize(11.5f);
        mQueueText.setTextColor(COLOR_DIM);
        mQueueText.setPadding(dp(2), dp(6), dp(2), dp(2));
        addView(mQueueText, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mStart.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                startDownload();
            }
        });
        mCancel.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mRunning) {
                    mCancelCurrent = true;
                    MultiDownloader.cancel();
                    setStatus("正在取消…");
                }
            }
        });
        mPause.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                mPaused = !mPaused;
                mPause.setText(mPaused ? "继续" : "暂停");
                setStatus(mPaused ? "已暂停（当前任务仍在收尾，下一任务暂停）" : "已继续");
            }
        });
        enqueue.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                String u = mUrl.getText().toString().trim();
                if (!u.toLowerCase(Locale.US).startsWith("http")) {
                    setStatus("先粘贴一条 http 直链");
                    return;
                }
                mQueue.add(u);
                renderQueue();
                setStatus("已加入队列（" + mQueue.size() + " 个）" + (mRunning ? "" : " · 点开始下载或等当前完成"));
                if (!mRunning) {
                    runNext();
                }
            }
        });

        // ---------- 进度 ----------
        mBar = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        mBar.setMax(1000);
        mBar.setProgress(0);
        try {
            mBar.setProgressTintList(android.content.res.ColorStateList.valueOf(COLOR_ACCENT));
        } catch (Throwable ignored) {
        }
        LinearLayout.LayoutParams barlp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(8));
        barlp.topMargin = dp(14);
        addView(mBar, barlp);

        mStatus = new TextView(ctx);
        mStatus.setTextSize(13f);
        mStatus.setTextColor(COLOR_TEXT);
        mStatus.setPadding(dp(2), dp(10), dp(2), dp(2));
        addView(mStatus, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mPath = new TextView(ctx);
        mPath.setTextSize(11.5f);
        mPath.setTextColor(COLOR_DIM);
        mPath.setText("保存到 " + DIR + " · 支持断点续传的服务器会分片并发");
        mPath.setPadding(dp(2), dp(4), dp(2), dp(2));
        addView(mPath, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        setStatus("粘贴一条直链，选好线程数，点「开始下载」");
    }

    // ------------------------------------------------------------ 下载

    private void applySpeedLimit() {
        try {
            String t = mLimit.getText().toString().trim();
            long kb = t.length() == 0 ? 0 : Long.parseLong(t);
            MultiDownloader.setSpeedLimit(kb > 0 ? kb * 1024L : 0);
        } catch (Throwable ignored) {
            MultiDownloader.setSpeedLimit(0);
        }
    }

    private void renderQueue() {
        if (mQueueText == null) {
            return;
        }
        if (mQueue.isEmpty()) {
            mQueueText.setText("队列：空");
        } else {
            StringBuilder sb = new StringBuilder("队列 " + mQueue.size() + " 个：");
            for (int i = 0; i < mQueue.size() && i < 6; i++) {
                sb.append("\n").append(i + 1).append(". ").append(nameOf(mQueue.get(i)));
            }
            if (mQueue.size() > 6) {
                sb.append("\n… 还有 ").append(mQueue.size() - 6).append(" 个");
            }
            mQueueText.setText(sb.toString());
        }
    }

    private static String nameOf(String url) {
        try {
            String path = android.net.Uri.parse(url).getPath();
            if (path != null) {
                int i = path.lastIndexOf('/');
                if (i >= 0 && i + 1 < path.length()) {
                    return android.net.Uri.decode(path.substring(i + 1));
                }
            }
        } catch (Throwable ignored) {
        }
        return url;
    }

    /** 从队列取下一个开始（串行）。 */
    private void runNext() {
        if (mRunning || mPaused || mQueue.isEmpty()) {
            return;
        }
        String next = mQueue.remove(0);
        mUrl.setText(next);
        renderQueue();
        startDownload();
    }

    private void startDownload() {
        if (mRunning) {
            return;
        }
        applySpeedLimit();
        mCancelCurrent = false;
        final String url = mUrl.getText().toString().trim();
        if (url.length() == 0) {
            setStatus("先粘贴下载链接");
            return;
        }
        if (!url.toLowerCase(Locale.US).startsWith("http")) {
            setStatus("链接要是 http:// 或 https:// 开头");
            return;
        }
        final File out = pickTarget(url);
        if (out == null) {
            setStatus("建不出目标文件");
            return;
        }
        mRunning = true;
        mStart.setAlpha(0.4f);
        mCancel.setVisibility(VISIBLE);
        mPause.setVisibility(VISIBLE);
        mPause.setText("暂停");
        mBar.setProgress(0);
        mLastBytes = 0;
        mLastTime = System.currentTimeMillis();
        mStartTime = mLastTime;
        // 关键：实际下载写到 app 私有目录（无 FUSE），下完再 cp 到 /sdcard/Download。
        // /sdcard 上 root 删过的同名文件会变「幽灵条目」，app 侧 RandomAccessFile 打开就 EEXIST，
        // 且 .tfdl 记录 app 也读不到 → 续传永远失败。私有目录彻底避开这两个问题。
        final File dir = new File(getContext().getCacheDir(), "dl");
        try {
            dir.mkdirs();
        } catch (Throwable ignored) {
        }
        final File work = new File(dir, out.getName());
        final String outPath = work.getAbsolutePath();
        final boolean resuming = new File(outPath + ".tfdl").exists();
        if (!resuming) {
            try {
                work.delete();
                new File(outPath + ".tfdl").delete();
            } catch (Throwable ignored) {
            }
        }
        setStatus(resuming ? "接着上次没下完的部分继续…" : ("连接中…  " + mThreads + " 线程"));
        mPath.setText("保存到 " + out.getAbsolutePath());

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    boolean ok;
                    try {
                        ok = MultiDownloader.downloadAny(url, work, mThreads,
                                new MultiDownloader.Progress() {
                                    @Override
                                    public void onProgress(long done, long total) {
                                        final long d = done;
                                        final long t = total;
                                        mHandler.post(new Runnable() {
                                            @Override
                                            public void run() {
                                                showProgress(d, t);
                                            }
                                        });
                                    }
                                });
                    } catch (Throwable e1) {
                        String m1 = String.valueOf(e1.getMessage());
                        if (m1.contains("EEXIST")) {
                            // 私有目录里一般不会有幽灵条目，真遇到就删了重来
                            try {
                                work.delete();
                                new File(outPath + ".tfdl").delete();
                            } catch (Throwable ignored) {
                            }
                            ok = MultiDownloader.downloadAny(url, work, mThreads,
                                    new MultiDownloader.Progress() {
                                        @Override
                                        public void onProgress(long done, long total) {
                                            final long d = done;
                                            final long t = total;
                                            mHandler.post(new Runnable() {
                                                @Override
                                                public void run() {
                                                    showProgress(d, t);
                                                }
                                            });
                                        }
                                    });
                        } else {
                            throw e1;
                        }
                    }
                    final long len = work.length();
                    final long cost = Math.max(1, System.currentTimeMillis() - mStartTime);
                    if (ok) {
                        // 复制到 /sdcard/Download（用 shell，普通 Java copy 在 FUSE 上不稳）
                        Shell.execSync("cp -f " + Shell.quote(work.getAbsolutePath())
                                + " " + Shell.quote(out.getAbsolutePath())
                                + " && chmod 644 " + Shell.quote(out.getAbsolutePath()), 60000);
                        final String finalPath = out.getAbsolutePath();
                        mHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                setStatus("完成 · " + fmtSize(len) + " · 用时 "
                                        + String.format(Locale.US, "%.1f", cost / 1000.0)
                                        + " 秒（" + fmtSize(len * 1000L / cost) + "/s）");
                                mBar.setProgress(1000);
                                finish(true, finalPath);
                            }
                        });
                    } else {
                        mHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                setStatus("下载失败");
                                finish(false, null);
                            }
                        });
                    }
                } catch (Throwable e) {
                    final String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                    mHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            setStatus("已取消" .equals(msg) || msg.contains("已取消")
                                    ? "已取消" : ("失败：" + msg));
                            finish(false, null);
                        }
                    });
                }
            }
        }, "tf-downloader").start();
    }

    private void finish(boolean ok, String path) {
        mRunning = false;
        mStart.setAlpha(1f);
        mCancel.setVisibility(GONE);
        mPause.setVisibility(GONE);
        if (mListener != null) {
            mListener.onFinished(path, ok);
        }
        // 队列串行：取消不接着跑，失败/成功后都跑下一个
        if (!mCancelCurrent && !mQueue.isEmpty()) {
            mHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    runNext();
                }
            }, 400);
        }
    }

    private void showProgress(long done, long total) {
        if (!mRunning) {
            return;
        }
        if (total > 0) {
            mBar.setProgress((int) Math.min(1000, done * 1000 / total));
        }
        long now = System.currentTimeMillis();
        long dt = now - mLastTime;
        String speed = "";
        if (dt >= 200) {
            long db = done - mLastBytes;
            mLastBytes = done;
            mLastTime = now;
            speed = " · " + fmtSize(db * 1000L / dt) + "/s";
        }
        String pct = total > 0
                ? String.format(Locale.US, "%.1f%%", done * 100.0 / total)
                : "";
        setStatus(fmtSize(done) + (total > 0 ? " / " + fmtSize(total) : "")
                + "  " + pct + speed);
    }

    /** 从 URL 末段取文件名，重名自动加 -1 / -2 后缀。 */
    private File pickTarget(String url) {
        String name = null;
        try {
            String path = android.net.Uri.parse(url).getPath();
            if (path != null) {
                int i = path.lastIndexOf('/');
                if (i >= 0 && i + 1 < path.length()) {
                    name = android.net.Uri.decode(path.substring(i + 1));
                }
            }
        } catch (Throwable ignored) {
        }
        if (name == null || name.trim().length() == 0) {
            name = "download-" + System.currentTimeMillis();
        }
        name = name.replace('/', '_').replace('\\', '_')
                .replace(':', '_').replace('*', '_').replace('?', '_')
                .replace('"', '_').replace('<', '_').replace('>', '_')
                .replace('|', '_');
        if (name.length() > 80) {
            name = name.substring(name.length() - 80);
        }
        try {
            File dir = new File(DIR);
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File f = new File(dir, name);
            if (!f.exists()) {
                return f;
            }
            // 上次没下完（有 .tfdl 进度记录）→ 就用这个文件接着下
            if (new File(f.getAbsolutePath() + ".tfdl").exists()) {
                return f;
            }
            String base = name;
            String ext = "";
            int dot = name.lastIndexOf('.');
            if (dot > 0) {
                base = name.substring(0, dot);
                ext = name.substring(dot);
            }
            for (int k = 1; k < 1000; k++) {
                File t = new File(dir, base + "-" + k + ext);
                // 空位直接用；没下完的（有 .tfdl 记录）也拿回来接着下
                if (!t.exists()
                        || new File(t.getAbsolutePath() + ".tfdl").exists()) {
                    return t;
                }
            }
            return new File(dir, base + "-" + System.currentTimeMillis() + ext);
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------ 小工具

    private void setStatus(String s) {
        mStatus.setText(s == null ? "" : s);
    }

    private void styleChips() {
        for (int i = 0; i < mChips.length; i++) {
            if (mChips[i] == null) {
                continue;
            }
            boolean on = mChipN[i] == mThreads;
            mChips[i].setBackground(round(on ? COLOR_ACCENT : COLOR_CHIP_OFF, 14));
            mChips[i].setTextColor(on ? 0xFFFFFFFF : COLOR_CHIP_OFF_TEXT);
        }
    }

    private static String fmtSize(long b) {
        if (b < 1024) {
            return b + " B";
        }
        double k = b / 1024.0;
        if (k < 1024) {
            return String.format(Locale.US, "%.1f KB", k);
        }
        double m = k / 1024.0;
        if (m < 1024) {
            return String.format(Locale.US, "%.1f MB", m);
        }
        return String.format(Locale.US, "%.2f GB", m / 1024.0);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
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
}
