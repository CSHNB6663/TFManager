package com.rootterm.fm;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * 底栏动效绘制器 —— 逐款移植自 xiaxia-motion/xiaxia-motion-library
 * 第 37 期「10 种底部导航 UI」（MIT，/tmp/xxl_nav2/37-nav-*.js）。
 *
 * <p>保留原 JS 的 5 入口设计坐标（中心 X=720, Y=507；底座宽约 1170~1214），
 * 通过统一缩放映射到本机 4 入口底栏：底座撑满真实按钮区，每款按 show(id)
 * 的几何、配色、缓动和状态序列重绘。</p>
 */
public final class NavMotionPainter {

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

    // 与原 JS cfg 一致
    private static final String[] SECTIONS = {"首页", "发现", "消息", "收藏", "我的"};
    private static final float LEAD[] = {0f, 0.586f, 0.685f, 0.718f, 0.798f,
            0.641f, 0.778f, 0.622f, 0.728f, 0.636f, 0.789f};
    private static final int[][] VALUES = {
            {},
            {0, 1, 2, 3, 4, 2},
            {2, 4, 0, 3},
            {3, 0, 4, 1},
            {1, 3, 0, 4},
            {4, 1, 3, 2},
            {2, 3, 1, 2},
            {2, 3, 0, 4},
            {4, 2, 3, 1},
            {1, 4, 1, 3, 0, 2},
            {2, 0, 4, 1}
    };

    private static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint TP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path PATH = new Path();
    private static final Matrix M = new Matrix();
    private static final RectF R = new RectF();

    private static final int WHITE = 0xFFFFFFFF;
    private static final int BLACK = 0xFF151619;
    private static final int RED = 0xFFED4A2E;
    private static final int INK = 0xFF191A1E;

    private NavMotionPainter() {
    }

    // ------------------------------------------------------------ 数学 / 颜色

