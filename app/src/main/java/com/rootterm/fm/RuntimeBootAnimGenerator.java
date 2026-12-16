package com.rootterm.fm;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 运行时开机动画生成器。
 *
 * <p>按给定的屏幕宽高，用 android.graphics.Canvas 现场画帧（黑底 + 等宽自检日志飞速滚动），
 * 写成 PNG 后以 ZIP_STORED（不压缩）打成 bootanimation.zip。不依赖任何预生成的固定分辨率包。
 *
 * <p>日志内容移植自 bootanim/gen_bootanim.py 的精简版：18 行真实感自检日志 + 12 行动态日志。
 * 动画结构：desc.txt 第一行 "W H 24"，随后 "p 1 0 part0" + "p 0 0 part1"；
 * part0 为 64 帧滚动阶段，part1 为 16 帧 "booting..." 循环阶段。
 */
public final class RuntimeBootAnimGenerator {

    private static final int BG = Color.rgb(0, 0, 0);
    private static final int ACCENT = Color.rgb(77, 163, 255);
    private static final int OKC = Color.rgb(66, 214, 107);
    private static final int TEXT = Color.rgb(201, 209, 217);
    private static final int DIM = Color.rgb(110, 118, 126);
    private static final int WARN = Color.rgb(255, 196, 0);
    private static final int DIVIDER = Color.rgb(58, 66, 74);

    private static final int FRAMES = 64;
    private static final int TAIL = 16;
    private static final float SCROLL = 1.15f;

    /** 自检日志条目：tag 颜色标记 / 阶段名 / 说明 / 时间点。 */
    private static final class Log {
        final int color;
        final String tag;
        final String name;
        final String value;
        final String time;

        Log(int color, String tag, String name, String value, String time) {
            this.color = color;
            this.tag = tag;
            this.name = name;
            this.value = value;
            this.time = time;
        }
    }

    /** 精简版真实自检日志（来自 Python 生成器，耗时统一换算到 0.0x 秒量级）。 */
    private static final String[][] SEED = {
            {"cpu", "Snapdragon 8 Gen 3 · 8 cores @ 3.30 GHz", "0.0031"},
            {"cpu", "core 0-3 online · big.LITTLE sched ok", "0.0044"},
            {"gpu", "Adreno 750 · 903 MHz · pm init", "0.0059"},
            {"ddr", "12288 MB LPDDR5X · 8533 MT/s", "0.0072"},
            {"ufs", "UFS 4.0 · 512 GB · f2fs mounted", "0.0088"},
            {"pmic", "pm8350b · buck / ldo rails ok", "0.0103"},
            {"display", "1220 x 2712 · 120 Hz · 12-bit", "0.0121"},
            {"touch", "touch panel probe ok · 240 Hz", "0.0134"},
            {"wlan", "Wi-Fi 7 · band 6G / 5G ok", "0.0150"},
            {"bt", "Bluetooth 5.4 · hci0 up", "0.0166"},
            {"nfc", "nfc-nci probe ok", "0.0196"},
            {"selinux", "policy load · enforcing", "0.0378"},
            {"mount", "/system /vendor /product ok", "0.0394"},
            {"service", "surfaceflinger · display hwc ok", "0.0458"},
            {"service", "zygote64 · 3 threads started", "0.0474"},
            {"packages", "scanning packages 168 apps", "0.0670"},
            {"boot", "boot_completed broadcast sent", "0.0796"},
            {"boot", "boot finished · 3.21s", "0.0809"},
    };

    /** 动态日志模板（%d 占位，运行时用固定种子 Random 填数，保证可复现）。 */
    private static final String[][] EXTRA_FMT = {
            {"thermal", "hwmon update · zone %d · %d.%d C"},
            {"power", "charging current %d mA · %d.%dV"},
            {"net", "rx %d KB · tx %d KB"},
            {"gpu", "clock %d MHz · load %d%%"},
            {"cpu", "load %d.%d%% · %d kHz"},
            {"ddr", "bw %d MB/s · temp %d C"},
    };

    private RuntimeBootAnimGenerator() {
    }

