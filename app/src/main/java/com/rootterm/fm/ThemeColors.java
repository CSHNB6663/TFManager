package com.rootterm.fm;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

/**
 * 主题色：固定玻璃配色 + 深色模式。
 *
 * <p>不再读取系统 {@code system_accent1_*}，避免换壁纸后界面配色跳变；
 * 统一使用固定的玻璃蓝调，配合 {@link #pageBackground()} 的渐变，
 * 让半透明玻璃卡片有可读的层次。</p>
 *
 * <p>深色模式开关存在 {@code ui} 首选项的 {@code dark_mode}：
 * 0 = 跟随系统、1 = 浅色、2 = 深色。{@link #init(Context)} 在 Activity 启动时
 * 读取一次并刷新下面的静态字段；{@link #isDark(Context)} 可实时判断当前是否深色
 * （跟随系统时读取 {@code uiMode}）。</p>
 */
public final class ThemeColors {

    /** 深色模式偏好键：0=跟随系统 1=浅色 2=深色。 */
    public static final String PREF_DARK_MODE = "dark_mode";
    /** 深色模式：跟随系统。 */
    public static final int DARK_FOLLOW = 0;
    /** 深色模式：强制浅色。 */
    public static final int DARK_LIGHT = 1;
    /** 深色模式：强制深色。 */
    public static final int DARK_DARK = 2;

    /** 主色（强调色）。深色模式保持不变。 */
    public static int ACCENT = 0xFF3482FF;
    /** 主色容器（选中项底）。 */
    public static int ACCENT_CONTAINER = 0xFFE8F0FF;
    /** 主色上的文字色。 */
    public static int ON_ACCENT = 0xFFFFFFFF;
    /** 主色容器上的文字色。 */
    public static int ON_ACCENT_CONTAINER = 0xFF0B4A9E;
    /** 页面底色。 */
    public static int SURFACE = 0xFFF7F8FA;
    /** 卡片底色（半透明白，叠在渐变页面上呈玻璃感）。 */
    public static int CARD = 0xF2FFFFFF;
    /** 页面渐变顶部色。 */
    public static int BG_TOP = 0xFFF1F5FC;
    /** 页面渐变底部色。 */
    public static int BG_BOTTOM = 0xFFE6EDF9;
    /** 主文字色。 */
    public static int TEXT = 0xFF191919;
    /** 次要 / 辅助文字色。 */
    public static int DIM = 0xFF8A8F98;
    /** 分隔线 / 描边色。 */
    public static int OUTLINE = 0xFFF0F1F3;
    /** 次级表面（分组内嵌）。 */
    public static int SURFACE_VARIANT = 0xFFF2F3F5;

    private ThemeColors() {
    }

    // ---------------------------------------------------------------- 深色模式

    /** 读取用户的深色模式选择（0=跟随系统 1=浅色 2=深色）。 */
    public static int darkMode(Context ctx) {
        if (ctx == null) {
            return DARK_FOLLOW;
        }
        return ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
                .getInt(PREF_DARK_MODE, DARK_FOLLOW);
    }

    /** 保存深色模式选择。界面不会热重建，提示「重启生效」。 */
    public static void setDarkMode(Context ctx, int mode) {
        if (ctx == null) {
            return;
        }
        int v = mode;
        if (v != DARK_FOLLOW && v != DARK_LIGHT && v != DARK_DARK) {
            v = DARK_FOLLOW;
        }
        ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
                .edit().putInt(PREF_DARK_MODE, v).apply();
    }

