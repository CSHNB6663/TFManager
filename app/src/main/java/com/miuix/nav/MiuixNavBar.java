package com.miuix.nav;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.miuix.glass.MiuixGlass;
import com.miuix.material.MiuixMaterial;
import com.rootterm.fm.ThemeColors;
import com.miuix.ui.MiuixTheme;

import java.util.ArrayList;
import java.util.List;

/**
 * miuix-nav：底部液态玻璃导航条。
 *
 * <p>对应上游 {@code miuix-nav} 模块，本实现完全建立在 {@code miuix-glass} 上：</p>
 * <ul>
 *   <li>整条胶囊是一块 {@link MiuixGlass#pill} 液态玻璃（磨砂底 + 折射 + 镜面 + 棱边）；</li>
 *   <li>选中指示块也是一块玻璃：超椭圆连续圆角、主色染色、独立镜面光带；</li>
 *   <li>图标由 {@code miuix-icons} 提供，选中态用主色；</li>
 *   <li>支持点击切换与「按住左右拖动、松手停在哪就切到哪」；</li>
 *   <li>{@link #autoBackdrop(View)} 让玻璃持续跟随背后页面内容。</li>
 * </ul>
 */
public class MiuixNavBar extends FrameLayout {

    /** 选择回调。 */
    public interface Listener {
        void onSelect(int index);
    }

    private static final class Item {
        LinearLayout view;
        ImageView icon;
        TextView label;
        TextView badge;
        View.OnClickListener clickListener;
        String title;
        int iconRes;
    }

    private final List<Item> mItems = new ArrayList<Item>();
    private final MiuixGlass mPill;
    private final FrameLayout mInner;
    private final LinearLayout mRow;
    private final MiuixGlass mIndicator;
    private MotionOverlay mMotion;
    private int mMotionStyle = 0;
    private int mMotionFrom = 0;
    private long mMotionStart = 0;
    private final android.os.Handler mMotionHandler = new android.os.Handler();

    private Listener mListener;
    private int mSelected;
    private int mPreview = -1;

    private int mIndicatorColor;
    private int mActiveColor;
    private int mInactiveColor;