    /** 在调用线程同步生成 zip；宽高由调用方从 DisplayMetrics 取得。 */
    public static void generate(int w, int h, File out) throws Exception {
        final int W = Math.max(320, w);
        final int H = Math.max(320, h);
        final int fs = Math.max(24, (int) (W * 0.0305f));
        final int lh = (int) (fs * 1.42f);
        final int tfs = Math.max(30, (int) (W * 0.042f));
        final int sfs = Math.max(18, (int) (W * 0.0205f));
        final int mx = (int) (W * 0.065f);
        final int yTop = (int) (H * 0.105f);
        final int yBot = (int) (H * 0.845f);
        final int vis = (yBot - yTop) / lh;
        final int yProg = (int) (H * 0.875f);

        final Typeface mono = Typeface.MONOSPACE;
        final Paint fM = textPaint(mono, fs, TEXT);
        final Paint fT = textPaint(mono, tfs, ACCENT);
        final Paint fS = textPaint(mono, sfs, DIM);
        final Paint fTag = textPaint(mono, sfs, DIM);
        final Paint fName = textPaint(mono, fs, ACCENT);
        final Paint fVal = textPaint(mono, fs, TEXT);

        final float cwS0 = fS.measureText("M");
        final float cw0 = fM.measureText("M");
        final int xTime = mx;
        final int xTag = mx + (int) (8 * cwS0);
        final int xName = xTag + (int) (7 * cwS0);
        final int xVal = xName + (int) (12 * cw0);

        final List<Log> lines = makeLines();

        File parent = out.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }

        Bitmap bm = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        File tmp = File.createTempFile("runtime_bootanim_", ".zip",
                parent != null ? parent : new File("/sdcard/Download"));
        OutputStream os = null;
        ZipOutputStream zos = null;
        try {
            os = new BufferedOutputStream(new FileOutputStream(tmp), 1 << 16);
            zos = new ZipOutputStream(os);
            zos.setMethod(ZipEntry.STORED); // 必须 STORE，不压缩

            // 1) desc.txt
            String descText = W + " " + H + " 24\n" + "p 1 0 part0\n" + "p 0 0 part1\n";
            byte[] desc = descText.getBytes("UTF-8");
            addStoredEntry(zos, "desc.txt", desc);

            // 2) part0：滚动阶段
            for (int i = 0; i < FRAMES; i++) {
                byte[] png = renderFrame(bm, cv, W, H, lines, vis, yTop, yBot, yProg,
                        lh, mx, xTime, xTag, xName, xVal,
                        fT, fM, fS, fTag, fName, fVal, DIVIDER,
                        i * SCROLL, percent(false, i), false, i);
                addStoredEntry(zos, "part0/" + String.format("%05d.png", i), png);
            }
            // 3) part1：booting... 循环阶段
            for (int i = 0; i < TAIL; i++) {
                byte[] png = renderFrame(bm, cv, W, H, lines, vis, yTop, yBot, yProg,
                        lh, mx, xTime, xTag, xName, xVal,
                        fT, fM, fS, fTag, fName, fVal, DIVIDER,
                        (FRAMES + i) * SCROLL, 100f, true, i);
                addStoredEntry(zos, "part1/" + String.format("%05d.png", i), png);
            }
            zos.finish();
            zos.flush();
            os.flush();
        } finally {
            if (zos != null) {
                try {
                    zos.close();
                } catch (Throwable ignored) {
                }
            } else if (os != null) {
                try {
                    os.close();
                } catch (Throwable ignored) {
                }
            }
            bm.recycle();
        }

