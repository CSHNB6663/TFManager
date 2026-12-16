package com.rootterm.fm;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 温控 / 快充面板：解除温控、伪装电池温度、一键恢复默认。
 *
 * <p>用的是通用做法：停掉温控守护进程（mi_thermald / thermal-engine）、
 * 把 thermal_zone 的 mode 写 disabled，或者往 emul_temp 写假温度。
 * 各家内核开放程度不一样，做完会把成功数量报出来。</p>
 */
public class ThermalPanel extends LinearLayout {

    private static final int COLOR_TEXT = 0xFF16181C;
    private static final int COLOR_DIM = 0xFF8A9099;
    private static final int COLOR_ACCENT = 0xFF3482FF;
    private static final int COLOR_WARN = 0xFFD93025;
    private static final int COLOR_CHIP_OFF = 0xFFF1F3F5;
    private static final int COLOR_CHIP_OFF_TEXT = 0xFF42474E;

    /** 与 refreshInfo 共用的 thermal zone 遍历，定时采样也走这一段。 */
    private static final String ZONE_SCAN =
            "for z in /sys/class/thermal/thermal_zone*; do "
                    + "echo \"Z $(cat $z/type 2>/dev/null)|$(cat $z/temp 2>/dev/null)|$(cat $z/emul_temp 2>/dev/null)\"; "
                    + "done";

    private static final String RESTORE_CMD =
            "setprop ctl.start mi_thermald 2>/dev/null; "
                    + "start mi_thermald 2>/dev/null; "
                    + "n=0; for z in /sys/class/thermal/thermal_zone*; do "
                    + "echo enabled > $z/mode 2>/dev/null; "
                    + "echo 0 > $z/emul_temp 2>/dev/null && n=$((n+1)); done; "
                    + "echo restored=$n";

    private final TextView mInfo;
    private final TextView mZone;
    private final TextView mStatus;
    private final TextView mTimerText;
    private final EditText mMinutes;
    private final TempChartView mChart;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private boolean mSampling;
    private long mRestoreDeadline;

