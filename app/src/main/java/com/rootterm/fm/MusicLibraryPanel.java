package com.rootterm.fm;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.miuix.ui.MiuixTheme;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * 本地音乐库 + 播放控制面板。
 *
 * <p>扫描下载目录里的音频文件，点击即播；底部是常驻的播放条
 * （上一首 / 播放暂停 / 下一首 / 进度）。播放状态与通知栏共用
 * {@link MusicPlayer}，所以在别的页面也能继续播。</p>
 */
public class MusicLibraryPanel extends FrameLayout implements MusicPlayer.Listener {

    /** 扫描目录（按优先级）。 */
    private static final String[] DIRS = {
            "/sdcard/Download/音乐",
            "/sdcard/Music",
            "/sdcard/Download",
    };
    private static final String[] EXTS = {
            ".mp3", ".flac", ".m4a", ".wav", ".ogg", ".aac", ".ape", ".opus"
    };

    private final List<File> mTracks = new ArrayList<File>();
    private LinearLayout mListBox;
    private ScrollView mScroll;
    private TextView mNowTitle;
    private TextView mNowTime;
    private SeekBar mSeek;
    private TextView mPlayBtn;
    private TextView mEmpty;
    private boolean mUserSeeking;
    private Runnable mOnClose;

    /** 关闭回调（由宿主移除面板）。 */
    public void setOnClose(Runnable r) {
        mOnClose = r;
    }