        if (out.exists() && !out.delete()) {
            throw new IllegalStateException("无法覆盖旧文件: " + out.getAbsolutePath());
        }
        if (!tmp.renameTo(out)) {
            // 某些文件系统跨目录 rename 会失败，退回字节复制
            copyFile(tmp, out);
            tmp.delete();
        }
    }

    private static Paint textPaint(Typeface tf, int size, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(tf);
        p.setTextSize(size);
        p.setColor(color);
        return p;
    }

    private static List<Log> makeLines() {
        List<Log> out = new ArrayList<Log>();
        for (int i = 0; i < SEED.length; i++) {
            String[] e = SEED[i];
            int color = (i == 8 || i == 14) ? WARN : OKC;
            String tag = (i == 8 || i == 14) ? "[WARN]" : "[ OK ]";
            out.add(new Log(color, tag, e[0], e[1], e[2]));
        }
        Random rnd = new Random(77);
        for (int i = 0; i < 12; i++) {
            String[] fmt = EXTRA_FMT[i % EXTRA_FMT.length];
            String v = fmt[1];
            int n = countIntHoles(v);
            Object[] args = new Object[n];
            for (int j = 0; j < n; j++) {
                args[j] = Integer.valueOf(1 + rnd.nextInt(99));
            }
            String value = String.format(v, args);
            out.add(new Log(OKC, "[ OK ]", fmt[0], value,
                    String.format("%.4f", 0.09 + i * 0.0013)));
        }
        return out;
    }

    private static int countIntHoles(String s) {
        int n = 0;
        for (int i = 0; i + 1 < s.length(); i++) {
            if (s.charAt(i) == '%' && (s.charAt(i + 1) == 'd')) {
                n++;
                i++;
            }
        }
        return n;
    }

    private static float percent(boolean loop, int i) {
        if (loop) {
            return 100f;
        }
        return Math.min(100f, 12f + i * 100f / FRAMES);
    }

    /** 画一帧并输出 PNG 字节（ARGB_8888，Android BootAnimation 直接支持）。 */
    private static byte[] renderFrame(Bitmap bm, Canvas cv,
                                      int W, int H, List<Log> lines, int vis,
                                      int yTop, int yBot, int yProg,
                                      int lh, int mx, int xTime, int xTag, int xName, int xVal,
                                      Paint fT, Paint fM, Paint fS, Paint fTag,
                                      Paint fName, Paint fVal, int divider,
                                      float offset, float pct, boolean loop, int frame) {
        bm.eraseColor(BG);
        cv.drawColor(BG);
        cv.drawText("XIAOMI / REDMI  BOOT SELF-CHECK  v2.0", mx, (int) (H * 0.048f), fT);
        int ly = (int) (H * 0.098f);
        cv.drawRect(mx, ly, W - mx, ly + Math.max(2, H / 700), paintFill(divider));

        int first = (int) offset;
        float frac = offset - first;
        for (int k = 0; k <= vis; k++) {
            int idx = first + k;
            if (idx >= lines.size()) {
                break;
            }
            Log l = lines.get(idx);
            int y = yTop + (int) ((k - frac) * lh);
            if (y < yTop - lh || y > yBot) {
                continue;
            }
            cv.drawText(l.time, xTime, y, fS);
            fTag.setColor(l.color);
            cv.drawText(l.tag, xTag, y, fTag);
            fTag.setColor(DIM);
            cv.drawText(l.name + ":", xName, y, fName);
            cv.drawText(l.value, xVal, y, fVal);
        }

        int slots = 20;
        int filled = Math.round(pct / 100f * slots);
        StringBuilder sb = new StringBuilder();
        sb.append("Loading system image [");
        for (int i = 0; i < slots; i++) {
            sb.append(i < filled ? '#' : '.');
        }
        sb.append("] ");
        int pi = (int) pct;
        if (pi < 10) {
            sb.append("  ");
        } else if (pi < 100) {
            sb.append(' ');
        }
        sb.append(pi).append('%');
        cv.drawText(sb.toString(), mx, yProg, fM);

        if (loop) {
            StringBuilder dots = new StringBuilder();
            int nd = frame % 4;
            for (int i = 0; i < nd; i++) {
                dots.append('.');
            }
            while (dots.length() < 3) {
                dots.append(' ');
            }
            cv.drawText("booting" + dots.toString(), mx, yProg + (int) (H * 0.055f), fM);
        }

        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.PNG, 100, bos);
        return bos.toByteArray();
    }

    private static Paint paintFill(int color) {
        Paint p = new Paint();
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        return p;
    }

    /** STORED 条目必须显式给出 CRC 和 size（ZipOutputStream 无法自动计算）。 */
    private static void addStoredEntry(ZipOutputStream zos, String name, byte[] data)
            throws Exception {
        ZipEntry e = new ZipEntry(name);
        e.setMethod(ZipEntry.STORED);
        e.setSize(data.length);
        e.setCompressedSize(data.length);
        CRC32 crc = new CRC32();
        crc.update(data);
        e.setCrc(crc.getValue());
        zos.putNextEntry(e);
        zos.write(data);
        zos.closeEntry();
    }

    private static void copyFile(File src, File dst) throws Exception {
        java.io.InputStream in = new java.io.FileInputStream(src);
        try {
            OutputStream out = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[65536];
                int r;
                while ((r = in.read(buf)) > 0) {
                    out.write(buf, 0, r);
                }
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }
}
