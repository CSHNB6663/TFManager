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

import com.rootterm.fm.CouiTheme;
import com.rootterm.fm.ThemeColors;

import java.util.ArrayList;
import java.util.List;

/**
 * COUI NavigationBar —— 移植自 ItosEO/COUI-Kit
 * {@code coui/src/main/java/com/itos/coui/navigation/NavigationBar.kt}（MPL 2.0）。
 *
 * <p>官方参数：胶囊高 56dp、左右内边距 12dp、项间距 8dp、项高 48dp、
 * 图标 24dp、图标与文字间距 2dp、文字 10sp Medium；
 * 选中色 E6 黑/白（230/255），未选中 B8 黑/白（184/255）；
 * 胶囊材质 COUI CouiNavigationBarDefaults.material。</p>
 *
 * <p>底部导航的 4 个入口、点击/拖动预选、角标、圆球模式保持与宿主兼容。</p>
 */
public class MiuixNavBar extends FrameLayout {

    public interface Listener {
        void onSelect(int index);
    }

    public static final class Item {
        public String title;
        public int iconRes;
        public String badgeText;
        public int badgeColor = 0xFF3482FF;
    }

    private final List<Item> mItems = new ArrayList<Item>();
    private final NavView mNav;
    private Listener mListener;
    private int mSelected;
    private int mPreview = -1;
    private boolean mOrbMode;
    private long mPreviewStart = 0;