    public MusicLibraryPanel(Context c) {
        super(c);
        setBackgroundColor(ThemeColors.SURFACE);

        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(buildHeader(c), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 54)));

        mScroll = new ScrollView(c);
        mListBox = new LinearLayout(c);
        mListBox.setOrientation(LinearLayout.VERTICAL);
        mListBox.setPadding(dp(c, 14), dp(c, 6), dp(c, 14), dp(c, 14));
        mScroll.addView(mListBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(mScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        mEmpty = UiConfig.text(c, "还没有本地音乐\n下载的歌会自动出现在这里", 12.5f,
                MiuixTheme.onSurfaceVariant());
        mEmpty.setGravity(Gravity.CENTER);
        mEmpty.setVisibility(View.GONE);
        root.addView(mEmpty, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(buildPlayerBar(c), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 92)));

        MusicPlayer.get().attach(c);
        MusicPlayer.get().setListener(this);
        onStateChanged();
    }

    // ------------------------------------------------------------ 顶栏

    private View buildHeader(Context c) {
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(c, 10), 0, dp(c, 10), 0);
        bar.setBackgroundColor(ThemeColors.SURFACE);

        TextView back = UiConfig.text(c, "‹ 返回", 14f, MiuixTheme.primary());
        back.setPadding(dp(c, 6), dp(c, 10), dp(c, 10), dp(c, 10));
        back.setClickable(true);
        back.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mOnClose != null) {
                    mOnClose.run();
                }
            }
        });
        bar.addView(back);

        TextView title = UiConfig.text(c, "本地音乐", 15f, MiuixTheme.onSurface());
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(c, 4);
        bar.addView(title, tlp);

        TextView refresh = UiConfig.text(c, "刷新", 13f, MiuixTheme.primary());
        refresh.setPadding(dp(c, 10), dp(c, 10), dp(c, 6), dp(c, 10));
        refresh.setClickable(true);
        refresh.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshAsync();
            }
        });
        bar.addView(refresh);
        return bar;
    }

    // ------------------------------------------------------------ 底部播放条

    private View buildPlayerBar(Context c) {
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 10));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFFFFFFF);
        g.setCornerRadius(dp(c, 18));
        g.setStroke(Math.max(1, dp(c, 1)), 0x14000000);
        bar.setBackground(g);

        mNowTitle = UiConfig.text(c, "未在播放", 12.5f, MiuixTheme.onSurface());
        mNowTitle.setSingleLine(true);
        mNowTitle.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        bar.addView(mNowTitle);

        mSeek = new SeekBar(c);
        mSeek.setMax(1000);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 26));
        bar.addView(mSeek, slp);
        mSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser && mNowTime != null) {
                    mNowTime.setText(fmt(p * MusicPlayer.get().duration() / 1000)
                            + " / " + fmt(MusicPlayer.get().duration()));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                mUserSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                mUserSeeking = false;
                MusicPlayer.get().seekTo(sb.getProgress() * MusicPlayer.get().duration() / 1000);
            }
        });

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        mNowTime = UiConfig.text(c, "0:00 / 0:00", 10.5f, MiuixTheme.onSurfaceVariant());
        row.addView(mNowTime, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.addView(ctrl(c, "⏮", new OnClickListener() {
            @Override
            public void onClick(View v) {
                MusicPlayer.get().prev();
            }
        }));
        mPlayBtn = ctrl(c, "▶", new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (MusicPlayer.get().queue().isEmpty()) {
                    if (mTracks.isEmpty()) {
                        return;
                    }
                    MusicPlayer.get().play(mTracks, 0);
                } else {
                    MusicPlayer.get().toggle();
                }
                onStateChanged();
            }
        });
        row.addView(mPlayBtn);
        row.addView(ctrl(c, "⏭", new OnClickListener() {
            @Override
            public void onClick(View v) {
                MusicPlayer.get().next();
            }
        }));

        bar.addView(row);
        return bar;
    }

    private TextView ctrl(Context c, String s, OnClickListener l) {
        TextView t = UiConfig.text(c, s, 19f, MiuixTheme.onSurface());
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        t.setPadding(dp(c, 14), dp(c, 4), dp(c, 14), dp(c, 4));
        t.setOnClickListener(l);
        return t;
    }

    // ------------------------------------------------------------ 列表

    /** 后台扫描目录，回主线程建行（避免打开瞬间掉帧）。 */
    public void refreshAsync() {
        if (mScanning) {
            return;
        }
        mScanning = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<File> found = scanDirs();
                post(new Runnable() {
                    @Override
                    public void run() {
                        mScanning = false;
                        mTracks.clear();
                        mTracks.addAll(found);
                        rebuildList();
                    }
                });
            }
        }, "music-scan").start();
    }

    private boolean mScanning;

    private List<File> scanDirs() {
        List<File> out = new ArrayList<File>();
        for (String dir : DIRS) {
            File d = new File(dir);
            File[] fs = d.listFiles();
            if (fs == null) {
                continue;
            }
            for (File f : fs) {
                if (!f.isFile()) {
                    continue;
                }
                String n = f.getName().toLowerCase();
                for (String e : EXTS) {
                    if (n.endsWith(e)) {
                        if (!out.contains(f)) {
                            out.add(f);
                        }
                        break;
                    }
                }
            }
            if (!out.isEmpty() && !"/sdcard/Download".equals(dir)) {
                break;
            }
        }
        Collections_sort(out);
        return out;
    }

    /** 重新扫描目录。 */
    public void refresh() {
        mTracks.clear();
        for (String dir : DIRS) {
            File d = new File(dir);
            File[] fs = d.listFiles();
            if (fs == null) {
                continue;
            }
            for (File f : fs) {
                if (!f.isFile()) {
                    continue;
                }
                String n = f.getName().toLowerCase();
                for (String e : EXTS) {
                    if (n.endsWith(e)) {
                        if (!mTracks.contains(f)) {
                            mTracks.add(f);
                        }
                        break;
                    }
                }
            }
            if (!mTracks.isEmpty() && !"/sdcard/Download".equals(dir)) {
                break; // 前两个目录有歌就不再扫 Download 根目录
            }
        }
        Collections_sort(mTracks);
        rebuildList();
    }

    private static void Collections_sort(List<File> list) {
        try {
            java.util.Collections.sort(list, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return a.getName().compareToIgnoreCase(b.getName());
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private void rebuildList() {
        Context c = getContext();
        mListBox.removeAllViews();
        if (mTracks.isEmpty()) {
            mScroll.setVisibility(View.GONE);
            mEmpty.setVisibility(View.VISIBLE);
            return;
        }
        mScroll.setVisibility(View.VISIBLE);
        mEmpty.setVisibility(View.GONE);

        for (int i = 0; i < mTracks.size(); i++) {
            final int idx = i;
            final File f = mTracks.get(i);
            String[] sp = MusicPlayer.splitName(f.getName());

            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(c, 14), dp(c, 11), dp(c, 14), dp(c, 11));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFFFFFFFF);
            bg.setCornerRadius(dp(c, 14));
            row.setBackground(bg);

            TextView name = UiConfig.text(c, sp[1].isEmpty() ? f.getName() : sp[1],
                    13.5f, MiuixTheme.onSurface());
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            row.addView(name);

            String sub = (sp[0].isEmpty() ? "" : sp[0] + " · ")
                    + String.format(java.util.Locale.US, "%.1f MB", f.length() / 1048576f);
            row.addView(UiConfig.text(c, sub, 10.5f, MiuixTheme.onSurfaceVariant()));

            row.setClickable(true);
            row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    MusicPlayer.get().play(mTracks, idx);
                    onStateChanged();
                }
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(c, 8);
            mListBox.addView(row, lp);
        }
    }

    // ------------------------------------------------------------ 状态同步

    /** 播放进度定时刷新（仅在可见且播放时，开销极小）。 */
    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            MusicPlayer p = MusicPlayer.get();
            if (getVisibility() == View.VISIBLE && p.isPlaying()) {
                File cur = p.current();
                if (cur != null) {
                    int dur = p.duration();
                    int pos = p.position();
                    if (!mUserSeeking && dur > 0) {
                        mSeek.setProgress(Math.max(0, Math.min(1000, pos * 1000 / dur)));
                    }
                    mNowTime.setText(fmt(pos) + " / " + fmt(dur));
                }
                postDelayed(this, 500);
            }
        }
    };

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(mTick);
        postDelayed(mTick, 500);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(mTick);
        super.onDetachedFromWindow();
    }

    @Override
    public void onStateChanged() {
        post(new Runnable() {
            @Override
            public void run() {
                MusicPlayer p = MusicPlayer.get();
                File cur = p.current();
                if (cur == null) {
                    mNowTitle.setText("未在播放");
                    mNowTime.setText("0:00 / 0:00");
                } else {
                    String[] sp = MusicPlayer.splitName(cur.getName());
                    mNowTitle.setText(sp[0].isEmpty() ? sp[1] : sp[0] + " · " + sp[1]);
                    int dur = p.duration();
                    int pos = p.position();
                    if (!mUserSeeking && dur > 0) {
                        mSeek.setProgress(Math.max(0, Math.min(1000, pos * 1000 / dur)));
                    }
                    mNowTime.setText(fmt(pos) + " / " + fmt(dur));
                }
                mPlayBtn.setText(p.isPlaying() ? "⏸" : "▶");
            }
        });
    }

    private static String fmt(int ms) {
        if (ms <= 0) {
            return "0:00";
        }
        int s = ms / 1000;
        return (s / 60) + ":" + String.format(java.util.Locale.US, "%02d", s % 60);
    }

    private int dp(Context c, float v) {
        return UiConfig.dp(c, v);
    }
}
