package com.rootterm.fm;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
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

    private final TextView mInfo;
    private final TextView mStatus;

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
                run("恢复默认", "setprop ctl.start mi_thermald 2>/dev/null; "
                        + "start mi_thermald 2>/dev/null; "
                        + "n=0; for z in /sys/class/thermal/thermal_zone*; do "
                        + "echo enabled > $z/mode 2>/dev/null; "
                        + "echo 0 > $z/emul_temp 2>/dev/null && n=$((n+1)); done; "
                        + "echo restored=$n");
            }
        });

        refreshInfo();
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
                                + "echo D=$(grep -l disabled /sys/class/thermal/thermal_zone*/mode 2>/dev/null | wc -l)",
                        12000);
                final String s = out == null ? "" : out;
                post(new Runnable() {
                    @Override
                    public void run() {
                        mInfo.setText(parseInfo(s));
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