    public MiuixNavBar(Context c) {
        super(c);
        setClipToPadding(false);
        mNav = new NavView(c);
        addView(mNav, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        setOnTouchListener(mTouch);
    }

    /** 兼容旧调用：COUI 底栏自绘，不抓磨砂底。 */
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

    public MiuixNavBar colors(int indicator, int active, int inactive) {
        mNav.invalidate();
        return this;
    }

    public View glass() {
        return this;
    }

    public void installDrag() {
    }

    public MiuixNavBar addItem(String title, int iconRes) {
        Item it = new Item();
        it.title = title;
        it.iconRes = iconRes;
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

    /** 兼容旧调用：COUI 底栏选中态由 selectedColor / 图标与文字 alpha 表达。 */
    public void setMotionStyle(int style) {
        mNav.invalidate();
    }

    public int getMotionStyle() {
        return 0;
    }

    public void select(int index, boolean notify) {
        if (index < 0 || index >= mItems.size()) return;
        boolean changed = index != mSelected;
        mSelected = index;
        mPreview = -1;
        mNav.invalidate();
        if (notify && mListener != null && changed) mListener.onSelect(index);
    }

    public int selected() {
        return mSelected;
    }

    private int indexAt(float x) {
        int n = mItems.size();
        if (n <= 0) return -1;
        float pad = 12f * density();
        float gap = 8f * density();
        float slot = 70f * density();
        float total = pad * 2 + slot * n + gap * (n - 1);
        float left = (getWidth() - total) / 2f + pad;
        int idx = (int) Math.floor((x - left) / (slot + gap));
        if (idx < 0) idx = 0;
        if (idx >= n) idx = n - 1;
        return idx;
    }

    private float density() {
        return getResources().getDisplayMetrics().density;
    }

    /** COUI NavigationBar 拖动预选 + 松手切页 + 触感。 */
    private final OnTouchListener mTouch = new OnTouchListener() {
        private float downX;
        private boolean dragging;
        private int downItem;
        private boolean leftDownItem;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            if (mOrbMode) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    dragging = false;
                    downItem = indexAt(e.getX());
                    leftDownItem = false;
                    mPreview = -1;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(e.getX() - downX) > 6f * density()) dragging = true;
                    if (dragging) {
                        int idx = indexAt(e.getX());
                        if (idx != downItem) leftDownItem = true;
                        if (idx >= 0 && idx != (mPreview >= 0 ? mPreview : mSelected)) {
                            mPreview = idx;
                            mPreviewStart = System.currentTimeMillis();
                            mNav.invalidate();
                            if (leftDownItem) {
                                v.performHapticFeedback(
                                        android.view.HapticFeedbackConstants.CLOCK_TICK);
                            }
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP: {
                    int idx = indexAt(e.getX());
                    int target = idx;
                    if (target < 0) target = mSelected;
                    mPreview = -1;
                    dragging = false;
                    select(target, true);
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    mPreview = -1;
                    dragging = false;
                    mNav.invalidate();
                    return true;
                default:
                    return false;
            }
        }
    };

    /** 唯一绘制视图：严格按 COUI NavigationBar 几何与配色绘制胶囊与 4 入口。 */
    private final class NavView extends View {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mClip = new Path();

        NavView(Context c) {
            super(c);
            setClickable(false);
            setFocusable(false);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            float d = density();
            int w = (int) ((24 + 70 * 4 + 8 * 3) * d);
            int h = (int) (56 * d);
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
            float d = density();
            int preview = mPreview >= 0 ? mPreview : mSelected;

            canvas.save();
            if (mOrbMode) {
                // 目录管理页左下圆球模式
                float r = Math.min(w, h) / 2f;
                drawCapsule(canvas, 0, 0, w, h, r, dark);
                Item it = mItems.get(Math.min(mSelected, n - 1));
                drawIcon(canvas, it.iconRes, w / 2f, h / 2f, 24 * d,
                        dark ? 0xE6FFFFFF : 0xE6000000);
                canvas.restore();
                return;
            }

            // COUI 胶囊：高 56dp，CouiCapsuleShape（真胶囊）
            drawCapsule(canvas, 0, 0, w, h, h / 2f, dark);

            // COUI 默认 showSelectionIndicator=false；按压预览由透明压感体现，这里不画额外胶囊。
            float pad = 12 * d;
            float gap = 8 * d;
            float slot = 70 * d;
            float startX = (w - (pad * 2 + slot * n + gap * (n - 1))) / 2f + pad;
            float cy = h / 2f;
            int fgSelected = dark ? 0xE6FFFFFF : 0xE6000000;
            int fgUnselected = dark ? 0xB8FFFFFF : 0xB8000000;

            for (int i = 0; i < n; i++) {
                Item it = mItems.get(i);
                float cx = startX + i * (slot + gap) + slot / 2f;
                boolean sel = i == preview;
                int color = sel ? fgSelected : fgUnselected;
                drawIcon(canvas, it.iconRes, cx, cy - 7.5f * d, 24 * d, color);
                mPaint.setShader(null);
                mPaint.setStyle(Paint.Style.FILL);
                mPaint.setColor(color);
                mPaint.setTextSize(10 * d);
                mPaint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                mPaint.setTextAlign(Paint.Align.CENTER);
                Paint.FontMetrics fm = mPaint.getFontMetrics();
                canvas.drawText(it.title, cx,
                        cy + 15f * d - (fm.ascent + fm.descent) / 2f, mPaint);
                if (it.badgeText != null && it.badgeText.length() > 0) {
                    float bx = cx + 12 * d, by = cy - 14 * d;
                    mPaint.setColor(it.badgeColor);
                    canvas.drawCircle(bx, by, 8 * d, mPaint);
                    mPaint.setColor(Color.WHITE);
                    mPaint.setTextSize(9 * d);
                    canvas.drawText(it.badgeText, bx, by - (fm.ascent + fm.descent) / 2f, mPaint);
                }
            }
            canvas.restore();
        }

        /** COUI CouiNavigationBarDefaults.material + 轮廓光棱边。 */
        private void drawCapsule(Canvas c, float x, float y, float w, float h, float r, boolean dark) {
            mClip.reset();
            mClip.addRoundRect(new RectF(x, y, x + w, y + h), r, r, Path.Direction.CW);
            mPaint.setShader(null);
            mPaint.setStyle(Paint.Style.FILL);
            if (dark) {
                mPaint.setColor(0xB3262626);
            } else {
                mPaint.setColor(0x99F5F5F5);
            }
            c.drawPath(mClip, mPaint);
            // 顶部光晕：firstColor 0xB3666666 COLOR_DODGE 近似
            Paint sh = new Paint(Paint.ANTI_ALIAS_FLAG);
            sh.setShader(new android.graphics.LinearGradient(0, y, 0, y + h,
                    new int[]{dark ? 0x1AFFFFFF : 0x66FFFFFF, 0x00000000},
                    null, android.graphics.Shader.TileMode.CLAMP));
            sh.setStyle(Paint.Style.FILL);
            c.drawPath(mClip, sh);
            // 轮廓光棱边：edgeAlpha 0.8/0.25
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(Math.max(1f, 1f * density()));
            mPaint.setColor(dark ? 0xCCFFFFFF : 0x40FFFFFF);
            c.drawPath(mClip, mPaint);
        }

        private void drawIcon(Canvas c, int res, float cx, float cy, float size, int color) {
            if (res == 0) return;
            android.graphics.drawable.Drawable dr =
                    getResources().getDrawable(res, getContext().getTheme());
            if (dr == null) return;
            dr.setBounds((int) (cx - size / 2), (int) (cy - size / 2),
                    (int) (cx + size / 2), (int) (cy + size / 2));
            dr.setTint(color);
            dr.draw(c);
        }
    }
}
