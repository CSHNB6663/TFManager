package com.rootterm.fm;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 应用内音乐播放器（单例）。
 *
 * <p>直接持有 {@link MediaPlayer}，播放本地文件；同时更新一条可操作的通知
 * （上一首 / 暂停 / 下一首）。不做前台服务，App 被系统回收时播放随之停止。</p>
 */
public final class MusicPlayer {

    public static final String ACTION_TOGGLE = "com.rootterm.fm.PLAY_TOGGLE";
    public static final String ACTION_NEXT = "com.rootterm.fm.PLAY_NEXT";
    public static final String ACTION_PREV = "com.rootterm.fm.PLAY_PREV";
    public static final String ACTION_STOP = "com.rootterm.fm.PLAY_STOP";

    private static final String CHANNEL_ID = "playback";
    private static final int NOTIF_ID = 0x7F01;

    /** 播放状态回调。 */
    public interface Listener {
        void onStateChanged();
    }

    private static MusicPlayer sInstance;
    /** MediaSession：让系统媒体控制 / 澎湃OS 超级岛能接管播放状态。 */
    private android.media.session.MediaSession mSession;
    /** 当前曲目的专辑封面（内嵌图或同目录 cover.jpg）。 */
    private android.graphics.Bitmap mCover;
    private String mCoverFor;

    private final List<File> mQueue = new ArrayList<File>();
    private int mIndex = -1;
    private MediaPlayer mPlayer;
    private boolean mPreparing;
    /**
     * 播放器准备线程。
     *
     * <p>{@code setDataSource} + {@code prepareAsync} 都会做磁盘 IO 和探测，
     * 之前在 UI 线程调用，日志里切歌瞬间出现过 max=442ms 的掉帧。放到专用
     * 线程后主线程不再被阻塞。</p>
     */
    private android.os.HandlerThread mIoThread;
    private android.os.Handler mIo;
    private Listener mListener;

    private MusicPlayer() {
    }

    public static synchronized MusicPlayer get() {
        if (sInstance == null) {
            sInstance = new MusicPlayer();
        }
        return sInstance;
    }

    public void setListener(Listener l) {
        mListener = l;
    }

    public boolean isPlaying() {
        try {
            return mPlayer != null && mPlayer.isPlaying();
        } catch (Throwable t) {
            return false;
        }
    }

    public File current() {
        if (mIndex < 0 || mIndex >= mQueue.size()) {
            return null;
        }
        return mQueue.get(mIndex);
    }

    public int index() {
        return mIndex;
    }

    public List<File> queue() {
        return mQueue;
    }

    public int position() {
        try {
            return mPlayer == null ? 0 : mPlayer.getCurrentPosition();
        } catch (Throwable t) {
            return 0;
        }
    }