    public ThermalPanel(Context ctx) {
        super(ctx);
        setOrientation(VERTICAL);
        setBackgroundColor(0xFFFFFFFF);
        setPadding(dp(14), dp(10), dp(14), dp(10));

        TextView note = new TextView(ctx);
        note.setText("⚠️ 解除温控 / 伪装温度 = 系统不再降频、充电不限速，热量会实打实地积在电池上。"
                + "测温控只在有人看着的时候开，用完点「恢复默认」。");
        note.setTextSize(12.5f);
        note.setTextColor(COLOR_WARN);
        note.setPadding(dp(2), dp(4), dp(2), dp(10));
        addView(note, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mInfo = new TextView(ctx);
        mInfo.setTextSize(14f);
        mInfo.setTextColor(COLOR_TEXT);
        mInfo.setPadding(dp(2), dp(4), dp(2), dp(8));
        mInfo.setText("读取电池状态…");
        addView(mInfo, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout btns = new LinearLayout(ctx);
        btns.setOrientation(HORIZONTAL);
        btns.setGravity(Gravity.CENTER_VERTICAL);

        TextView b1 = makePill("解除温控", COLOR_ACCENT, 0xFFFFFFFF);
        btns.addView(b1);
        TextView b2 = makePill("伪装 28°C", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp2.leftMargin = dp(8);
        btns.addView(b2, lp2);
        TextView b3 = makePill("恢复默认", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp3.leftMargin = dp(8);
        btns.addView(b3, lp3);
        addView(btns, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // ---- 温度曲线：最近 60 个采样点（每 3 秒一次，约 3 分钟） ----
        TextView chartTitle = new TextView(ctx);
        chartTitle.setTextSize(12.5f);
        chartTitle.setTextColor(COLOR_DIM);
        chartTitle.setPadding(dp(2), dp(10), dp(2), dp(4));
        chartTitle.setText("温度曲线 · 每 3 秒采样 · 最近 3 分钟");
        addView(chartTitle, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mChart = new TempChartView(ctx);
        LinearLayout.LayoutParams chartLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, dp(120));
        addView(mChart, chartLp);

        // ---- 定时恢复默认 ----
        LinearLayout timerRow = new LinearLayout(ctx);
        timerRow.setOrientation(HORIZONTAL);
        timerRow.setGravity(Gravity.CENTER_VERTICAL);
        timerRow.setPadding(dp(2), dp(10), dp(2), dp(2));

        mMinutes = new EditText(ctx);
        mMinutes.setText("10");
        mMinutes.setInputType(InputType.TYPE_CLASS_NUMBER);
        mMinutes.setSingleLine(true);
        mMinutes.setTextSize(13f);
        mMinutes.setTextColor(COLOR_TEXT);
        mMinutes.setGravity(Gravity.CENTER);
        GradientDrawable editBg = round(0xFFFFFFFF, 8);
        editBg.setStroke(dp(1), 0xFFD0D5DD);
        mMinutes.setBackground(editBg);
        mMinutes.setPadding(dp(6), dp(5), dp(6), dp(5));
        LinearLayout.LayoutParams minLp = new LinearLayout.LayoutParams(dp(52), LayoutParams.WRAP_CONTENT);
        timerRow.addView(mMinutes, minLp);

        TextView minLabel = new TextView(ctx);
        minLabel.setText("分钟后");
        minLabel.setTextSize(12.5f);
        minLabel.setTextColor(COLOR_DIM);
        LinearLayout.LayoutParams minLabelLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        minLabelLp.leftMargin = dp(6);
        timerRow.addView(minLabel, minLabelLp);

        TextView startTimer = makePill("定时恢复", COLOR_ACCENT, 0xFFFFFFFF);
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        startLp.leftMargin = dp(8);
        timerRow.addView(startTimer, startLp);

        TextView cancelTimer = makePill("取消定时", COLOR_CHIP_OFF, COLOR_CHIP_OFF_TEXT);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        cancelLp.leftMargin = dp(8);
        timerRow.addView(cancelTimer, cancelLp);
        addView(timerRow, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mTimerText = new TextView(ctx);
        mTimerText.setTextSize(12.5f);
        mTimerText.setTextColor(COLOR_ACCENT);
        mTimerText.setPadding(dp(2), dp(6), dp(2), dp(2));
        mTimerText.setText("定时恢复：未启动");
        addView(mTimerText, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mZone = new TextView(ctx);
        mZone.setTextSize(13f);
        mZone.setTextColor(COLOR_TEXT);
        mZone.setPadding(dp(2), dp(2), dp(2), dp(2));
        mZone.setText("系统温度 / 伪装温度 读取中…");
        addView(mZone, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mStatus = new TextView(ctx);
        mStatus.setTextSize(12.5f);
        mStatus.setTextColor(COLOR_DIM);
        mStatus.setPadding(dp(2), dp(12), dp(2), dp(2));
        mStatus.setText("");
        addView(mStatus, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        b1.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                run("解除温控", "setprop ctl.stop mi_thermald 2>/dev/null; "
                        + "stop mi_thermald 2>/dev/null; "
                        + "setprop ctl.stop thermal-engine 2>/dev/null; "
                        + "n=0; for z in /sys/class/thermal/thermal_zone*; do "
                        + "echo disabled > $z/mode 2>/dev/null && n=$((n+1)); done; "
                        + "echo zones=$n");
            }
        });
        b2.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                run("伪装温度", "n=0; for f in /sys/class/thermal/thermal_zone*/emul_temp; do "
                        + "echo 28000 > $f 2>/dev/null && n=$((n+1)); done; echo emul=$n");
            }
        });
        b3.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                run("恢复默认", RESTORE_CMD);
            }
        });
        startTimer.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                startRestoreTimer();
            }
        });
        cancelTimer.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                cancelRestoreTimer("定时恢复：已取消");
                mStatus.setText("已取消定时恢复");
            }
        });

        refreshInfo();
    }

    // ------------------------------------------------------------ 生命周期

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mHandler.removeCallbacks(mSampleTick);
        mHandler.postDelayed(mSampleTick, 3000);
    }

    @Override
    protected void onDetachedFromWindow() {
        // 面板 dismiss 时停掉采样与定时恢复，避免后台继续改系统设置
        mHandler.removeCallbacks(mSampleTick);
        cancelRestoreTimer("定时恢复：未启动");
        super.onDetachedFromWindow();
    }

    // ------------------------------------------------------------ 温度采样

    private final Runnable mSampleTick = new Runnable() {
        @Override
        public void run() {
            sampleTemperature();
            mHandler.postDelayed(this, 3000);
        }
    };

    /** 复用 refreshInfo 的 thermal zone 遍历，只取最高系统温度喂给曲线。 */
    private void sampleTemperature() {
        if (mSampling) {
            return;
        }
        mSampling = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String out = Shell.execSync(ZONE_SCAN, 12000);
                    final ZoneSummary z = parseZones(out == null ? "" : out);
                    mHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (z.maxC > -9000) {
                                mChart.addSample((float) z.maxC);
                            }
                        }
                    });
                } finally {
                    mSampling = false;
                }
            }
        }, "thermal-sample").start();
    }

    private void refreshInfo() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String out = Shell.execSync(
                        "echo T=$(cat /sys/class/power_supply/battery/temp 2>/dev/null); "
                                + "echo C=$(cat /sys/class/power_supply/battery/current_now 2>/dev/null); "
                                + "echo S=$(cat /sys/class/power_supply/battery/status 2>/dev/null); "
                                + "echo L=$(cat /sys/class/power_supply/battery/capacity 2>/dev/null); "
                                + "echo E=$(ls /sys/class/thermal/thermal_zone*/emul_temp 2>/dev/null | wc -l); "
                                + "echo D=$(grep -l disabled /sys/class/thermal/thermal_zone*/mode 2>/dev/null | wc -l); "
                                + ZONE_SCAN,
                        12000);
                final String s = out == null ? "" : out;
                post(new Runnable() {
                    @Override
                    public void run() {
                        mInfo.setText(parseInfo(s));
                        mZone.setText(zoneInfo(s));
                    }
                });
            }
        }, "thermal-info").start();
    }

    private static String field(String out, String key) {
        if (out == null) {
            return "";
        }
        String[] lines = out.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i].trim();
            if (l.startsWith(key + "=")) {
                return l.substring(key.length() + 1).trim();
            }
        }
        return "";
    }

    private static String parseInfo(String out) {
        String t = field(out, "T");
        String c = field(out, "C");
        String st = field(out, "S");
        String l = field(out, "L");
        StringBuilder sb = new StringBuilder("电池 ");
        sb.append(l.length() > 0 ? l + "%" : "?");
        try {
            if (t.length() > 0) {
                sb.append(String.format(java.util.Locale.US, " · %.1f°C",
                        Integer.parseInt(t) / 10.0));
            }
        } catch (Throwable ignored) {
        }
        if (st.length() > 0) {
            sb.append(" · ").append(st);
        }
        try {
            if (c.length() > 0) {
                sb.append(String.format(java.util.Locale.US, " · %d mA",
                        Math.abs(Integer.parseInt(c)) / 1000));
            }
        } catch (Throwable ignored) {
        }
        sb.append("\n温控 zone 可伪装 ").append(field(out, "E")).append(" 个 · 已禁用 ")
                .append(field(out, "D")).append(" 个");
        return sb.toString();
    }

    /** Z type|temp|emul 行的汇总：最高系统温度、伪装温度分布、sensor 数量。 */
    private static final class ZoneSummary {
        double maxC = -9999;
        String maxType = "";
        int zones;
        final java.util.HashMap<String, Integer> emul = new java.util.HashMap<String, Integer>();
    }

    /** 从 Z type|temp|emul 那些行里算：系统温度（最高）+ 伪装温度。 */
    private static ZoneSummary parseZones(String out) {
        ZoneSummary z = new ZoneSummary();
        if (out == null) {
            return z;
        }
        for (String line : out.split("\n")) {
            String l = line.trim();
            if (!l.startsWith("Z ")) {
                continue;
            }
            String[] p = l.substring(2).trim().split("\\|", -1);
            if (p.length < 3) {
                continue;
            }
            try {
                long t = Long.parseLong(p[1].trim());
                if (t > -100000) {           // 有些 sensor 读 -273000（无效）
                    double c = t / 1000.0;
                    z.zones++;
                    if (c > z.maxC) {
                        z.maxC = c;
                        z.maxType = p[0].trim();
                    }
                }
                long e = Long.parseLong(p[2].trim());
                if (e > 0) {
                    String k = String.format(java.util.Locale.US, "%.1f", e / 1000.0);
                    Integer n = z.emul.get(k);
                    z.emul.put(k, n == null ? 1 : n + 1);
                }
            } catch (Throwable ignored) {
            }
        }
        return z;
    }

    private static String zoneInfo(String out) {
        ZoneSummary z = parseZones(out);
        StringBuilder sb = new StringBuilder();
        sb.append("系统温度：");
        if (z.maxC > -9000) {
            sb.append(String.format(java.util.Locale.US, "最高 %.1f°C（%s）", z.maxC, z.maxType))
                    .append(" · ").append(z.zones).append(" 个 sensor");
        } else {
            sb.append("读不到");
        }
        sb.append("\n伪装温度：");
        if (z.emul.isEmpty()) {
            sb.append("未设置");
        } else {
            boolean first = true;
            for (java.util.Map.Entry<String, Integer> en : z.emul.entrySet()) {
                if (!first) {
                    sb.append(" / ");
                }
                first = false;
                sb.append(en.getKey()).append("°C × ").append(en.getValue());
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ 定时恢复

    private void startRestoreTimer() {
        int minutes;
        try {
            minutes = Integer.parseInt(mMinutes.getText().toString().trim());
        } catch (Throwable ignored) {
            minutes = 10;
        }
        if (minutes <= 0) {
            minutes = 10;
        }
        if (minutes > 1440) {
            minutes = 1440;
        }
        mMinutes.setText(String.valueOf(minutes));
        final int finalMinutes = minutes;
        new AlertDialog.Builder(getContext())
                .setTitle("定时恢复默认")
                .setMessage(minutes + " 分钟后自动执行「恢复默认」（重新启动温控进程、清除伪装温度）。确定吗？")
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        mRestoreDeadline = SystemClock.elapsedRealtime() + finalMinutes * 60L * 1000L;
                        mHandler.removeCallbacks(mRestoreTick);
                        mTimerText.setText("定时恢复剩余 " + formatRemain(finalMinutes * 60L * 1000L));
                        mHandler.post(mRestoreTick);
                        mStatus.setText("已设置 " + finalMinutes + " 分钟后自动恢复默认（取消请点「取消定时」）");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private final Runnable mRestoreTick = new Runnable() {
        @Override
        public void run() {
            if (mRestoreDeadline <= 0) {
                return;
            }
            long remain = mRestoreDeadline - SystemClock.elapsedRealtime();
            if (remain <= 0) {
                mRestoreDeadline = 0;
                mHandler.removeCallbacks(this);
                mTimerText.setText("定时恢复：已执行");
                ThermalPanel.this.run("定时恢复默认", RESTORE_CMD);
                return;
            }
            mTimerText.setText("定时恢复剩余 " + formatRemain(remain));
            mHandler.postDelayed(this, 1000);
        }
    };

    private void cancelRestoreTimer(String label) {
        mRestoreDeadline = 0;
        mHandler.removeCallbacks(mRestoreTick);
        mTimerText.setText(label);
    }

    private static String formatRemain(long millis) {
        long sec = Math.max(0, (millis + 999) / 1000);
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        long s = sec % 60;
        if (h > 0) {
            return String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(java.util.Locale.US, "%02d:%02d", m, s);
    }

    private void run(final String title, final String cmd) {
        mStatus.setText("正在" + title + "…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String out = Shell.execSync(cmd, 20000);
                final String s = out == null ? "" : out.trim();
                post(new Runnable() {
                    @Override
                    public void run() {
                        mStatus.setText(title + " 返回：" + (s.length() == 0 ? "（无输出）" : s));
                        refreshInfo();
                    }
                });
            }
        }, "thermal-run").start();
    }

    // ------------------------------------------------------------ 自绘温度曲线

    /** 最近 60 个系统最高温度采样点，横轴时间、纵轴温度。 */
    public static final class TempChartView extends View {
        private static final int CAP = 60;
        private final float[] mValues = new float[CAP];
        private final long[] mTimes = new long[CAP];
        private int mCount;
        private int mHead;

        private final Paint mGrid = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mDot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);

        public TempChartView(Context ctx) {
            super(ctx);
            mGrid.setColor(0xFFE3E7EC);
            mGrid.setStyle(Paint.Style.STROKE);
            mGrid.setStrokeWidth(1f);
            mLine.setColor(COLOR_ACCENT);
            mLine.setStyle(Paint.Style.STROKE);
            mLine.setStrokeWidth(dp(2f));
            mLine.setStrokeJoin(Paint.Join.ROUND);
            mDot.setColor(COLOR_ACCENT);
            mDot.setStyle(Paint.Style.FILL);
            mText.setColor(COLOR_DIM);
            mText.setTextSize(dp(10f));
        }

        public void addSample(float celsius) {
            mValues[mHead] = celsius;
            mTimes[mHead] = SystemClock.elapsedRealtime();
            mHead = (mHead + 1) % CAP;
            if (mCount < CAP) {
                mCount++;
            }
            invalidate();
        }

        private float dp(float v) {
            return v * getResources().getDisplayMetrics().density;
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            float left = dp(38f);
            float right = w - dp(6f);
            float top = dp(16f);
            float bottom = h - dp(16f);
            if (right <= left || bottom <= top) {
                return;
            }
            c.drawLine(left, top, left, bottom, mGrid);
            c.drawLine(left, bottom, right, bottom, mGrid);

            if (mCount == 0) {
                mText.setTextAlign(Paint.Align.CENTER);
                c.drawText("等待采样…", (left + right) / 2f, (top + bottom) / 2f, mText);
                return;
            }

            float minV = Float.MAX_VALUE;
            float maxV = -Float.MAX_VALUE;
            for (int i = 0; i < mCount; i++) {
                float v = mValues[(mHead - mCount + i + CAP) % CAP];
                if (v < minV) {
                    minV = v;
                }
                if (v > maxV) {
                    maxV = v;
                }
            }
            if (maxV - minV < 2f) {
                float mid = (minV + maxV) / 2f;
                minV = mid - 1f;
                maxV = mid + 1f;
            } else {
                minV -= 1f;
                maxV += 1f;
            }
            float range = maxV - minV;

            // 横向刻度（最低 / 中间 / 最高）与文字
            mText.setTextAlign(Paint.Align.RIGHT);
            for (int i = 0; i <= 2; i++) {
                float v = minV + range * i / 2f;
                float y = bottom - (v - minV) / range * (bottom - top);
                c.drawLine(left, y, right, y, mGrid);
                c.drawText(String.format(java.util.Locale.US, "%.1f°C", v),
                        left - dp(3f), y + dp(3.5f), mText);
            }

            long t0 = mTimes[(mHead - mCount + CAP) % CAP];
            long t1 = mTimes[(mHead - 1 + CAP) % CAP];
            float span = (float) (t1 - t0);
            if (span <= 0f) {
                span = 1f;
            }
            float px = 0f;
            float py = 0f;
            for (int i = 0; i < mCount; i++) {
                int idx = (mHead - mCount + i + CAP) % CAP;
                float v = mValues[idx];
                float x;
                if (mCount == 1) {
                    x = (left + right) / 2f;
                } else {
                    x = left + (float) (mTimes[idx] - t0) / span * (right - left);
                }
                float y = bottom - (v - minV) / range * (bottom - top);
                if (i > 0) {
                    c.drawLine(px, py, x, y, mLine);
                }
                px = x;
                py = y;
            }
            c.drawCircle(px, py, dp(2.5f), mDot);

            mText.setTextAlign(Paint.Align.LEFT);
            c.drawText("较早", left, h - dp(3f), mText);
            mText.setTextAlign(Paint.Align.RIGHT);
            c.drawText("现在", right, h - dp(3f), mText);
            c.drawText(String.format(java.util.Locale.US, "当前 %.1f°C", mValues[(mHead - 1 + CAP) % CAP]),
                    right - dp(2f), top - dp(4f), mText);
        }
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
