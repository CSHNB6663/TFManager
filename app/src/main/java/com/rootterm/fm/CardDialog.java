package com.rootterm.fm;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 统一的圆角卡片弹窗：标题 + 内容 + 「关闭」，窗口宽度按比例，透明背景。
 * 新加面板统一走这里，避免每个弹窗各自拼一套样式。
 */
public final class CardDialog {

    private CardDialog() {
    }

    /**
     * 弹出圆角卡片弹窗。
     *
     * @param title     标题，可空
     * @param content   内容 View
     * @param widthRatio 窗口占屏宽比例（如 0.92f）
     * @param heightPx  内容区域高度（px）；0 表示自适应
     */
    public static Dialog show(Context ctx, String title, View content,
                              float widthRatio, int heightPx) {
        final Dialog d = new Dialog(ctx);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadius(dp(ctx, 24));
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setPadding(dp(ctx, 18), dp(ctx, 16), dp(ctx, 18), dp(ctx, 12));

        if (title != null && title.length() > 0) {
            TextView t = new TextView(ctx);
            t.setText(title);
            t.setTextSize(18f);
            t.setTextColor(0xFF111111);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            card.addView(t);
        }

        if (heightPx > 0) {
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, heightPx);
            clp.topMargin = dp(ctx, 8);
            card.addView(content, clp);
        } else {
            card.addView(content, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        TextView close = new TextView(ctx);
        close.setText("关闭");
        close.setTextSize(15f);
        close.setTextColor(0xFF3482FF);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(ctx, 10), 0, dp(ctx, 4));
        close.setClickable(true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        card.addView(close);

        d.setContentView(card);
        d.setCanceledOnTouchOutside(true);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout((int) (ctx.getResources().getDisplayMetrics().widthPixels * widthRatio),
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
        d.show();
        return d;
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
