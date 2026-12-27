package com.rootterm.fm;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * COUI-Kit 视觉主题（参考 ItosEO/COUI-Kit，ColorOS 17「凝光视效」）。
 *
 * <p>移植官方 {@code CouiColor} / {@code CouiPresets} / {@code CouiPageDefaults} /
 * {@code CouiShape}（G2 等半径 Lp 超椭圆，cornerWeight=2.5）的色值与几何到
 * 本工程的纯 framework View 体系，不引入 Compose。</p>
 */
public final class CouiTheme {

    /** COUI 固定日夜强调色：CouiColor.Day.BLUE / Night.BLUE。 */
    public static final int DAY_BLUE = 0xFF0080FF;
    public static final int NIGHT_BLUE = 0xFF1A8CFF;
    public static final int DAY_GREEN = 0xFF00BD13;
    public static final int DAY_YELLOW = 0xFFFFB200;
    public static final int DAY_RED = 0xFFEB3B2F;
    public static final int DAY_ORANGE = 0xFFFF7700;

    /** CouiPresets.Light / Dark 的页面底色、卡片、文字角色。 */
    public static final int LIGHT_BACKGROUND = 0xFFF0F1F2;
    public static final int LIGHT_CARD = 0xFFFFFFFF;
    public static final int LIGHT_ON_SURFACE = 0xE6000000;
    public static final int LIGHT_ON_SURFACE_VARIANT = 0x8A000000;
    public static final int LIGHT_OUTLINE_VARIANT = 0x1F000000;

    public static final int DARK_BACKGROUND = 0xFF000000;
    public static final int DARK_SURFACE = 0xFF1E1E1E;
    public static final int DARK_CARD = 0x1AFFFFFF;
    public static final int DARK_ON_SURFACE = 0xE6FFFFFF;
    public static final int DARK_ON_SURFACE_VARIANT = 0x8AFFFFFF;
    public static final int DARK_OUTLINE_VARIANT = 0x33FFFFFF;
    public static final int DARK_ACCENT_ON_SURFACE = 0xFF5C9DFF;

    /** CouiPageDefaults 尺寸（dp）。 */
    public static final float HORIZONTAL_MARGIN = 16f;
    public static final float ROW_PADDING = 16f;
    public static final float ROW_MIN_HEIGHT = 48f;
    public static final float ICON_SIZE = 24f;
    public static final float ICON_SPACING = 16f;
    public static final float CONTENT_PADDING = 10f;
    public static final float GROUP_SPACING = 16f;
    public static final float CATEGORY_TOP_SPACING = 12f;
    public static final float GROUP_RADIUS = 24f;
    public static final float GROUP_CORNER_WEIGHT = 3f;
    public static final float TOOLBAR_HEIGHT = 52f;
    public static final float DIVIDER_HEIGHT = 0.33f;

    /** CouiShape 默认超椭圆权重（G2 Lp 等值线）。 */
    public static final float CORNER_WEIGHT = 2.5f;

    private CouiTheme() {
    }

    public static boolean dark(Context c) {
        return ThemeColors.isDark(c);
    }

    /** 当前主题的强调色。 */
    public static int accent(Context c) {
        return dark(c) ? NIGHT_BLUE : DAY_BLUE;
    }

    /** 页面底色：COUI 原生预设。 */
    public static int background(Context c) {
        return ThemeColors.BG_TOP;
    }

    /** 列表分组卡片底色：浅色纯白，深色 10% 白叠加页面底色。 */
    public static int card(Context c) {
        return ThemeColors.CARD;
    }

    /** 标题文字色：onSurface。 */
    public static int title(Context c) {
        return ThemeColors.TEXT;
    }

    /** 说明文字色：onSurfaceVariant。 */
    public static int summary(Context c) {
        return ThemeColors.DIM;
    }

    /** 分隔线色：outlineVariant。 */
    public static int divider(Context c) {
        return ThemeColors.OUTLINE;
    }

    /**
     * 生成 COUI G2 超椭圆圆角路径（对应 CouiShape.createOutline）。
     *
     * @param r 圆角半径（像素）
     */
    public static Path shapePath(float x, float y, float w, float h,
                                 float r, float weight) {
        Path p = new Path();
        if (r <= 0 || w <= 0 || h <= 0) {
            p.addRect(new RectF(x, y, x + w, y + h), Path.Direction.CW);
            return p;
        }
        r = Math.min(r, Math.min(w, h) / 2f);
        double diag = Math.pow(0.5, 1.0 / weight);
        int seg = Math.max(1, (int) Math.ceil(Math.sqrt(r * (weight - 1.0) * diag / 0.2)));
        double[] half = new double[seg + 1];
        for (int i = 0; i <= seg; i++) {
            double a = diag * i / seg;
            half[i] = Math.pow(1.0 - Math.pow(a, weight), 1.0 / weight);
        }
        p.moveTo(x + r, y);
        for (int corner = 0; corner < 4; corner++) {
            for (int i = 1; i <= seg * 2; i++) {
                boolean first = i <= seg;
                int hi = first ? i : seg * 2 - i;
                double a = diag * hi / seg;
                double b = half[hi];
                float px = (float) (r * (first ? a : b));
                float py = (float) (r * (first ? b : a));
                float cx, cy;
                switch (corner) {
                    case 0: cx = x + w - r + px; cy = y + r - py; break;
                    case 1: cx = x + w - r + py; cy = y + h - r + px; break;
                    case 2: cx = x + r - px; cy = y + h - r + py; break;
                    default: cx = x + r - py; cy = y + h - r - px; break;
                }
                p.lineTo(cx, cy);
            }
        }
        p.close();
        return p;
    }

    public static Path shapePath(float x, float y, float w, float h, float r) {
        return shapePath(x, y, w, h, r, CORNER_WEIGHT);
    }

    /** 将 ARGB 颜色设置 alpha 比例（0~1）。 */
    public static int withAlpha(int color, float a) {
        return ((int) (Math.max(0f, Math.min(1f, a)) * 255) << 24) | (color & 0x00FFFFFF);
    }

    /** 按 COUI 规范混合两个颜色。 */
    public static int blend(int a, int b, float t) {
        return ThemeColors.blend(a, b, t);
    }
}