    public MiuixNavBar(Context c) {
        super(c);
        setClipToPadding(false);

        mIndicatorColor = MiuixTheme.primaryContainer();
        mActiveColor = MiuixTheme.primary();
        mInactiveColor = 0xFF3A3F45;

        // 胶囊本体：液态玻璃
        mPill = MiuixGlass.pill(c);
        mPill.capsule(true);          // 真胶囊：两端是正半圆，不是超椭圆的方圆形
        mPill.radiusDp(120);          // 半径超过高度一半时按高度一半收敛
        mPill.paddingDp(12, 8, 12, 8);
        // 浅色页面上要能看出是一颗悬浮胶囊：
        //   半透明白底 + 下缘可见的暗棱边 + 投影，否则白底白条等于隐形。
        // 不透明白：半透明时底下的页面文字会被磨砂压成一条条横线，看着很脏
        boolean dark = ThemeColors.isDark(c);
        // COUI CouiNavigationBarDefaults.material
        mPill.tint(dark ? 0xCC262626 : 0xF5FFFFFF, dark ? 0xB3262626 : 0x99F5F5F5);
        mPill.rim(dark ? 0xCCFFFFFF : 0x40FFFFFF, dark ? 0x33FFFFFF : 0x1F000000);
        mPill.specular(false);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        addView(mPill, plp);

        mInner = new FrameLayout(c);
        mInner.setClipChildren(false);
        mPill.addView(mInner, new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        mMotion = new MotionOverlay(c);
        mPill.addView(mMotion, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 选中指示块：一块独立的液态玻璃（连续圆角）
        mIndicator = MiuixGlass.pill(c);
        mIndicator.capsule(true);     // 选中块同样用真胶囊
        mIndicator.specular(true);
        MiuixMaterial im = MiuixMaterial.preset(c, MiuixMaterial.Preset.CLEAR);
        im.tintTop = MiuixMaterial.withAlpha(mIndicatorColor, 0xFF);
        im.tintBottom = MiuixMaterial.withAlpha(mIndicatorColor, 0xF0);
        im.rimLight = 0xCCFFFFFF;
        im.rimDark = 0x1A3482FF;
        im.specular = 0x4DFFFFFF;
        im.thicknessDp = 1f;
        mIndicator.material(im);
        mIndicator.setVisibility(View.INVISIBLE);
        mIndicator.setClickable(false);
        mIndicator.setFocusable(false);
        mInner.addView(mIndicator, new FrameLayout.LayoutParams(0, 0));

        mRow = new LinearLayout(c);
        mRow.setOrientation(LinearLayout.HORIZONTAL);
        mRow.setGravity(Gravity.CENTER);
        mInner.addView(mRow, new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    }

    /** 磨砂底：抓取页面内容（整页拉伸，仅兜底用）。 */
    public void captureBackdrop(View src) {
        mPill.captureBackdrop(src);
    }

    /** 磨砂底：只抓胶囊背后那块，空间正确。 */
    public void captureBackdropRegion(View src) {
        mPill.captureBackdropRegion(src, 14f);
    }

    /** 设置磨砂底来源并抓一帧（只抓一次，不周期重抓）。 */
    public void autoBackdrop(View behind) {
        mPill.autoBackdrop(behind);
    }

    /** 页面内容变化（滚动停止、切换页）后刷新一帧磨砂底。 */
    public void refreshBackdrop() {
        mPill.refreshBackdrop();
    }

    public MiuixNavBar listener(Listener l) {
        mListener = l;
        return this;
    }

    public MiuixNavBar colors(int indicator, int active, int inactive) {
        mIndicatorColor = indicator;
        mActiveColor = active;
        mInactiveColor = inactive;
        MiuixMaterial im = mIndicator.material();
        im.tintTop = MiuixMaterial.withAlpha(indicator, 0xFF);
        im.tintBottom = MiuixMaterial.withAlpha(indicator, 0xF0);
        im.rimLight = ThemeColors.isDark(getContext()) ? 0x33FFFFFF : 0xCCFFFFFF;
        im.rimDark = 0x14000000;
        mIndicator.material(im);
        styleAll();
        return this;
    }

    /** 暴露玻璃本体，供外部（如主界面）挂模糊/动画。 */
    public MiuixGlass glass() {
        return mPill;
    }

    /** 添加一个导航项。 */
    public MiuixNavBar addItem(String title, int iconRes) {
        Item it = new Item();
        it.title = title;
        it.iconRes = iconRes;

        LinearLayout item = new LinearLayout(getContext());
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setPadding(MiuixTheme.dp(getContext(), 15), MiuixTheme.dp(getContext(), 9),
                MiuixTheme.dp(getContext(), 15), MiuixTheme.dp(getContext(), 9));
        item.setMinimumWidth(MiuixTheme.dp(getContext(), 72));

        // 图标外套一层 FrameLayout，右上角挂角标
        FrameLayout iconWrap = new FrameLayout(getContext());
        ImageView icon = new ImageView(getContext());
        if (iconRes != 0) {
            icon.setImageResource(iconRes);
        }
        iconWrap.addView(icon, new FrameLayout.LayoutParams(
                MiuixTheme.dp(getContext(), 23), MiuixTheme.dp(getContext(), 23),
                Gravity.CENTER));

        TextView badge = new TextView(getContext());
        badge.setTextSize(9.5f);
        badge.setTextColor(0xFFFFFFFF);
        badge.setGravity(Gravity.CENTER);
        badge.setVisibility(View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                MiuixTheme.dp(getContext(), 16), MiuixTheme.dp(getContext(), 16),
                Gravity.TOP | Gravity.END);
        iconWrap.addView(badge, blp);
        item.addView(iconWrap, new LinearLayout.LayoutParams(
                MiuixTheme.dp(getContext(), 26), MiuixTheme.dp(getContext(), 26)));

        TextView label = new TextView(getContext());
        label.setText(title);
        label.setTextSize(11.5f);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tlp.topMargin = MiuixTheme.dp(getContext(), 4);
        item.addView(label, tlp);

        it.view = item;
        it.icon = icon;
        it.label = label;
        it.badge = badge;

        final int index = mItems.size();
        it.clickListener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                select(index, true);
            }
        };
        item.setOnClickListener(it.clickListener);

        mItems.add(it);
        mRow.addView(item, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        if (mItems.size() == 1) {
            mSelected = 0;
        }
        post(new Runnable() {
            @Override
            public void run() {
                styleAll();
                moveIndicator(false);
            }
        });
        return this;
    }

    /** 给某一项挂右上角角标（空字符串 = 隐藏）。 */
    public MiuixNavBar badge(int index, String text) {
        return badge(index, text, 0xFF3482FF);
    }

    public MiuixNavBar badge(int index, String text, int bgColor) {
        if (index < 0 || index >= mItems.size()) {
            return this;
        }
        TextView b = mItems.get(index).badge;
        if (b == null) {
            return this;
        }
        if (text == null || text.length() == 0) {
            b.setVisibility(View.GONE);
            return this;
        }
        b.setText(text);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(bgColor);
        b.setBackground(g);
        b.setVisibility(View.VISIBLE);
        return this;
    }

    /** 展开动画结束后重新摆正选中块（此时 item 的几何才是最终的）。 */
    public void refreshIndicator() {
        post(new Runnable() {
            @Override
            public void run() {
                styleAll();
                moveIndicator(false);
            }
        });
    }

    /** 圆球模式（目录管理页左下那个小球）：只留当前项的图标，其他项与文字隐藏。 */
    private boolean mOrbMode;

    public void setOrbMode(boolean on) {
        if (mOrbMode == on) {
            return;
        }
        mOrbMode = on;
        int hpad = MiuixTheme.dp(getContext(), 15);
        int vpad = MiuixTheme.dp(getContext(), 9);
        for (int i = 0; i < mItems.size(); i++) {
            Item it = mItems.get(i);
            boolean sel = (i == mSelected);
            if (it.view == null) {
                continue;
            }
            it.view.setVisibility(on ? (sel ? View.VISIBLE : View.GONE) : View.VISIBLE);
            if (it.label != null) {
                it.label.setVisibility(on ? View.GONE : View.VISIBLE);
            }
            if (on) {
                it.view.setPadding(0, 0, 0, 0);
                it.view.setMinimumWidth(0);
            } else {
                it.view.setPadding(hpad, vpad, hpad, vpad);
                it.view.setMinimumWidth(MiuixTheme.dp(getContext(), 72));
            }
        }
        if (mPill != null) {
            if (on) {
                mPill.paddingDp(8, 8, 8, 8);
            } else {
                mPill.paddingDp(12, 8, 12, 8);
            }
        }
        for (int i = 0; i < mItems.size(); i++) {
            Item it = mItems.get(i);
            if (it.view == null) {
                continue;
            }
            if (on) {
                it.view.setOnClickListener(null);
                it.view.setClickable(false);
            } else {
                it.view.setOnClickListener(it.clickListener);
                it.view.setClickable(true);
            }
        }
        if (mPill != null) {
            mPill.setOnTouchListener(on ? null : mDragListener);
        }
        if (on) {
            mIndicator.setVisibility(View.GONE);
        } else {
            mIndicator.setVisibility(View.VISIBLE);
            post(new Runnable() {
                @Override
                public void run() {
                    styleAll();
                    moveIndicator(false);
                }
            });
        }
        requestLayout();
    }

    /** 选中某项。 */
    /** 设置底栏动效样式（0=原版，1~10=夏夏第37期十款）。 */
    public void setMotionStyle(int style) {
        mMotionStyle = style;
        if (mMotion != null) {
            mMotion.invalidate();
        }
    }

    public int getMotionStyle() {
        return mMotionStyle;
    }

    /** 播放一次选中动效。 */
    private void playMotion(int from, int to) {
        if (mMotionStyle <= 0 || mMotion == null || mOrbMode) {
            return;
        }
        mMotionFrom = from;
        mMotionStart = System.currentTimeMillis();
        mMotionHandler.removeCallbacksAndMessages(null);
        Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (mMotion == null) {
                    return;
                }
                float t = (System.currentTimeMillis() - mMotionStart) / 520f;
                mMotion.invalidate();
                if (t < 1.1f) {
                    mMotionHandler.postDelayed(this, 16);
                }
            }
        };
        mMotionHandler.post(tick);
    }

