package com.rootterm.fm;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/**
 * 开机动画面板：把 /sdcard/Download 里的 bootanimation.zip 装成 Magisk / KernelSU 模块，
 * 顺便显示当前屏幕分辨率，方便挑对应分辨率的动画包。
 */
public class BootAnimPanel extends LinearLayout {

    private static final int COLOR_TEXT = 0xFF16181C;
    private static final int COLOR_DIM = 0xFF8A9099;
    private static final int COLOR_ACCENT = 0xFF3482FF;
    private static final int COLOR_CHIP_OFF = 0xFFF1F3F5;
    private static final int COLOR_CHIP_OFF_TEXT = 0xFF42474E;

    private static final String MOD_DIR = "/data/adb/modules/tf_bootanim";

    private final TextView mInfo;
    private final TextView mStatus;
    private android.widget.ProgressBar mBar;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    public BootAnimPanel(Context ctx) {
        super(ctx);
        setOrientation(VERTICAL);
        setBackgroundColor(0xFFFFFFFF);
        setPadding(dp(14), dp(10), dp(14), dp(10));

        mInfo = new TextView(ctx);
        mInfo.setTextSize(13f);
        mInfo.setTextColor(COLOR_TEXT);
        mInfo.setPadding(dp(2), dp(4), dp(2), dp(8));
        addView(mInfo, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(ctx);
        hint.setText("把 bootanimation.zip 放到 /sdcard/Download，再点「应用开机动画」。\n"
                + "会写到 /data/adb/modules/tf_bootanim（Magisk / KernelSU 通用）"
                + "，system/media 和 product/media 都放一份，重启生效。");
        hint.setTextSize(12.5f);
        hint.setTextColor(COLOR_DIM);
        hint.setPadding(dp(2), 0, dp(2), dp(10));
        addView(hint, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout btns = new LinearLayout(ctx);
        btns.setOrientation(HORIZONTAL);
        btns.setGravity(Gravity.CENTER_VERTICAL);
        TextView b0 = makePill("下载适配动画", COLOR_ACCENT, 0xFFFFFFFF);
        btns.addView(b0);
        TextView b1 = makePill("应用开机动画", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp1.leftMargin = dp(8);
        btns.addView(b1, lp1);
        TextView b2 = makePill("恢复原版", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp2.leftMargin = dp(8);
        btns.addView(b2, lp2);
        addView(btns, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 现场按本机分辨率生成（不依赖预置的固定分辨率包）
        TextView bGen = makePill("按本机分辨率生成", COLOR_ACCENT, 0xFFFFFFFF);
        LinearLayout genRow = new LinearLayout(ctx);
        genRow.setOrientation(HORIZONTAL);
        genRow.addView(bGen);
        LinearLayout.LayoutParams genLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        genLp.topMargin = dp(8);
        addView(genRow, genLp);

        // 下载进度条
        mBar = new android.widget.ProgressBar(ctx, null,
                android.R.attr.progressBarStyleHorizontal);
        mBar.setMax(1000);
        mBar.setProgress(0);
        try {
            mBar.setProgressTintList(
                    android.content.res.ColorStateList.valueOf(COLOR_ACCENT));
        } catch (Throwable ignored) {
        }
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, dp(8));
        barLp.topMargin = dp(12);
        addView(mBar, barLp);

        mStatus = new TextView(ctx);
        mStatus.setTextSize(12.5f);
        mStatus.setTextColor(COLOR_DIM);
        mStatus.setPadding(dp(2), dp(10), dp(2), dp(2));
        addView(mStatus, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        b0.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                doDownload();
            }
        });
        bGen.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                doGenerate();
            }
        });
        b1.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                doApply();
            }
        });
        b2.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                doRestore();
            }
        });

        refreshInfo();
    }

    private void refreshInfo() {
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        int sw = Math.min(w, h);
        int sh = Math.max(w, h);
        File z = pickZip();
        // 注意：app 进程没权限读 /data/adb/modules —— Java 的 File.exists() 永远是 false，
        // 只能用 root shell 判断
        String t = Shell.execSync("test -f " + MOD_DIR + "/module.prop && echo Y || echo N", 6000);
        String existed = (t != null && t.contains("Y")) ? "已装" : "未装";
        if (existed.equals("已装")) {
            String v = Shell.execSync(
                    "grep -m1 '^version=' " + MOD_DIR + "/module.prop 2>/dev/null", 6000);
            if (v != null && v.contains("=")) {
                existed = "已装 " + v.trim().substring(v.indexOf('=') + 1).trim();
            }
        }
        mInfo.setText("当前屏幕 " + sw + " × " + sh + "（建议用 bootanimation-" + sw + "x" + sh
                + ".zip）\n模块状态：" + existed
                + (z == null ? " · 没找到 zip" : " · 找到 " + z.getName()));
    }

    private File pickZip() {
        File dir = new File("/sdcard/Download");
        File a = new File(dir, "bootanimation.zip");
        if (a.exists() && a.length() > 1024) {
            return a;
        }
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        int sw = Math.min(w, h);
        int sh = Math.max(w, h);
        File b = new File(dir, "bootanimation-" + sw + "x" + sh + ".zip");
        if (b.exists() && b.length() > 1024) {
            return b;
        }
        File[] fs = dir.listFiles();
        if (fs != null) {
            for (int i = 0; i < fs.length; i++) {
                String n = fs[i].getName();
                if (n.startsWith("bootanimation") && n.endsWith(".zip") && fs[i].length() > 1024) {
                    return fs[i];
                }
            }
        }
        return null;
    }

    private void doApply() {
        final File z = pickZip();
        if (z == null) {
            mStatus.setText("没找到 zip：把 bootanimation.zip 放到 /sdcard/Download 再试");
            return;
        }
        mStatus.setText("正在应用 " + z.getName() + " …");
        new Thread(new Runnable() {
            @Override
            public void run() {
                // 除了镜像目录（Magisk 的 magic mount 用），再写个 post-fs-data.sh
                // 用 mount --bind 把 zip 直接盖到 /product/media 和 /system/media
                // —— KernelSU / SukiSU 只 overlay /system，/product 得自己 bind
                String sh = "#!/system/bin/sh\n"
                        + "MODDIR=${0%/*}\n"
                        + "Z=$MODDIR/bootanimation.zip\n"
                        + "[ -f \"$Z\" ] || exit 0\n"
                        + "for p in /product/media/bootanimation.zip /system/media/bootanimation.zip; do\n"
                        + "  if [ -f \"$p\" ]; then mount --bind \"$Z\" \"$p\" 2>/dev/null; fi\n"
                        + "done\n";
                String b64 = android.util.Base64.encodeToString(sh.getBytes(),
                        android.util.Base64.NO_WRAP);
                String cmd = "M=" + MOD_DIR + "; "
                        + "mkdir -p $M/system/media $M/product/media; "
                        + "cp -f " + Shell.quote(z.getAbsolutePath()) + " $M/bootanimation.zip; "
                        + "cp -f " + Shell.quote(z.getAbsolutePath()) + " $M/system/media/bootanimation.zip; "
                        + "cp -f " + Shell.quote(z.getAbsolutePath()) + " $M/product/media/bootanimation.zip; "
                        + "printf 'id=tf_bootanim\\nname=TF 自检动画\\nversion=v1\\nversionCode=1\\n"
                        + "author=云中语\\ndescription=开机第二屏：自检日志动画\\n' > $M/module.prop; "
                        + "echo " + b64 + " | base64 -d > $M/post-fs-data.sh; "
                        + "chmod 755 $M $M/post-fs-data.sh; "
                        + "chmod 644 $M/module.prop $M/bootanimation.zip $M/system/media/bootanimation.zip "
                        + "$M/product/media/bootanimation.zip; "
                        + "ls -l $M/module.prop $M/post-fs-data.sh 2>&1";
                final String out = Shell.execSync(cmd, 30000);
                post(new Runnable() {
                    @Override
                    public void run() {
                        String chk = Shell.execSync("test -f " + MOD_DIR + "/module.prop"
                                + " && test -f " + MOD_DIR + "/system/media/bootanimation.zip"
                                + " && echo Y || echo N", 6000);
                        boolean ok = chk != null && chk.contains("Y");
                        mStatus.setText(ok
                                ? "已写入 " + MOD_DIR + "\n重启后生效。\n" + nullSafe(out)
                                : "失败了：\n" + nullSafe(out));
                        refreshInfo();
                    }
                });
            }
        }, "bootanim-apply").start();
    }

    private static final String DL_BASE =
            "https://github.com/CSHNB6663/TFManager/releases/download/bootanim-v1/";

    /** 后台按当前屏幕分辨率现场生成 bootanimation.zip，写完复用 doApply() 应用。 */
    private void doGenerate() {
        final int w = getResources().getDisplayMetrics().widthPixels;
        final int h = getResources().getDisplayMetrics().heightPixels;
        final File out = new File("/sdcard/Download/bootanimation.zip");
        mBar.setProgress(0);
        mStatus.setText("正在按 " + w + " × " + h + " 生成动画 zip…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    RuntimeBootAnimGenerator.generate(w, h, out);
                    mHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            mBar.setProgress(1000);
                            mStatus.setText("已生成 " + w + " × " + h + " 动画 · 正在应用…");
                            refreshInfo();
                            doApply();
                        }
                    });
                } catch (final Throwable t) {
                    mHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            String msg = t.getMessage();
                            mStatus.setText("生成失败：" + (msg == null ? t.toString() : msg));
                        }
                    });
                }
            }
        }, "bootanim-gen").start();
    }

    /** 按当前分辨率从 GitHub Release 下载对应的动画包（带镜像兜底），下完自动应用。 */
    private void doDownload() {
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        final int sw = Math.min(w, h);
        final int sh = Math.max(w, h);
        final String[] names = {
                "bootanimation-" + sw + "x" + sh + ".zip",
                "bootanimation-1080x2400.zip",
                "bootanimation-1800x2880.zip",
                "bootanimation-2880x1800.zip"
        };
        final File out = new File("/sdcard/Download/bootanimation.zip");
        // 本地已经有这一分辨率/同名的动画包 → 不重复下 10MB，直接拷过去用
        for (int i = 0; i < names.length; i++) {
            File local = new File("/sdcard/Download/" + names[i]);
            if (local.exists() && local.length() > 500 * 1024) {
                try {
                    java.io.FileInputStream in = new java.io.FileInputStream(local);
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
                    byte[] buf = new byte[65536];
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        fo.write(buf, 0, r);
                    }
                    fo.close();
                    in.close();
                    mBar.setProgress(1000);
                    mStatus.setText("用本地的 " + names[i] + " · 正在应用…");
                    doApply();
                    return;
                } catch (Throwable ignored) {
                }
            }
        }
        mStatus.setText("开始下载…");
        mBar.setProgress(0);
        new Thread(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < names.length; i++) {
                    final String nm = names[i];
                    try {
                        boolean ok = MultiDownloader.downloadWithMirrors(
                                DL_BASE + nm, out, 4, new MultiDownloader.Progress() {
                                    @Override
                                    public void onProgress(long done, long total) {
                                        final String st = nm + "  " + (total > 0
                                                ? (done * 100 / total) + "%"
                                                : (done / 1024) + " KB");
                                        final int pv = total > 0
                                                ? (int) Math.min(1000, done * 1000 / total)
                                                : 0;
                                        post(new Runnable() {
                                            @Override
                                            public void run() {
                                                mStatus.setText(st);
                                                mBar.setProgress(pv);
                                            }
                                        });
                                    }
                                });
                        if (ok) {
                            post(new Runnable() {
                                @Override
                                public void run() {
                                    mBar.setProgress(1000);
                                    mStatus.setText("下载完成：" + nm + "\n正在应用…");
                                    refreshInfo();
                                    doApply();
                                }
                            });
                            return;
                        }
                    } catch (Throwable ignored) {
                        // 换下一个候选
                    }
                }
                post(new Runnable() {
                    @Override
                    public void run() {
                        mStatus.setText("下载失败（网络？）—— 也可以手动把 zip 丢进 /sdcard/Download");
                    }
                });
            }
        }, "bootanim-dl").start();
    }

    private void doRestore() {
        mStatus.setText("正在恢复…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String out = Shell.execSync("rm -rf " + MOD_DIR + "; ls " + MOD_DIR + " 2>&1",
                        15000);
                post(new Runnable() {
                    @Override
                    public void run() {
                        mStatus.setText("已删除模块，重启后恢复原版动画\n" + nullSafe(out));
                        refreshInfo();
                    }
                });
            }
        }, "bootanim-restore").start();
    }

    private static String nullSafe(String s) {
        return s == null ? "" : s.trim();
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
