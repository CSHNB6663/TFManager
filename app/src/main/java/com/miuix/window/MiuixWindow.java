package com.miuix.window;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.miuix.blur.MiuixBlur;
import com.miuix.glass.MiuixGlass;
import com.miuix.glassicons.MiuixGlassIcons;
import com.miuix.material.MiuixMaterial;
import com.miuix.ui.MiuixTheme;
import com.rootterm.fm.ThemeColors;

/**
 * miuix-window：桌面窗口 / 标题栏 + 液态玻璃对话框。
 *
 * <p>上游 {@code miuix-window} 负责 Desktop JVM 的窗口与 caption bar 样式。
 * 本工程在 Android 上把同一套语义映射为：</p>
 * <ul>
 *   <li>{@link #captionBar}：桌面式玻璃标题栏（标题 + 最小化 / 最大化 / 关闭）；</li>
 *   <li>{@link Builder}：整块 {@link MiuixGlass} 液态玻璃窗口，按钮也是玻璃胶囊，
 *       Android 12+ 叠加系统级背景模糊；</li>
 *   <li>{@link #freeform}：参考附件 MIUI 小窗启动器，尝试以自由窗口启动 Activity。</li>
 * </ul>
 */
public final class MiuixWindow {

    public interface OnAction {
        void onClick(Dialog d);
    }

    public interface OnCaptionAction {
        void onClick();
    }

    private MiuixWindow() {
    }

    public static Builder builder(Context c) {
        return new Builder(c);
    }

    // ------------------------------------------------------------ 桌面标题栏

    /** 桌面式玻璃标题栏：标题 + 三枚玻璃窗口按钮（回调为 null 时隐藏对应按钮）。 */
    public static FrameLayout captionBar(Context c, String title,
                                         final OnCaptionAction onMinimize,
                                         final OnCaptionAction onMaximize,
                                         final OnCaptionAction onClose) {
        FrameLayout bar = new FrameLayout(c);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(0xFFF2F3F5);
        barBg.setCornerRadius(MiuixTheme.dp(c, 18f));
        bar.setBackground(barBg);
        bar.setPadding(MiuixTheme.dp(c, 12), MiuixTheme.dp(c, 8),
                MiuixTheme.dp(c, 10), MiuixTheme.dp(c, 8));
        bar.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        View dot = new View(c);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(MiuixTheme.primary());
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                MiuixTheme.dp(c, 10), MiuixTheme.dp(c, 10));
        dlp.rightMargin = MiuixTheme.dp(c, 10);
        dlp.leftMargin = MiuixTheme.dp(c, 2);
        row.addView(dot, dlp);

        TextView tv = new TextView(c);
        tv.setText(title == null ? "" : title);
        tv.setTextSize(13.5f);
        tv.setTextColor(MiuixTheme.onSurface());
        tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        tv.setSingleLine(true);
        row.addView(tv, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (onMinimize != null) {
            row.addView(captionButton(c, "—", onMinimize));
        }
        if (onMaximize != null) {
            row.addView(captionButton(c, "▢", onMaximize));
        }
        if (onClose != null) {
            row.addView(captionButton(c, "✕", onClose));
        }
        return bar;
    }

