package com.miuix.nav;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import com.rootterm.fm.NavMotionPainter;
import com.rootterm.fm.ThemeColors;

import java.util.ArrayList;
import java.util.List;

/**
 * 底部导航栏 —— 清空原版 miuix-glass / 原生图标 View 代码，
 * 全部由 {@link NavMotionPainter} 按夏夏第 37 期源码原生 Canvas 绘制。
 *
 * <p>样式 0 = 原版（仍由 Painter 用原生几何绘制，保留旧观感）；
 * 1~10 = 第 37 期十款逐款移植。点击 / 拖动 / 角标 / 圆球模式保持兼容。</p>
 */
public class MiuixNavBar extends FrameLayout {

    public interface Listener {
        void onSelect(int index);
    }

    private static final class Item {
        String title;
        String badgeText;
        int badgeColor = 0xFF3482FF;
    }

    private final List<Item> mItems = new ArrayList<Item>();
    private final NavView mNav;
    private Listener mListener;
    private int mSelected;
    private int mMotionStyle = 0;
    private int mMotionFrom = 0;
    private long mMotionStart = 0;
    private long mSelectStart = 0;
    private boolean mOrbMode;
    private final android.os.Handler mHandler = new android.os.Handler();

    public MiuixNavBar(Context c) {
        super(c);
        setClipToPadding(false);
        // 底栏是固定尺寸的悬浮胶囊，WRAP_CONTENT 下 MATCH_PARENT 子 View 会量成 0 高
        float dens = getResources().getDisplayMetrics().density;
        setMinimumWidth((int) ((4 * 72 + 24) * dens));
        setMinimumHeight((int) (72 * dens));
        mNav = new NavView(c);
        addView(mNav, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        setOnTouchListener(mDrag);
    }

    /** 兼容旧调用：底栏自绘，不抓磨砂底。 */
    public void captureBackdrop(View src) {
    }

    public void captureBackdropRegion(View src) {
    }

    public void autoBackdrop(View behind) {
    }

    public void refreshBackdrop() {
        mNav.invalidate();
    }

    public MiuixNavBar listener(Listener l) {
        mListener = l;
        return this;
    }

    /** 兼容旧调用：拖动已在构造时挂载。 */
    public void installDrag() {
    }

    public MiuixNavBar colors(int indicator, int active, int inactive) {
        mNav.invalidate();
        return this;
    }

    public View glass() {
        return this;
    }

    public MiuixNavBar addItem(String title, int iconRes) {
        Item it = new Item();
        it.title = title;
        mItems.add(it);
        if (mItems.size() == 1) mSelected = 0;
        post(new Runnable() {
            @Override
            public void run() {
                mNav.invalidate();
            }
        });
        return this;
    }

    public MiuixNavBar badge(int index, String text) {
        return badge(index, text, 0xFF3482FF);
    }

    public MiuixNavBar badge(int index, String text, int bgColor) {
        if (index < 0 || index >= mItems.size()) return this;
        Item it = mItems.get(index);
        it.badgeText = text;
        it.badgeColor = bgColor;
        mNav.invalidate();
        return this;
    }

    public void refreshIndicator() {
        mNav.invalidate();
    }

    public void setOrbMode(boolean on) {
        mOrbMode = on;
        mNav.invalidate();
        requestLayout();
    }

    public void setMotionStyle(int style) {
        mMotionStyle = style;
        mNav.invalidate();
    }

    public int getMotionStyle() {
        return mMotionStyle;
    }

    private void playMotion(int from, int to) {
        if (mMotionStyle <= 0 || mOrbMode) return;
        mMotionFrom = from;
        mMotionStart = System.currentTimeMillis();
        mHandler.removeCallbacksAndMessages(null);
        Runnable tick = new Runnable() {
            @Override
            public void run() {
                mNav.invalidate();
                if (System.currentTimeMillis() - mMotionStart < 680) {
                    mHandler.postDelayed(this, 16);
                }
            }
        };
        mHandler.post(tick);
    }

    public void select(int index, boolean notify) {
        if (index < 0 || index >= mItems.size()) return;
        boolean changed = index != mSelected;
        int prev = mSelected;
        mSelected = index;
        mSelectStart = System.currentTimeMillis();
        if (changed) playMotion(prev, index);
        mNav.invalidate();
        if (notify && mListener != null && changed) mListener.onSelect(index);
    }

    public int selected() {
        return mSelected;
    }

    private int indexAt(float x) {
        int n = mItems.size();
        if (n <= 0) return -1;
        float rowW = mNav.rowWidth();
        float slot = rowW / n;
        float left = (getWidth() - rowW) / 2f;
        int idx = (int) Math.floor((x - left) / slot);
        if (idx < 0) idx = 0;
        if (idx >= n) idx = n - 1;
        return idx;
    }

    private final OnTouchListener mDrag = new OnTouchListener() {
        private float downX;
        private boolean dragging;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            if (mOrbMode) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(e.getX() - downX) > 12) dragging = true;
                    if (dragging) {
                        int idx = indexAt(e.getX());
                        if (idx >= 0 && idx != mSelected) {
                            int from = mSelected;
                            mSelected = idx;
                            playMotion(from, idx);
                            mNav.invalidate();
                            v.performHapticFeedback(
                                    android.view.HapticFeedbackConstants.CLOCK_TICK);
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP: {
                    int idx = indexAt(e.getX());
                    if (idx >= 0) select(idx, true);
                    dragging = false;
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    return true;
                default:
                    return false;
            }
        }
    };

    /** 唯一的绘制视图：底栏所有内容都在这里画，不叠加任何原生图标 View。 */
    private final class NavView extends View {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mClip = new Path();
        private final RectF mRect = new RectF();

        NavView(Context c) {
            super(c);
            setClickable(false);
            setFocusable(false);
        }

        float rowWidth() {
            int n = mItems.size();
            float dens = getResources().getDisplayMetrics().density;
            return n * 72f * dens + 24f * dens;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            float dens = getResources().getDisplayMetrics().density;
            int w = (int) ((4 * 72 + 24) * dens);
            int h = (int) (72 * dens);
            setMeasuredDimension(
                    resolveSizeAndState(w, widthSpec, 0),
                    resolveSizeAndState(h, heightSpec, 0));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            int n = mItems.size();
            if (w <= 0 || h <= 0 || n <= 0) return;
            boolean dark = ThemeColors.isDark(getContext());
            long elapsed = System.currentTimeMillis() - mMotionStart;
            boolean animating = mMotionStyle > 0 && mMotionStart > 0 && elapsed <= 660;
            float t = animating ? Math.min(1f, elapsed / 540f) : 1f;

            canvas.save();
            // 严格裁在整条胶囊底栏内
            mClip.reset();
            mClip.addRoundRect(new RectF(0, 0, w, h), h / 2f, h / 2f, Path.Direction.CW);
            canvas.clipPath(mClip);

            if (mMotionStyle > 0 && !mOrbMode) {
                // 10 款移植源码：静止态与动效态都由 Painter 一次性绘制
                float rowW = rowWidth();
                float left = (w - rowW) / 2f;
                float slot = rowW / n;
                float cy = h / 2f;
                if (animating) {
                    NavMotionPainter.draw(canvas, rowW, h, mMotionStyle,
                            mMotionFrom, mSelected, t, n, dark, ThemeColors.ACCENT);
                }
                // Painter 已画底座和图标；这里补文字标签与角标
                paintLabels(canvas, left, slot, cy, h, dark);
            } else {
                // 原版：干净的白/深胶囊 + 4 入口图标文字
                paintOriginal(canvas, w, h, dark, n);
            }
            canvas.restore();
        }

        private void paintLabels(Canvas canvas, float left, float slot, float cy,
                                 float h, boolean dark) {
            int n = mItems.size();
            float dens = getResources().getDisplayMetrics().density;
            float textSize = 11.5f * dens;
            for (int i = 0; i < n; i++) {
                Item it = mItems.get(i);
                float cx = left + (i + 0.5f) * slot;
                boolean active = i == mSelected;
                int col = active ? ThemeColors.ACCENT
                        : (dark ? 0xFFB9C0CA : 0xFF4B525C);
                mPaint.setShader(null);
                mPaint.setStyle(Paint.Style.FILL);
                mPaint.setColor(col);
                mPaint.setTextSize(textSize);
                mPaint.setTextAlign(Paint.Align.CENTER);
                mPaint.setTypeface(active
                        ? android.graphics.Typeface.DEFAULT_BOLD
                        : android.graphics.Typeface.DEFAULT);
                Paint.FontMetrics fm = mPaint.getFontMetrics();
                canvas.drawText(it.title, cx,
                        cy + h * 0.30f - (fm.ascent + fm.descent) / 2f, mPaint);
                if (it.badgeText != null && it.badgeText.length() > 0) {
                    mPaint.setTypeface(android.graphics.Typeface.DEFAULT);
                    mPaint.setColor(it.badgeColor);
                    canvas.drawCircle(cx + slot * 0.18f, cy - h * 0.24f,
                            8 * dens, mPaint);
                    mPaint.setColor(Color.WHITE);
                    mPaint.setTextSize(9 * dens);
                    canvas.drawText(it.badgeText, cx + slot * 0.18f,
                            cy - h * 0.24f - (fm.ascent + fm.descent) / 2f, mPaint);
                }
            }
        }

        private void paintOriginal(Canvas canvas, float w, float h, boolean dark, int n) {
            float pad = 6f;
            mRect.set(pad, pad, w - pad, h - pad);
            mPaint.setShader(null);
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(dark ? 0xFF2A2E35 : 0xFFFFFFFF);
            canvas.drawRoundRect(mRect, h / 2f - pad, h / 2f - pad, mPaint);
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(Math.max(1f, getResources().getDisplayMetrics().density));
            mPaint.setColor(dark ? 0x44FFFFFF : 0x33000000);
            canvas.drawRoundRect(mRect, h / 2f - pad, h / 2f - pad, mPaint);

            float rowW = rowWidth();
            float left = mOrbMode ? (w - h) / 2f : (w - rowW) / 2f;
            float slot = mOrbMode ? h : rowW / n;
            float cy = h / 2f;
            float dens = getResources().getDisplayMetrics().density;
            for (int i = 0; i < n; i++) {
                if (mOrbMode && i != mSelected) continue;
                Item it = mItems.get(i);
                float cx = left + (i + 0.5f) * slot;
                boolean active = i == mSelected;
                if (active) {
                    float rw = Math.min(slot * 0.9f, h * 0.82f);
                    mRect.set(cx - rw / 2, cy - h * 0.40f, cx + rw / 2, cy + h * 0.40f);
                    mPaint.setStyle(Paint.Style.FILL);
                    mPaint.setColor(dark ? 0xFF3482FF : 0xFFE3EEFF);
                    canvas.drawRoundRect(mRect, h * 0.40f, h * 0.40f, mPaint);
                }
                int col = active ? ThemeColors.ACCENT
                        : (dark ? 0xFFB9C0CA : 0xFF4B525C);
                mPaint.setStyle(Paint.Style.STROKE);
                mPaint.setStrokeWidth(2f * dens);
                mPaint.setColor(col);
                float r = 8f * dens;
                if (i == 0) { // 首页：房子
                    canvas.drawLine(cx - r, cy, cx, cy - r * 0.8f, mPaint);
                    canvas.drawLine(cx, cy - r * 0.8f, cx + r, cy, mPaint);
                    canvas.drawRect(cx - r * 0.72f, cy, cx + r * 0.72f, cy + r * 0.85f, mPaint);
                } else if (i == 1) { // 目录：文件夹
                    canvas.drawRect(cx - r, cy - r * 0.7f, cx + r, cy + r * 0.8f, mPaint);
                    canvas.drawLine(cx - r, cy - r * 0.25f, cx + r, cy - r * 0.25f, mPaint);
                } else if (i == 2) { // 分区：盾
                    Path p = new Path();
                    p.moveTo(cx, cy - r);
                    p.lineTo(cx + r * 0.85f, cy - r * 0.6f);
                    p.lineTo(cx + r * 0.85f, cy + r * 0.2f);
                    p.quadTo(cx, cy + r * 1.1f, cx, cy + r * 1.1f);
                    p.quadTo(cx - r * 0.85f, cy + r * 0.2f, cx - r * 0.85f, cy - r * 0.6f);
                    p.close();
                    canvas.drawPath(p, mPaint);
                } else { // 设置：齿轮简化圆
                    canvas.drawCircle(cx, cy, r * 0.55f, mPaint);
                    for (int k = 0; k < 8; k++) {
                        double a = k * Math.PI / 4;
                        canvas.drawLine(
                                cx + (float) Math.cos(a) * r * 0.65f,
                                cy + (float) Math.sin(a) * r * 0.65f,
                                cx + (float) Math.cos(a) * r,
                                cy + (float) Math.sin(a) * r, mPaint);
                    }
                }
                if (!mOrbMode) {
                    mPaint.setStyle(Paint.Style.FILL);
                    mPaint.setTextSize(11.5f * dens);
                    mPaint.setTextAlign(Paint.Align.CENTER);
                    mPaint.setTypeface(active
                            ? android.graphics.Typeface.DEFAULT_BOLD
                            : android.graphics.Typeface.DEFAULT);
                    Paint.FontMetrics fm = mPaint.getFontMetrics();
                    canvas.drawText(it.title, cx,
                            cy + h * 0.30f - (fm.ascent + fm.descent) / 2f, mPaint);
                }
            }
        }
    }
}