    /** 系统当前是否处于夜间模式。 */
    public static boolean systemNight(Context ctx) {
        if (ctx == null) {
            return false;
        }
        int uiMode = ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    /** 当前界面是否应显示为深色（考虑用户选择与系统夜间模式）。 */
    public static boolean isDark(Context ctx) {
        int mode = darkMode(ctx);
        if (mode == DARK_DARK) {
            return true;
        }
        if (mode == DARK_LIGHT) {
            return false;
        }
        return systemNight(ctx);
    }

    // ---------------------------------------------------------------- 语义 getter

    /** 页面背景色。 */
    public static int surface() {
        return SURFACE;
    }

    /** 卡片底色。 */
    public static int card() {
        return CARD;
    }

    /** 主文字色。 */
    public static int text() {
        return TEXT;
    }

    /** 次要文字色。 */
    public static int dim() {
        return DIM;
    }

    /** 分隔线 / 描边色。 */
    public static int outline() {
        return OUTLINE;
    }

    /** 次级表面。 */
    public static int surfaceVariant() {
        return SURFACE_VARIANT;
    }

    /** 选择器文字：选中态用强调色上的文字，未选中用主文字色。 */
    public static int onAccentContainer() {
        return ON_ACCENT_CONTAINER;
    }

    /** 成功色：深色下稍提亮以便阅读。 */
    public static int success() {
        return isDarkCompat() ? 0xFF5FD08C : 0xFF1FA35B;
    }

    /** 成功色容器底。 */
    public static int successContainer() {
        return isDarkCompat() ? 0xFF1E3A2B : 0xFFE7F7EC;
    }

    /** 错误色：深色下稍提亮。 */
    public static int error() {
        return isDarkCompat() ? 0xFFFF8166 : 0xFFE8481F;
    }

    /** 深色模式偏好有缓存字段时用缓存，否则退化为跟随系统（供无 Context 的语义 getter 使用）。 */
    public static boolean isDarkCompat() {
        return sDark;
    }

    private static boolean sDark;

    /** 在 Activity 创建时调用一次，刷新所有静态颜色字段。 */
    public static void init(Context ctx) {
        sDark = isDark(ctx);
        if (sDark) {
            // COUI CouiPresets.Dark + CouiColor.Night.BLUE
            ACCENT = CouiTheme.NIGHT_BLUE;
            ACCENT_CONTAINER = 0xFF263D5F;
            ON_ACCENT = 0xFFFFFFFF;
            ON_ACCENT_CONTAINER = 0xFFBBD5FF;
            SURFACE = CouiTheme.DARK_SURFACE;
            CARD = CouiTheme.DARK_CARD;
            BG_TOP = CouiTheme.DARK_BACKGROUND;
            BG_BOTTOM = CouiTheme.DARK_BACKGROUND;
            SURFACE_VARIANT = 0xFF2A2A2A;
            TEXT = 0xE6FFFFFF;
            DIM = 0x8AFFFFFF;
            OUTLINE = 0x33FFFFFF;
        } else {
            // COUI CouiPresets.Light + CouiColor.Day.BLUE
            ACCENT = CouiTheme.DAY_BLUE;
            ACCENT_CONTAINER = 0xFFE8F0FF;
            ON_ACCENT = 0xFFFFFFFF;
            ON_ACCENT_CONTAINER = 0xFF0B4A9E;
            SURFACE = CouiTheme.LIGHT_CARD;
            CARD = CouiTheme.LIGHT_CARD;
            BG_TOP = CouiTheme.LIGHT_BACKGROUND;
            BG_BOTTOM = CouiTheme.LIGHT_BACKGROUND;
            SURFACE_VARIANT = 0xFFF5F5F5;
            TEXT = 0xE6000000;
            DIM = 0x8A000000;
            OUTLINE = 0x1F000000;
        }
    }

    /** 页面背景：竖向渐变，让玻璃卡片有层次。 */
    public static android.graphics.drawable.GradientDrawable pageBackground() {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{BG_TOP, BG_BOTTOM});
        return g;
    }

    /** 颜色混合：ratio 为 0 时取 a，为 1 时取 b。 */
    public static int blend(int a, int b, float ratio) {
        int ar = (a >> 16) & 0xFF;
        int ag = (a >> 8) & 0xFF;
        int ab = a & 0xFF;
        int br = (b >> 16) & 0xFF;
        int bg = (b >> 8) & 0xFF;
        int bb = b & 0xFF;
        int r = Math.round(ar + (br - ar) * ratio);
        int g = Math.round(ag + (bg - ag) * ratio);
        int bl = Math.round(ab + (bb - ab) * ratio);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    /** 相对亮度，用于决定前景用深色还是浅色。 */
    public static float luminance(int color) {
        float r = ((color >> 16) & 0xFF) / 255f;
        float g = ((color >> 8) & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;
        r = r <= 0.03928f ? r / 12.92f : (float) Math.pow((r + 0.055) / 1.055, 2.4);
        g = g <= 0.03928f ? g / 12.92f : (float) Math.pow((g + 0.055) / 1.055, 2.4);
        b = b <= 0.03928f ? b / 12.92f : (float) Math.pow((b + 0.055) / 1.055, 2.4);
        return 0.2126f * r + 0.7152f * g + 0.0722f * b;
    }
}