    private static float sat(float t) {
        return t < 0 ? 0 : (t > 1 ? 1 : t);
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float intv(float a, float b, float t) {
        return sat((t - a) / (b - a));
    }

    private static float sm(float a, float b, float t) {
        float u = intv(a, b, t);
        return u * u * (3 - 2 * u);
    }

    private static float ease(float t) {
        return sm(0, 1, t);
    }

    private static float out(float t) {
        float u = 1 - sat(t);
        return 1 - u * u * u;
    }

    private static float wave(float t, float w, float d) {
        return t < 0 ? 0 : (float) (Math.sin(w * t) * Math.exp(-d * t));
    }

    private static float bump(float t, float mid, float lo, float hi) {
        float w = t < mid ? lo : hi;
        float q = (t - mid) / w;
        return (float) Math.exp(-q * q);
    }

    private static float mod(float n, float v) {
        return ((n % v) + v) % v;
    }

    private static int argb(int col, float a) {
        return ((int) (sat(a) * 255) << 24) | (col & 0x00FFFFFF);
    }

    private static int blend(int a, int b, float u) {
        u = sat(u);
        int r = (int) mix((a >> 16) & 255, (b >> 16) & 255, u);
        int g = (int) mix((a >> 8) & 255, (b >> 8) & 255, u);
        int bl = (int) mix(a & 255, b & 255, u);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private static int hex(String s) {
        return (int) Long.parseLong(s.substring(1), 16);
    }

    // ------------------------------------------------------------ 画布原语

    private static void shader(Shader s) {
        P.setShader(s);
        P.setColor(0xFFFFFFFF);
    }

    private static void noShader() {
        P.setShader(null);
    }

    private static float[] stops(float[] pos, int[] cols) {
        return pos; // 辅助：下面 paintGradient 直接用
    }

    private static LinearGradient lin(float x, float y, float a, float b,
                                       float[] pos, int[] cols) {
        return new LinearGradient(x, y, a, b, cols, pos, Shader.TileMode.CLAMP);
    }

    private static LinearGradient vy(float y, float Y, float[] pos, int[] cols) {
        return lin(0, y, 0, Y, pos, cols);
    }

    private static LinearGradient vx(float x, float X, float[] pos, int[] cols) {
        return lin(x, 0, X, 0, pos, cols);
    }

    private static RadialGradient rad(float x, float y, float r,
                                      float[] pos, int[] cols) {
        return new RadialGradient(x, y, Math.max(0.001f, r), cols, pos, Shader.TileMode.CLAMP);
    }

    private static void rrPath(float x, float y, float w, float h, float r) {
        PATH.reset();
        R.set(x, y, x + w, y + h);
        PATH.addRoundRect(R, r, r, Path.Direction.CW);
    }

    private static Shader sh(Object o) {
        if (o == null) return null;
        if (o instanceof Shader) return (Shader) o;
        int col = ((Integer) o).intValue();
        return new LinearGradient(0, 0, 0, 0, new int[]{col, col},
                null, Shader.TileMode.CLAMP);
    }

    private static void rr(Canvas c, float x, float y, float w, float h, float r,
                           Object f, Object k, float lw) {
        if (w <= 0 || h <= 0) return;
        rrPath(x, y, w, h, r);
        Shader fs = sh(f);
        if (fs != null) {
            shader(fs);
            P.setStyle(Paint.Style.FILL);
            c.drawPath(PATH, P);
            noShader();
        }
        Shader ks = sh(k);
        if (ks != null && lw > 0) {
            P.setStyle(Paint.Style.STROKE);
            P.setStrokeWidth(lw);
            shader(ks);
            c.drawPath(PATH, P);
            noShader();
        }
    }

    private static void dot(Canvas c, float x, float y, float r,
                            Object f, Object k, float lw) {
        if (r <= 0) return;
        Shader fs = sh(f);
        if (fs != null) {
            shader(fs);
            P.setStyle(Paint.Style.FILL);
            c.drawCircle(x, y, r, P);
            noShader();
        }
        Shader ks = sh(k);
        if (ks != null && lw > 0) {
            P.setStyle(Paint.Style.STROKE);
            P.setStrokeWidth(lw);
            shader(ks);
            c.drawCircle(x, y, r, P);
            noShader();
        }
    }

    private static void stroke(Canvas c, float x, float y, float x1, float y1,
                               int col, float w) {
        P.setStyle(Paint.Style.STROKE);
        P.setShader(null);
        P.setColor(col);
        P.setStrokeWidth(w);
        c.drawLine(x, y, x1, y1, P);
    }

    private static void poly(Canvas c, float[] pts, Shader f, Integer k, float lw) {
        PATH.reset();
        PATH.moveTo(pts[0], pts[1]);
        for (int i = 2; i < pts.length; i += 2) PATH.lineTo(pts[i], pts[i + 1]);
        PATH.close();
        if (f != null) {
            shader(f);
            P.setStyle(Paint.Style.FILL);
            c.drawPath(PATH, P);
            noShader();
        }
        if (k != null && lw > 0) {
            P.setStyle(Paint.Style.STROKE);
            P.setShader(null);
            P.setColor(k);
            P.setStrokeWidth(lw);
            c.drawPath(PATH, P);
        }
    }

    private static void clip(Canvas c, float x, float y, float w, float h, float r) {
        rrPath(x, y, w, h, r);
        c.clipPath(PATH);
    }

    private static void glow(Canvas c, float x, float y, float w, float h, int col, float a) {
        if (w < 1 || h < 1 || a < .002f) return;
        c.save();
        c.translate(x, y);
        c.scale(w, h);
        int[] cs = {argb(col, a), argb(col, a * .53f), argb(col, a * .135f), argb(col, 0)};
        float[] ps = {0f, .34f, .7f, 1f};
        P.setShader(new RadialGradient(0, 0, 1, cs, ps, Shader.TileMode.CLAMP));
        P.setStyle(Paint.Style.FILL);
        c.drawRect(-1, -1, 2, 2, P);
        noShader();
        c.restore();
    }

    private static void txt(Canvas c, String text, float x, float y, float sz,
                            int color, float alpha) {
        if (alpha <= .01f) return;
        TP.setShader(null);
        TP.setStyle(Paint.Style.FILL);
        TP.setColor(argb(color, alpha));
        TP.setTextSize(sz);
        TP.setTextAlign(Paint.Align.CENTER);
        TP.setTypeface(android.graphics.Typeface.DEFAULT);
        float[] fm = new float[3];
        // 近似 baseline：使用 FontMetrics
        android.graphics.Paint.FontMetrics metrics = TP.getFontMetrics();
        float base = y - (metrics.ascent + metrics.descent) / 2f;
        c.drawText(text, x, base, TP);
    }

    private static void group(Canvas c, float x, float y, float s, float r, float sy) {
        c.translate(x, y);
        if (r != 0) c.rotate((float) (r * 180 / Math.PI));
        c.scale(s, sy);
    }

    private static void op(Canvas c, float a) {
        // 简化：在调用点把 alpha 乘到颜色里；这里仅作 save 占位
        c.save();
        sAlpha *= sat(a);
    }

    private static float sAlpha = 1f;

    private static void endOp(Canvas c) {
        c.restore();
        sAlpha = 1f;
    }

    private static void rrA(Canvas c, float x, float y, float w, float h, float r,
                            int fill, int stroke, float lw) {
        rr(c, x, y, w, h, r, argb(fill, sAlpha),
                stroke == 0 ? null : argb(stroke, sAlpha), lw);
    }

    private static void focus(Canvas c, float x, float y, float t, float r, int col, float amp) {
        if (t < -.19f || t > .517f) return;
        float fade = sm(-.19f, -.02f, t) * (1 - sm(.02f, .49f, t)) * amp;
        float u = out(intv(-.032f, .57f, t));
        float rad = (.63f + u * .81f) * r;
        dot(c, x, y, rad, argb(col, fade * .078f * (1 - u)),
                argb(col, fade * .44f * (1 - u)), 4.5f - 2 * u);
    }

    // ------------------------------------------------------------ 原 JS 的 glyph

    private static void rrpoly(Canvas c, float[][] points, float[] radii,
                               int fill, int stroke, float lw) {
        int n = points.length;
        PATH.reset();
        for (int i = 0; i < n; i++) {
            float[] a = points[(i + n - 1) % n];
            float[] p = points[i];
            float[] b = points[(i + 1) % n];
            float d1 = (float) Math.hypot(a[0] - p[0], a[1] - p[1]);
            float d2 = (float) Math.hypot(b[0] - p[0], b[1] - p[1]);
            float l = Math.min(radii[i], Math.min(d1 * .47f, d2 * .47f));
            float ax = p[0] + (a[0] - p[0]) / Math.max(.01f, d1) * l;
            float ay = p[1] + (a[1] - p[1]) / Math.max(.01f, d1) * l;
            float bx = p[0] + (b[0] - p[0]) / Math.max(.01f, d2) * l;
            float by = p[1] + (b[1] - p[1]) / Math.max(.01f, d2) * l;
            if (i == 0) PATH.moveTo(ax, ay);
            else PATH.lineTo(ax, ay);
            PATH.quadTo(p[0], p[1], bx, by);
        }
        PATH.close();
        if (fill != 0) {
            P.setShader(null);
            P.setStyle(Paint.Style.FILL);
            P.setColor(argb(fill, sAlpha));
            c.drawPath(PATH, P);
        }
        if (stroke != 0 && lw > 0) {
            P.setStyle(Paint.Style.STROKE);
            P.setColor(argb(stroke, sAlpha));
            P.setStrokeWidth(lw);
            c.drawPath(PATH, P);
        }
    }

    private static void glyph(Canvas c, int n, float x, float y, float size,
                              int col, float k, float hit, float time) {
        c.save();
        group(c, x, y, size / 100f, 0, size / 100f);
        float thick = 7.7f + 1.5f * k;
        int strokeCol = argb(col, sAlpha);
        P.setStyle(Paint.Style.STROKE);
        P.setStrokeWidth(thick);
        P.setColor(strokeCol);
        P.setShader(null);
        if (n == 0) {
            float rise = 6 * k + 6 * hit;
            float[][] pts = {{-37, -8}, {0, -39 - rise}, {37, -8}, {37, 35},
                    {10, 35}, {10, 8}, {-10, 8}, {-10, 35}, {-37, 35}};
            float[] rad = {9, 9, 9, 5, 9, 9, 9, 13, 5};
            rrpoly(c, pts, rad, 0, strokeCol, thick);
            if (k > .04f) stroke(c, -3, 34, 3, 34, argb(col, k * sAlpha), thick * .78f);
        } else if (n == 1) {
            c.save();
            c.rotate((float) ((-.89 + .37 * k + .42 * hit) * 180 / Math.PI));
            float[][] pts = {{0, -28}, {13, 0}, {0, 28}, {-13, 0}};
            rrpoly(c, pts, new float[]{3.7f, 3.7f, 3.7f, 3.7f}, strokeCol, 0, 0);
            dot(c, 0, 0, 4.7f, strokeCol, 0, 0);
            c.restore();
            P.setStyle(Paint.Style.STROKE);
            P.setStrokeWidth(thick);
            P.setColor(strokeCol);
            c.drawCircle(0, 0, 39, P);
        } else if (n == 2) {
            PATH.reset();
            PATH.moveTo(-18, -35);
            PATH.lineTo(18, -35);
            PATH.quadTo(40, -35, 40, -13);
            PATH.lineTo(40, 7);
            PATH.quadTo(40, 29, 18, 29);
            PATH.lineTo(0, 29);
            PATH.lineTo(-21, 42);
            PATH.quadTo(-26, 44, -25, 37);
            PATH.lineTo(-24, 28);
            PATH.quadTo(-40, 25, -40, 7);
            PATH.lineTo(-40, -14);
            PATH.quadTo(-40, -35, -18, -35);
            PATH.close();
            P.setStyle(Paint.Style.STROKE);
            P.setColor(strokeCol);
            P.setStrokeWidth(thick);
            c.drawPath(PATH, P);
            for (int j = 0; j < 3; j++) {
                dot(c, (j - 1) * 18,
                        -2 - 6.1f * hit * (float) Math.cos(j * 1.31)
                                - 1.3f * k * (float) Math.sin(time * 8 + j * 2.31),
                        4.6f + .71f * k, strokeCol, 0, 0);
            }
        } else if (n == 3) {
            float h = 16 - 6 * k + 6 * hit;
            float[][] pts = {{-31, -38}, {31, -38}, {31, 40}, {0, h}, {-31, 40}};
            rrpoly(c, pts, new float[]{11, 11, 11, 4, 11}, 0, strokeCol, thick);
            if (k > .01f) stroke(c, -13 * k, -17, 13 * k, -17,
                    argb(col, k * sAlpha), thick * .75f);
        } else {
            dot(c, 0, -18 + 5 * hit, 19, 0, strokeCol, thick);
            PATH.reset();
            PATH.moveTo(-35, 36);
            PATH.cubicTo(-35, 19, -21, 10, 0, 10);
            PATH.cubicTo(22, 10, 35, 19, 35, 36);
            PATH.quadTo(35, 39, 31, 39);
            PATH.lineTo(-31, 39);
            PATH.quadTo(-35, 39, -35, 36);
            PATH.close();
            P.setStyle(Paint.Style.STROKE);
            P.setColor(strokeCol);
            P.setStrokeWidth(thick);
            c.drawPath(PATH, P);
        }
        c.restore();
    }

    // ------------------------------------------------------------ navBase / navState

    private static void navBase(Canvas c, float x, float y, float w, float h, float r, int darkFlag) {
        boolean dark = darkFlag != 0;
        int a = dark ? hex("#131519") : hex("#ffffff");
        int b = dark ? hex("#212328") : hex("#f6f7f8");
        glow(c, x, y + h * .49f + 16, w * .62f, h * .51f,
                dark ? hex("#020406") : hex("#1f2f4d"), dark ? .48f : .16f);
        glow(c, 0, 10, w * .7f, 42, dark ? hex("#00000048") : hex("#1f30541a"), 1f);
        rr(c, x - w / 2, y - h / 2, w, h, r,
                vy(y - h / 2, y + h / 2, new float[]{0, 1}, new int[]{a, b}),
                vy(y - h / 2, y + h / 2, new float[]{0, 1},
                        new int[]{argb(WHITE, dark ? .26f : .93f), argb(dark ? WHITE : BLACK, .063f)}),
                2.7f);
    }

    private static final class State {
        float v, u, h, ring, hit, speed, flow, tap;
        int first, last, fromIdx;

        float fromIndex() { return fromIdx; }
    }

    private static State navState(int style, float b) {
        State s = new State();
        int[] vals = VALUES[style];
        int n = vals.length - 1;
        float lead = LEAD[style];
        int k = Math.min(n, Math.max(1, (int) Math.floor(b + lead)));
        int f = k - 1;
        float h = b - k;
        float hh = intv(-lead, 0, h);
        float u = ease(hh);
        s.v = mix(vals[f], vals[k], u);
        float step = vals[k] - vals[f];
        float dir = Math.signum(step);
        float past = k > 1 && h < -.37f ? h + 1 : h;
        s.h = past;
        s.hit = bump(past, 0, .126f, .096f);
        s.ring = wave(past, 13, 5.6f);
        s.u = u;
        s.flow = (float) Math.sin(hh * Math.PI);
        s.speed = dir * s.flow;
        s.fromIdx = vals[Math.max(0, f - 1)];
        s.first = (int) Math.round(s.v);
        s.last = k;
        s.tap = vals[k];
        return s;
    }

    private static float weight(State s, int j) {
        return (s.first == j ? 1 - s.u : 0) + (s.last == j ? s.u : 0);
    }

    private static float bounce(State s, int j) {
        return s.tap == j ? s.ring : 0;
    }

    private static float hot(float z, float n, float eps) {
        return 1 - sm(0, eps, Math.abs(z - n));
    }

    // ------------------------------------------------------------ 10 款 show()

    private static void showLabel(Canvas c, float b) { // 01
        State s = navState(1, b);
        float k = s.ring, l = -561;
        navBase(c, 0, 0, 1166, 228, 116, 0);
        float[] slotX = new float[5];
        float[] slotU = new float[5];
        float x = l;
        for (int j = 0; j < 5; j++) {
            float u = weight(s, j);
            float w = 186 + 192 * u;
            slotX[j] = x + w * .5f;
            slotU[j] = u;
            x += w;
        }
        float cx = (-372 + 186 * s.v + 11 * dirOf(s) * k) * 4f / 5f;
        float w = 351 + 37 * s.flow + 27 * k;
        LinearGradient g = lin(cx - w / 2, -76, cx + w / 2, 76,
                new float[]{0, 1}, new int[]{hex("#31343a"), hex("#0d0f12")});
        rr(c, cx - w / 2, -85, w, 170, 85, g, null, 0);
        for (int pass = 0; pass < 2; pass++) {
            if (pass == 1) {
                c.save();
                clip(c, cx - w / 2, -85, w, 170, 85);
            }
            for (int j = 0; j < 5; j++) {
                float u = slotU[j];
                float wob = bounce(s, j);
                float px = slotX[j] * 4f / 5f - 82 * u;
                int col = pass == 0 ? hex("#343843") : WHITE;
                glyph(c, j, px, -7 * wob, 96 + 4 * u + 6 * wob, col, u, wob, b * 60 / 128f);
                if (pass == 1) txt(c, SECTIONS[j], Math.min(cx + w * .30f, px + 69), 1, 59, col, sm(.765f, .979f, u));
            }
            if (pass == 1) c.restore();
        }
        focus(c, (-372 + 186 * s.tap - 82) * 4f / 5f, 0, s.h, 73, WHITE, .51f);
    }

    private static float dirOf(State s) {
        return s.speed >= 0 ? 1 : -1;
    }

    private static void showIsland(Canvas c, float b) { // 02
        State s = navState(2, b);
        int mint = hex("#9effcf");
        float x = (s.v - 2) * 207 + 5 * s.ring * dirOf(s);
        float y = -78 - 51 * s.flow - 16 * s.ring;
        float top = -58, bottom = 156;
        int chosen = s.u < .5f ? s.first : s.last;
        glow(c, 0, bottom, 716, 100, hex("#030e0f"), .53f);
        float wid = 132 - 46 * sm(307, 435, Math.abs(x)), d = wid * .68f;
        PATH.reset();
        PATH.moveTo(-578, 83);
        PATH.lineTo(-578, top + 65);
        PATH.quadTo(-578, top, -504, top);
        PATH.lineTo(x - wid, top);
        PATH.cubicTo(x - d, top, x - d, 55, x, 55);
        PATH.cubicTo(x + d, 55, x + d, top, x + wid, top);
        PATH.lineTo(509, top);
        PATH.quadTo(578, top, 578, 11);
        PATH.lineTo(578, 84);
        PATH.quadTo(578, bottom, 507, bottom);
        PATH.lineTo(-506, bottom);
        PATH.quadTo(-578, bottom, -578, 83);
        PATH.close();
        shader(vy(-58, 166, new float[]{0, 1}, new int[]{hex("#344f4e"), hex("#1a3335")}));
        P.setStyle(Paint.Style.FILL);
        c.drawPath(PATH, P);
        noShader();
        P.setStyle(Paint.Style.STROKE);
        P.setStrokeWidth(3);
        P.setShader(vy(-58, 156, new float[]{0, 1},
                new int[]{hex("#ffffff5f"), hex("#4a6c6c")}));
        c.drawPath(PATH, P);
        noShader();
        for (int j = 0; j < 5; j++) {
            float xx = (j - 2) * 207;
            float u = hot(xx, x, 131);
            float a = (j == chosen ? 0 : 1 - u) * sAlpha;
            if (a > .01f) {
                sAlpha = a;
                glyph(c, j, xx, 49 - 68 * u, 88, hex("#c4d5d1"), 0, 0, b);
            }
            txt(c, SECTIONS[j], xx, 101, 47, mint, sm(.69f, .96f, weight(s, j)));
        }
        sAlpha = 1f;
        glow(c, x, y + 24, 205, 192, hex("#6dffbd"), .182f);
        c.save();
        group(c, x, y, 1 - .047f * s.hit + .046f * s.ring, 0, 1 - .047f * s.hit + .046f * s.ring);
        dot(c, 0, 7, 102, hex("#163639"), null, 0);
        dot(c, 0, 0, 101, lin(-54, -109, 58, 104, new float[]{0, .5f, 1},
                new int[]{hex("#d6ffe9"), hex("#82eeca"), hex("#51c59e")}), hex("#c1fee6"), 3.4f);
        c.save();
        group(c, 0, 0, 1, -.118f * s.speed, 1);
        glyph(c, chosen, 0, 0, 102, hex("#0a342e"), 1, s.ring, b);
        c.restore();
        c.restore();
        focus(c, x, y, s.h, 114, mint, .84f);
    }

    private static void showSpring(Canvas c, float b) { // 03
        State s = navState(3, b);
        float x = (s.v - 2) * 228;
        float lift = 45 * (float) Math.sin(Math.PI * s.u);
        float drop = 24 * wave(s.h + .02f, 15, 5.01f) + 15 * s.hit;
        navBase(c, 0, 0, 1198, 288, 66, 0);
        for (int j = 0; j < 5; j++) {
            float u = weight(s, j), w = bounce(s, j), x0 = (j - 2) * 228;
            glyph(c, j, x0, -13 - 48 * u + 7.4f * w, 97 + 9 * u,
                    blend(hex("#2f2a28"), RED, u), u, w, b);
            txt(c, SECTIONS[j], x0, 32 + 12 * (1 - u), 45, RED, sm(.712f, .962f, u));
        }
        for (int m = 0; m < 2; m++) {
            PATH.reset();
            for (int n = 0; n <= 80; n++) {
                float a = -544 + n * 1088 / 80f;
                float d = Math.abs(a - x);
                float y = 111 + drop * (float) Math.exp(-((d / 141) * (d / 141)))
                        - lift * .65f * (float) Math.exp(-((d / 185) * (d / 185)))
                        + wave(s.h - d / 931, 19, 6.5f) * 11.2f;
                if (n == 0) PATH.moveTo(a, y); else PATH.lineTo(a, y);
            }
            P.setStyle(Paint.Style.STROKE);
            noShader();
            P.setStrokeWidth(m == 0 ? 5.4f : 7.5f);
            if (m == 0) P.setColor(hex("#f0c9bc"));
            else P.setShader(vx(x - 169, x + 169, new float[]{0, .34f, .66f, 1},
                    new int[]{argb(RED, 0), RED, RED, argb(RED, 0)}));
            c.drawPath(PATH, P);
            noShader();
        }
        float d = Math.abs(x - x);
        float y = 111 + drop - lift * .65f + wave(s.h, 19, 6.5f) * 11.2f - 14 - .52f * lift;
        dot(c, x, y, 17 + 4 * s.hit, RED, WHITE, 4.5f);
        dot(c, -544, 111, 6, hex("#e2b7a9"), null, 0);
        dot(c, 544, 111, 6, hex("#e2b7a9"), null, 0);
    }

    private static void showLens(Canvas c, float b) { // 04
        State s = navState(4, b);
        float x = (s.v - 2) * 224 + 11 * dirOf(s) * s.ring;
        float l = -601, top = -128;
        glow(c, 0, 142, 785, 115, hex("#010724"), .282f);
        rr(c, l, top, 1202, 263, 134, lin(-509, -107, 489, 143,
                        new float[]{0, .35f, .68f, 1},
                        new int[]{hex("#c9eaff4f"), hex("#fafbff22"),
                                hex("#6598fe3b"), hex("#dfddff50")}),
                lin(-620, -84, 603, 99, new float[]{0, .25f, .5f, .75f, 1},
                        new int[]{hex("#effaffc8"), hex("#95a6e356"), hex("#ffffffd1"),
                                hex("#cceeff6c"), hex("#ffffffb0")}), 3.4f);
        rr(c, l + 5, top + 6, 1192, 250, 126, null,
                vy(-130, 132, new float[]{0, .5f, 1},
                        new int[]{hex("#ffffff47"), Color.TRANSPARENT, hex("#ffffff44")}), 2);
        for (int j = 0; j < 5; j++) {
            float xx = (j - 2) * 224;
            float k = sm(129, 194, Math.abs(xx - x));
            float a = (j == (int) Math.round(s.v) ? 0 : k) * sAlpha;
            if (a > .01f) {
                sAlpha = a;
                glyph(c, j, xx, 2, 96, hex("#eff5ff"), 0, 0, b);
            }
        }
        sAlpha = 1f;
        int id = (int) Math.round(s.v);
        float w = 116 + 22 * s.flow;
        c.save();
        group(c, x, 0, 1 - .052f * s.hit + .044f * s.ring, 0,
                1 - .052f * s.hit + .044f * s.ring);
        dot(c, 3, 11, 118, hex("#01092a3a"), null, 0);
        c.save();
        group(c, 0, 0, w / 116, 0, (w / 116) * (1 - .065f * s.flow));
        dot(c, 0, 1, 115, rad(-46, -39, 174, new float[]{0, .38f, .72f, 1},
                new int[]{hex("#f7ffff"), hex("#cfe6ff"), hex("#a6c9ff"), hex("#f2fbff")}), null, 0);
        c.restore();
        c.save();
        group(c, 0, -2, 1 - .102f * s.flow, -.094f * s.speed, 1 - .102f * s.flow);
        glyph(c, id, 0, 0, 129, hex("#142d58"), 1, s.ring, b);
        c.restore();
        glow(c, -32, -91, 56, 9, WHITE, .8f);
        c.restore();
        focus(c, x, 0, s.h, 124, WHITE, .72f);
    }

    private static void showFlip(Canvas c, float b) { // 05
        State s = navState(5, b);
        glow(c, 0, 153, 693, 136, hex("#614a2b"), .23f);
        rr(c, -587, -152, 1174, 317, 61, hex("#8d8273"), null, 0);
        rr(c, -587, -164, 1174, 319, 61,
                lin(-588, -150, 588, 169, new float[]{0, .5f, 1},
                        new int[]{hex("#fffef5"), hex("#f1ebdf"), hex("#c9bca3")}),
                hex("#f9f7f1"), 3);
        rr(c, -573, -149, 1146, 286, 49, hex("#2b2a28"), null, 0);
        for (int j = 0; j < 5; j++) {
            float x = (j - 2) * 226;
            float u = weight(s, j);
            float a = (float) (Math.PI * u);
            float sy = Math.abs((float) Math.cos(a));
            float lift = (float) Math.sin(a);
            boolean on = u > .5f;
            int fg = on ? hex("#29271f") : hex("#474540");
            rr(c, x - 108, -137, 216, 264, 17,
                    vy(-137, 127, new float[]{0, .5f, 1},
                            new int[]{hex("#423d33"), hex("#211e19"), hex("#443f37")}), null, 0);
            stroke(c, x - 103, -4, x + 103, -4, hex("#8e806b"), 9);
            for (int d = -1; d <= 1; d += 2) {
                rr(c, x + 97 * d - 6, -22, 12, 37, 5,
                        vy(-27, 18, new float[]{0, .5f, 1},
                                new int[]{hex("#c2b9a3"), hex("#69645a"), hex("#c2b9a3")}), null, 0);
            }
            rr(c, x - 108, -7 - 132 * sy, 216, 16 + 260 * sy, 16,
                    vy(-137, 137, new float[]{0, .5f, 1},
                            new int[]{hex("#ad9b7b"), hex("#dbceae"), hex("#8b7a5f")}), null, 0);
            c.save();
            group(c, x, -6 - 9 * bounce(s, j), 1, 0, sy);
            rr(c, -108, -132, 216, 264, 17,
                    vy(-134, 132, new float[]{0, 1},
                            new int[]{on ? hex("#ffdf88") : hex("#fffdf6"),
                                    on ? hex("#f2b940") : hex("#e3ded3")}),
                    on ? hex("#ffeca7") : WHITE, 3);
            if (on) {
                glyph(c, j, 0, -32, 99, fg, 1, bounce(s, j), b);
                txt(c, SECTIONS[j], 0, 67, 44, fg, 1);
            } else {
                glyph(c, j, 0, 0, 90, fg, 0, 0, b);
            }
            rr(c, -108, -132, 216, 264, 17,
                    vy(-132, 132, new float[]{0, 1},
                            new int[]{argb(hex("#392e20"), lift * .44f), argb(WHITE, .27f * lift)}),
                    null, 0);
            c.restore();
        }
    }

    private static float cyclic(float v) {
        return mod(v + 2.5f, 5) - 2.5f;
    }

    private static float railX(float a) {
        return 241 * a - 4.1f * a * a * a;
    }

    private static void showOrbit(Canvas c, float b) { // 06
        State s = navState(6, b);
        float active = s.v + .073f * dirOf(s) * s.ring;
        navBase(c, 0, 9, 1184, 277, 139, 1);
        rr(c, -577, -114, 1154, 246, 123,
                vx(-577, 577, new float[]{0, .25f, .5f, .75f, 1},
                        new int[]{hex("#101016"), hex("#23202d"), hex("#272431"),
                                hex("#1e1c25"), hex("#101016")}),
                hex("#b29cd430"), 2.5f);
        glow(c, 0, 35, 365, 251, hex("#aa86ff"), .17f);
        c.save();
        clip(c, -575, -111, 1150, 239, 126);
        float w = 209 + 96 * s.flow;
        rr(c, -w / 2, -101, w, 217, 69,
                lin(-101, -86, 105, 106, new float[]{0, 1},
                        new int[]{hex("#f2eaff"), hex("#c3acfc")}), WHITE, 2.4f);
        for (int j = 0; j < 5; j++) {
            float a = cyclic(j - active), z = Math.abs(a);
            float x = railX(a) * (1 - .37f * s.flow * (1 - sm(.5f, 1.37f, z)));
            float k = hot(z, 0, .807f);
            float sz = 97 - 11 * z;
            float alpha = (1 - sm(1.91f, 2.455f, z)) * (1 - .15f * z);
            if (alpha < .01f) continue;
            c.save();
            group(c, x, 6 + 4 * z, 1 - .098f * z, 0, 1 - .065f * z);
            boolean inner = Math.abs(x) < w * .5f - 54;
            float on = sm(.38f, .85f, weight(s, j));
            int inkCol = inner ? hex("#2d1d49") : hex("#e0dcf2");
            sAlpha = alpha;
            glyph(c, j, 0, -32 * k * on, sz, inkCol, k, bounce(s, j), b);
            txt(c, SECTIONS[j], 0, 61, 41, inkCol, sm(.61f, .969f, k) * on);
            sAlpha = 1f;
            c.restore();
        }
        rr(c, -575, -113, 1150, 247, 112, null,
                vy(-112, 134, new float[]{0, .5f, 1},
                        new int[]{hex("#a587ff1a"), Color.TRANSPARENT, hex("#00000032")}), 0);
        c.restore();
        int accent = hex("#d6c6ff");
        for (int j = 0; j < 5; j++) {
            float a = hot(s.v, j, 1);
            float dw = 10 + 27 * a;
            rr(c, (j - 2) * 43 - dw * .5f, 199, dw, 10, 5, blend(hex("#6f657e"), accent, a), null, 0);
        }
    }

    private static void showBookmark(Canvas c, float b) { // 07
        State s = navState(7, b);
        int[] cols = {hex("#9fcaba"), hex("#ecc28f"), hex("#97b6eb"),
                hex("#ed9a86"), hex("#c1aae3")};
        Shader sleeve = vy(74, 227, new float[]{0, 1},
                new int[]{hex("#fbfbf6"), hex("#e9e9de")});
        glow(c, 0, 209, 666, 107, hex("#222826"), .205f);
        rr(c, -573, -66, 1146, 271, 55, hex("#9b9d94"), hex("#d7d9ce"), 3);
        rr(c, -562, -52, 1124, 198, 51, hex("#65675f"), null, 0);
        for (int j = 0; j < 5; j++) {
            float x = (j - 2) * 219;
            float k = weight(s, j);
            float h = k * 137 + 28 * bounce(s, j) + 9 * s.flow * hot(j, s.v, 1.44f);
            c.save();
            group(c, x, -111 - h, 1, (j - 2) * .012f * k, 1);
            rr(c, -104, 6, 208, 318, 36, blend(cols[j], BLACK, .34f), null, 0);
            rr(c, -104, 0, 208, 313, 36,
                    vy(0, 314, new float[]{0, .5f, 1},
                            new int[]{blend(cols[j], WHITE, .173f), cols[j],
                                    blend(cols[j], BLACK, .21f)}),
                    hex("#ffffffa2"), 2.7f);
            rr(c, -40, 19, 80, 7, 3.5f, hex("#222b3445"), null, 0);
            glyph(c, j, 0, 101, 89, hex("#1f2929"), k, bounce(s, j), b);
            txt(c, SECTIONS[j], 0, 202, 47, hex("#1c292c"), 1);
            stroke(c, -54, 254, 54, 254, hex("#17212535"), 3.1f);
            c.restore();
        }
        glow(c, 0, -4, 620, 34, hex("#252a2b30"), 1f);
        rr(c, -577, 67, 1154, 151, 55, sleeve, hex("#fffef7"), 3);
        rr(c, -73, 133, 146, 18, 9, hex("#b8bab1"), WHITE, 3);
        rr(c, -70, 135, 140, 11, 5.5f, hex("#6b706a"), null, 0);
    }

    private static void showSpotlight(Canvas c, float b) { // 08
        State s = navState(8, b);
        float xx = (s.v - 2) * 227;
        float x = xx + 7 * s.ring * dirOf(s);
        int light = hex("#c4caff");
        float top = -121;
        glow(c, 0, 146, 727, 193, hex("#040406"), .455f);
        rr(c, -607, top, 1214, 269, 72, hex("#0c0f17"), null, 0);
        rr(c, -607, top - 13, 1214, 268, 72,
                vy(-128, 139, new float[]{0, 1}, new int[]{hex("#22242c"), hex("#101116")}),
                hex("#4e5058"), 2.5f);
        c.save();
        clip(c, -606, top - 12, 1212, 265, 72);
        float end = x - 70 * s.speed;
        glow(c, x, -129, 287, 119, hex("#b7baff"), .66f);
        Shader color = vy(-129, 116, new float[]{0, .5f, 1},
                new int[]{hex("#a5b6ff87"), hex("#96a4ff37"), hex("#919bff03")});
        poly(c, new float[]{x - 76, -133, x + 76, -133,
                end + 164, 123, end - 164, 123}, color, null, 0);
        glow(c, end, -32, 172, 219, hex("#99b1ff"), .288f);
        for (int j = 0; j < 5; j++) {
            float z = (j - 2) * 227;
            float k = hot(z, xx, 163);
            float a = bounce(s, j), lift = weight(s, j);
            if (k > .31f) glow(c, z, -24, 157, 112, hex("#a295ff"), k * .16f);
            glyph(c, j, z, -26 * lift - 14 * a, 92 + 11 * lift,
                    blend(hex("#a1a4b1"), WHITE, k), k, a, b);
            txt(c, SECTIONS[j], z, 68, 48, light, sm(.48f, .957f, k) * sm(.59f, .9f, lift));
        }
        c.restore();
        float width = 139 + 42 * s.flow - 18 * s.hit;
        glow(c, x, top - 8, 183, 46, hex("#9daaff"), .82f);
        rr(c, x - width / 2, top - 19, width, 14, 7, hex("#e4ecff"), light, 2);
    }

    private static void showSplit(Canvas c, float b) { // 09
        State s = navState(9, b);
        float v = s.v;
        float left = -600, right = 600;
        float width = 126 + 12 * s.flow;
        float cx = (v - 2) * 246;
        int id = s.u < .5f ? s.first : s.last;
        if (cx - width - left >= 4) {
            navBase(c, (left + cx - width) / 2, 12, cx - width - left, 229,
                    Math.min(116, (cx - width - left) / 2), 0);
        }
        if (right - (cx + width) >= 4) {
            navBase(c, (cx + width + right) / 2, 12, right - cx - width, 229,
                    Math.min(116, (right - cx - width) / 2), 0);
        }
        for (int j = 0; j < 5; j++) {
            float x = (j - 2) * 246;
            float u = sm(width + 53, width + 102, Math.abs(x - cx));
            float a = (j == id ? 0 : u) * sAlpha;
            if (a > .01f) {
                sAlpha = a;
                glyph(c, j, x, 12, 94, hex("#293757"), 0, 0, b);
            }
        }
        sAlpha = 1f;
        float r = 116 + 5 * s.ring - 6 * s.hit;
        float y = -12 - 65 * s.flow - 8 * s.ring;
        glow(c, cx, 118, 201, 79, hex("#244da2"), .309f);
        c.save();
        group(c, cx, y, 1 + .119f * s.flow, -.12f * s.speed, 1 + .119f * s.flow);
        dot(c, 0, 4, r, hex("#183d96"), null, 0);
        dot(c, 0, 0, r, lin(-63, -113, 77, 103, new float[]{0, .5f, 1},
                new int[]{hex("#5d9cff"), hex("#235de1"), hex("#2640b6")}), hex("#5389fb"), 3.2f);
        P.setStyle(Paint.Style.STROKE);
        P.setStrokeWidth(2.5f);
        P.setColor(hex("#9dc2ff"));
        P.setShader(null);
        P.setAlpha((int) (255 * sAlpha));
        c.drawArc(new RectF(-(r - 6), -(r - 6), r - 6, r - 6), (float) (3.8 * 180 / Math.PI),
                (float) ((5.006 - 3.8) * 180 / Math.PI), true, P);
        P.setAlpha(255);
        float turn = Math.abs((float) Math.cos(Math.PI * sm(.249f, .745f, s.u)));
        c.save();
        group(c, 0, 0, .032f + .968f * turn, 0, (1 - .053f * s.flow) * (.032f + .968f * turn));
        glyph(c, id, 0, 0, 109, WHITE, 1, s.ring, b);
        c.restore();
        c.restore();
        focus(c, cx, y, s.h, 121, hex("#2e68dc"), 1f);
    }

    private static void showInk(Canvas c, float b) { // 10
        State s = navState(10, b);
        float a = s.fromIndex(), f = s.last;
        navBase(c, 0, 0, 1184, 241, 121, 0);
        float u = s.u;
        float d = Math.signum(f - a);
        float trail = u <= 0 ? 0 : sm(.304f, 1, u);
        float nose = sm(0, .764f, u);
        float x1 = (mix(a, f, trail) - 2) * 228;
        float x2 = (mix(a, f, nose) - 2) * 228;
        float r = 98;
        float w = Math.abs(x2 - x1), lo = Math.min(x1, x2), hi = Math.max(x1, x2);
        float z = (float) Math.sin(Math.PI * u);
        float rL = 98 - 25 * z + (d < 0 ? 15 : -6) * z + 7 * s.ring;
        float rR = 98 - 25 * z + (d > 0 ? 15 : -6) * z + 7 * s.ring;
        for (int j = 0; j < 5; j++) {
            glyph(c, j, (j - 2) * 228, -6 * bounce(s, j), 94 + 8 * weight(s, j),
                    hex("#282a2e"), weight(s, j), bounce(s, j), b);
        }
        c.save();
        PATH.reset();
        if (w < 4) {
            c.drawCircle((lo + hi) / 2, 0, (rL + rR) * .5f, P);
        } else {
            float neck = 1 - sm(14, 303, w);
            float h = Math.min(rL, rR) * (.168f + .832f * neck);
            float w1 = w * .232f;
            PATH.moveTo(lo, -rL);
            PATH.cubicTo(lo + w1, -rL, lo + w * .371f, -h, lo + w * .5f, -h);
            PATH.cubicTo(lo + w * .629f, -h, hi - w1, -rR, hi, -rR);
            PATH.arcTo(new RectF(hi - rR, -rR, hi + rR, rR), -90, 180, true);
            PATH.cubicTo(hi - w1, rR, lo + w * .629f, h, lo + w * .5f, h);
            PATH.cubicTo(lo + w * .371f, h, lo + w1, rL, lo, rL);
            PATH.arcTo(new RectF(lo - rL, -rL, lo + rL, rL), 90, 180, true);
            PATH.close();
            c.clipPath(PATH);
        }
        rr(c, -630, -120, 1260, 242, 0,
                vy(-111, 119, new float[]{0, 1},
                        new int[]{hex("#343537"), hex("#0b0c0f")}), null, 0);
        for (int j = 0; j < 5; j++) {
            glyph(c, j, (j - 2) * 228, -6 * bounce(s, j), 94 + 8 * weight(s, j),
                    WHITE, weight(s, j), bounce(s, j), b);
        }
        c.restore();
        focus(c, (s.tap - 2) * 228, 0, s.h, 107, hex("#5e6264"), .571f);
    }

    // ------------------------------------------------------------ 入口

    /** 绘制动效帧：w/h 为真实按钮行区域，to 为当前选中索引（0~3）。 */
    public static void draw(Canvas c, float w, float h, int style,
                            int from, int to, float t, int count, boolean dark, int accent) {
        if (style <= 0 || style > 10 || w <= 0 || h <= 0) return;
        // 映射到原 JS 的 1440 坐标：底座中心 X=720，原底座宽约 1180，
        // 所以 scale = 真实按钮行宽 / 1180；再平移到中心对齐。
        float refW = 1180f;
        float scale = w / refW;
        float b = sat(t) * (28f / 60f * 6.8f); // 60fps / pulseT(60/128) ≈ 2.133 beat/s，约 1.2 秒
        c.save();
        // mInner 的宽高即 4 入口真实宽度，映射到 5 入口原设计中心
        c.translate(w / 2f, h / 2f);
        c.scale(scale, scale);
        switch (style) {
            case 1: showLabel(c, b); break;
            case 2: showIsland(c, b); break;
            case 3: showSpring(c, b); break;
            case 4: showLens(c, b); break;
            case 5: showFlip(c, b); break;
            case 6: showOrbit(c, b); break;
            case 7: showBookmark(c, b); break;
            case 8: showSpotlight(c, b); break;
            case 9: showSplit(c, b); break;
            case 10: showInk(c, b); break;
            default: break;
        }
        c.restore();
    }
}