    public void select(int index, boolean notify) {
        if (index < 0 || index >= mItems.size()) {
            return;
        }
        boolean changed = index != mSelected;
        int prev = mSelected;
        mSelected = index;
        if (changed) {
            playMotion(prev, index);
        }
        styleAll();
        moveIndicator(true);
        if (notify && mListener != null && changed) {
            mListener.onSelect(index);
        }
    }

    public int selected() {
        return mSelected;
    }

    /** 底栏动效自绘层（夏夏第37期十款）。 */
    private final class MotionOverlay extends View {
        MotionOverlay(Context c) {
            super(c);
            setClickable(false);
            setFocusable(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (mMotionStyle <= 0 || mMotionStart == 0 || mOrbMode) {
                return;
            }
            long elapsed = System.currentTimeMillis() - mMotionStart;
            if (elapsed > 620) {
                return;
            }
            float t = Math.min(1f, elapsed / 520f);
            // mInner 的 left/top 是相对 mPill 的；MotionOverlay 是 mPill 的直接子 View，
            // 所以传给 Painter 的坐标要带上 mInner 的偏移，才能对齐真实按钮槽位。
            // 不能按整个超宽胶囊均分，否则动画块会偏到右侧空白处、尺寸也偏大。
            int w = mInner.getWidth();
            int h = mInner.getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            canvas.save();
            canvas.translate(mInner.getLeft(), mInner.getTop());
            if (w <= 0 || h <= 0) {
                return;
            }
            com.rootterm.fm.NavMotionPainter.draw(canvas, w, h, mMotionStyle,
                    mMotionFrom, mSelected, t, mItems.size(),
                    com.rootterm.fm.ThemeColors.isDark(getContext()),
                    com.rootterm.fm.ThemeColors.ACCENT);
            canvas.restore();
        }
    }