    private static View captionButton(Context c, String symbol,
                                      final OnCaptionAction action) {
        TextView t = new TextView(c);
        t.setText(symbol);
        t.setTextSize(12f);
        t.setTextColor(MiuixTheme.onSurface());
        t.setGravity(Gravity.CENTER);
        GradientDrawable tbg = new GradientDrawable();
        tbg.setColor(0xFFFFFFFF);
        tbg.setCornerRadius(MiuixTheme.dp(c, 13f));
        tbg.setStroke(Math.max(1, MiuixTheme.dp(c, 1f)), 0x1A000000);
        t.setBackground(tbg);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                MiuixTheme.dp(c, 30), MiuixTheme.dp(c, 26));
        tlp.leftMargin = MiuixTheme.dp(c, 6);
        t.setLayoutParams(tlp);
        View b = t;
        b.setClickable(true);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.onClick();
            }
        });
        return b;
    }

    /** 尝试以自由窗口（桌面小窗）启动 Activity；不支持时返回 false。 */
    public static boolean freeform(Activity a, int x, int y, int w, int h, float scale) {
        if (a == null) {
            return false;
        }
        try {
            android.app.ActivityOptions opts = android.app.ActivityOptions.makeBasic();
            opts.getClass().getMethod("setLaunchWindowingMode", int.class).invoke(opts, 5);
            opts.setLaunchBounds(new android.graphics.Rect(x, y, x + w, y + h));
            try {
                opts.getClass().getMethod("setFreeformScale", float.class)
                        .invoke(opts, scale);
            } catch (Throwable ignored) {
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------ 对话框窗口

    public static final class Builder {

        private final Context ctx;
        private String title;
        private String message;
        private View content;
        private boolean scrollable = true;
        private String positiveText;
        private OnAction positiveAction;
        private String negativeText;
        private OnAction negativeAction;
        private String neutralText;
        private OnAction neutralAction;
        private boolean cancelable = true;
        private boolean captionBar = false;

        Builder(Context c) {
            ctx = c;
        }

        public Builder title(String t) {
            title = t;
            return this;
        }

        public Builder message(String m) {
            message = m;
            return this;
        }

        public Builder content(View v) {
            content = v;
            return this;
        }

        public Builder scrollable(boolean s) {
            scrollable = s;
            return this;
        }

        /** 用桌面式玻璃标题栏替代普通标题（关闭按钮 = dismiss）。 */
        public Builder captionBar(boolean on) {
            captionBar = on;
            return this;
        }

        public Builder positive(String text, OnAction a) {
            positiveText = text;
            positiveAction = a;
            return this;
        }

        public Builder negative(String text, OnAction a) {
            negativeText = text;
            negativeAction = a;
            return this;
        }

        public Builder neutral(String text, OnAction a) {
            neutralText = text;
            neutralAction = a;
            return this;
        }

        public Builder cancelable(boolean c) {
            cancelable = c;
            return this;
        }

        public Dialog show() {
            final Dialog d = new Dialog(ctx);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);

            // 卡片底色跟随深色模式
            final FrameLayout card = new FrameLayout(ctx);
            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setColor(ThemeColors.card());
            cardBg.setCornerRadius(MiuixTheme.dp(ctx, 24f));
            cardBg.setStroke(Math.max(1, MiuixTheme.dp(ctx, 1f)),
                    ThemeColors.isDark(ctx) ? 0x33FFFFFF : 0x14000000);
            card.setBackground(cardBg);
            card.setPadding(MiuixTheme.dp(ctx, 20), MiuixTheme.dp(ctx, 18),
                    MiuixTheme.dp(ctx, 20), MiuixTheme.dp(ctx, 14));
            card.setElevation(MiuixTheme.dp(ctx, 16f));
            card.setClipToOutline(true);

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            card.addView(col, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            if (captionBar) {
                FrameLayout bar = MiuixWindow.captionBar(ctx, title, null, null,
                        new OnCaptionAction() {
                            @Override
                            public void onClick() {
                                d.dismiss();
                            }
                        });
                LinearLayout.LayoutParams cbp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                cbp.bottomMargin = MiuixTheme.dp(ctx, 12);
                col.addView(bar, cbp);
            } else if (title != null && !title.isEmpty()) {
                TextView t = new TextView(ctx);
                t.setText(title);
                t.setTextSize(19f);
                t.setTextColor(MiuixTheme.onSurface());
                t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                col.addView(t);
            }

            if (message != null && !message.isEmpty()) {
                TextView m = new TextView(ctx);
                m.setText(message);
                m.setTextSize(13.5f);
                m.setTextColor(MiuixTheme.onSurfaceVariant());
                m.setLineSpacing(MiuixTheme.dp(ctx, 3), 1f);
                m.setTextIsSelectable(true);
                if (scrollable) {
                    ScrollView sv = new ScrollView(ctx);
                    sv.addView(m);
                    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
                    sp.topMargin = MiuixTheme.dp(ctx, 10);
                    sv.setLayoutParams(sp);
                    col.addView(sv);
                } else {
                    LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    mp.topMargin = MiuixTheme.dp(ctx, 10);
                    col.addView(m, mp);
                }
            }

            if (content != null) {
                // 限高滚动容器：内容超过屏幕可用高度时可滚动，而不是被截断。
                // 高度取屏幕高的 62%，给标题栏/按钮区留空间
                int maxH = (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.62f);
                ScrollView sv = new ScrollView(ctx);
                sv.addView(content, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                cp.topMargin = MiuixTheme.dp(ctx, 12);
                col.addView(sv, cp);
                // 只有内容真正超出时才限制高度（WRAP_CONTENT 会自动收缩）
                sv.post(new Runnable() {
                    @Override
                    public void run() {
                        if (content.getHeight() > maxH) {
                            LinearLayout.LayoutParams l2 =
                                    (LinearLayout.LayoutParams) sv.getLayoutParams();
                            l2.height = maxH;
                            sv.setLayoutParams(l2);
                        }
                    }
                });
            }

            // 玻璃按钮区
            LinearLayout btns = new LinearLayout(ctx);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.setGravity(Gravity.END);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            bp.topMargin = MiuixTheme.dp(ctx, 16);
            col.addView(btns, bp);

            if (neutralText != null) {
                btns.addView(button(neutralText, false, new OnAction() {
                    @Override
                    public void onClick(Dialog dlg) {
                        if (neutralAction != null) {
                            neutralAction.onClick(dlg);
                        } else {
                            dlg.dismiss();
                        }
                    }
                }, d));
            }
            if (negativeText != null) {
                btns.addView(button(negativeText, false, new OnAction() {
                    @Override
                    public void onClick(Dialog dlg) {
                        if (negativeAction != null) {
                            negativeAction.onClick(dlg);
                        }
                        dlg.dismiss();
                    }
                }, d));
            }
            if (positiveText != null) {
                btns.addView(button(positiveText, true, new OnAction() {
                    @Override
                    public void onClick(Dialog dlg) {
                        if (positiveAction != null) {
                            positiveAction.onClick(dlg);
                        }
                        dlg.dismiss();
                    }
                }, d));
            }

            d.setContentView(card);
            d.setCanceledOnTouchOutside(cancelable);
            d.setCancelable(cancelable);

            Window w = d.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.width = (int) (ctx.getResources().getDisplayMetrics().widthPixels * 0.88f);
                lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
                lp.dimAmount = 0.28f;
                w.setAttributes(lp);
                MiuixBlur.applyWindowBlur(w, MiuixTheme.dp(ctx, 20));
            }

            d.show();
            // 出现动画：纯白卡片同样走统一的入场动效
            com.rootterm.fm.Motion.dialogEnter(card);
            return d;
        }

        /** 纯色圆角按钮：主按钮实心强调色，次按钮浅灰底。 */
        private View button(String text, boolean primary, final OnAction a,
                            final Dialog dlg) {
            TextView b = new TextView(ctx);
            b.setText(text);
            b.setTextSize(14f);
            b.setGravity(Gravity.CENTER);
            b.setTextColor(primary ? ThemeColors.ON_ACCENT : MiuixTheme.onSurface());
            if (primary) {
                b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            }
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(primary ? MiuixTheme.primary() : MiuixTheme.surfaceVariant());
            bg.setCornerRadius(MiuixTheme.dp(ctx, 14f));
            b.setBackground(bg);
            int ph = MiuixTheme.dp(ctx, 16);
            int pv = MiuixTheme.dp(ctx, 9);
            b.setPadding(ph, pv, ph, pv);
            b.setClickable(true);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = MiuixTheme.dp(ctx, 8);
            b.setLayoutParams(lp);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    a.onClick(dlg);
                }
            });
            return b;
        }
    }
}