    public int duration() {
        try {
            return mPlayer == null ? 0 : mPlayer.getDuration();
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 播放队列中的第 index 首。 */
    public void play(List<File> list, int index) {
        if (list == null || list.isEmpty()) {
            return;
        }
        mQueue.clear();
        mQueue.addAll(list);
        mIndex = Math.max(0, Math.min(index, mQueue.size() - 1));
        open();
    }

    /** 暂停 / 继续。 */
    public void toggle() {
        try {
            if (mPlayer == null) {
                if (!mQueue.isEmpty()) {
                    open();
                }
                return;
            }
            if (mPlayer.isPlaying()) {
                mPlayer.pause();
            } else {
                mPlayer.start();
            }
            notifyState();
        } catch (Throwable t) {
            AppLog.log("PLAY", "toggle 失败", t);
        }
    }

    public void next() {
        if (mQueue.isEmpty()) {
            return;
        }
        mIndex = (mIndex + 1) % mQueue.size();
        open();
    }

    public void prev() {
        if (mQueue.isEmpty()) {
            return;
        }
        mIndex = (mIndex - 1 + mQueue.size()) % mQueue.size();
        open();
    }

    public void seekTo(int ms) {
        try {
            if (mPlayer != null) {
                mPlayer.seekTo(Math.max(0, ms));
                notifyState();
            }
        } catch (Throwable ignored) {
        }
    }

    public void stop() {
        try {
            if (mPlayer != null) {
                mPlayer.stop();
                mPlayer.release();
            }
        } catch (Throwable ignored) {
        }
        mPlayer = null;
        notifyState();
        try {
            NotificationManager nm = (NotificationManager) appCtx
                    .getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(NOTIF_ID);
            }
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ 内部

    private Context appCtx;

    /** 由 MainActivity 初始化，供通知使用。 */
    public void attach(Context c) {
        if (c != null) {
            appCtx = c.getApplicationContext();
        }
    }

    private void open() {
        final File f = current();
        if (f == null || !f.isFile()) {
            return;
        }
        mPreparing = true;
        final Context ctx = appCtx;
        if (ctx == null) {
            return;
        }
        // 先释放旧实例（这一步很快，留在当前线程即可）
        try {
            if (mPlayer != null) {
                mPlayer.release();
                mPlayer = null;
            }
        } catch (Throwable ignored) {
        }
        ensureIo();
        final int token = ++mOpenToken;
        mIo.post(new Runnable() {
            @Override
            public void run() {
                openOnIo(ctx, f, token);
            }
        });
        notifyState();
    }

    private int mOpenToken;

    private void ensureIo() {
        if (mIo != null) {
            return;
        }
        try {
            mIoThread = new android.os.HandlerThread("music-player");
            mIoThread.start();
            mIo = new android.os.Handler(mIoThread.getLooper());
        } catch (Throwable t) {
            AppLog.log("PLAY", "IO 线程创建失败", t);
        }
    }

    private void openOnIo(Context ctx, final File f, final int token) {
        if (token != mOpenToken) {
            return;   // 已被更新的请求取代
        }
        try {
            // 先读专辑封面（IO 线程，不卡主线程）
            try {
                mCover = loadCover(ctx, f);
                mCoverFor = f.getAbsolutePath();
                if (mCover == null) {
                    startCoverFetch(ctx, f, token);
                }
            } catch (Throwable ignored) {
            }
            final MediaPlayer mp = new MediaPlayer();
            mp.setDataSource(ctx, Uri.fromFile(f));
            if (token != mOpenToken) {
                mp.release();
                return;
            }
            mPlayer = mp;
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    mPreparing = false;
                    try {
                        mp.start();
                    } catch (Throwable ignored) {
                    }
                    postState();
                }
            });
            mPlayer.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    next();
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp2, int what, int extra) {
                    AppLog.log("PLAY", "播放失败 what=" + what + " extra=" + extra);
                    mPreparing = false;
                    postState();
                    return true;
                }
            });
            mp.prepareAsync();
            AppLog.log("PLAY", "打开 " + f.getName());
        } catch (Throwable t) {
            mPreparing = false;
            AppLog.log("PLAY", "打开失败 " + f.getName(), t);
        }
    }

    /** 从任意线程回到主线程刷新 UI。 */
    private void postState() {
        if (appCtx == null) {
            notifyState();
            return;
        }
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                notifyState();
            }
        });
    }

    private void notifyState() {
        if (mListener != null) {
            try {
                mListener.onStateChanged();
            } catch (Throwable ignored) {
            }
        }
        postNotification();
    }

    /** 懒创建 MediaSession（系统媒体控制、超级岛都靠它识别播放状态）。 */
    private void ensureSession() {
        if (mSession != null || appCtx == null) {
            return;
        }
        try {
            mSession = new android.media.session.MediaSession(appCtx, "TFMusicPlayer");
            try {
                Intent open = new Intent(appCtx, MainActivity.class);
                open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent pi = PendingIntent.getActivity(appCtx, 0, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                mSession.setSessionActivity(pi);
            } catch (Throwable ignored) {
            }
            mSession.setCallback(new android.media.session.MediaSession.Callback() {
                @Override
                public void onPlay() {
                    AppLog.log("PLAY", "MediaSession onPlay");
                    if (!isPlaying()) {
                        toggle();
                    }
                }

                @Override
                public void onPause() {
                    AppLog.log("PLAY", "MediaSession onPause");
                    if (isPlaying()) {
                        toggle();
                    }
                }

                @Override
                public void onSkipToNext() {
                    AppLog.log("PLAY", "MediaSession onSkipToNext");
                    next();
                }

                @Override
                public void onSkipToPrevious() {
                    AppLog.log("PLAY", "MediaSession onSkipToPrevious");
                    prev();
                }

                @Override
                public void onSeekTo(long pos) {
                    seekTo((int) pos);
                }

                @Override
                public void onStop() {
                    stop();
                }
            });
        } catch (Throwable t) {
            AppLog.log("PLAY", "MediaSession 创建失败", t);
            mSession = null;
        }
    }

    /** 同步播放状态 / 元数据到 MediaSession。 */
    private void syncMediaSession(File cur) {
        ensureSession();
        if (mSession == null || cur == null) {
            return;
        }
        try {
            android.media.session.PlaybackState.Builder sb =
                    new android.media.session.PlaybackState.Builder();
            sb.setState(isPlaying()
                            ? android.media.session.PlaybackState.STATE_PLAYING
                            : android.media.session.PlaybackState.STATE_PAUSED,
                    position(), isPlaying() ? 1f : 0f);
            sb.setActions(android.media.session.PlaybackState.ACTION_PLAY
                    | android.media.session.PlaybackState.ACTION_PAUSE
                    | android.media.session.PlaybackState.ACTION_PLAY_PAUSE
                    | android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT
                    | android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    | android.media.session.PlaybackState.ACTION_SEEK_TO
                    | android.media.session.PlaybackState.ACTION_STOP);
            mSession.setPlaybackState(sb.build());

            android.media.MediaMetadata.Builder mb = new android.media.MediaMetadata.Builder();
            String[] parts = splitName(cur.getName());
            mb.putString(android.media.MediaMetadata.METADATA_KEY_TITLE, cleanName(cur.getName()));
            if (parts[0] != null && parts[0].length() > 0) {
                mb.putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, parts[0]);
            }
            mb.putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, duration());
            if (mCover != null) {
                try {
                    mb.putBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART, mCover);
                } catch (Throwable ignored) {
                }
            }
            mSession.setMetadata(mb.build());
            mSession.setActive(true);
        } catch (Throwable t) {
            AppLog.log("PLAY", "MediaSession 更新失败", t);
        }
    }

    /** 取当前曲目的封面（要求已为该文件加载过）。 */
    private android.graphics.Bitmap coverFor(File cur) {
        if (cur == null) {
            return null;
        }
        if (mCoverFor != null && mCoverFor.equals(cur.getAbsolutePath())) {
            return mCover;
        }
        return null;
    }

    /** 读内嵌封面（MediaMetadataRetriever），失败再找同目录 cover.jpg 等。 */
    private static android.graphics.Bitmap loadCover(Context ctx, File f) {
        android.media.MediaMetadataRetriever r = null;
        try {
            r = new android.media.MediaMetadataRetriever();
            r.setDataSource(f.getAbsolutePath());
            byte[] art = r.getEmbeddedPicture();
            if (art != null && art.length > 0) {
                android.graphics.Bitmap bm = android.graphics.BitmapFactory
                        .decodeByteArray(art, 0, art.length);
                if (bm != null) {
                    return scaleCover(bm);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (r != null) {
                try {
                    r.release();
                } catch (Throwable ignored) {
                }
            }
        }
        File dir = f.getParentFile();
        if (dir != null) {
            String[] names = {"cover.jpg", "cover.jpeg", "cover.png", "folder.jpg", "album.jpg"};
            for (int i = 0; i < names.length; i++) {
                File c = new File(dir, names[i]);
                if (c.isFile()) {
                    android.graphics.Bitmap bm = android.graphics.BitmapFactory
                            .decodeFile(c.getAbsolutePath());
                    if (bm != null) {
                        return scaleCover(bm);
                    }
                }
            }
        }
        // 3) 之前联网识别过的封面（缓存）
        try {
            android.graphics.Bitmap c = CoverFetcher.cached(ctx, coverKeyword(f));
            if (c != null) {
                return scaleCover(c);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 供在线搜封面用的关键词：「歌名 歌手」。 */
    private static String coverKeyword(File f) {
        if (f == null) {
            return "";
        }
        String[] sp = splitName(f.getName());
        if (sp[0] != null && sp[0].length() > 0) {
            return sp[1] + " " + sp[0];
        }
        return sp[1];
    }

    /** 后台联网识别歌曲并下载封面（不卡播放）。 */
    private void startCoverFetch(final Context ctx, final File f, final int token) {
        final String kw = coverKeyword(f);
        if (kw.length() == 0) {
            return;
        }
        AppLog.log("COVER", "开始联网识别: " + kw);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    android.graphics.Bitmap bm = CoverFetcher.fetch(ctx, kw);
                    if (bm != null && token == mOpenToken) {
                        mCover = scaleCover(bm);
                        mCoverFor = f.getAbsolutePath();
                        postState();
                    }
                } catch (Throwable ignored) {
                }
            }
        }, "cover-fetch").start();
    }

    private static android.graphics.Bitmap scaleCover(android.graphics.Bitmap bm) {
        try {
            int w = bm.getWidth();
            int h = bm.getHeight();
            int max = 512;
            if (w > max || h > max) {
                float s = Math.min(max / (float) w, max / (float) h);
                return android.graphics.Bitmap.createScaledBitmap(bm,
                        Math.max(1, (int) (w * s)), Math.max(1, (int) (h * s)), true);
            }
        } catch (Throwable ignored) {
        }
        return bm;
    }

    private void postNotification() {
        if (appCtx == null) {
            return;
        }
        File cur = current();
        if (cur == null) {
            return;
        }
        try {
            NotificationManager nm = (NotificationManager)
                    appCtx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "音乐播放",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new android.app.Notification.Builder(appCtx, CHANNEL_ID)
                    : new android.app.Notification.Builder(appCtx);
            b.setContentTitle(cleanName(cur.getName()))
                    .setContentText(isPlaying() ? "正在播放" : "已暂停")
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setOngoing(isPlaying())
                    .setOnlyAlertOnce(true);

            b.addAction(new android.app.Notification.Action.Builder(
                    android.R.drawable.ic_media_previous, "上一首",
                    actionIntent(ACTION_PREV)).build());
            b.addAction(new android.app.Notification.Action.Builder(
                    isPlaying() ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                    isPlaying() ? "暂停" : "播放",
                    actionIntent(ACTION_TOGGLE)).build());
            b.addAction(new android.app.Notification.Action.Builder(
                    android.R.drawable.ic_media_next, "下一首",
                    actionIntent(ACTION_NEXT)).build());

            syncMediaSession(cur);
            if (mSession != null) {
                try {
                    b.setStyle(new android.app.Notification.MediaStyle()
                            .setMediaSession(mSession.getSessionToken())
                            .setShowActionsInCompactView(0, 1, 2));
                } catch (Throwable t) {
                    AppLog.log("PLAY", "MediaStyle 设置失败", t);
                }
            }

            android.graphics.Bitmap cover = coverFor(cur);
            if (cover != null) {
                try {
                    b.setLargeIcon(cover);
                } catch (Throwable ignored) {
                }
            }

            // 媒体通知也挂上焦点通知 extras：HyperOS 的超级岛媒体卡片走的是媒体通知
            try {
                String t = cleanName(cur.getName());
                String[] sp2 = splitName(cur.getName());
                String artist2 = sp2[0] == null ? "" : sp2[0];
                String sub = isPlaying()
                        ? (artist2.length() > 0 ? artist2 + " · 正在播放" : "正在播放")
                        : "已暂停";
                b.addExtras(XiaomiIsland.extrasFor(appCtx, t, sub, cover));
                try {
                    java.lang.reflect.Method m = android.app.Notification.Builder.class
                            .getMethod("setShortCriticalText", CharSequence.class);
                    m.invoke(b, t.length() > 6 ? t.substring(0, 6) : t);
                } catch (Throwable ignored) {
                }
            } catch (Throwable ignored) {
            }

            nm.notify(NOTIF_ID, b.build());

        } catch (Throwable t) {
            AppLog.log("PLAY", "通知失败", t);
        }
    }

    private PendingIntent actionIntent(String action) {
        Intent i = new Intent(appCtx, PlaybackReceiver.class);
        i.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(appCtx, action.hashCode(), i, flags);
    }

    /** "歌手 - 歌名.mp3" → "歌手 · 歌名"。 */
    static String cleanName(String fileName) {
        if (fileName == null) {
            return "";
        }
        String n = fileName;
        int dot = n.lastIndexOf('.');
        if (dot > 0) {
            n = n.substring(0, dot);
        }
        return n.trim();
    }

    /** 解析 "歌手 - 歌名"。 */
    static String[] splitName(String fileName) {
        String n = cleanName(fileName);
        int i = n.indexOf(" - ");
        if (i > 0) {
            return new String[]{n.substring(0, i).trim(), n.substring(i + 3).trim()};
        }
        return new String[]{"", n};
    }
}