    // ---------------------------------------------------------------- 指示块

    private void moveIndicator(boolean animate) {
        if (mSelected < 0 || mSelected >= mItems.size()) {
            return;
        }
        final View target = mItems.get(mSelected).view;
        final int l = target.getLeft();
        final int t = target.getTop();
        final int r = target.getRight();
        final int b = target.getBottom();
        if (r - l <= 0 || b - t <= 0) {
            return;
        }
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) mIndicator.getLayoutParams();
        final int cl = lp.leftMargin;
        final int ct = lp.topMargin;
        final int cr = cl + lp.width;
        final int cb = ct + lp.height;

        mIndicator.setVisibility(View.VISIBLE);
        if (!animate) {
            applyIndicator(l, t, r, b);
            return;
        }
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(220);
        a.setInterpolator(new DecelerateInterpolator(1.6f));
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator anim) {
                float f = anim.getAnimatedFraction();
                applyIndicator(
                        (int) (cl + (l - cl) * f),
                        (int) (ct + (t - ct) * f),
                        (int) (cr + (r - cr) * f),
                        (int) (cb + (b - cb) * f));
            }
        });
        a.start();
    }

    private void applyIndicator(int l, int t, int r, int b) {
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) mIndicator.getLayoutParams();
        lp.width = Math.max(1, r - l);
        lp.height = Math.max(1, b - t);
        lp.leftMargin = l;
        lp.topMargin = t;
        mIndicator.setLayoutParams(lp);
        // 连续圆角半径跟着高度走，保持胶囊/超椭圆观感
        float density = getContext().getResources().getDisplayMetrics().density;
        mIndicator.radiusDp(Math.min(lp.height / 2f / density, 24f));
    }

    // ---------------------------------------------------------------- 样式

    private void styleAll() {
        for (int i = 0; i < mItems.size(); i++) {
            boolean active = i == mSelected;
            Item it = mItems.get(i);
            int color = active ? mActiveColor : mInactiveColor;
            if (it.icon != null) {
                it.icon.setColorFilter(color);
                it.icon.setAlpha(1f);
            }
            if (it.label != null) {
                it.label.setTextColor(color);
                it.label.setTypeface(null, active
                        ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                it.label.setAlpha(active ? 1f : 0.78f);
            }
        }
    }

    private int indexAt(float x) {
        int best = -1;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < mItems.size(); i++) {
            View v = mItems.get(i).view;
            if (x >= v.getLeft() && x <= v.getRight()) {
                return i;
            }
            float cx = (v.getLeft() + v.getRight()) / 2f;
            float d = Math.abs(x - cx);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /** 拖动切页：按住左右滑，松手停在哪就切到哪。 */
    private OnTouchListener mDragListener;

    public void installDrag() {
        mDragListener = new OnTouchListener() {
            private float downX;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getX();
                        dragging = false;
                        mPreview = mSelected;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        if (Math.abs(e.getX() - downX) > MiuixTheme.dp(getContext(), 6)) {
                            dragging = true;
                        }
                        if (dragging) {
                            int idx = indexAt(e.getX());
                            if (idx >= 0 && idx != mPreview) {
                                mPreview = idx;
                                int save = mSelected;
                                mSelected = idx;
                                styleAll();
                                moveIndicator(true);
                                mSelected = save;
                                v.performHapticFeedback(
                                        android.view.HapticFeedbackConstants.CLOCK_TICK);
                            }
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        int idx = indexAt(e.getX());
                        if (idx >= 0) {
                            select(idx, true);
                        } else {
                            styleAll();
                            moveIndicator(true);
                        }
                        mPreview = -1;
                        dragging = false;
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        styleAll();
                        moveIndicator(true);
                        mPreview = -1;
                        dragging = false;
                        return true;
                    default:
                        return false;
                }
            }
        };
        mPill.setOnTouchListener(mDragListener);
    }
}
