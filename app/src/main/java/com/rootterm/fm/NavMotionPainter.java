package com.rootterm.fm;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * 底栏动效绘制器 —— 移植自 xiaxia-motion/xiaxia-motion-library 第 37 期「10种底部导航UI」（MIT）。
 *
 * <p>把原画布的 1440×1080 / 5 入口设计坐标映射到胶囊底栏（4 入口），
 * 用原生 Canvas 复刻每款的核心动作：选中态的展开、浮起、弹落、透镜、翻面、
 * 环轨、书签、聚光、开合、墨滴。</p>
 */
public final class NavMotionPainter {

    /** 样式编号 0=原版，1~10 对应第 37 期十款。 */
    public static final int STYLE_NONE = 0;
    public static final String[] NAMES = {
            "原版（液态玻璃）",
            "01 伸缩标签",
            "02 浮岛让位",
            "03 弹线落点",
            "04 磨砂透镜",
            "05 翻面选中",
            "06 环轨居中",
            "07 抽屉书签",
            "08 聚光追踪",
            "09 双岛开合",
            "10 墨滴相连"
    };

    private static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF R = new RectF();
    private static final Path PATH = new Path();

    private NavMotionPainter() {
    }

    private static float sat(float t) {
        return t < 0 ? 0 : (t > 1 ? 1 : t);
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float ease(float t) {
        float u = sat(t);
        return u * u * (3 - 2 * u);
    }

    private static float out(float t) {
        float u = 1 - sat(t);
        return 1 - u * u * u;
    }

    /** 弹性过冲：0→1 过程中带轻微回弹。 */
    private static float spring(float t) {
        float u = sat(t) - 1;
        return 1 + u * u * (2.5f * u + 1.5f);
    }

    private static int argb(int color, float a) {
        return ((int) (sat(a) * 255) << 24) | (color & 0x00FFFFFF);
    }

    private static void rr(Canvas c, float x, float y, float w, float h,
                           float r, int fill, int stroke, float sw) {
        if (w <= 0 || h <= 0) {
            return;
        }
        R.set(x, y, x + w, y + h);
        P.setShader(null);
        P.setStyle(Paint.Style.FILL);
        if (fill != 0) {
            P.setColor(fill);
            c.drawRoundRect(R, r, r, P);
        }
        if (stroke != 0 && sw > 0) {
            P.setStyle(Paint.Style.STROKE);
            P.setStrokeWidth(sw);
            P.setColor(stroke);
            c.drawRoundRect(R, r, r, P);
        }
    }

    private static void circle(Canvas c, float x, float y, float r, int fill) {
        if (r <= 0) {
            return;
        }
        P.setShader(null);
        P.setStyle(Paint.Style.FILL);
        P.setColor(fill);
        c.drawCircle(x, y, r, P);
    }

    /**
     * 绘制底栏动效。
     *
     * @param c       画布
     * @param w       底栏宽
     * @param h       底栏高
     * @param style   1~10
     * @param from    上一个选中索引
     * @param to      当前选中索引
     * @param t       动画进度 0~1
     * @param count   入口数（通常 4）
     * @param dark    是否深色模式
     * @param accent  强调色
     */
    public static void draw(Canvas c, float w, float h, int style,
                            int from, int to, float t, int count, boolean dark, int accent) {
        if (style <= 0 || style > 10 || count <= 0) {
            return;
        }
        float pad = h * 0.14f;
        float slot = (w - pad * 2) / count;
        float cy = h * 0.5f;
        float p = ease(t);
        float sp = spring(t);
        float mid = mix(from, to, p);
        float cx = pad + (to + 0.5f) * slot;
        int ink = dark ? 0xFFECEFF1 : 0xFF16181C;
        int inkDim = dark ? 0xFF8A9099 : 0xFF8A9099;
        int base = dark ? 0xFF1C1E22 : 0xFFFFFFFF;
        int base2 = dark ? 0xFF24272C : 0xFFF2F4F6;
        float r = h * 0.42f;

        switch (style) {
            case 1: {
                // 01 伸缩标签：黑色标签展开露出名字，邻居让位
                float tagW = slot * (1.25f + 0.55f * p);
                rr(c, cx - tagW / 2, cy - h * 0.36f, tagW, h * 0.72f, h * 0.36f,
                        dark ? 0xFFECEFF1 : 0xFF16181C, 0, 0);
                circle(c, cx - tagW / 2 + h * 0.36f, cy, h * 0.2f, accent);
                break;
            }
            case 2: {
                // 02 浮岛让位：选中按键浮起，底座下凹
                float lift = h * 0.20f * sp;
                rr(c, pad, cy - h * 0.36f + h * 0.06f * p, w - pad * 2, h * 0.72f, r,
                        base2, 0, 0);
                rr(c, cx - slot * 0.44f, cy - h * 0.36f - lift, slot * 0.88f, h * 0.72f, r,
                        accent, 0, 0);
                circle(c, cx, cy - lift, h * 0.18f, 0xFFFFFFFF);
                break;
            }
            case 3: {
                // 03 弹线落点：红珠沿弹线滑落，线被拉出凹痕
                float bx = pad + (mid + 0.5f) * slot;
                float sag = (float) (Math.sin(Math.PI * sat(t)) * h * 0.22f);
                c.save();
                P.setShader(null);
                P.setStyle(Paint.Style.STROKE);
                P.setStrokeWidth(h * 0.035f);
                P.setColor(argb(0xFFE8481F, 0.55f));
                PATH.reset();
                PATH.moveTo(pad, cy);
                PATH.quadTo(bx, cy + sag, w - pad, cy);
                c.drawPath(PATH, P);
                c.restore();
                circle(c, bx, cy + sag * 0.72f, h * 0.19f, 0xFFE8481F);
                break;
            }
            case 4: {
                // 04 磨砂透镜：选中处出现放大透镜，图标被放大
                float lr = h * (0.38f + 0.06f * p);
                circle(c, cx, cy - h * 0.06f * p, lr, argb(accent, 0.16f));
                circle(c, cx, cy - h * 0.06f * p, lr, argb(base, 0.7f));
                P.setShader(null);
                P.setStyle(Paint.Style.STROKE);
                P.setStrokeWidth(h * 0.03f);
                P.setColor(argb(accent, 0.8f));
                c.drawCircle(cx, cy - h * 0.06f * p, lr, P);
                circle(c, cx, cy - h * 0.06f * p, h * 0.16f * (1 + 0.2f * p), accent);
                break;
            }
            case 5: {
                // 05 翻面选中：新瓷片对翻入场
                float scaleX = Math.abs(2 * p - 1);
                rr(c, cx - slot * 0.42f * scaleX, cy - h * 0.36f,
                        slot * 0.84f * scaleX, h * 0.72f, h * 0.36f, accent, 0, 0);
                circle(c, cx, cy, h * 0.18f * scaleX, 0xFFFFFFFF);
                break;
            }
            case 6: {
                // 06 环轨居中：选中图标沿轨道转到中心
                float railW = w - pad * 2;
                rr(c, pad, cy - h * 0.05f, railW, h * 0.1f, h * 0.05f, base2, 0, 0);
                float orbX = pad + (mid + 0.5f) * slot;
                float arcY = cy - (float) Math.sin(Math.PI * sat(t)) * h * 0.28f;
                circle(c, orbX, arcY, h * 0.34f, accent);
                circle(c, orbX, arcY, h * 0.15f, 0xFFFFFFFF);
                break;
            }
            case 7: {
                // 07 抽屉书签：彩色书签从底座抽出
                rr(c, pad, cy - h * 0.34f, w - pad * 2, h * 0.68f, r, base2, 0, 0);
                int[] cols = {0xFF3482FF, 0xFF1FA35B, 0xFFFF9F0A, 0xFFBF5AF2};
                float bw = slot * 0.74f;
                float bh = h * (0.58f + 0.55f * p);
                float top = cy - h * 0.34f - (bh - h * 0.58f) * 0.35f;
                rr(c, cx - bw / 2, top, bw, bh, h * 0.22f,
                        cols[to % cols.length], 0, 0);
                circle(c, cx, top + bh * 0.42f, h * 0.14f, 0xFFFFFFFF);
                break;
            }
            case 8: {
                // 08 聚光追踪：光束扫过深色底栏照亮入口
                rr(c, pad, cy - h * 0.36f, w - pad * 2, h * 0.72f, r,
                        dark ? 0xFF0E1014 : 0xFF1C1E24, 0, 0);
                float beamX = pad + (mid + 0.5f) * slot;
                P.setShader(new LinearGradient(beamX - slot * 1.1f, cy,
                        beamX + slot * 1.1f, cy,
                        new int[]{argb(accent, 0), argb(accent, 0.55f), argb(accent, 0)},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                rr(c, beamX - slot * 1.1f, cy - h * 0.36f, slot * 2.2f, h * 0.72f, r,
                        0, 0, 0);
                P.setShader(null);
                rr(c, cx - slot * 0.32f, cy - h * 0.26f, slot * 0.64f, h * 0.52f,
                        h * 0.26f, argb(accent, 0.35f), 0, 0);
                break;
            }
            case 9: {
                // 09 双岛开合：主按钮拖动两侧底座分开再合拢
                float gap = slot * 0.35f * (float) Math.sin(Math.PI * sat(t));
                float half = (w - pad * 2 - gap) / 2;
                rr(c, pad, cy - h * 0.34f, half, h * 0.68f, r, base2, 0, 0);
                rr(c, w - pad - half, cy - h * 0.34f, half, h * 0.68f, r, base2, 0, 0);
                float mainX = mix(pad + (from + 0.5f) * slot, cx, p);
                rr(c, mainX - slot * 0.42f, cy - h * 0.42f, slot * 0.84f, h * 0.84f,
                        h * 0.42f, accent, 0, 0);
                circle(c, mainX, cy, h * 0.16f, 0xFFFFFFFF);
                break;
            }
            case 10: {
                // 10 墨滴相连：黑色墨滴从上一项拉长到新项并收圆
                float fx = pad + (from + 0.5f) * slot;
                float stretch = (float) Math.sin(Math.PI * sat(t));
                float left = Math.min(fx, cx) - h * 0.32f;
                float right = Math.max(fx, cx) + h * 0.32f;
                float hh = h * (0.64f - 0.24f * stretch);
                rr(c, left, cy - hh / 2, right - left, hh, hh / 2,
                        dark ? 0xFFECEFF1 : 0xFF16181C, 0, 0);
                circle(c, cx, cy, h * 0.2f, accent);
                break;
            }
            default:
                break;
        }
    }
}
