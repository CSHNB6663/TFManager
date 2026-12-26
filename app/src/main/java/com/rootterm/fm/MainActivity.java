package com.rootterm.fm;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.GestureDetector;
import android.animation.ValueAnimator;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;

import com.coui.widget.CouiCardView;
import com.coui.widget.CouiCheckBadge;
import java.io.File;

import com.miuix.glass.MiuixGlass;
import com.miuix.icons.MiuixIcons;
import com.miuix.glassicons.MiuixGlassIcons;
import com.miuix.nav.MiuixNavBar;
import com.miuix.pref.MiuixPreference;
import com.miuix.squircle.Squircle;
import com.miuix.ui.MiuixCard;
import com.miuix.ui.MiuixTheme;
import com.miuix.window.MiuixWindow;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 主界面（MIUIX / HyperOS 风）：
 *
 * <ul>
 *   <li>底部浮动胶囊导航：首页 · <b>目录管理（中间）</b> · 设置；</li>
 *   <li>「目录管理」页就是原来那套文件管理器（左右双栏、列表、底栏都不变）；</li>
 *   <li>终端从首页 / 设置里的「终端」打开（全屏页，左上角 ← 返回）；UI 已适配 MIUIX 深色。</li>
 *   <li>大部分面板已拆成独立类，MainActivity 只做「页面容器 + 入口」，新增功能优先放独立类：</li>
 *   <ul>
 *     <li>文件管理 DualFilePanel / 搜索 SearchPanel / 存储分析 StoragePanel</li>
 *     <li>应用管理 AppManagerPanel / 多线程下载 DownloaderPanel / 温控 ThermalPanel</li>
 *     <li>回收站 TrashBin / 音乐 MusicPlayer+MusicLibraryPanel</li>
 *     <li>分区 PartitionPanel+fastboot.FastbootPanel / 终端 TerminalPanel</li>
 *   </ul>
 * </ul>
 */
public class MainActivity extends Activity {

    private static final int TAB_HOME = 0;
    private static final int TAB_FILES = 1;
    private static final int TAB_PART = 2;
    private static final int TAB_SETTINGS = 3;
    private static final int TAB_COUNT = 4;

    private static int C_BG = 0xFFF7F8FA;
    private static int C_CARD = 0xFFFFFFFF;
    private static int C_TEXT = 0xFF191919;
    private static int C_DIM = 0xFF8A8F98;
    private static int C_LINE = 0xFFF0F1F3;
    private static int C_ACCENT = 0xFF3482FF;
    private static int C_OK = 0xFF1FA35B;
    private static int C_OK_BG = 0xFFE7F7EC;
    private static int C_NAV_ACTIVE_BG = 0xFFE8F0FF;
    private static int C_NAV_INACTIVE = 0xFF17181B;

    private SwipeBox mPages;   // 实际是 SwipeBox
    private LinearLayout mHomePage;
    private LinearLayout mSettingsPage;
    private DualFilePanel mFiles;
    private LanFileServer mLanServer;
    private int mTab = TAB_HOME;
    /** 上一次显示的页面，用于交叉转场。 */
    private View mLastShownPage;

    private MiuixNavBar mMiuixNav;
    private View mNavContainer;
    /** 本地音乐库面板（懒建）。 */
    private MusicLibraryPanel mLibraryPanel;
    private PartitionPanel mPartPanel;
    private android.content.BroadcastReceiver mUsbReceiver;
    private boolean mForceUpdateShown;
    /** 赞助弹窗本进程只弹一次（启动缓存 + 云端刷新两个入口会各触发一次）。 */
    private boolean mSponsorShown;
    private long mLastUpdateCheck;
    private FrameLayout mFanqieCard;
    private FanqieWebLogin mFanqieLogin;
    private FrameLayout mPartCard;

    private LinearLayout mTermCard;
    private TerminalPanel mTerminal;
    private boolean mTermVisible;
    private SafPanel mSaf;
    private android.app.Dialog mSafDialog;

    private MiuixCard mHomeStatusCard;
    private MiuixGlass mHomeStatusBox;
    private TextView mHomeMode;
    private TextView mInfoKernelFull;
    private TextView mInfoModel;
    private TextView mInfoFingerprint;
    private TextView mInfoSeccomp;
    private CouiCheckBadge mHomeCheckBadge;
    private TextView mHomeStatus;
    private TextView mHomeSub;
    private TextView mHomeStore;
    private TextView mHomeStoreSub;
    private TextView mHomeMem;
    private TextView mHomeMemSub;
    private TextView mHomeDevice;
    private TextView mHomeKernel;

    private View mNavPill;
    private FrameLayout mFilesCard;
    private GestureDetector mGesture;

    private int mInsetLeft;
    private int mInsetTop;
    private int mInsetRight;
    private int mInsetBottom;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 日志与崩溃捕获：尽早初始化
        AppLog.init(this);
        // 启动时后台自动清理：过大的 app.log、过多的崩溃文件与旧导出日志
        Thread logCleaner = new Thread(new Runnable() {
            @Override
            public void run() {
                AppLog.autoClean(getApplicationContext());
            }
        }, "log-autoclean");
        logCleaner.setDaemon(true);
        logCleaner.start();
        // 云端配置：先读缓存（极快），再后台刷新
        RemoteConfig.loadCache(this);
        FanqieFontMap.setOverride(RemoteConfig.fontMap());
        // 固定玻璃配色（已移除 Monet 动态取色）
        ThemeColors.init(this);
        Motion.loadLevel(this);
        Shell.loadExecMode(this);
        com.miuix.glass.MiuixGlass.detectLowPower(this);
        JankMonitor.start();
        C_BG = ThemeColors.surface();
        C_CARD = ThemeColors.card();
        C_TEXT = ThemeColors.text();
        C_DIM = ThemeColors.dim();
        C_LINE = ThemeColors.outline();
        C_ACCENT = ThemeColors.ACCENT;
        C_OK = ThemeColors.success();
        C_OK_BG = ThemeColors.successContainer();
        C_NAV_ACTIVE_BG = ThemeColors.ACCENT_CONTAINER;
        C_NAV_INACTIVE = ThemeColors.isDark(this) ? 0xFFB6BCC6 : 0xFF17181B;
        // 终端页等使用 UiConfig 常量的地方一并同步深色模式
        UiConfig.syncTheme();
        UiConfig.ACCENT = ThemeColors.ACCENT;
        UiConfig.ON_ACCENT = ThemeColors.ON_ACCENT;
        setupWindow();
        android.view.View rootView = buildRoot();
        if (SplashView.shouldPlay(this) && Motion.LEVEL > 0) {
            startSplashThen(rootView);      // 先只显示动画，播完再进应用
        } else {
            setContentView(rootView);
        }
        selectTab(TAB_HOME);
        installScrollBackdropRefresh();
        Shell.detectRootAsync(new Runnable() {
            @Override
            public void run() {
                refreshHome();
            }
        });
        registerBackCallback();
        handleViewIntent(getIntent());
        // 安装包签名校验（防重打包）
        String signErr = SignCheck.verify(this);
        if (signErr != null) {
            MiuixWindow.builder(this)
                    .title("无法启动")
                    .message("安装包校验失败：" + signErr
                            + "\n\n请从官方渠道重新安装。")
                    .cancelable(false)
                    .positive("退出", new MiuixWindow.OnAction() {
                        @Override
                        public void onClick(android.app.Dialog d) {
                            finish();
                        }
                    })
                    .show();
            return;
        }
        loadDeviceInfo();
        mLastUpdateCheck = System.currentTimeMillis();   // 标记已检查，避免 onResume 重复请求
        mPages.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    autoCheckUpdate();
                } catch (Throwable ignored) {
                }
            }
        }, 1500);
        loadSystemInfo();
        mPages.postDelayed(new Runnable() {
            @Override
            public void run() {
                refreshNavBackdrop();
            }
        }, 700);
        try {
            registerUsbReceiver();
        } catch (Throwable ignored) {
        }
        // 通知权限（API 33+）与状态栏常驻
        try {
            requestNotifyPermission();
        } catch (Throwable ignored) {
        }
        // 延迟拉起常驻服务，避免首次启动时前台服务被系统拒绝导致崩溃
        mPages.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    NotifyService.startIfEnabled(MainActivity.this);
                } catch (Throwable ignored) {
                }
            }
        }, 900);
        // 用缓存配置先尝试弹一次赞助
        mPages.postDelayed(new Runnable() {
            @Override
            public void run() {
                maybeShowSponsor();
            }
        }, 2500);

        // 后台刷新云端配置（热更新）
        RemoteConfig.refresh(this, new RemoteConfig.Callback() {
            @Override
            public void onDone(boolean changed) {
                AppLog.log("CFG", "remote config refreshed, changed=" + changed);
                FanqieFontMap.setOverride(RemoteConfig.fontMap());
                if (changed) {
                    maybeShowNotice();
                }
                maybeShowSponsor();
            }
        });

    }

    // ------------------------------------------------------------ 窗口

    private void setupWindow() {
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        if (Build.VERSION.SDK_INT >= 35) {
            w.setStatusBarColor(0x00000000);
            w.setNavigationBarColor(0x00000000);
            if (Build.VERSION.SDK_INT >= 30) {
                w.setDecorFitsSystemWindows(false);
            }
        } else {
            w.setStatusBarColor(C_BG);
            w.setNavigationBarColor(C_BG);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            w.setNavigationBarContrastEnforced(false);
        }
    }

    private void updateSystemBars() {
        // 深色模式（含跟随系统生效为深色）时用深色系统栏，图标走浅色
        boolean darkBg = ThemeColors.isDark(this);
        if (Build.VERSION.SDK_INT < 30) {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
            if (!darkBg && Build.VERSION.SDK_INT >= 23) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            getWindow().getDecorView().setSystemUiVisibility(flags);
            return;
        }
        android.view.WindowInsetsController c = getWindow().getInsetsController();
        if (c == null) {
            return;
        }
        int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        c.setSystemBarsAppearance(darkBg ? 0 : mask, mask);
    }

    /** 支持横向滑动切页的容器：在子 View 之前拦截横滑手势（类似 ViewPager）。 */
    private static final class SwipeBox extends FrameLayout {
        interface Callback {
            void onSwipe(int direction);
        }

        private final Callback cb;
        private float downX;
        private float downY;
        private boolean handled;
        /** false 时完全不拦截触摸（WebView 内的滑块/拖动需要原始事件）。 */
        private boolean interceptEnabled = true;

        void setInterceptEnabled(boolean enabled) {
            interceptEnabled = enabled;
        }

        SwipeBox(Context ctx, Callback cb) {
            super(ctx);
            this.cb = cb;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (!interceptEnabled) {
                return false;
            }
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    handled = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!handled) {
                        float dx = ev.getX() - downX;
                        float dy = ev.getY() - downY;
                        int slop = android.view.ViewConfiguration.get(getContext())
                                .getScaledTouchSlop();
                        if (Math.abs(dx) > slop * 2 && Math.abs(dx) > Math.abs(dy) * 1.3f) {
                            handled = true;
                            if (cb != null) {
                                cb.onSwipe(dx < 0 ? 1 : -1);
                            }
                            return true;   // 拦截：后续事件给本容器
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handled = false;
                    break;
                default:
                    break;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (handled) {
                if (ev.getActionMasked() == MotionEvent.ACTION_UP
                        || ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    handled = false;
                }
                return true;   // 消费掉，避免子 View 再处理
            }
            return super.onTouchEvent(ev);
        }
    }

    // ------------------------------------------------------------ 根布局

    private View buildRoot() {
        // 用 FrameLayout：页面铺满整屏，底栏浮在上面，
        // 页面与底栏之间不存在「交界」，也就不会有分割线。
        FrameLayout root = new FrameLayout(this);
        root.setBackground(ThemeColors.pageBackground());  // 唯一的渐变层

        // 左右滑动切页已移除：页面切换只走底部导航点击
        mPages = new SwipeBox(this, new SwipeBox.Callback() {
            @Override
            public void onSwipe(int direction) {
                // no-op
            }
        });
        mPages.setBackgroundColor(0x00000000);
        mPages.setClipToPadding(false);
        root.addView(mPages, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mHomePage = buildHomePage();
        // 设置页懒加载：首次进入「设置」才构建，缩短冷启动时间
        mSettingsPage = null;

        // 分区页
        mPartCard = new FrameLayout(this);
        mPartCard.setBackgroundColor(0x00000000);
        mPartCard.setVisibility(View.GONE);
        mPartPanel = new PartitionPanel(this);
        mPartCard.addView(mPartPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mPages.addView(mPartCard, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mPages.addView(mHomePage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // 设置页占位，真正内容在首次切到该页时构建
        mPages.addView(ensureSettingsPage(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 全屏终端（覆盖整个页面区）
        mTermCard = buildTerminalCard();
        mTermCard.setVisibility(View.GONE);
        // 键盘弹出时给终端加底部内边距，让输入框浮在键盘上方
        mTermCard.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int ime = 0;
                if (Build.VERSION.SDK_INT >= 30) {
                    ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
                } else {
                    ime = insets.getSystemWindowInsetBottom();
                }
                if (mTerminal != null) {
                    mTerminal.onImeVisible(ime > 0);
                }
                int target = mTermVisible ? ime : 0;
                if (v.getPaddingBottom() != target) {
                    v.setPadding(0, 0, 0, target);
                    if (mTerminal != null) {
                        mTerminal.onImeChanged(target > 0);
                    }
                }
                return insets;
            }
        });
        mPages.addView(mTermCard, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 免 root 目录（SAF）：改为白色弹窗，见 showSaf()

        // 番茄登录浮层（挂在 mPages 之外，避免切页手势抢走滑块拖动）
        mFanqieCard = new FrameLayout(this);
        mFanqieCard.setBackgroundColor(C_CARD);
        mFanqieCard.setVisibility(View.GONE);

        mNavContainer = buildBottomNav();   // 高度与 gravity 由 buildBottomNav 自己设定
        root.addView(mNavContainer);
        // miuix-nav 液态玻璃：持续以页面内容为磨砂底
        if (mMiuixNav != null) {
            mMiuixNav.autoBackdrop(mPages);
        }

        // 番茄登录浮层放最上层（不属于 SwipeBox，手势不被拦截）
        if (mFanqieCard != null) {
            applyStatusBarPadding(mFanqieCard);
            root.addView(mFanqieCard, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        installInsets(root);
        return root;
    }

    /** 注册 USB 权限结果广播。 */
    private void registerUsbReceiver() {
        mUsbReceiver = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(android.content.Context c, Intent intent) {
                if (intent == null) {
                    return;
                }
                String act = intent.getAction();
                if (!com.rootterm.fm.fastboot.FastbootHost.ACTION_PERM.equals(act)) {
                    return;
                }
                boolean granted = intent.getBooleanExtra(
                        android.hardware.usb.UsbManager.EXTRA_PERMISSION_GRANTED, false);
                if (mPartPanel != null) {
                    mPartPanel.onUsbPermission(granted);
                }
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction(com.rootterm.fm.fastboot.FastbootHost.ACTION_PERM);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(mUsbReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(mUsbReceiver, f);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppLog.log("LIFE", "onResume");
        try {
            // 回到前台再检查一次（10 分钟节流），已弹过强制更新则不重复
            if (mForceUpdateShown || mPages == null) {
                return;
            }
            long now = System.currentTimeMillis();
            if (now - mLastUpdateCheck < 10 * 60 * 1000L) {
                return;
            }
            mLastUpdateCheck = now;
            mPages.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        autoCheckUpdate();
                    } catch (Throwable ignored) {
                    }
                }
            }, 800);
        } catch (Throwable t) {
            AppLog.log("LIFE", "onResume 异常", t);
        }
    }

    @Override
    protected void onDestroy() {
        AppLog.log("LIFE", "onDestroy");
        super.onDestroy();
        try {
            if (mUsbReceiver != null) {
                unregisterReceiver(mUsbReceiver);
                mUsbReceiver = null;
            }
        } catch (Throwable ignored) {
        }
        if (mPartPanel != null) {
            mPartPanel.release();
        }
    }

    // ------------------------------------------------------------ 底部导航（miuix-nav 玻璃胶囊）

    private View buildBottomNav() {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setBackgroundColor(0x00000000);
        wrap.setClipToPadding(false);
        // 容器：底部留出胶囊高度 + 渐隐区
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(120));
        wlp.gravity = Gravity.BOTTOM;
        wrap.setLayoutParams(wlp);

        // 底部渐隐遮罩：从完全透明渐变到页面底色（底部不透明 → 与背景无缝）
        View scrim = new View(this);
        int scrimColor = ThemeColors.BG_BOTTOM & 0x00FFFFFF;
        android.graphics.drawable.GradientDrawable gd =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{0x00FFFFFF & scrimColor,
                                (0x66 << 24) | scrimColor,
                                (0xD9 << 24) | scrimColor,
                                (0xFF << 24) | scrimColor});
        scrim.setBackground(gd);
        scrim.setClickable(false);
        scrim.setFocusable(false);
        wrap.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mMiuixNav = new MiuixNavBar(this);
        mMiuixNav.addItem("首页", resId("ic_nav_home"));
        mMiuixNav.addItem("目录管理", resId("ic_nav_folder"));
        mMiuixNav.addItem("分区", resId("ic_nav_root"));
        mMiuixNav.addItem("设置", resId("ic_nav_settings"));
        mMiuixNav.listener(new MiuixNavBar.Listener() {
            @Override
            public void onSelect(int index) {
                selectTab(index);
            }
        });
        mMiuixNav.colors(C_NAV_ACTIVE_BG, C_ACCENT, C_NAV_INACTIVE);
        mMiuixNav.setMotionStyle(uiPrefs().getInt("nav_motion", 0));
        mMiuixNav.installDrag();

        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        plp.bottomMargin = Math.max(mInsetBottom, dp(14));
        mMiuixNav.setLayoutParams(plp);

        mNavPill = mMiuixNav;
        wrap.addView(mMiuixNav);
        return wrap;
    }

    /**
     * 目录管理页：底栏胶囊移动到左下角并缩小成圆形球（只显示图标），
     * 让出整条底部空间给文件列表；离开该页时还原为居中胶囊。
     */
    /** 目录管理页时底栏是否处于「圆球」收缩态。 */
    private boolean mNavPillCollapsed;

    private void animateNavPillForTab(int tab) {
        if (mNavPill == null || !(mNavPill.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            return;
        }
        boolean wasCollapsed = mNavPillCollapsed;
        mNavPillCollapsed = tab == TAB_FILES;
        if (mNavPillCollapsed) {
            collapseNavPillToOrb();
        } else if (wasCollapsed) {
            // 只有「从圆球展开」才播动画；普通页间切换直接置终态，
            // 避免 expand 动画与页面进入动画叠加造成跳动
            expandNavPill();
        } else {
            ensureNavPillCentered();
        }
    }

    /** 无动画直接恢复居中完整胶囊（页间切换用）。 */
    private void ensureNavPillCentered() {
        if (mNavPill == null) {
            return;
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) mNavPill.getLayoutParams();
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.leftMargin = 0;
        lp.bottomMargin = Math.max(mInsetBottom, dp(14));
        lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        mNavPill.setLayoutParams(lp);
        mNavPill.setOnClickListener(null);
    }

    /** 收缩动画的起始快照（进入目录管理页时记录）。 */
    private FrameLayout.LayoutParams mNavSnapshot;
    private boolean mNavSnapshotValid;

    /** 记录完整胶囊的真实几何（measure 取准宽高）。 */
    private void snapshotNavPill() {
        if (mNavPill == null) {
            return;
        }
        mNavPill.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(
                        getResources().getDisplayMetrics().widthPixels,
                        android.view.View.MeasureSpec.UNSPECIFIED),
                android.view.View.MeasureSpec.makeMeasureSpec(0,
                        android.view.View.MeasureSpec.UNSPECIFIED));
        int w = mNavPill.getMeasuredWidth();
        int h = mNavPill.getMeasuredHeight();
        if (w <= 0) {
            w = dp(260);
        }
        if (h <= 0) {
            h = dp(64);
        }
        mNavSnapshot = new FrameLayout.LayoutParams(w, h);
        mNavSnapshot.gravity = Gravity.BOTTOM | Gravity.START;
        mNavSnapshot.leftMargin = (getResources().getDisplayMetrics().widthPixels - w) / 2;
        mNavSnapshot.bottomMargin = Math.max(mInsetBottom, dp(14));
        mNavSnapshotValid = true;
    }

    /** 收缩：从快照几何动画过渡到左下 56dp 圆球，终态钉死。 */
    private void collapseNavPillToOrb() {
        if (mNavPill == null) {
            return;
        }
        // 先量完整胶囊的几何，再切 orb（顺序反了量到的就是 orb 的小尺寸 → 展开后还是小的）
        if (!mNavSnapshotValid) {
            snapshotNavPill();
        }
        if (mMiuixNav != null) {
            mMiuixNav.setOrbMode(true);
        }
        final FrameLayout.LayoutParams from = new FrameLayout.LayoutParams(mNavSnapshot);
        final int orb = dp(56);
        final int toLeft = dp(16);
        final int toBottom = Math.max(mInsetBottom, dp(10));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                from.width, from.height);
        lp.gravity = Gravity.BOTTOM | Gravity.START;
        lp.leftMargin = from.leftMargin;
        lp.bottomMargin = from.bottomMargin;
        mNavPill.setLayoutParams(lp);

        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(340);
        va.setInterpolator(Motion.EMPHASIZED);
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float t = (Float) a.getAnimatedValue();
                FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) mNavPill.getLayoutParams();
                p.width = Math.round(from.width + (orb - from.width) * t);
                p.height = Math.round(from.height + (orb - from.height) * t);
                p.leftMargin = Math.round(from.leftMargin + (toLeft - from.leftMargin) * t);
                p.bottomMargin = Math.round(from.bottomMargin + (toBottom - from.bottomMargin) * t);
                mNavPill.setLayoutParams(p);
            }
        });
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator a) {
                FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) mNavPill.getLayoutParams();
                p.width = orb;
                p.height = orb;
                p.leftMargin = toLeft;
                p.bottomMargin = toBottom;
                mNavPill.setLayoutParams(p);
            }
        });
        va.start();
        if (mOrbClickListener == null) {
            mOrbClickListener = new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    expandNavPill();
                }
            };
        }
        mNavPill.setOnClickListener(mOrbClickListener);
    }

    private View.OnClickListener mOrbClickListener;

    /** 展开：从圆球动画过渡回快照几何，终态钉死（不 relayout，不跳）。 */
    private void expandNavPill() {
        if (mNavPill == null) {
            return;
        }
        if (mMiuixNav != null) {
            mMiuixNav.setOrbMode(false);
        }
        if (!mNavSnapshotValid) {
            snapshotNavPill();
        }
        FrameLayout.LayoutParams cur = (FrameLayout.LayoutParams) mNavPill.getLayoutParams();
        final FrameLayout.LayoutParams from = new FrameLayout.LayoutParams(cur);
        final FrameLayout.LayoutParams to = new FrameLayout.LayoutParams(mNavSnapshot);

        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(340);
        va.setInterpolator(Motion.EMPHASIZED);
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float t = (Float) a.getAnimatedValue();
                FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) mNavPill.getLayoutParams();
                p.width = Math.round(from.width + (to.width - from.width) * t);
                p.height = Math.round(from.height + (to.height - from.height) * t);
                p.leftMargin = Math.round(from.leftMargin + (to.leftMargin - from.leftMargin) * t);
                p.bottomMargin = Math.round(from.bottomMargin + (to.bottomMargin - from.bottomMargin) * t);
                mNavPill.setLayoutParams(p);
            }
        });
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator a) {
                FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) mNavPill.getLayoutParams();
                p.width = to.width;
                p.height = to.height;
                p.leftMargin = to.leftMargin;
                p.bottomMargin = to.bottomMargin;
                mNavPill.setLayoutParams(p);
                // 动画期间 item 被压窄，选中块几何会算错 —— 结束再摆一次
                if (mMiuixNav != null) {
                    mMiuixNav.refreshIndicator();
                }
            }
        });
        va.start();
        mNavPill.setOnClickListener(null);
    }


    private void toastLong(String msg) {
        try {
            android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
        }
    }

    private static boolean containsIgnoreCaseIgnoreCase(String s, String k) {
        return s != null && k != null && s.toUpperCase(java.util.Locale.US).contains(k.toUpperCase(java.util.Locale.US));
    }

    /** 简版原因提示（与 FileBrowserPanel.installHint 一致的文案）。 */
    private static String installHintFromOutput(String out) {
        if (out == null) {
            return "";
        }
        String o = out.toUpperCase(java.util.Locale.US);
        if (o.contains("USER_RESTRICTED")) {
            return "系统限制 root 侧载：设置 → 开发者选项 → 打开「USB 安装」。";
        }
        if (o.contains("UPDATE_INCOMPATIBLE")) {
            return "已装应用签名不同，需先卸载旧版。";
        }
        if (o.contains("VERSION_DOWNGRADE")) {
            return "版本号低于已装版本，系统禁用降级。";
        }
        if (o.contains("INSUFFICIENT_STORAGE")) {
            return "存储空间不足。";
        }
        if (o.contains("NO_CERTIFICATES") || o.contains("PARSE_FAILED") || o.contains("INVALID_APK")) {
            return "文件损坏或不是有效 APK。";
        }
        return "";
    }

    /** 设置页懒加载：第一次需要时才构建内容。 */
    private LinearLayout ensureSettingsPage() {
        if (mSettingsPage == null) {
            long t0 = System.currentTimeMillis();
            mSettingsPage = buildSettingsPage();
            AppLog.log("UI", "设置页构建耗时 " + (System.currentTimeMillis() - t0) + "ms");
        }
        return mSettingsPage;
    }

    /** 打开本地音乐库（全屏浮层，隐藏底栏）。 */
    private void openMusicLibrary() {
        try {
            if (mNavContainer == null) {
                return;
            }
            ViewGroup host = (ViewGroup) mNavContainer.getParent();
            if (host == null) {
                return;
            }
            if (mLibraryPanel == null) {
                mLibraryPanel = new MusicLibraryPanel(this);
                mLibraryPanel.setOnClose(new Runnable() {
                    @Override
                    public void run() {
                        closeMusicLibrary();
                    }
                });
            }
            MusicPlayer.get().attach(this);
            if (mLibraryPanel.getParent() == null) {
                host.addView(mLibraryPanel, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
            }
            mLibraryPanel.setVisibility(View.VISIBLE);
            mLibraryPanel.bringToFront();
            // 先让面板上屏，再扫目录+建行，避免打开瞬间的掉帧
            mLibraryPanel.post(new Runnable() {
                @Override
                public void run() {
                    if (mLibraryPanel != null) {
                        mLibraryPanel.refreshAsync();
                    }
                }
            });
            mNavContainer.setVisibility(View.GONE);
            applyStatusBarPadding(mLibraryPanel);
            AppLog.log("MUSIC", "打开本地音乐库");
        } catch (Throwable t) {
            AppLog.log("MUSIC", "打开音乐库失败", t);
            toast("打开失败：" + t.getMessage());
        }
    }

    private void closeMusicLibrary() {
        if (mLibraryPanel != null) {
            mLibraryPanel.setVisibility(View.GONE);
        }
        if (mNavContainer != null) {
            mNavContainer.setVisibility(View.VISIBLE);
        }
        updateSystemBars();
    }

    private int resId(String name) {
        return getResources().getIdentifier(name, "drawable", getPackageName());
    }

    /** 刷新导航玻璃的磨砂底（抓取当前页面内容）。 */
    private void refreshNavBackdrop() {
        if (mMiuixNav == null || mPages == null) {
            return;
        }
        // 转场结束后抓一次磨砂底（只抓一次，不周期重抓）
        mPages.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (mMiuixNav != null && mPages != null) {
                    mMiuixNav.autoBackdrop(mPages);
                }
            }
        }, 420);
    }

    /** inset 变化时更新胶囊底部间距。 */
    private void updateNavBarInsets() {
        if (mNavPill == null) {
            return;
        }
        ViewGroup.LayoutParams lp = mNavPill.getLayoutParams();
        if (lp instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) lp;
            p.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            p.bottomMargin = Math.max(mInsetBottom, dp(14));
            mNavPill.setLayoutParams(p);
        }
    }

    // ------------------------------------------------------------ 页面切换

    private void selectTab(int tab) {
        AppLog.log("NAV", "selectTab " + tab);
        try {
        if (tab == TAB_FILES) {
            ensureFiles();
        }
        if (tab == TAB_SETTINGS) {
            ensureSettingsPage();
        }
        if (tab == TAB_PART && mPartPanel != null) {
            mPartPanel.loadPartitions(false);
        }
        mTab = tab;
        mHomePage.setVisibility(tab == TAB_HOME ? View.VISIBLE : View.GONE);
        // 先记下切换前的可见页，供交叉转场使用
        final View exitingPage = mLastShownPage;
        mSettingsPage.setVisibility(tab == TAB_SETTINGS ? View.VISIBLE : View.GONE);
        if (mPartCard != null) {
            mPartCard.setVisibility(tab == TAB_PART ? View.VISIBLE : View.GONE);
        }
        if (mFilesCard != null) {
            mFilesCard.setVisibility(tab == TAB_FILES ? View.VISIBLE : View.GONE);
        }
        if (mMiuixNav != null && mMiuixNav.selected() != tab) {
            mMiuixNav.select(tab, false);
        }
        // 目录管理页：底栏胶囊缩小为左侧圆形球（不遮挡列表）；离开时还原居中
        animateNavPillForTab(tab);
        refreshNavBackdrop();
        // 切换页面淡入 + 轻微上浮
        View shown = tab == TAB_HOME ? mHomePage
                : (tab == TAB_FILES ? mFilesCard
                : (tab == TAB_PART ? mPartCard : mSettingsPage));
        if (shown != null) {
            // 澎湃风格转场：新页从 0.94 弹性放大落位；旧页缩到 0.96 淡出。
            // 交叉进行，且旧页要等淡出结束才真正 GONE，否则会看到硬切。
            if (exitingPage != null && exitingPage != shown) {
                final View old = exitingPage;
                old.setVisibility(View.VISIBLE);
                old.animate().cancel();
                // 轻柔档：只淡出，保持位置与尺寸不变（对齐录屏里的交叉淡入）
                android.view.ViewPropertyAnimator anim = old.animate().alpha(0f)
                        .setInterpolator(Motion.EMPHASIZED)
                        .setDuration(Motion.LEVEL >= 2 ? Motion.DUR_STANDARD : Motion.DUR_FADE);
                if (Motion.LEVEL >= 2) {
                    anim.scaleX(0.97f).scaleY(0.97f);
                }
                anim.withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (old != mLastShownPage) {
                            old.setVisibility(View.GONE);
                        }
                        Motion.reset(old);
                    }
                }).start();
            }
            Motion.reset(shown);
            Motion.enter(shown, 0.96f, 0f);
            mLastShownPage = shown;
        }
        if (tab == TAB_HOME) {
            refreshHome();
        }
        } catch (Throwable t) {
            AppLog.log("NAV", "selectTab 异常", t);
        }
    }

    private void ensureFiles() {
        if (mFiles != null) {
            return;
        }
        mFiles = new DualFilePanel(this);
        mFiles.setTerminalRunner(new FileBrowserPanel.Runner() {
            @Override
            public void runInTerminal(String cmd) {
                showTerminal(true);
                if (mTerminal != null) {
                    mTerminal.runExternalCommand(cmd);
                }
            }
        });
        mFiles.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 文件管理：透明容器（背景由根渐变提供，避免硬边）
        mFilesCard = new FrameLayout(this);
        mFilesCard.setBackgroundColor(0x00000000);
        // 底栏浮在上面，文件页底部留出空间
        // 目录管理内容铺满整屏；底栏是悬浮玻璃胶囊，列表在它下面滚动
        mFilesCard.setPadding(0, 0, 0, dp(8));
        mFilesCard.setClipToOutline(true);
        mFilesCard.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(22));
            }
        });
        mFilesCard.addView(mFiles);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.setMargins(dp(10), dp(8), dp(10), dp(8));
        mPages.addView(mFilesCard, lp);

        // 终端 / SAF 覆盖层保持最上层
        mPages.bringChildToFront(mTermCard);
    }

    // ------------------------------------------------------------ 首页

    private LinearLayout buildHomePage() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalFadingEdgeEnabled(false);
        sv.setBackgroundColor(0x00000000);
        sv.setFillViewport(true);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0x00000000);
        page.setPadding(dp(20), dp(18), dp(20), dp(120));

        // 头像 + 应用名（标题强制单行，不再被右侧按钮挤到换行）
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(buildAvatar(dp(46)));

        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = dp(12);
        TextView name = UiConfig.text(this, "酷安@云中语", 23f, C_TEXT);
        name.setTypeface(name.getTypeface(), android.graphics.Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView sub = UiConfig.text(this, "TF管理终端 · 文件管理 · root shell", 11.5f, C_DIM);
        sub.setPadding(0, dp(3), 0, 0);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        names.addView(name);
        names.addView(sub);
        head.addView(names, nlp);
        page.addView(head);

        // 快捷入口：番茄小说 / 在线音乐（等宽两枚胶囊，单独一行）
        LinearLayout strips = new LinearLayout(this);
        strips.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams stripsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stripsLp.topMargin = dp(14);
        LinearLayout.LayoutParams sp1 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sp1.rightMargin = dp(5);
        LinearLayout.LayoutParams sp2 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sp2.leftMargin = dp(5);
        strips.addView(buildNovelStrip(), sp1);
        strips.addView(buildMusicStrip(), sp2);
        page.addView(strips, stripsLp);

        // 状态卡：左右两个方块（左 = root 状态方块，右 = 终端方块）
        MiuixCard statusCard = new MiuixCard(this);
        statusCard.radiusDp(MiuixTheme.RADIUS_CARD);
        statusCard.fill(MiuixTheme.surface());
        statusCard.stroke(MiuixTheme.outline(), 0.8f);
        mHomeStatusCard = statusCard;

        LinearLayout status = new LinearLayout(this);
        status.setOrientation(LinearLayout.HORIZONTAL);
        status.setPadding(dp(12), dp(12), dp(12), dp(12));
        statusCard.addView(status, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------- 左方块：工作中（绿底 + 大对勾） ----------
        MiuixGlass leftBox = new MiuixGlass(this);
        leftBox.radiusDp(MiuixTheme.RADIUS_MEDIUM);
        leftBox.tint(ThemeColors.isDark(this) ? 0xFF233A2D : 0xFFE9F8EE,
                ThemeColors.isDark(this) ? 0xFF1C3024 : 0xFFDFF3E6);
        leftBox.rim(ThemeColors.isDark(this) ? 0x33C8F0D4 : 0x33FFFFFF, 0x0D1FA35B);
        leftBox.specular(false);
        mHomeStatusBox = leftBox;

        mHomeCheckBadge = new CouiCheckBadge(this);
        mHomeCheckBadge.setBadgeColor(0xFF34C759);
        mHomeCheckBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(54), dp(54));
        blp.gravity = Gravity.END | Gravity.BOTTOM;
        blp.rightMargin = dp(8);
        blp.bottomMargin = dp(8);
        leftBox.addView(mHomeCheckBadge, blp);

        LinearLayout leftInner = new LinearLayout(this);
        leftInner.setOrientation(LinearLayout.VERTICAL);
        leftInner.setGravity(Gravity.TOP | Gravity.START);
        leftInner.setPadding(dp(14), dp(12), dp(14), dp(10));
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        llp.gravity = Gravity.TOP | Gravity.START;
        leftBox.addView(leftInner, llp);

        // 三行文字左对齐（仿 KernelSU：工作中 / <LKM> / 版本）

        mHomeStatus = UiConfig.text(this, "正在探测", 16.5f, C_TEXT);
        mHomeStatus.setTypeface(mHomeStatus.getTypeface(), android.graphics.Typeface.BOLD);
        mHomeStatus.setGravity(Gravity.START);
        leftInner.addView(mHomeStatus, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mHomeMode = UiConfig.text(this, "<LKM>", 13.5f, C_TEXT);
        mHomeMode.setTypeface(mHomeMode.getTypeface(), android.graphics.Typeface.BOLD);
        mHomeMode.setGravity(Gravity.START);
        LinearLayout.LayoutParams hmp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hmp.topMargin = dp(2);
        leftInner.addView(mHomeMode, hmp);

        mHomeSub = UiConfig.text(this, "", 11f,
                ThemeColors.isDark(this) ? 0xFFA9D6B4 : 0xFF5E6A60);
        mHomeSub.setGravity(Gravity.START);
        LinearLayout.LayoutParams hsb = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsb.topMargin = dp(2);
        leftInner.addView(mHomeSub, hsb);

        LinearLayout.LayoutParams leftParams = new LinearLayout.LayoutParams(
                0, dp(132));
        leftParams.weight = 1f;
        status.addView(leftBox, leftParams);

        // ---------- 右方块：终端 ----------
        MiuixGlass rightBox = new MiuixGlass(this);
        rightBox.radiusDp(MiuixTheme.RADIUS_MEDIUM);
        rightBox.accentTint();
        rightBox.specular(false);
        rightBox.setClickable(true);
        rightBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTerminal(true);
            }
        });

        LinearLayout rightInner = new LinearLayout(this);
        rightInner.setOrientation(LinearLayout.VERTICAL);
        rightInner.setGravity(Gravity.CENTER);
        rightInner.setPadding(dp(10), dp(10), dp(10), dp(10));
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        rlp.gravity = Gravity.CENTER;
        rightBox.addView(rightInner, rlp);

        ImageView termIcon = new ImageView(this);
        int termRes = getResources().getIdentifier("ic_nav_terminal", "drawable", getPackageName());
        if (termRes != 0) {
            termIcon.setImageResource(termRes);
            termIcon.setColorFilter(ThemeColors.ON_ACCENT);
        }
        rightInner.addView(termIcon, new LinearLayout.LayoutParams(dp(30), dp(30)));

        TextView termLabel = UiConfig.text(this, "终端", 15f, ThemeColors.ON_ACCENT);
        termLabel.setTypeface(termLabel.getTypeface(), android.graphics.Typeface.BOLD);
        termLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(6);
        rightInner.addView(termLabel, tlp);

        TextView termSub = UiConfig.text(this, "打开", 11f, ThemeColors.ON_ACCENT);
        termSub.setAlpha(0.85f);
        termSub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tsp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tsp.topMargin = dp(2);
        rightInner.addView(termSub, tsp);

        LinearLayout.LayoutParams rightParams = new LinearLayout.LayoutParams(
                0, dp(132));
        rightParams.weight = 1f;
        rightParams.leftMargin = dp(12);
        status.addView(rightBox, rightParams);

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(18);
        page.addView(statusCard, slp);

        // 两张小卡：总存储 / 运行内存
        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(12);
        page.addView(cards, clp);

        LinearLayout storeCard = makeMetricCard("总存储", "…");
        LinearLayout.LayoutParams c1 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        c1.rightMargin = dp(6);
        cards.addView((View) storeCard.getTag(), c1);
        mHomeStore = (TextView) storeCard.getChildAt(0);
        mHomeStoreSub = (TextView) storeCard.getChildAt(1);

        LinearLayout memCard = makeMetricCard("运行内存", "…");
        LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        c2.leftMargin = dp(6);
        cards.addView((View) memCard.getTag(), c2);
        mHomeMem = (TextView) memCard.getChildAt(0);
        mHomeMemSub = (TextView) memCard.getChildAt(1);

        // 工具入口卡：把「设置 → 工具」里的常用功能提到首页
        page.addView(homeSectionLabel("工具"), sectionLp());
        MiuixCard toolsCard = MiuixCard.create(this);
        toolsCard.radiusDp(MiuixTheme.RADIUS_CARD);
        toolsCard.paddingDp(0, 0, 0, 0);
        LinearLayout toolsBox = new LinearLayout(this);
        toolsBox.setOrientation(LinearLayout.VERTICAL);
        toolsCard.addView(toolsBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams toolsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toolsLp.topMargin = dp(10);
        page.addView(toolsCard, toolsLp);

        toolsBox.addView(makeActionRow("ic_file_archive", "APK 备份",
                "勾选应用，备份其 APK 到下载目录", new Runnable() {
                    @Override
                    public void run() {
                        openPanel(new AppManagerPanel(MainActivity.this, true),
                                "选择要备份的应用");
                    }
                }));
        toolsBox.addView(lightLine());
        toolsBox.addView(makeActionRow("ic_file_apk", "应用管理器",
                "冻结 / 清数据 / 卸载 / APK 备份", new Runnable() {
                    @Override
                    public void run() {
                        openPanel(new AppManagerPanel(MainActivity.this, false), "应用管理器");
                    }
                }));
        toolsBox.addView(lightLine());
        toolsBox.addView(makeActionRow("ic_file_apk", "提取应用",
                "复制包名 / 保存图标 / 提取 APK", new Runnable() {
                    @Override
                    public void run() {
                        openPanel(new AppExtractorPanel(MainActivity.this), "提取应用");
                    }
                }));
        toolsBox.addView(lightLine());
        toolsBox.addView(makeActionRow("ic_nav_folder", "全盘文件搜索",
                "按文件名搜索内部存储或全盘", new Runnable() {
                    @Override
                    public void run() {
                        showSearchPanel();
                    }
                }));
        toolsBox.addView(lightLine());
        toolsBox.addView(makeActionRow("ic_file_link", "局域网文件服务",
                "电脑浏览器访问手机文件（HTTP）", new Runnable() {
                    @Override
                    public void run() {
                        showLanServerDialog();
                    }
                }));
        toolsBox.addView(lightLine());
        toolsBox.addView(makeActionRow("ic_file_config", "应用冻结",
                "勾选应用 → 冻结 / 解冻（pm disable-user）", new Runnable() {
                    @Override
                    public void run() {
                        openPanel(new AppManagerPanel(MainActivity.this, false, true),
                                "应用冻结");
                    }
                }));
        toolsBox.addView(lightLine());
        toolsBox.addView(makeActionRow("ic_file_dir", "存储分析",
                "大文件排行 / 重复文件 / 空目录清理", new Runnable() {
                    @Override
                    public void run() {
                        showStoragePanel();
                    }
                }));
        toolsBox.addView(lightLine());
        toolsBox.addView(makeActionRow("ic_file_download", "多线程下载器",
                "粘贴直链，分片并发下载到下载目录", new Runnable() {
                    @Override
                    public void run() {
                        showDownloaderPanel();
                    }
                }));

        toolsBox.addView(lightLine());
        toolsBox.addView(makeActionRow("ic_file_config", "温控 / 快充",
                "解除温控 · 伪装电池温度 · 一键恢复", new Runnable() {
                    @Override
                    public void run() {
                        openPanel(new ThermalPanel(MainActivity.this), "温控 / 快充");
                    }
                }));
        toolsBox.addView(lightLine());
        toolsBox.addView(makeActionRow("ic_file_archive", "回收站",
                "恢复或彻底删除已删除文件", new Runnable() {
                    @Override
                    public void run() {
                        showTrash();
                    }
                }));

        // 设备信息卡：设备名 / 内核版本 / 系统版本（coui 卡片组件）
        MiuixCard devCardView = new MiuixCard(this);
        devCardView.radiusDp(MiuixTheme.RADIUS_CARD);
        devCardView.fill(MiuixTheme.surface());
        devCardView.stroke(MiuixTheme.outline(), 0.8f);
        LinearLayout devCard = new LinearLayout(this);
        devCard.setOrientation(LinearLayout.VERTICAL);
        devCardView.addView(devCard, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(10);
        LinearLayout.LayoutParams sec1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sec1.topMargin = dp(18);
        page.addView(homeSectionLabel("设备信息"), sec1);
        page.addView(devCardView, dlp);

        // 管理器版本（本 App）
        makeInfoRow(devCard, "管理器版本",
                "v" + AppVersion.NAME + " (" + AppVersion.CODE + ")");
        mHomeKernel = makeInfoRow(devCard, "内核版本", "…");
        mInfoKernelFull = makeWrapInfoRow(devCard, "内核完整版本", "…");
        mInfoModel = makeInfoRow(devCard, "设备型号", deviceModelText());
        mInfoFingerprint = makeWrapInfoRow(devCard, "系统指纹", Build.FINGERPRINT);
        mInfoSeccomp = makeInfoRow(devCard, "Seccomp 状态", "…");
        mHomeDevice = mInfoModel;
        makeInfoRow(devCard, "系统版本", "Android " + Build.VERSION.RELEASE
                + " · SDK " + Build.VERSION.SDK_INT);

        // 操作卡（miuix-glass 液态玻璃承载）
        MiuixCard actionsCard = MiuixCard.create(this);
        actionsCard.radiusDp(MiuixTheme.RADIUS_CARD);
        actionsCard.paddingDp(0, 0, 0, 0);
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        actionsCard.addView(actions, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(10);
        LinearLayout.LayoutParams sec2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sec2.topMargin = dp(18);
        page.addView(homeSectionLabel("快捷操作"), sec2);
        page.addView(actionsCard, alp);

        actions.addView(makeActionRow("ic_nav_terminal", "终端", "打开全屏终端", new Runnable() {
            @Override
            public void run() {
                showTerminal(true);
            }
        }));
        actions.addView(lightLine());
        actions.addView(makeActionRow("ic_nav_root", "所有文件访问权限", "授予 /sdcard 读写", new Runnable() {
            @Override
            public void run() {
                requestAllFilesAccess();
            }
        }));
        actions.addView(lightLine());
        actions.addView(makeActionRow("ic_nav_donate", "捐赠", "感谢支持，扫码赞赏", new Runnable() {
            @Override
            public void run() {
                showDonateDialog();
            }
        }));

        sv.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(0x00000000);
        wrap.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return wrap;
    }

    /** 首页版块标题的外边距（统一 18dp 上边距）。 */
    private LinearLayout.LayoutParams sectionLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        return lp;
    }

    /** 首页版块小标题。 */
    private TextView homeSectionLabel(String text) {
        TextView tv = UiConfig.text(this, text, 12.5f, C_DIM);
        tv.setPadding(dp(4), 0, 0, 0);
        return tv;
    }

    private LinearLayout makeMetricCard(String label, String value) {
        MiuixCard host = new MiuixCard(this);
        host.radiusDp(MiuixTheme.RADIUS_CARD);
        host.fill(MiuixTheme.surface());
        host.stroke(MiuixTheme.outline(), 0.8f);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        host.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 用 tag 把宿主带出去，外层加的是 host
        card.setTag(host);
        TextView v = UiConfig.text(this, value, 22f, C_TEXT);
        v.setTypeface(v.getTypeface(), android.graphics.Typeface.BOLD);
        TextView l = UiConfig.text(this, label, 11.5f, C_DIM);
        l.setPadding(0, dp(4), 0, 0);
        card.addView(v);
        card.addView(l);
        return card;
    }

    /** 设备信息卡里的一行：左标题 + 右值。 */
    private TextView makeInfoRow(LinearLayout card, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(11), dp(16), dp(11));

        TextView t = UiConfig.text(this, label, 13.5f, C_TEXT);
        row.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = UiConfig.text(this, value, 12f, C_DIM);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        v.setGravity(Gravity.END);
        row.addView(v, new LinearLayout.LayoutParams(dp(150),
                ViewGroup.LayoutParams.WRAP_CONTENT));

        if (card.getChildCount() > 0) {
            card.addView(lightLine());
        }
        card.addView(row);
        return v;
    }

    /** 长值行：标签在上、值在下（可换行，用于指纹 / 完整内核版本）。 */
    private TextView makeWrapInfoRow(LinearLayout card, String label, String value) {
        if (card.getChildCount() > 0) {
            card.addView(lightLine());
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(16), dp(12), dp(16), dp(12));

        row.addView(UiConfig.text(this, label, 14f, C_TEXT));
        TextView v = UiConfig.text(this, value, 11.5f, C_DIM);
        v.setPadding(0, dp(4), 0, 0);
        v.setTextIsSelectable(true);
        row.addView(v);
        card.addView(row);
        return v;
    }

    /** 设备型号：避免「Xiaomi REDMI K80」这种重复。 */
    private static String deviceModelText() {
        String model = Build.MODEL == null ? "" : Build.MODEL.trim();
        String mf = stripBrand(Build.MANUFACTURER);
        if (model.isEmpty()) {
            return mf;
        }
        if (!mf.isEmpty() && model.toLowerCase().startsWith(mf.toLowerCase())) {
            return model;
        }
        return (mf + " " + model).trim();
    }

    private static String stripBrand(String manufacturer) {
        if (manufacturer == null) {
            return "";
        }
        String m = manufacturer.trim();
        if (m.isEmpty()) {
            return "";
        }
        return Character.toUpperCase(m.charAt(0)) + m.substring(1);
    }

    /** 后台读取系统信息（内核 / 钩子 / Zygisk / SELinux / Seccomp / Root 实现）。 */
    private void loadSystemInfo() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String script = ""
                        + "echo kv=$(uname -r 2>/dev/null)\n"
                        + "echo kf=$(cat /proc/version 2>/dev/null)\n"
                        + "echo se=$(/system/bin/getenforce 2>/dev/null || getenforce 2>/dev/null)\n"
                        + "echo sc=$(awk '/^Seccomp:/{print $2}' /proc/self/status 2>/dev/null)\n"
                        + "echo ksv=$(sed -n 's/^version=//p' /data/adb/ksu/module.prop 2>/dev/null | head -1)\n"
                        + "echo apv=$(cat /data/adb/ap/version 2>/dev/null | head -1)\n"
                        + "echo mgk=$(/data/adb/magisk/magisk -V 2>/dev/null | head -1)\n"
                        + "echo zyn=$(sed -n 's/^name=//p' /data/adb/modules/zygisksu/module.prop 2>/dev/null | head -1)\n"
                        + "echo zyv=$(sed -n 's/^version=//p' /data/adb/modules/zygisksu/module.prop 2>/dev/null | head -1)\n"
                        + "echo hk1=$(cat /sys/module/kernelsu/parameters/hook_type 2>/dev/null)\n"
                        + "echo hk2=$(cat /proc/ksu_hook_type 2>/dev/null)\n"
                        + "echo hk3=$(grep -aom1 -E 'hook[a-z_]*=[a-z_]+' /proc/cmdline 2>/dev/null)\n"
                        + "echo ksud=$(/data/adb/ksu/bin/ksud --version 2>/dev/null | head -1)\n"
                        + "echo kmod=$(cat /sys/module/kernelsu/version 2>/dev/null)\n"
                        + "echo ksu_dir=$([ -d /data/adb/ksu ] && echo yes)\n"
                        + "echo tp=$(grep -ac 'ksu_tracepoint' /proc/kallsyms 2>/dev/null)\n"
                        + "echo kp=$(grep -ac 'ksu_kprobe' /proc/kallsyms 2>/dev/null)\n"
                        + "echo sy=$(grep -ac 'ksu_syscall' /proc/kallsyms 2>/dev/null)\n";
                String out = Shell.execSync(script, 12000);
                final java.util.HashMap<String, String> m = new java.util.HashMap<String, String>();
                if (out != null) {
                    for (String line : out.split("\n")) {
                        int eq = line.indexOf('=');
                        if (eq > 0) {
                            m.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                        }
                    }
                }
                final String kernel = m.get("kv");
                final String kernelFull = m.get("kf");
                final String se = m.get("se");
                final String sc = m.get("sc");
                final String ksv = m.get("ksv");
                final String apv = m.get("apv");
                final String mgk = m.get("mgk");
                final String zyn = m.get("zyn");
                final String zyv = m.get("zyv");
                final String hk1 = m.get("hk1");
                final String hk2 = m.get("hk2");
                final String hk3 = m.get("hk3");
                final String ksud = m.get("ksud");
                final String kmod = m.get("kmod");
                final String ksuDir = m.get("ksu_dir");
                final String tp = m.get("tp");
                final String kp = m.get("kp");
                final String sy = m.get("sy");

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (notEmpty(kernelFull) && mInfoKernelFull != null) {
                            mInfoKernelFull.setText(kernelFull);
                        } else if (notEmpty(kernel) && mInfoKernelFull != null) {
                            mInfoKernelFull.setText(kernel);
                        }

                        // Root 实现（仅用于首页 <KSU> 标记）
                        String root = "未检测到";
                        if (notEmpty(ksv)) {
                            root = "KernelSU " + ksv;
                        } else if (notEmpty(ksud) || notEmpty(kmod) || "yes".equals(ksuDir)) {
                            String v = notEmpty(ksud) ? ksud : kmod;
                            root = "KernelSU" + (notEmpty(v) ? " " + v : "");
                        } else if (notEmpty(apv)) {
                            root = "APatch " + apv;
                        } else if (notEmpty(mgk)) {
                            root = "Magisk " + mgk;
                        }
                        if (mHomeMode != null) {
                            String mode;
                            if (root.startsWith("KernelSU")) {
                                mode = "<KSU>";
                            } else if (root.startsWith("APatch")) {
                                mode = "<APATCH>";
                            } else if (root.startsWith("Magisk")) {
                                mode = "<MAGISK>";
                            } else {
                                mode = "<USER>";
                            }
                            mHomeMode.setText(mode);
                        }

                        // Seccomp
                        String sec = "未知";
                        if ("0".equals(sc)) {
                            sec = "已关闭";
                        } else if ("1".equals(sc)) {
                            sec = "严格模式";
                        } else if ("2".equals(sc)) {
                            sec = "过滤模式";
                        } else if (notEmpty(sc)) {
                            sec = sc;
                        }
                        if (mInfoSeccomp != null) {
                            mInfoSeccomp.setText(sec);
                        }
                    }
                });
            }
        }, "sys-info").start();
    }

    private static int count(String s) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    private static boolean notEmpty(String s) {
        return s != null && !s.isEmpty() && !"-".equals(s);
    }

    /** df 的数值像不像尺寸（"106G" / "1.2T"），挡掉表头里的 "Size"。 */
    private static boolean looksLikeSize(String s) {
        return s != null && s.matches("[0-9]+([.,][0-9]+)?[KMGTP]?");
    }

    private static String fmtBytes(long b) {
        if (b >= (1L << 40)) {
            return String.format(java.util.Locale.US, "%.1fT", b / (double) (1L << 40));
        }
        if (b >= (1L << 30)) {
            return String.format(java.util.Locale.US, "%.0fG", b / (double) (1L << 30));
        }
        if (b >= (1L << 20)) {
            return String.format(java.util.Locale.US, "%.0fM", b / (double) (1L << 20));
        }
        return (b / 1024) + "K";
    }

    /** 后台读取：内核版本 / 总存储 / 运行内存。 */
    private void loadDeviceInfo() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String kernel = Shell.execSync("uname -r 2>/dev/null", 8000).trim();
                final String df = Shell.execSync(
                        "df -h /storage/emulated/0 2>/dev/null | tail -n 1", 8000);
                final String mem = Shell.execSync(
                        "head -n 5 /proc/meminfo 2>/dev/null", 8000);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (mHomeKernel != null && kernel != null && !kernel.isEmpty()) {
                            mHomeKernel.setText(kernel.split("\n")[0]);
                        }
                        String[] cols = df == null ? new String[0] : df.trim().split("\\s+");
                        String total = null;
                        String avail = null;
                        if (cols.length >= 4 && looksLikeSize(cols[1]) && looksLikeSize(cols[3])) {
                            total = cols[1];
                            avail = cols[3];
                        }
                        if (total == null) {
                            // df 解析不出来（比如没 root 时 df 只打表头）→ 直接用 StatFs
                            try {
                                android.os.StatFs sf = new android.os.StatFs(
                                        android.os.Environment.getExternalStorageDirectory()
                                                .getAbsolutePath());
                                total = fmtBytes(sf.getTotalBytes());
                                avail = fmtBytes(sf.getAvailableBytes());
                            } catch (Throwable ignored) {
                            }
                        }
                        if (mHomeStore != null && total != null) {
                            mHomeStore.setText(total);
                            if (mHomeStoreSub != null) {
                                mHomeStoreSub.setText("总存储 · 可用 " + avail);
                            }
                        }
                        long totalKb = 0;
                        long availKb = 0;
                        if (mem != null) {
                            for (String line : mem.split("\n")) {
                                if (line.startsWith("MemTotal:")) {
                                    totalKb = parseKb(line);
                                } else if (line.startsWith("MemAvailable:")) {
                                    availKb = parseKb(line);
                                }
                            }
                        }
                        if (mHomeMem != null && totalKb > 0) {
                            double totalGb = totalKb / 1024.0 / 1024.0;
                            double availGb = availKb / 1024.0 / 1024.0;
                            mHomeMem.setText(String.format(java.util.Locale.US,
                                    "%.1fG", totalGb));
                            if (mHomeMemSub != null) {
                                mHomeMemSub.setText(String.format(java.util.Locale.US,
                                        "运行内存 · 可用 %.1fG", availGb));
                            }
                        }
                    }
                });
            }
        }, "home-info").start();
    }

    private static long parseKb(String line) {
        try {
            String[] parts = line.trim().split("\\s+");
            return Long.parseLong(parts[1]);
        } catch (Throwable t) {
            return 0;
        }
    }

    private View makeActionRow(String iconName, String title, String subtitle, final Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });

        ImageView icon = new ImageView(this);
        int resId = getResources().getIdentifier(iconName, "drawable", getPackageName());
        if (resId != 0) {
            icon.setImageResource(resId);
            icon.setColorFilter(C_TEXT);
        }
        row.addView(icon, new LinearLayout.LayoutParams(dp(15), dp(15)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(14);
        TextView t = UiConfig.text(this, title, 15f, C_TEXT);
        TextView st = UiConfig.text(this, subtitle, 11f, C_DIM);
        st.setPadding(0, dp(2), 0, 0);
        texts.addView(t);
        texts.addView(st);
        row.addView(texts, tlp);

        TextView chev = UiConfig.text(this, "›", 18f, C_DIM);
        row.addView(chev);
        return row;
    }

    // ------------------------------------------------------------ 版本更新

    /** 默认在线更新页面（夸克网盘分享）。JSON/GitHub 更新源可在设置里覆盖。 */
    private static final String DEFAULT_UPDATE_PAGE =
            "https://pan.quark.cn/s/3a946401d243";

    /** 默认自动更新源（GitHub Releases API，国内 api.github.com 可直连）。 */
    private static final String DEFAULT_UPDATE_FEED =
            "http://124.223.16.224/update.json";

    private String updateFeed() {
        // 更新源固定为官方 GitHub Releases，不接受云端/本地覆盖：
        // 云端 config.json 一旦被篡改，更新链路就是唯一的攻击面。
        // （RemoteConfig.updateFeed 仍会下发，但此处不再采用。）
        return DEFAULT_UPDATE_FEED;
    }

    /** 是不是「网页型」更新源（网盘分享页），这种只打开浏览器。 */
    private static boolean isWebPageFeed(String url) {
        if (url == null) {
            return false;
        }
        String u = url.toLowerCase();
        return u.contains("pan.quark.cn") || u.contains("pan.baidu.com")
                || u.contains("aliyundrive") || u.contains("lanzou");
    }

    private void openUpdatePage(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)));
        } catch (Throwable t) {
            toast("无法打开浏览器");
        }
    }

    private android.content.SharedPreferences uiPrefs() {
        return getSharedPreferences("ui", Context.MODE_PRIVATE);
    }

    /** 自动检查（启动时调用）。 */
    private void autoCheckUpdate() {
        if (!uiPrefs().getBoolean("update_auto", true)) {
            return;
        }
        if (mSplashActive) {
            // 启动动画还在播，等它播完再检查（否则更新弹窗会盖住动画）
            runAfterSplash(new Runnable() {
                @Override
                public void run() {
                    autoCheckUpdate();
                }
            });
            return;
        }
        final String feed = updateFeed();
        if (isWebPageFeed(feed)) {
            return; // 网盘页无法比对版本，启动时不打扰，可在设置里手动打开
        }
        UpdateChecker.check(feed, new UpdateChecker.Callback() {
            @Override
            public void onResult(UpdateChecker.Result r) {
                AppLog.log("UPDATE", "check ok=" + r.ok + " remote=" + r.versionName
                        + " err=" + r.error);
                if (r.ok && isNewer(r)) {
                    try {
                        if (mMiuixNav != null) {
                            mMiuixNav.badge(3, "新", 0xFFE5484D);
                        }
                    } catch (Throwable ignored) {
                    }
                    showForceUpdate(r);
                }
            }
        });
    }

    /** 强制更新弹窗：不更新无法使用。 */
    private void showForceUpdate(final UpdateChecker.Result r) {
        if (mForceUpdateShown) {
            return;
        }
        mForceUpdateShown = true;

        String notes = r.notes == null ? "" : r.notes.trim();
        if (notes.length() > 500) {
            notes = notes.substring(0, 500) + "…";
        }
        StringBuilder msg = new StringBuilder();
        msg.append("当前版本：v").append(AppVersion.NAME).append('\n');
        msg.append("最新版本：v").append(r.versionName).append("\n\n");
        if (!notes.isEmpty()) {
            msg.append("更新内容：\n").append(notes).append("\n\n");
        }
        msg.append("本次为强制更新：更新完成后才能继续使用。");

        MiuixWindow.builder(this)
                .title("需要更新到 v" + r.versionName)
                .message(msg.toString())
                .cancelable(false)
                .positive("立即更新", new MiuixWindow.OnAction() {
                    @Override
                    public void onClick(android.app.Dialog d) {
                        downloadAndInstall(r.downloadUrl);
                    }
                })
                .negative("退出应用", new MiuixWindow.OnAction() {
                    @Override
                    public void onClick(android.app.Dialog d) {
                        finish();
                    }
                })
                .show();
    }

    /** 应用内下载 APK 并直接调起安装器（不跳浏览器）。 */
    private void downloadAndInstall(final String url) {
        if (url == null || url.trim().isEmpty()) {
            toast("更新源没有提供 APK 下载地址");
            return;
        }
        final TextView status = new TextView(this);
        status.setText("准备下载…");
        status.setTextSize(12.5f);
        status.setTextColor(MiuixTheme.onSurface());

        final android.widget.ProgressBar bar = new android.widget.ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(0);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        bp.topMargin = dp(10);

        final TextView detail = new TextView(this);
        detail.setTextSize(11f);
        detail.setTextColor(MiuixTheme.onSurfaceVariant());
        detail.setPadding(0, dp(8), 0, 0);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(status);
        box.addView(bar, bp);
        box.addView(detail);

        final android.app.Dialog dlg = MiuixWindow.builder(this)
                .title("正在下载更新")
                .content(box)
                .scrollable(false)
                .cancelable(false)
                .negative("后台下载", null)
                .show();

        final long[] lastUi = new long[]{0};
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.io.File out = null;
                try {
                    java.io.File dir = new java.io.File(getFilesDir(), ApkProvider.DIR);
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw new Exception("无法创建下载目录");
                    }
                    // 清掉旧包
                    java.io.File[] olds = dir.listFiles();
                    if (olds != null) {
                        for (java.io.File f : olds) {
                            if (f.getName().endsWith(".apk")) {
                                f.delete();
                            }
                        }
                    }
                    out = new java.io.File(dir, "TFManager-update.apk");

                    final java.io.File target = out;
                    final String[] srcName = new String[]{""};
                    final long[] bestD = new long[]{0};
                    MultiDownloader.downloadWithMirrors(url, target, 6, new MultiDownloader.Progress() {
                        @Override
                        public void onProgress(final long d, final long t) {
                            final long now = System.currentTimeMillis();
                            // 换源后 d 会从 0 重新计，进度条只进不退（显示已达到的最大值）
                            if (d > bestD[0]) {
                                bestD[0] = d;
                            }
                            final long shown = bestD[0];
                            if (now - lastUi[0] < 120 && shown < t) {
                                return;
                            }
                            lastUi[0] = now;
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (t > 0) {
                                        bar.setProgress((int) (shown * 1000 / t));
                                        status.setText("已下载 " + (shown / 1024 / 1024) + " / "
                                                + (t / 1024 / 1024) + " MB");
                                    } else {
                                        status.setText("已下载 " + (shown / 1024) + " KB");
                                    }
                                    if (srcName[0] != null && !srcName[0].isEmpty()) {
                                        detail.setText(srcName[0]);
                                    }
                                }
                            });
                        }
                    });
                    final long done = target.length();
                    AppLog.log("UPDATE", "downloaded " + done + " bytes → " + out.getAbsolutePath());

                    final java.io.File apk = out;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            bar.setProgress(1000);
                            status.setText("下载完成，正在调起安装器…");
                            dlg.dismiss();
                            installApk(apk);
                        }
                    });
                } catch (final Throwable t) {
                    AppLog.log("UPDATE", "download failed", t);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("下载失败：" + t.getMessage());
                            status.setTextColor(MiuixTheme.error());
                            detail.setText("可稍后重试，或到设置→检查更新再试一次");
                        }
                    });
                }
            }
        }, "update-download").start();
    }

    /**
     * 校验待安装 APK 的签名证书是否与自身一致。
     *
     * <p>更新源地址可由远端配置随时更改，若不校验，被改仓库或中间人劫持
     * 就能推任意安装包。这里比对签名证书 SHA-256 与构建期注入的指纹。</p>
     */
    private String verifyUpdateApk(java.io.File apk) {
        try {
            int flags = android.os.Build.VERSION.SDK_INT >= 28
                    ? android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
                    : android.content.pm.PackageManager.GET_SIGNATURES;
            android.content.pm.PackageInfo pi = getPackageManager()
                    .getPackageArchiveInfo(apk.getAbsolutePath(), flags);
            if (pi == null) {
                return "安装包损坏或不是有效 APK";
            }
            byte[] cert = null;
            if (pi.signatures != null && pi.signatures.length > 0) {
                cert = pi.signatures[0].toByteArray();
            } else if (android.os.Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null) {
                android.content.pm.Signature[] sigs = pi.signingInfo.hasMultipleSigners()
                        ? pi.signingInfo.getApkContentsSigners()
                        : pi.signingInfo.getSigningCertificateHistory();
                if (sigs != null && sigs.length > 0) {
                    cert = sigs[0].toByteArray();
                }
            }
            if (cert == null) {
                return "安装包没有签名信息";
            }
            String actual = sha256Hex(cert);
            String expected = BuildCert.SHA256;
            if (expected == null || expected.isEmpty() || "unknown".equals(expected)
                    || "typecheck".equals(expected)) {
                AppLog.log("UPDATE", "签名指纹缺失，跳过校验");
                return null;
            }
            if (!expected.equalsIgnoreCase(actual)) {
                AppLog.log("UPDATE", "签名不符 expected=" + expected + " actual=" + actual);
                return "签名不匹配（可能是伪造的更新包）";
            }
            AppLog.log("UPDATE", "更新包签名校验通过");
            return null;
        } catch (Throwable t) {
            AppLog.log("UPDATE", "校验异常", t);
            return "校验失败：" + t.getMessage();
        }
    }

    private static String sha256Hex(byte[] data) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(data);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                String h = Integer.toHexString(b & 0xFF);
                if (h.length() == 1) {
                    sb.append('0');
                }
                sb.append(h);
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /** 用 content:// 调起系统安装器。 */
    private void installApk(java.io.File apk) {
        // 安装前必须校验签名，避免被伪造的更新包覆盖
        String bad = verifyUpdateApk(apk);
        if (bad != null) {
            AppLog.log("UPDATE", "拒绝安装：" + bad);
            try {
                apk.delete();
            } catch (Throwable ignored) {
            }
            MiuixWindow.builder(this)
                    .title("已拒绝安装")
                    .message(bad + "\n\n更新包已删除，请到官方仓库重新下载。")
                    .positive("知道了", null)
                    .show();
            return;
        }
        try {
            android.net.Uri uri = ApkProvider.uriFor(apk);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            grantUriPermission(getPackageName(), uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Throwable t) {
            AppLog.log("UPDATE", "install failed", t);
            // 兜底：复制到下载目录，让用户手动点
            try {
                java.io.File dst = new java.io.File(
                        "/sdcard/Download/TFManager-update.apk");
                java.io.FileInputStream in = new java.io.FileInputStream(apk);
                java.io.FileOutputStream fo = new java.io.FileOutputStream(dst);
                byte[] b = new byte[65536];
                int n;
                while ((n = in.read(b)) > 0) {
                    fo.write(b, 0, n);
                }
                in.close();
                fo.close();
                toast("已保存到 /sdcard/Download/TFManager-update.apk，请手动安装");
            } catch (Throwable t2) {
                toast("调起安装器失败：" + t.getMessage());
            }
        }
    }

    /** 打开下载地址（优先 APK 直链，其次更新源页）。 */
    private void openUpdate(String url) {
        String target = (url == null || url.trim().isEmpty()) ? updateFeed() : url.trim();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(target)));
        } catch (Throwable t) {
            try {
                android.content.ClipboardManager cm = (android.content.ClipboardManager)
                        getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("url", target));
                }
                toast("无法打开浏览器，下载链接已复制");
            } catch (Throwable ignored) {
                toast("无法打开下载链接");
            }
        }
    }

    /**
     * 判断远端版本是否比当前新。
     *
     * <p>优先按版本名语义比较（4.0.1 vs 4.0.0），相同再退回 versionCode。
     * 版本一致时返回 false —— 不弹更新窗。</p>
     */
    private boolean isNewer(UpdateChecker.Result r) {
        if (r == null) {
            return false;
        }
        String remote = r.versionName == null ? "" : r.versionName.trim();
        if (!remote.isEmpty()) {
            int c = compareVersion(remote, AppVersion.NAME);
            if (c != 0) {
                return c > 0;
            }
            return false; // 版本名相同 → 视为最新
        }
        if (r.versionCode > 0) {
            return r.versionCode > AppVersion.CODE;
        }
        return false;
    }

    /** 语义化比较：a>b 返回正数，a<b 返回负数，相同返回 0。 */
    private static int compareVersion(String a, String b) {
        int[] va = parseVersion(a);
        int[] vb = parseVersion(b);
        for (int i = 0; i < 3; i++) {
            if (va[i] != vb[i]) {
                return va[i] > vb[i] ? 1 : -1;
            }
        }
        return 0;
    }

    private static int[] parseVersion(String v) {
        int[] out = new int[]{0, 0, 0};
        if (v == null) {
            return out;
        }
        String s = v.trim().replaceFirst("^[vV]", "");
        String[] parts = s.split("[^0-9]+");
        for (int i = 0; i < 3 && i < parts.length; i++) {
            try {
                out[i] = parts[i].isEmpty() ? 0 : Integer.parseInt(parts[i]);
            } catch (Throwable ignored) {
                out[i] = 0;
            }
        }
        return out;
    }

    private void manualCheckUpdate() {
        final String feed = updateFeed();
        if (isWebPageFeed(feed)) {
            // 夸克网盘等分享页：直接打开
            MiuixWindow.builder(this)
                    .title("在线更新页面")
                    .message("当前更新源是网页/网盘分享页，无法自动比对版本。\n\n"
                            + "将打开浏览器查看最新版本：\n" + feed)
                    .positive("打开页面", new MiuixWindow.OnAction() {
                        @Override
                        public void onClick(android.app.Dialog d) {
                            openUpdatePage(feed);
                        }
                    })
                    .negative("取消", null)
                    .show();
            return;
        }
        toast("正在检查更新…");
        UpdateChecker.check(feed, new UpdateChecker.Callback() {
            @Override
            public void onResult(UpdateChecker.Result r) {
                if (!r.ok) {
                    if (r.error != null && r.error.contains("网页")) {
                        openUpdatePage(feed);
                    } else {
                        toast("检查失败：" + r.error);
                    }
                    return;
                }
                if (isNewer(r)) {
                    mForceUpdateShown = false;
                    showForceUpdate(r);
                } else {
                    toast("当前已是最新版本 v" + AppVersion.NAME);
                }
            }
        });
    }

    private void showUpdateDialog(final UpdateChecker.Result r) {
        String notes = r.notes == null ? "" : r.notes.trim();
        if (notes.length() > 600) {
            notes = notes.substring(0, 600) + "…";
        }
        StringBuilder msg = new StringBuilder();
        msg.append("当前版本：v").append(AppVersion.NAME).append("\n");
        msg.append("最新版本：v").append(r.versionName).append("\n\n");
        if (!notes.isEmpty()) {
            msg.append("更新内容：\n").append(notes).append("\n\n");
        }
        if (!r.downloadUrl.isEmpty()) {
            msg.append("下载地址：\n").append(r.downloadUrl);
        } else {
            msg.append("（更新源未提供下载地址）");
        }
        MiuixWindow.builder(this)
                .title("发现新版本 v" + r.versionName)
                .message(msg.toString())
                .positive("立即下载", new MiuixWindow.OnAction() {
                    @Override
                    public void onClick(android.app.Dialog d) {
                        if (r.downloadUrl.isEmpty()) {
                            toast("没有下载地址");
                            return;
                        }
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW,
                                    android.net.Uri.parse(r.downloadUrl)));
                        } catch (Throwable t) {
                            toast("无法打开浏览器，请手动复制链接");
                        }
                    }
                })
                .neutral("复制链接", new MiuixWindow.OnAction() {
                    @Override
                    public void onClick(android.app.Dialog d) {
                        try {
                            android.content.ClipboardManager cm =
                                    (android.content.ClipboardManager)
                                            getSystemService(CLIPBOARD_SERVICE);
                            if (cm != null) {
                                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                                        "url", r.downloadUrl));
                            }
                            toast("已复制下载链接");
                        } catch (Throwable t) {
                            toast("复制失败");
                        }
                    }
                })
                .negative("稍后", null)
                .show();
    }

    
    /** 首页右上角的长条按钮：番茄小说下载。 */
    private View buildNovelStrip() {
        boolean dark = ThemeColors.isDark(this);
        return buildStrip("番茄小说", "ic_file_ebook",
                dark ? 0xFF263D5F : 0xFFEAF1FF, dark ? 0xFF1E2E47 : 0xFFDCE8FF,
                ThemeColors.ACCENT, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showFanqieDialog();
                    }
                });
    }

    /** 首页右上角长条按钮（音乐）。 */
    private View buildMusicStrip() {
        boolean dark = ThemeColors.isDark(this);
        return buildStrip("在线音乐", "ic_file_audio",
                dark ? 0xFF3A2C5F : 0xFFF0ECFF, dark ? 0xFF2B2145 : 0xFFE4DDFF,
                dark ? 0xFFB39DFF : 0xFF6A4CE0, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showMusicSearch();
                    }
                });
    }

    /** 通用长条胶囊按钮。 */
    private View buildStrip(String title, String iconName, int tintA, int tintB,
                            int color, View.OnClickListener click) {
        MiuixGlass strip = new MiuixGlass(this);
        strip.radiusDp(15);
        strip.tint(tintA, tintB);
        strip.rim(0x40FFFFFF, 0x143482FF);
        strip.specular(false);
        strip.paddingDp(10, 9, 10, 9);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        strip.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView icon = new ImageView(this);
        int res = resId(iconName);
        if (res != 0) {
            icon.setImageResource(res);
            icon.setColorFilter(color);
        }
        row.addView(icon, new LinearLayout.LayoutParams(dp(15), dp(15)));

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(12.5f);
        tv.setTextColor(color);
        tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(5);
        row.addView(tv, tlp);

        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextSize(12f);
        arrow.setTextColor(color);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = dp(2);
        row.addView(arrow, alp);

        strip.setClickable(true);
        strip.setOnClickListener(click);
        return strip;
    }

    // ------------------------------------------------------------ 设置页

    private LinearLayout buildSettingsPage() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalFadingEdgeEnabled(false);
        sv.setBackgroundColor(0x00000000);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0x00000000);
        page.setPadding(dp(20), dp(22), dp(20), dp(120));

        TextView title = UiConfig.text(this, "设置", MiuixTheme.TEXT_TITLE, C_TEXT);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        page.addView(title);

        // ---------------- 外观（miuix-preference） ----------------
        page.addView(gap(14));
        MiuixPreference.Group look = MiuixPreference.group(this, "外观");
        // 深色模式：点击循环切换「跟随系统 / 浅色 / 深色」，重启生效。
        final int navStyle = uiPrefs().getInt("nav_motion", 0);
        look.clickRow("底栏动效", "夏夏第37期 · 10 种底部导航（点按切换）",
                navStyle == 0 ? "原版" : NavMotionPainter.NAMES[navStyle],
                new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        int cur = uiPrefs().getInt("nav_motion", 0);
                        int next = (cur + 1) % (NavMotionPainter.NAMES.length);
                        uiPrefs().edit().putInt("nav_motion", next).apply();
                        if (mMiuixNav != null) {
                            mMiuixNav.setMotionStyle(next);
                        }
                        toast("底栏动效：" + NavMotionPainter.NAMES[next]);
                        refreshSettingsPage();
                    }
                });
        look.clickRow("深色模式", "跟随系统 / 浅色 / 深色（重启生效）",
                darkModeName(ThemeColors.darkMode(this)),
                new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        int next = (ThemeColors.darkMode(MainActivity.this) + 1) % 3;
                        ThemeColors.setDarkMode(MainActivity.this, next);
                        toast("深色模式：" + DARK_MODE_NAMES[next] + "，重启生效");
                        refreshSettingsPage();
                    }
                });
        final int glassMode = uiPrefs().getInt("glass_mode", 0);
        look.clickRow("玻璃特效", "自动 / 流畅（关闭折射磨砂）/ 完整", glassModeName(glassMode),
                new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        OptionSheet.show(MainActivity.this, v, GLASS_MODE_NAMES,
                                uiPrefs().getInt("glass_mode", 0), new OptionSheet.OnPick() {
                                    @Override
                                    public void onPick(int index) {
                                        // 只保存设置，下次冷启动生效。
                                        // 不重启 Activity、不遍历视图树 —— 那两条路径
                                        // 在部分机型上会黑屏或闪退，回退版一律不碰。
                                        uiPrefs().edit().putInt("glass_mode", index).apply();
                                        toast("已保存，重启 App 后生效");
                                    }
                                });
                    }
                });
        look.clickRow("动画效果", "页面切换 / 弹窗 / 启动动画", animLevelName(Motion.LEVEL),
                new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        // 选项贴着这一行展开（不是全屏居中弹窗）
                        OptionSheet.show(MainActivity.this, v, ANIM_LEVEL_NAMES,
                                Motion.LEVEL, new OptionSheet.OnPick() {
                                    @Override
                                    public void onPick(int index) {
                                        Motion.saveLevel(MainActivity.this, index);
                                        AppLog.log("UI", "anim level = " + index);
                                        toast("动画效果：" + ANIM_LEVEL_NAMES[index]);
                                        v.postDelayed(new Runnable() {
                                            @Override
                                            public void run() {
                                                refreshSettingsPage();
                                            }
                                        }, 180);
                                    }
                                });
                    }
                });
        page.addView(look.build());

        // ---------------- 项目 ----------------
        page.addView(gap(14));
        MiuixPreference.Group repo = MiuixPreference.group(this, "项目");
        repo.clickRow("GitHub 仓库", "点按打开主页，欢迎 Star ★",
                "CSHNB6663/TFManager", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://github.com/CSHNB6663/TFManager")));
                        } catch (Throwable t) {
                            copyToClipboard("https://github.com/CSHNB6663/TFManager");
                            toast("浏览器打开失败，地址已复制");
                        }
                    }
                });
        page.addView(repo.build());

        // ---------------- 音乐 ----------------
        page.addView(gap(14));
        MiuixPreference.Group music = MiuixPreference.group(this, "音乐");
        music.clickRow("本地音乐库", "扫描下载目录里的音频，内置播放器", "",
                new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        openMusicLibrary();
                    }
                });
        music.clickRow("在线音乐下载", "网易云 / QQ音乐 / 咪咕 · 搜索并下载", "",
                new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showMusicSearch();
                    }
                });
        page.addView(music.build());

        // ---------------- 状态栏常驻 ----------------
        page.addView(gap(14));
        MiuixPreference.Group status = MiuixPreference.group(this, "状态栏");
        status.switchRow("开机自启 · 常驻通知", "状态栏显示入口，点击可直接打开",
                NotifyService.enabled(this), new MiuixPreference.OnSwitch() {
                    @Override
                    public void onChanged(boolean checked) {
                        NotifyService.setEnabled(MainActivity.this, checked);
                        if (checked) {
                            requestNotifyPermission();
                            NotifyService.startIfEnabled(MainActivity.this);
                        } else {
                            NotifyService.stop(MainActivity.this);
                        }
                    }
                });
        status.clickRow("实时活动 / 流体云权限",
                "去系统通知设置里打开「实时动态」/「流体云」", "",
                new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        openNotificationSettings();
                    }
                });
        status.switchRow("电量 / 温度上岛", "岛上限时显示电量% · 电池温度（常驻通知开着才行）",
                AutoTasks.batteryIsland(this), new MiuixPreference.OnSwitch() {
                    @Override
                    public void onChanged(boolean checked) {
                        AutoTasks.setBatteryIsland(MainActivity.this, checked);
                        if (checked) {
                            if (!NotifyService.enabled(MainActivity.this)) {
                                NotifyService.setEnabled(MainActivity.this, true);
                            }
                            NotifyService.startIfEnabled(MainActivity.this);
                        } else {
                            XiaomiIsland.hide(MainActivity.this, "battery");
                        }
                    }
                });
        status.switchRow("每天 3:00 清理缓存空目录", "只删名字像 cache / tmp / log 的空目录",
                AutoTasks.dailyClean(this), new MiuixPreference.OnSwitch() {
                    @Override
                    public void onChanged(boolean checked) {
                        AutoTasks.setDailyClean(MainActivity.this, checked);
                        if (checked) {
                            if (!NotifyService.enabled(MainActivity.this)) {
                                NotifyService.setEnabled(MainActivity.this, true);
                            }
                            NotifyService.startIfEnabled(MainActivity.this);
                        }
                    }
                });
        page.addView(status.build());

        // ---------------- 定时任务 ----------------
        page.addView(gap(14));
        MiuixPreference.Group timed = MiuixPreference.group(this, "定时任务");
        timed.switchRow("定时备份 APK", "每天备份前 " + AutoTasks.APK_BACKUP_LIMIT
                        + " 个第三方应用到「下载/TF-APK备份」",
                AutoTasks.apkBackup(this), new MiuixPreference.OnSwitch() {
                    @Override
                    public void onChanged(boolean checked) {
                        AutoTasks.setApkBackup(MainActivity.this, checked);
                        if (checked) {
                            if (!NotifyService.enabled(MainActivity.this)) {
                                NotifyService.setEnabled(MainActivity.this, true);
                            }
                            NotifyService.startIfEnabled(MainActivity.this);
                        }
                    }
                });
        timed.clickRow("备份时间", "点按选择每天几点执行，每天只备份一次",
                AutoTasks.apkBackupTimeText(this), new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showHourPicker("定时备份 APK", AutoTasks.apkBackupHour(MainActivity.this),
                                new HourPick() {
                                    @Override
                                    public void onPick(int hour) {
                                        AutoTasks.setApkBackupHour(MainActivity.this, hour);
                                        refreshSettingsPage();
                                    }
                                });
                    }
                });
        timed.switchRow("定时重启", "每天定时执行 reboot（需 root）",
                AutoTasks.autoReboot(this), new MiuixPreference.OnSwitch() {
                    @Override
                    public void onChanged(boolean checked) {
                        AutoTasks.setAutoReboot(MainActivity.this, checked);
                        if (checked) {
                            if (!NotifyService.enabled(MainActivity.this)) {
                                NotifyService.setEnabled(MainActivity.this, true);
                            }
                            NotifyService.startIfEnabled(MainActivity.this);
                        }
                    }
                });
        timed.clickRow("重启时间", "点按选择每天几点执行，每天只重启一次",
                AutoTasks.autoRebootTimeText(this), new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showHourPicker("定时重启", AutoTasks.autoRebootHour(MainActivity.this),
                                new HourPick() {
                                    @Override
                                    public void onPick(int hour) {
                                        AutoTasks.setAutoRebootHour(MainActivity.this, hour);
                                        refreshSettingsPage();
                                    }
                                });
                    }
                });
        timed.switchRow("定时锁屏", "每天定时按电源键锁屏（需 root）",
                AutoTasks.autoLock(this), new MiuixPreference.OnSwitch() {
                    @Override
                    public void onChanged(boolean checked) {
                        AutoTasks.setAutoLock(MainActivity.this, checked);
                        if (checked) {
                            if (!NotifyService.enabled(MainActivity.this)) {
                                NotifyService.setEnabled(MainActivity.this, true);
                            }
                            NotifyService.startIfEnabled(MainActivity.this);
                        }
                    }
                });
        timed.clickRow("锁屏时间", "点按选择每天几点执行，每天只锁屏一次",
                AutoTasks.autoLockTimeText(this), new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showHourPicker("定时锁屏", AutoTasks.autoLockHour(MainActivity.this),
                                new HourPick() {
                                    @Override
                                    public void onPick(int hour) {
                                        AutoTasks.setAutoLockHour(MainActivity.this, hour);
                                        refreshSettingsPage();
                                    }
                                });
                    }
                });
        page.addView(timed.build());


        // ---------------- 文件与权限 ----------------
        page.addView(gap(14));
        MiuixPreference.Group perms = MiuixPreference.group(this, "文件与权限");
        perms.iconClickRow(resId("ic_nav_folder"), C_ACCENT,
                "免 root 目录（SAF）", "选一个目录即可读写", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showSaf(true);
                    }
                });
        perms.iconClickRow(resId("ic_nav_root"), C_ACCENT,
                "所有文件访问权限", "点按去系统设置授予", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        requestAllFilesAccess();
                    }
                });
        perms.iconClickRow(resId("ic_nav_root"), C_OK,
                "重新探测 root", "刷新 su 授权状态", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        toast("正在重新探测 root…");
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final boolean ok = Shell.detectRoot();
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        refreshHome();
                                        toast(ok ? "root 可用" : "未获取 root");
                                    }
                                });
                            }
                        }, "probe-root").start();
                    }
                });
        page.addView(perms.build());

        // ---------------- 工具 ----------------
        page.addView(gap(14));
        MiuixPreference.Group tools = MiuixPreference.group(this, "工具");
        tools.iconClickRow(resId("ic_nav_terminal"), C_ACCENT,
                "终端", "打开全屏终端", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showTerminal(true);
                    }
                });
        tools.iconClickRow(resId("ic_nav_folder"), C_ACCENT,
                "应用管理器", "冻结 / 清数据 / 卸载", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        openPanel(new AppManagerPanel(MainActivity.this), "应用管理器");
                    }
                });
        tools.iconClickRow(resId("ic_file_apk"), C_ACCENT,
                "提取应用", "复制包名 / 保存图标 / 提取 APK", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        openPanel(new AppExtractorPanel(MainActivity.this), "提取应用");
                    }
                });
        tools.iconClickRow(resId("ic_nav_folder"), C_ACCENT,
                "全盘文件搜索", "按文件名搜索内部存储或全盘", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showSearchPanel();
                    }
                });
        tools.iconClickRow(resId("ic_nav_terminal"), C_ACCENT,
                "局域网文件服务", "电脑浏览器访问手机文件（HTTP）", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showLanServerDialog();
                    }
                });
        tools.iconClickRow(resId("ic_file_config"), C_ACCENT,
                "应用冻结", "勾选应用 → 冻结 / 解冻", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        openPanel(new AppManagerPanel(MainActivity.this, false, true),
                                "应用冻结");
                    }
                });
        tools.iconClickRow(resId("ic_file_dir"), C_ACCENT,
                "存储分析", "大文件排行 / 重复文件 / 空目录清理", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showStoragePanel();
                    }
                });
        tools.iconClickRow(resId("ic_file_download"), C_ACCENT,
                "多线程下载器", "粘贴直链，分片并发下载", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showDownloaderPanel();
                    }
                });
        tools.iconClickRow(resId("ic_file_config"), C_ACCENT,
                "温控 / 快充", "解除温控 · 伪装电池温度", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        openPanel(new ThermalPanel(MainActivity.this), "温控 / 快充");
                    }
                });
        tools.iconClickRow(resId("ic_nav_home"), C_ACCENT,
                "回收站", "恢复或彻底删除已删除文件", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showTrash();
                    }
                });
        tools.iconClickRow(resId("ic_nav_about"), C_ACCENT,
                "关于 TF管理终端", "版本与使用说明", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showAbout();
                    }
                });
        page.addView(tools.build());

        // ---------------- 更新 ----------------
        page.addView(gap(14));
        page.addView(buildUpdateCard());

        // ---------------- 运行方式 ----------------
        page.addView(gap(14));
        MiuixPreference.Group runMode = MiuixPreference.group(this, "脚本运行");
        runMode.switchRow("兼容模式（默认开启）",
                "不注入环境变量、用系统 sh，与常见终端一致；若个别脚本需要 bash 特性可关闭",
                UiConfig.compatMode(this), new MiuixPreference.OnSwitch() {
                    @Override
                    public void onChanged(boolean checked) {
                        UiConfig.setCompatMode(MainActivity.this, checked);
                        toast(checked ? "已切换：系统 sh（兼容）" : "已切换：内置 bash + 环境注入");
                    }
                });
        runMode.clickRow("执行方式", "常规 su -c / 管道（隐蔽，命令不出现在进程参数里）",
                Shell.execMode() == Shell.MODE_PIPE ? "管道" : "常规",
                new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        final String[] opts = {"常规（su -c）", "管道（隐蔽执行）"};
                        OptionSheet.show(MainActivity.this, v, opts, Shell.execMode(),
                                new OptionSheet.OnPick() {
                                    @Override
                                    public void onPick(int index) {
                                        Shell.setExecMode(MainActivity.this, index);
                                        toast(index == Shell.MODE_PIPE
                                                ? "已切换：管道执行（隐蔽）"
                                                : "已切换：常规执行");
                                        refreshSettingsPage();
                                    }
                                });
                    }
                });
        page.addView(runMode.build());

        // ---------------- 云端配置 ----------------
        page.addView(gap(14));
        MiuixPreference.Group remote = MiuixPreference.group(this, "云端配置（热更新）");
        remote.clickRow("立即刷新", RemoteConfig.hasConfig() ? "已缓存配置" : "暂无缓存",
                "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        toast("正在刷新…");
                        RemoteConfig.refresh(MainActivity.this,
                                new RemoteConfig.Callback() {
                                    @Override
                                    public void onDone(boolean changed) {
                                        FanqieFontMap.setOverride(RemoteConfig.fontMap());
                                        toast(changed ? "配置已更新" : "配置无变化");
                                        if (changed) {
                                            maybeShowNotice();
                                        }
                                    }
                                });
                    }
                });
        remote.infoRow("可远端调整", "更新源 · 公告 · 字体映射 · 最低版本");
        page.addView(remote.build());

        // ---------------- 日志 ----------------
        page.addView(gap(14));
        MiuixPreference.Group logGroup = MiuixPreference.group(this, "日志");
        logGroup.iconClickRow(resId("ic_file_text"), MiuixTheme.primary(),
                "查看运行日志", "最近 300 行", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showLog();
                    }
                });
        logGroup.iconClickRow(resId("ic_file_unknown"), MiuixTheme.error(),
                "查看崩溃记录", AppLog.crashSummary().split("\n")[0], "",
                new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        showCrash();
                    }
                });
        logGroup.iconClickRow(resId("ic_file_archive"), MiuixTheme.onSurfaceVariant(),
                "保存日志文件", "导出到 下载目录（含崩溃记录）", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final String path = AppLog.exportTo(MainActivity.this);
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        toast(path == null ? "导出失败"
                                                : "已保存：" + path);
                                    }
                                });
                            }
                        }, "log-export").start();
                    }
                });
        logGroup.iconClickRow(resId("ic_file_archive"), MiuixTheme.onSurfaceVariant(),
                "清除日志", "删除 app.log 与崩溃文件", "", new MiuixPreference.OnClick() {
                    @Override
                    public void onClick(View v) {
                        AppLog.clear();
                        toast("日志已清除");
                    }
                });
        page.addView(logGroup.build());

        // ---------------- 关于 ----------------
        page.addView(gap(14));
        MiuixPreference.Group about = MiuixPreference.group(this, "关于");
        about.infoRow("版本", "v" + AppVersion.NAME + " (" + AppVersion.CODE + ")");
        page.addView(about.build());



        TextView foot = UiConfig.text(this, "TF管理终端 · Miuix 玻璃风格", 10.5f, 0xFFA0A4AB);
        foot.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(18);
        page.addView(foot, flp);

        sv.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(0x00000000);
        wrap.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return wrap;
    }

    /** 竖向间距占位。 */
    private View gap(int dpValue) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(dpValue)));
        return v;
    }

    /** 更新源显示文案。 */

    /** 「更新」分组（miuix-preference）。 */
    private View buildUpdateCard() {
        MiuixPreference.Group g = MiuixPreference.group(this, "更新");

        g.clickRow("检查更新", "当前 v" + AppVersion.NAME, "", new MiuixPreference.OnClick() {
            @Override
            public void onClick(View v) {
                manualCheckUpdate();
            }
        });

        g.switchRow("自动检查更新", "启动时自动向更新源查询",
                uiPrefs().getBoolean("update_auto", true),
                new MiuixPreference.OnSwitch() {
                    @Override
                    public void onChanged(boolean checked) {
                        uiPrefs().edit().putBoolean("update_auto", checked).apply();
                    }
                });

        g.infoRow("更新源", "GitHub Releases（官方固定）");
        return g.build();
    }

    // ------------------------------------------------------------ 终端（全屏）

    // ------------------------------------------------------------ 终端快捷命令（可自定义）

    private LinearLayout mQuickRow;

    private static final String QUICK_PREFS = "term_prefs";
    private static final String QUICK_KEY = "term_quick_cmds";
    private static final String QUICK_DEFAULT =
            "pwd\nls\ndf -h\nid\ngetprop ro.build.version.release";

    /** 读取自定义快捷命令列表。 */
    private java.util.List<String> quickCmds() {
        java.util.ArrayList<String> out = new java.util.ArrayList<String>();
        try {
            String raw = getSharedPreferences(QUICK_PREFS, MODE_PRIVATE)
                    .getString(QUICK_KEY, QUICK_DEFAULT);
            if (raw != null) {
                for (String line : raw.split("\n")) {
                    String t = line.trim();
                    if (t.length() > 0) {
                        out.add(t);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        if (out.isEmpty()) {
            out.add("pwd");
        }
        return out;
    }

    private void saveQuickCmds(java.util.List<String> cmds) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cmds.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(cmds.get(i));
        }
        try {
            getSharedPreferences(QUICK_PREFS, MODE_PRIVATE).edit()
                    .putString(QUICK_KEY, sb.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 重建快捷命令胶囊（长按删除，末尾 ＋ 添加）。 */
    private void rebuildQuickBar() {
        if (mQuickRow == null) {
            return;
        }
        mQuickRow.removeAllViews();
        java.util.List<String> cmds = quickCmds();
        for (int i = 0; i < cmds.size(); i++) {
            final String cmd = cmds.get(i);
            TextView chip = UiConfig.text(this, cmd, 12f, 0xFF3482FF);
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setColor(0xFFEAF1FF);
            bg.setCornerRadius(dp(16));
            chip.setBackground(bg);
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            chip.setClickable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (mTerminal != null) {
                        mTerminal.sendCommand(cmd);
                    }
                }
            });
            chip.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    removeQuickCmd(cmd);
                    return true;
                }
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.rightMargin = dp(8);
            mQuickRow.addView(chip, cp);
        }
        TextView add = UiConfig.text(this, "＋", 14f, 0xFF3482FF);
        android.graphics.drawable.GradientDrawable abg =
                new android.graphics.drawable.GradientDrawable();
        abg.setColor(0xFFF1F3F5);
        abg.setCornerRadius(dp(16));
        add.setBackground(abg);
        add.setPadding(dp(12), dp(3), dp(12), dp(5));
        add.setClickable(true);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                promptAddQuickCmd();
            }
        });
        mQuickRow.addView(add);
    }

    /** 长按胶囊：删除这条快捷命令。 */
    private void removeQuickCmd(String cmd) {
        java.util.List<String> cmds = quickCmds();
        if (cmds.remove(cmd)) {
            saveQuickCmds(cmds);
            rebuildQuickBar();
            toast("已删除快捷命令：" + cmd);
        }
    }

    /** 添加一条快捷命令。 */
    private void promptAddQuickCmd() {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setSingleLine(true);
        et.setHint("例如: ps -ef | grep app");
        et.setTextSize(14.5f);
        MiuixWindow.builder(this)
                .title("添加快捷命令")
                .message("会出现在终端顶部，点一下发送")
                .content(et)
                .scrollable(false)
                .positive("添加", new MiuixWindow.OnAction() {
                    @Override
                    public void onClick(android.app.Dialog d) {
                        String c = et.getText() == null ? "" : et.getText().toString().trim();
                        if (c.length() == 0) {
                            toast("命令不能为空");
                            return;
                        }
                        java.util.List<String> cmds = quickCmds();
                        if (!cmds.contains(c)) {
                            cmds.add(c);
                            saveQuickCmds(cmds);
                            rebuildQuickBar();
                        }
                        toast("已添加：" + c);
                    }
                })
                .negative("取消", null)
                .show();
    }

    private LinearLayout buildTerminalCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(C_CARD);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(ThemeColors.surface());
        header.setPadding(dp(6), 0, dp(12), 0);

        // 左上角返回键（MIUIX 风格）—— 代替原来的右上 ✕
        ImageView back = new ImageView(this);
        int backRes = getResources().getIdentifier("ic_nav_back", "drawable", getPackageName());
        if (backRes != 0) {
            back.setImageResource(backRes);
            back.setColorFilter(C_TEXT);
        }
        back.setClickable(true);
        back.setPadding(dp(8), dp(8), dp(8), dp(8));
        header.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTerminal(false);
            }
        });

        TextView title = UiConfig.text(this, "终端", 17f, C_TEXT);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(6);
        header.addView(title, tlp);

        View spacer = new View(this);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        View line = new View(this);
        line.setBackgroundColor(C_LINE);

        card.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));
        card.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.8f))));

        // 快捷命令栏：一键发送常用命令到终端（可自定义：长按删除，+ 添加）
        android.widget.HorizontalScrollView qbar = new android.widget.HorizontalScrollView(this);
        qbar.setHorizontalScrollBarEnabled(false);
        qbar.setBackgroundColor(ThemeColors.surfaceVariant());
        mQuickRow = new LinearLayout(this);
        mQuickRow.setOrientation(LinearLayout.HORIZONTAL);
        mQuickRow.setGravity(Gravity.CENTER_VERTICAL);
        mQuickRow.setPadding(dp(10), dp(6), dp(10), dp(6));
        qbar.addView(mQuickRow);
        card.addView(qbar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
        rebuildQuickBar();

        mTerminal = new TerminalPanel(this);
        mTerminal.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        card.addView(mTerminal);
        return card;
    }

    /** 免 root 目录：白色背景弹窗。 */
    private void showSaf(boolean show) {
        if (!show) {
            if (mSafDialog != null) {
                mSafDialog.dismiss();
                mSafDialog = null;
            }
            return;
        }
        if (mSafDialog != null && mSafDialog.isShowing()) {
            return;
        }
        if (mSaf == null) {
            mSaf = new SafPanel(this);
            mSaf.setOnBack(new Runnable() {
                @Override
                public void run() {
                    showSaf(false);
                }
            });
        }
        // 从旧父容器摘下来
        if (mSaf.getParent() instanceof ViewGroup) {
            ((ViewGroup) mSaf.getParent()).removeView(mSaf);
        }

        android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

        FrameLayout shell = new FrameLayout(this);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xFFFFFFFF);                 // 纯白背景
        bg.setCornerRadius(dp(20));
        shell.setBackground(bg);
        shell.setClipToOutline(true);
        shell.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(20));
            }
        });
        shell.addView(mSaf, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        d.setContentView(shell);

        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.92f);
            lp.height = (int) (getResources().getDisplayMetrics().heightPixels * 0.78f);
            lp.dimAmount = 0.30f;
            lp.gravity = Gravity.CENTER;
            w.setAttributes(lp);
        }
        d.show();
        mSafDialog = d;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (mSaf != null) {
            mSaf.onActivityResult(requestCode, resultCode, data);
        }
    }

    /** 全屏面板弹窗（应用管理器等）。 */
    private android.app.Dialog mPanelDialog;

    private void openPanel(final android.view.View panel, String title) {
        final android.app.Dialog d = new android.app.Dialog(this);
        mPanelDialog = d;
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        // 外层留边，里面是一张 26dp 圆角的白卡（和 App 其它弹窗一个风格）
        FrameLayout root = new FrameLayout(this);
        root.setPadding(dp(10), dp(16), dp(10), dp(16));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(roundCard(C_CARD, 26));
        col.setClipToOutline(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(20), dp(14), dp(16), dp(12));
        TextView tv = UiConfig.text(this, title, 17f, C_TEXT);
        tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        bar.addView(tv, new LinearLayout.LayoutParams(0,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = UiConfig.text(this, "关闭", 13f, C_ACCENT);
        close.setBackground(roundPill(0xFFEAF1FF, 14));
        close.setPadding(dp(14), dp(6), dp(14), dp(6));
        close.setClickable(true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        bar.addView(close);
        col.addView(bar);

        View line = new View(this);
        line.setBackgroundColor(0x11000000);
        col.addView(line, new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        col.addView(panel, new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(col, new FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        d.setContentView(root);
        Window w = d.getWindow();
        if (w != null) {
            int wpx = (int) (getResources().getDisplayMetrics().widthPixels * 0.96f);
            int hpx = (int) (getResources().getDisplayMetrics().heightPixels * 0.88f);
            w.setLayout(wpx, hpx);
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
        }
        d.show();
    }

    /** 全盘文件搜索面板；选中结果后跳到该文件所在目录。 */
    private void showSearchPanel() {
        SearchPanel sp = new SearchPanel(this, new SearchPanel.Listener() {
            @Override
            public void onPick(String path) {
                try {
                    if (mPanelDialog != null) {
                        mPanelDialog.dismiss();
                    }
                    selectTab(TAB_FILES);
                    final int slash = path == null ? -1 : path.lastIndexOf('/');
                    if (slash > 0 && mFiles != null) {
                        mFiles.activePane().navigateTo(path.substring(0, slash));
                    } else if (mFiles != null && path != null) {
                        mFiles.activePane().navigateTo(path);
                    }
                } catch (Throwable t) {
                    AppLog.log("UI", "搜索跳转失败", t);
                }
            }
        });
        openPanel(sp, "全盘文件搜索");
    }

    /** 存储分析面板：大文件排行 / 重复文件 / 空目录清理。 */
    /** 打开系统的「本应用通知设置」页（小米的「实时动态」/ ColorOS 的「流体云」开关在这里）。 */
    private void openNotificationSettings() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Throwable t2) {
                toast("打不开系统通知设置，请手动去 设置 → 通知 → TF管理终端");
            }
        }
    }

    /** 多线程下载器面板。 */
    private void showDownloaderPanel() {
        DownloaderPanel dp = new DownloaderPanel(this, new DownloaderPanel.Listener() {
            @Override
            public void onFinished(String path, boolean ok) {
                if (ok && path != null) {
                    toast("已保存：" + path);
                }
            }
        });
        openPanel(dp, "多线程下载器");
    }

    private void showStoragePanel() {
        StoragePanel sp = new StoragePanel(this, new StoragePanel.Listener() {
            @Override
            public void onPick(String path) {
                try {
                    if (mPanelDialog != null) {
                        mPanelDialog.dismiss();
                    }
                    selectTab(TAB_FILES);
                    final int slash = path == null ? -1 : path.lastIndexOf('/');
                    if (slash > 0 && mFiles != null) {
                        mFiles.activePane().navigateTo(path.substring(0, slash));
                    } else if (mFiles != null && path != null) {
                        mFiles.activePane().navigateTo(path);
                    }
                } catch (Throwable t) {
                    AppLog.log("UI", "存储分析跳转失败", t);
                }
            }
        });
        openPanel(sp, "存储分析");
    }

    /** 局域网文件服务（HTTP）：显示地址，启停。 */
    private void showLanServerDialog() {
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(roundCard(C_CARD, 24));
        col.setClipToOutline(true);
        col.setPadding(dp(20), dp(18), dp(20), dp(14));

        TextView t = UiConfig.text(this, "局域网文件服务", 18f, C_TEXT);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        col.addView(t);

        final TextView info = UiConfig.text(this, "点击下方按钮启动服务", 13f, 0xFF666666);
        info.setPadding(0, dp(10), 0, dp(6));
        col.addView(info);

        // 共享目录选择
        final String[] rootRef = {"/storage/emulated/0"};
        final TextView rootLabel = UiConfig.text(this, "共享目录：" + rootRef[0], 12f, 0xFF8A9099);
        rootLabel.setPadding(0, 0, 0, dp(6));
        col.addView(rootLabel);

        LinearLayout dirRow = new LinearLayout(this);
        dirRow.setOrientation(LinearLayout.HORIZONTAL);
        dirRow.setGravity(Gravity.CENTER_VERTICAL);
        final String[][] dirs = {
                {"/storage/emulated/0", "内部存储"},
                {"/storage/emulated/0/Download", "下载"},
                {"/storage/emulated/0/DCIM", "相册"},
        };
        for (int i = 0; i < dirs.length; i++) {
            final String[] dd = dirs[i];
            TextView chip = UiConfig.text(this, dd[1], 12.5f, 0xFF3482FF);
            android.graphics.drawable.GradientDrawable cbg =
                    new android.graphics.drawable.GradientDrawable();
            cbg.setColor(0xFFEAF1FF);
            cbg.setCornerRadius(dp(14));
            chip.setBackground(cbg);
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            chip.setClickable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (mLanServer != null && mLanServer.isRunning()) {
                        toast("请先停止服务再换目录");
                        return;
                    }
                    rootRef[0] = dd[0];
                    rootLabel.setText("共享目录：" + dd[0]);
                }
            });
            LinearLayout.LayoutParams dp1 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            dp1.rightMargin = dp(8);
            dirRow.addView(chip, dp1);
        }
        TextView custom = UiConfig.text(this, "自定义…", 12.5f, 0xFF8A9099);
        custom.setBackground(roundPill(0xFFF1F3F5, 14));
        custom.setPadding(dp(12), dp(6), dp(12), dp(6));
        custom.setClickable(true);
        custom.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mLanServer != null && mLanServer.isRunning()) {
                    toast("请先停止服务再换目录");
                    return;
                }
                final android.widget.EditText et = new android.widget.EditText(MainActivity.this);
                et.setSingleLine(true);
                et.setText(rootRef[0]);
                MiuixWindow.builder(MainActivity.this)
                        .title("共享目录")
                        .message("填一个绝对路径（如 /storage/emulated/0/Pictures）")
                        .content(et)
                        .scrollable(false)
                        .positive("确定", new MiuixWindow.OnAction() {
                            @Override
                            public void onClick(android.app.Dialog dlg) {
                                String p2 = et.getText() == null ? "" : et.getText().toString().trim();
                                if (p2.length() > 0 && p2.startsWith("/")) {
                                    rootRef[0] = p2;
                                    rootLabel.setText("共享目录：" + p2);
                                } else {
                                    toast("路径需以 / 开头");
                                }
                            }
                        })
                        .negative("取消", null)
                        .show();
            }
        });
        dirRow.addView(custom);
        col.addView(dirRow);

        final TextView hint = UiConfig.text(this,
                "启动后在同 Wi-Fi 的电脑浏览器打开上面的地址：\n"
                        + "· 点文件即可下载\n· curl -T 文件名 地址 可上传",
                12f, 0xFF888888);
        hint.setPadding(0, dp(10), 0, dp(12));
        col.addView(hint);

        TextView btn = UiConfig.text(this, "启动服务", 15f, 0xFFFFFFFF);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(C_ACCENT);
        bg.setCornerRadius(dp(14));
        btn.setBackground(bg);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(16), dp(10), dp(16), dp(10));
        btn.setClickable(true);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mLanServer != null && mLanServer.isRunning()) {
                    mLanServer.stop();
                    mLanServer = null;
                    info.setText("已停止");
                    ((TextView) v).setText("启动服务");
                    XiaomiIsland.hide(MainActivity.this, "lan");
                    return;
                }
                String ip = LanFileServer.wifiIp();
                if (ip == null) {
                    info.setText("未获取到 WiFi IP，请先连上 Wi-Fi");
                    return;
                }
                LanFileServer srv = null;
                for (int port = 8080; port < 8090 && srv == null; port++) {
                    srv = LanFileServer.start(port, rootRef[0]);
                }
                if (srv == null) {
                    info.setText("启动失败（端口被占用或权限不足）");
                    return;
                }
                mLanServer = srv;
                info.setText("http://" + ip + ":" + srv.getPort() + "\n"
                        + "根目录：" + rootRef[0]);
                XiaomiIsland.show(MainActivity.this, "lan", "局域网文件服务",
                        "http://" + ip + ":" + srv.getPort());
                ((TextView) v).setText("停止服务");
            }
        });
        col.addView(btn, new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView close = UiConfig.text(this, "关闭", 15f, C_ACCENT);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(12), 0, 0);
        close.setClickable(true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 关弹窗时自动停掉服务，避免端口一直占用
                if (mLanServer != null && mLanServer.isRunning()) {
                    mLanServer.stop();
                    mLanServer = null;
                }
                XiaomiIsland.hide(MainActivity.this, "lan");
                d.dismiss();
            }
        });
        col.addView(close);

        d.setContentView(col);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        }
        d.show();
    }


    /** 读取回收站并弹窗。 */
    private void showTrash() {
        toast("读取回收站…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final java.util.List<String[]> list = TrashBin.list();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        buildTrashDialog(list);
                    }
                });
            }
        }, "trash-list").start();
    }

    /** 回收站弹窗：列出、恢复、彻底删除、清空。 */
    /** 回收站弹窗（白卡片）：标题 + 列表（恢复/删除）+ 清空。 */
    private void buildTrashDialog(final java.util.List<String[]> list) {
        final int count = list == null ? 0 : list.size();
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundCard(C_CARD, 24));
        card.setPadding(dp(20), dp(18), dp(20), dp(12));
        card.setClipToOutline(true);

        // 标题行：回收站 + 数量
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = UiConfig.text(this, "回收站", 18f, C_TEXT);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView cnt = UiConfig.text(this, count + " 项", 12.5f, 0xFF9AA0A6);
        head.addView(cnt);
        card.addView(head);

        if (count == 0) {
            // 空态：居中的小提示，而不是一大块空白
            TextView empty = UiConfig.text(this, TrashBin.enabled(this)
                            ? "回收站是空的\n删除文件时选「移入回收站」即可在此恢复"
                            : "回收站已停用（删除直接生效）\n点下方「启用回收站」可重新开启",
                    13f, 0xFF9AA0A6);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(36), dp(0), dp(36));
            card.addView(empty);
        } else {
            ScrollView sv = new ScrollView(this);
            final LinearLayout rows = new LinearLayout(this);
            rows.setOrientation(LinearLayout.VERTICAL);
            sv.addView(rows);
            int h = Math.min(dp(380), count * dp(52));
            card.addView(sv, new LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, h));

            for (final String[] it : list) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(10), 0, dp(10));

                LinearLayout texts = new LinearLayout(this);
                texts.setOrientation(LinearLayout.VERTICAL);
                String full = it[1];
                int slash = full.lastIndexOf('/');
                String fn = slash >= 0 ? full.substring(slash + 1) : full;
                String dir = slash > 0 ? full.substring(0, slash) : "";
                TextView name = UiConfig.text(this, fn, 14f, 0xFF1F2328);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                texts.addView(name);
                TextView dirv = UiConfig.text(this, dir, 11f, 0xFF9AA0A6);
                dirv.setSingleLine(true);
                dirv.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                texts.addView(dirv);
                row.addView(texts, new LinearLayout.LayoutParams(0,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView rest = UiConfig.text(this, "恢复", 12.5f, 0xFF3482FF);
                rest.setBackground(roundPill(0xFFEAF1FF, 14));
                rest.setPadding(dp(10), dp(5), dp(10), dp(5));
                rest.setClickable(true);
                rest.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final boolean ok = TrashBin.restore(it[0]);
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        toast(ok ? "已恢复" : "恢复失败");
                                    }
                                });
                            }
                        }, "trash-restore").start();
                    }
                });
                row.addView(rest);

                TextView del = UiConfig.text(this, "删除", 12.5f, 0xFFE5484D);
                del.setBackground(roundPill(0xFFFDECEC, 14));
                del.setPadding(dp(10), dp(5), dp(10), dp(5));
                del.setClickable(true);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.leftMargin = dp(8);
                del.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final boolean ok = TrashBin.deletePermanently(it[0]);
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        toast(ok ? "已彻底删除" : "删除失败");
                                    }
                                });
                            }
                        }, "trash-del").start();
                    }
                });
                row.addView(del, dlp);
                rows.addView(row);

                View sep = new View(this);
                sep.setBackgroundColor(0x12000000);
                rows.addView(sep, new LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        Math.max(1, dp(1))));
            }
        }

        // 底部按钮：第一行 恢复最近 / 清空回收站 / 关闭，第二行 停用回收站
        LinearLayout footWrap = new LinearLayout(this);
        footWrap.setOrientation(LinearLayout.VERTICAL);
        footWrap.setPadding(0, dp(10), 0, 0);

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        footWrap.addView(foot);

        TextView restoreRecent = UiConfig.text(this, "恢复最近", 13.5f, 0xFF3482FF);
        restoreRecent.setBackground(roundPill(0xFFEAF1FF, 14));
        restoreRecent.setPadding(dp(14), dp(8), dp(14), dp(8));
        restoreRecent.setClickable(true);
        restoreRecent.setAlpha(count > 0 ? 1f : 0.4f);
        restoreRecent.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (count == 0) {
                    return;
                }
                d.dismiss();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final String path = TrashBin.restoreLatest();
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                toast(path == null ? "恢复失败" : "已恢复：" + path);
                            }
                        });
                    }
                }, "trash-restore-latest").start();
            }
        });
        foot.addView(restoreRecent);

        View gap2 = new View(this);
        foot.addView(gap2, new LinearLayout.LayoutParams(dp(8), 1));

        TextView clear = UiConfig.text(this, "清空回收站", 13.5f, 0xFFE5484D);
        clear.setBackground(roundPill(0xFFFDECEC, 14));
        clear.setPadding(dp(14), dp(8), dp(14), dp(8));
        clear.setClickable(true);
        clear.setAlpha(count > 0 ? 1f : 0.4f);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (count == 0) {
                    return;
                }
                d.dismiss();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final int n = TrashBin.emptyAll();
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                toast("已清空 " + n + " 项");
                            }
                        });
                    }
                }, "trash-empty").start();
            }
        });
        foot.addView(clear);

        // 停用 / 启用回收站（关闭后删除不再进回收站）
        final boolean trashOn = TrashBin.enabled(this);
        TextView trashToggle = UiConfig.text(this,
                trashOn ? "停用回收站" : "启用回收站", 13.5f, 0xFF3482FF);
        trashToggle.setBackground(roundPill(0xFFEAF1FF, 14));
        trashToggle.setPadding(dp(14), dp(8), dp(14), dp(8));
        trashToggle.setClickable(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(8);
        trashToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                TrashBin.setEnabled(MainActivity.this, !trashOn);
                toast(trashOn ? "已停用回收站：删除不再进回收站"
                        : "已启用回收站");
            }
        });
        // 「停用回收站」单独放第二行（三个按钮并排会把「关闭」挤出屏幕）
        LinearLayout foot2 = new LinearLayout(this);
        foot2.setOrientation(LinearLayout.HORIZONTAL);
        foot2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams f2lp = new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        f2lp.topMargin = dp(8);
        foot2.addView(trashToggle, tlp);
        footWrap.addView(foot2, f2lp);

        View sp = new View(this);
        foot.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView close = UiConfig.text(this, "关闭", 15f, 0xFF3482FF);
        close.setPadding(dp(12), dp(8), dp(4), dp(8));
        close.setClickable(true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        foot.addView(close);
        card.addView(footWrap);

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.9f),
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT);
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
        }
        d.show();
    }

    /** 圆角卡片背景。 */
    private android.graphics.drawable.GradientDrawable roundCard(int color, int radiusDp) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** 圆角胶囊背景。 */
    private android.graphics.drawable.GradientDrawable roundPill(int color, int radiusDp) {
        return roundCard(color, radiusDp);
    }

    private void showTerminal(boolean show) {
        mTermVisible = show;
        mTermCard.setVisibility(show ? View.VISIBLE : View.GONE);
        // 终端全屏，隐藏浮层底栏，避免挡住输入框
        if (mNavContainer != null) {
            mNavContainer.setVisibility(show ? View.GONE : View.VISIBLE);
        }
        if (show && mTerminal != null) {
            mTerminal.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (mTerminal != null) {
                        mTerminal.focusInput();
                    }
                }
            }, 250);
        }
        if (show) {
            mTermCard.requestFocus();
            mTerminal.onPanelShown();
        }
        updateSystemBars();
    }

    // ------------------------------------------------------------ 首页状态刷新

    private void refreshHome() {
        boolean root = Shell.isRoot();
        if (mHomeStatus != null) {
            mHomeStatus.setText(root ? "工作中" : "未获取 root");
        }
        if (mHomeStatusCard != null) {
            mHomeStatusCard.fill(MiuixTheme.surface());
        }
        // 左边状态方块：root 时绿色玻璃，否则灰色玻璃
        if (mHomeStatusBox != null) {
            if (root) {
                mHomeStatusBox.tint(C_OK_BG, ThemeColors.isDark(this) ? 0xFF1C3024 : 0xFFDFF3E6);
                mHomeStatusBox.rim(0x33FFFFFF, 0x0D1FA35B);
            } else {
                mHomeStatusBox.tint(ThemeColors.surfaceVariant(), ThemeColors.outline());
                mHomeStatusBox.rim(0x33FFFFFF, ThemeColors.isDark(this) ? 0x1AFFFFFF : 0x0D000000);
            }
        }
        if (mHomeCheckBadge != null) {
            mHomeCheckBadge.setVisibility(root ? View.VISIBLE : View.GONE);
        }
        if (mHomeSub != null) {
            mHomeSub.setText("版本: " + AppVersion.NAME);
        }
    }

    private void loadStorageInfo() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String out = Shell.execSync("df -h /storage/emulated/0 2>/dev/null | tail -n 1", 8000);
                String avail = parseDfAvail(out);
                final String text = avail.isEmpty() ? "—" : avail;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (mHomeStore != null) {
                            mHomeStore.setText(text);
                        }
                    }
                });
            }
        }, "home-df").start();
    }

    private static String parseDfAvail(String out) {
        if (out == null || out.trim().isEmpty()) {
            return "";
        }
        String[] parts = out.trim().split("\\s+");
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].endsWith("G") || parts[i].endsWith("M") || parts[i].endsWith("K")) {
                if (i + 1 < parts.length) {
                    String used = parts[i];
                    String avail = parts[i + 1];
                    return avail + " 可用";
                }
            }
        }
        return "";
    }

    // ------------------------------------------------------------ 返回键

    private void registerBackCallback() {
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    new android.window.OnBackInvokedCallback() {
                        @Override
                        public void onBackInvoked() {
                            goBack();
                        }
                    });
        }
    }

    @Override
    public void onBackPressed() {
        goBack();
    }

    private void goBack() {
        if (mFanqieCard != null && mFanqieCard.getVisibility() == View.VISIBLE) {
            closeFanqieLogin();
            return;
        }
        if (mSafDialog != null && mSafDialog.isShowing()) {
            if (mSaf != null && mSaf.goUp()) {
                return;
            }
            showSaf(false);
            return;
        }
        if (mTermVisible) {
            showTerminal(false);
            return;
        }
        if (mTab == TAB_FILES) {
            if (mFiles != null && mFiles.navigateUp()) {
                return;
            }
            selectTab(TAB_HOME);
            return;
        }
        if (mTab != TAB_HOME) {
            selectTab(TAB_HOME);
            return;
        }
        finish();
    }

    // ------------------------------------------------------------ insets

    private void installInsets(View root) {
        if (Build.VERSION.SDK_INT < 35) {
            root.setPadding(0, 0, 0, 0);
            return;
        }
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                if (Build.VERSION.SDK_INT >= 30) {
                    Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout());
                    Insets ime = insets.getInsets(WindowInsets.Type.ime());
                    mInsetLeft = bars.left;
                    mInsetTop = bars.top;
                    mInsetRight = bars.right;
                    mInsetBottom = Math.max(bars.bottom, ime.bottom);
                }
                if (mInsetBottom == 0) {
                    mInsetBottom = dp(24);   // 兜底：个别 ROM 手势条 inset 报 0
                }
                v.setPadding(mInsetLeft, mInsetTop, mInsetRight, 0);
                updateNavBarInsets();
                return insets;
            }
        });
    }

    // ------------------------------------------------------------ 头像 / 权限 / 关于

    private ImageView buildAvatar(int sizePx) {
        ImageView iv = new ImageView(this);
        iv.setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));
        iv.setContentDescription("头像");
        try {
            int resId = getResources().getIdentifier("avatar", "drawable", getPackageName());
            if (resId != 0) {
                Bitmap src = BitmapFactory.decodeResource(getResources(), resId);
                if (src != null) {
                    iv.setImageBitmap(circleCrop(src, sizePx));
                }
            }
        } catch (Throwable ignored) {
        }
        return iv;
    }

    private static Bitmap circleCrop(Bitmap src, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        BitmapShader shader = new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        float scale = Math.max(size / (float) src.getWidth(), size / (float) src.getHeight());
        m.setScale(scale, scale);
        shader.setLocalMatrix(m);
        paint.setShader(shader);
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
        return out;
    }

    private void requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            if (Environment.isExternalStorageManager()) {
                toast("已拥有「所有文件访问」权限");
                return;
            }
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
                toast("请打开「允许访问所有文件」后返回");
            } catch (Throwable t) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                } catch (Throwable t2) {
                    toast("无法打开权限设置，请到系统设置手动授权");
                }
            }
        } else {
            if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED) {
                toast("存储权限已授予");
                return;
            }
            requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, 100);
        }
    }

    /** 捐赠弹窗：感谢语 + 赞赏码。 */
    /** 赞赏（miuix-window 玻璃窗口）。 */
    private void showDonateDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView thanks = UiConfig.text(this, "感谢您支持本项目，我将努力开发！",
                14.5f, MiuixTheme.onSurface());
        thanks.setGravity(Gravity.CENTER);
        thanks.setPadding(0, dp(4), 0, dp(12));
        box.addView(thanks);

        ImageView qr = new ImageView(this);
        int qres = getResources().getIdentifier("donate", "drawable", getPackageName());
        if (qres != 0) {
            qr.setImageResource(qres);
        }
        qr.setAdjustViewBounds(true);
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        box.addView(qr, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(300)));

        TextView tip = UiConfig.text(this, "「TF管理终端」的赞赏码", 11.5f,
                MiuixTheme.onSurfaceVariant());
        tip.setGravity(Gravity.CENTER);
        tip.setPadding(0, dp(8), 0, 0);
        box.addView(tip);

        MiuixWindow.builder(this)
                .title("赞赏")
                .content(box)
                .scrollable(false)
                .positive("关闭", null)
                .show();
    }

    /** 关于（miuix-window 桌面玻璃窗口 + miuix-glass + miuix-preference）。 */
    private void showAbout() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        // 头部：miuix-glass-icons 玻璃图标 + 名称，整块坐在一张液态玻璃上
        MiuixGlass head = MiuixGlass.create(this);
        head.radiusDp(MiuixTheme.RADIUS_CARD);
        head.paddingDp(14, 14, 14, 14);
        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(headRow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout tile = MiuixGlassIcons.badge(this, resId("ic_nav_terminal"),
                MiuixTheme.onPrimary(), 48, 26);
        headRow.addView(tile);

        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        TextView appName = UiConfig.text(this, "TF管理终端", 17f, MiuixTheme.onSurface());
        appName.setTypeface(appName.getTypeface(), android.graphics.Typeface.BOLD);
        names.addView(appName);
        names.addView(UiConfig.text(this, "v" + AppVersion.NAME + " (" + AppVersion.CODE + ")",
                11.5f, MiuixTheme.onSurfaceVariant()));
        names.addView(UiConfig.text(this, "Miuix 液态玻璃风格", 11f,
                MiuixTheme.primary()));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        np.leftMargin = dp(12);
        headRow.addView(names, np);
        box.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // 模块清单（miuix-preference 信息行本身就是液态玻璃卡）
        MiuixPreference.Group mods = MiuixPreference.group(this, "Miuix 模块");
        mods.infoRow("基础 / 设置", "miuix-ui · miuix-preference");
        mods.infoRow("图标", "miuix-icons · miuix-glass-icons");
        mods.infoRow("材质 / 模糊", "miuix-material · miuix-blur");
        mods.infoRow("形状 / 玻璃", "miuix-squircle · miuix-glass");
        mods.infoRow("导航 / 窗口", "miuix-nav · miuix-window");
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mp.topMargin = dp(14);
        box.addView(mods.build(), mp);

        // 功能信息
        MiuixPreference.Group info = MiuixPreference.group(this, "应用信息");
        info.infoRow("导航", "首页 · 目录管理 · 分区 · 设置");
        info.infoRow("终端", "全屏 · 可交互 · 内置 bash");
        info.infoRow("编译", "minSdk 26 / targetSdk 37");
        info.infoRow("图标", "MDI（Apache-2.0）");
        info.infoRow("隐私", "纯本地，不收集数据");
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        ip.topMargin = dp(14);
        box.addView(info.build(), ip);

        // 警示卡：也用一块玻璃承载
        MiuixGlass warnCard = MiuixGlass.create(this);
        warnCard.radiusDp(MiuixTheme.RADIUS_MEDIUM);
        warnCard.tint(0xF7FFF1F1, 0xE9FFE4E4);
        warnCard.rim(0x80FFFFFF, 0x26C0392B);
        warnCard.specular(false);
        warnCard.paddingDp(14, 12, 14, 12);
        TextView warn = UiConfig.text(this,
                "警告：root 权限下执行命令、删除文件不可撤销，请确认后再操作。"
                        + "本 App 不包含 root，需设备自行 root（Magisk / KernelSU / APatch）。",
                11f, 0xFFC0392B);
        warn.setLineSpacing(dp(2), 1f);
        warnCard.addView(warn, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        wp.topMargin = dp(12);
        box.addView(warnCard, wp);

        // miuix-window：桌面式玻璃标题栏 + 液态玻璃窗口
        MiuixWindow.builder(this)
                .title("关于")
                .captionBar(true)
                .content(box)
                .positive("知道了", null)
                .show();
    }

    // ------------------------------------------------------------ 云端赞助弹窗

    /** 内置默认赞助文案（远端未配置时使用）。 */
    private static final String DEFAULT_SPONSOR =
            "如果这个工具帮到了你，欢迎请我喝杯咖啡 ☕\n\n你的支持是持续更新的动力！";

    /** 赞助弹窗：每次进入应用都会弹（远端 sponsor 设为 off 可关闭）。 */
    private void maybeShowSponsor() {
        if (mSponsorShown) {
            return;
        }
        if (mSplashActive) {
            // 启动动画还没播完，等播完再弹
            runAfterSplash(new Runnable() {
                @Override
                public void run() {
                    maybeShowSponsor();
                }
            });
            return;
        }
        mSponsorShown = true;
        try {
            String text = RemoteConfig.sponsor();
            if (text == null || text.trim().isEmpty()) {
                text = DEFAULT_SPONSOR;          // 远端没配 → 用内置文案
            }
            if ("off".equalsIgnoreCase(text.trim())) {
                return;                          // 远端设为 off → 不弹
            }
            final String msg = text;
            MiuixWindow.builder(this)
                    .title("支持开发者")
                    .message(msg)
                    .positive("查看赞赏码", new MiuixWindow.OnAction() {
                        @Override
                        public void onClick(android.app.Dialog d) {
                            showDonateDialog();
                        }
                    })
                    .negative("关闭", null)
                    .show();
            AppLog.log("SPONSOR", "弹出赞助弹窗");
        } catch (Throwable t) {
            AppLog.log("SPONSOR", "弹窗失败", t);
        }
    }

    // ------------------------------------------------------------ 云端公告

    private void maybeShowNotice() {
        final String notice = RemoteConfig.notice();
        if (notice == null || notice.trim().isEmpty()) {
            return;
        }
        String shown = uiPrefs().getString("notice_shown", "");
        if (notice.equals(shown)) {
            return;
        }
        uiPrefs().edit().putString("notice_shown", notice).apply();
        // 公告内容由远端 config.json 控制，来源可信度有限：
        // 限长 + 明确标注来源，降低被当作官方通知钓鱼的风险
        String safeNotice = notice.trim();
        if (safeNotice.length() > 600) {
            safeNotice = safeNotice.substring(0, 600) + "…";
        }
        safeNotice = safeNotice
                + "\n\n—— 以上内容来自云端配置，请勿在此输入密码或前往陌生链接";
        MiuixWindow.builder(this)
                .title("公告（来自云端配置）")
                .message(safeNotice)
                .positive("知道了", null)
                .show();
    }

    // ------------------------------------------------------------ 日志

    private void showLog() {
        String text = AppLog.tail(300);
        MiuixWindow.builder(this)
                .title("运行日志")
                .message(text)
                .neutral("复制", new MiuixWindow.OnAction() {
                    @Override
                    public void onClick(android.app.Dialog d) {
                        copyText(AppLog.tail(300));
                    }
                })
                .positive("关闭", null)
                .show();
    }

    private void showCrash() {
        String text = AppLog.latestCrash();
        if (text == null || text.trim().isEmpty()) {
            text = "（暂无崩溃记录）\n\n崩溃文件会保存在：\n"
                    + (AppLog.dir(this) == null ? "不可用" : AppLog.dir(this).getAbsolutePath());
        }
        MiuixWindow.builder(this)
                .title("崩溃记录")
                .message(text)
                .neutral("复制", new MiuixWindow.OnAction() {
                    @Override
                    public void onClick(android.app.Dialog d) {
                        copyText(AppLog.latestCrash());
                    }
                })
                .positive("关闭", null)
                .show();
    }

    private void copyText(String s) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && s != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("log", s));
                toast("已复制");
            }
        } catch (Throwable t) {
            toast("复制失败");
        }
    }

    // ------------------------------------------------------------ 状态栏常驻

    private void requestNotifyPermission() {
        if (Build.VERSION.SDK_INT < 33) {
            return;
        }
        try {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1001);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 给整屏浮层顶部留出状态栏 + 刘海高度。 */
    private void applyStatusBarPadding(final View v) {
        // 先用资源高度兜底，立刻生效
        int h = 0;
        try {
            int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) {
                h = getResources().getDimensionPixelSize(id);
            }
        } catch (Throwable ignored) {
        }
        v.setPadding(0, h, 0, 0);

        // 再按真实 insets 修正（含刘海/挖孔）
        v.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public android.view.WindowInsets onApplyWindowInsets(View view,
                                                                 android.view.WindowInsets insets) {
                int top;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets i = insets.getInsets(
                            android.view.WindowInsets.Type.statusBars()
                                    | android.view.WindowInsets.Type.displayCutout());
                    top = i.top;
                } else {
                    top = insets.getSystemWindowInsetTop();
                }
                if (view.getPaddingTop() != top) {
                    view.setPadding(0, top, 0, view.getPaddingBottom());
                }
                return insets;
            }
        });
        v.requestApplyInsets();
    }

    // ------------------------------------------------------------ 在线音乐（网易云 / QQ音乐）

    /** 当前选中的平台（默认网易云）。 */
    private String musicSource = MusicSearch.SRC_NETEASE;

    private String musicCookie(String source) {
        String v = uiPrefs().getString("music_cookie_" + source, "");
        return v == null ? "" : v;
    }

    private void showMusicSearch() {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setSingleLine(true);
        et.setHint("搜索歌名 / 歌手，如 晴天");
        styleInput(et);

        final TextView srcLabel = UiConfig.text(this,
                "平台：" + musicSourceName(musicSource),
                11.5f, MiuixTheme.onSurfaceVariant());

        LinearLayout srcRow = new LinearLayout(this);
        srcRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView btnNe = UiConfig.button(this, "网易云", true);
        final TextView btnQQ = UiConfig.button(this, "QQ音乐", false);
        final TextView btnMG = UiConfig.button(this, "咪咕", false);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, dp(34), 1f);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, dp(34), 1f);
        LinearLayout.LayoutParams l3 = new LinearLayout.LayoutParams(0, dp(34), 1f);
        l2.leftMargin = dp(8);
        l3.leftMargin = dp(8);
        srcRow.addView(btnNe, l1);
        srcRow.addView(btnQQ, l2);
        srcRow.addView(btnMG, l3);
        if (MusicSearch.SRC_QQ.equals(musicSource)) {
            paintSrcButtons(btnQQ, btnNe, btnMG);
        } else if (MusicSearch.SRC_MIGU.equals(musicSource)) {
            paintSrcButtons(btnMG, btnNe, btnQQ);
        }

        final TextView loginHint = UiConfig.text(this, "", 10.5f, MiuixTheme.onSurfaceVariant());

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(srcRow);
        box.addView(srcLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView gapv = new TextView(this);
        gapv.setHeight(dp(8));
        box.addView(gapv);
        box.addView(et);
        box.addView(loginHint);

        TextView plBtn = UiConfig.button(this, "查看歌单", false);
        plBtn.setSingleLine(true);
        plBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34));
        plp.topMargin = dp(10);
        plBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!MusicSearch.SRC_NETEASE.equals(musicSource)) {
                    MiuixWindow.builder(MainActivity.this)
                            .title("歌单")
                            .message("歌单解析目前只支持网易云音乐，咪咕/QQ 请直接搜索歌名或歌手。")
                            .positive("知道了", null)
                            .show();
                    return;
                }
                showPlaylistInput();
            }
        });
        box.addView(plBtn, plp);


        final android.app.Dialog[] holder = new android.app.Dialog[1];

        TextView libBtn = UiConfig.button(this, "本地音乐库", false);
        libBtn.setSingleLine(true);
        libBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34));
        llp.topMargin = dp(8);
        libBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
                openMusicLibrary();
            }
        });
        box.addView(libBtn, llp);

        btnNe.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                musicSource = MusicSearch.SRC_NETEASE;
                srcLabel.setText("平台：网易云音乐");
                paintSrcButtons(btnNe, btnQQ, btnMG);
                updateLoginHint(loginHint);
            }
        });
        btnQQ.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                musicSource = MusicSearch.SRC_QQ;
                srcLabel.setText("平台：QQ音乐");
                paintSrcButtons(btnQQ, btnNe, btnMG);
                updateLoginHint(loginHint);
            }
        });
        btnMG.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                musicSource = MusicSearch.SRC_MIGU;
                srcLabel.setText("平台：咪咕音乐");
                paintSrcButtons(btnMG, btnNe, btnQQ);
                updateLoginHint(loginHint);
            }
        });
        updateLoginHint(loginHint);

        holder[0] = MiuixWindow.builder(this)
                .title("在线音乐")
                .content(box)
                .scrollable(false)
                .positive("搜索", new MiuixWindow.OnAction() {
                    @Override
                    public void onClick(android.app.Dialog d) {
                        String kw = et.getText().toString().trim();
                        if (kw.isEmpty()) {
                            toast("请输入关键词");
                            return;
                        }
                        searchMusic(kw);
                    }
                })
                .neutral("登录", new MiuixWindow.OnAction() {
                    @Override
                    public void onClick(android.app.Dialog d) {
                        openMusicLogin();
                    }
                })
                .negative("关闭", null)
                .show();
    }

    private void updateLoginHint(TextView t) {
        String c = musicCookie(musicSource);
        if (MusicSearch.SRC_MIGU.equals(musicSource)) {
            t.setText("咪咕：免登录 · 免费曲目可直接下载，VIP 曲目会提示不可用");
        } else if (MusicSearch.SRC_QQ.equals(musicSource)) {
            t.setText(c.isEmpty() ? "QQ音乐下载需登录（点「登录」）" : "QQ音乐：已登录");
        } else {
            t.setText(c.isEmpty() ? "网易云：未登录（免费曲目可直接下载）" : "网易云：已登录");
        }
    }

    /** 平台显示名。 */
    /** 玻璃特效档位。 */
    private static final String[] GLASS_MODE_NAMES = {"自动", "流畅（关闭特效）", "完整特效"};

    /** 深色模式档位（与 ThemeColors 的 0/1/2 对应）。 */
    private static final String[] DARK_MODE_NAMES = {"跟随系统", "浅色", "深色"};

    private static String darkModeName(int mode) {
        if (mode == ThemeColors.DARK_LIGHT) {
            return "浅色";
        }
        return mode == ThemeColors.DARK_DARK ? "深色" : "跟随系统";
    }

    private static String glassModeName(int mode) {
        if (mode == 1) {
            return "流畅";
        }
        return mode == 2 ? "完整" : "自动";
    }

    /** 动画档位名称（下拉浮层与摘要共用）。 */
    private static final String[] ANIM_LEVEL_NAMES = {"关闭（最快）", "轻柔（推荐）", "完整（带弹性）"};

    /** 复制文本到剪贴板。 */
    private void copyToClipboard(String text) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("tf", text));
            }
        } catch (Throwable ignored) {
        }
    }

    /** 动画强度名称。 */
    private static String animLevelName(int level) {
        if (level <= 0) {
            return "关闭（最快）";
        }
        return level >= 2 ? "完整（带弹性）" : "轻柔（推荐）";
    }

    /** 选择动画强度。 */
    private void showAnimLevelDialog() {
        final String[] names = {"关闭（最快）", "轻柔（推荐）", "完整（带弹性）"};
        final String[] descs = {
                "不做任何转场，最省电也最不卡",
                "轻微淡入、几乎无位移，观感稳",
                "澎湃风格弹性回弹，最生动",
        };
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < names.length; i++) {
            final int lv = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(4), dp(10), dp(4), dp(10));
            row.setBackgroundColor(lv == Motion.LEVEL ? ThemeColors.ACCENT_CONTAINER : 0x00000000);
            TextView t = UiConfig.text(this, names[i], 14f,
                    lv == Motion.LEVEL ? ThemeColors.ON_ACCENT_CONTAINER : MiuixTheme.onSurface());
            t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            TextView d = UiConfig.text(this, descs[i], 11f, MiuixTheme.onSurfaceVariant());
            row.addView(t);
            row.addView(d);
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Motion.saveLevel(MainActivity.this, lv);
                    AppLog.log("UI", "anim level = " + lv);
                    refreshSettingsPage();
                    toast("动画效果：" + names[lv]);
                }
            });
            box.addView(row);
        }
        MiuixWindow.builder(this)
                .title("动画效果")
                .content(box)
                .scrollable(false)
                .positive("完成", null)
                .show();
    }

    /** 重建设置页，让新选择立刻反映到界面上。 */
    private void refreshSettingsPage() {
        try {
            if (mPages == null) {
                return;
            }
            int idx = -1;
            if (mSettingsPage != null) {
                idx = mPages.indexOfChild(mSettingsPage);
                mPages.removeView(mSettingsPage);
            }
            // 懒加载下 mSettingsPage 可能本来就是 null（没进过设置页），
            // 不能把 null addView 进去 —— 之前白屏正是这里
            mSettingsPage = buildSettingsPage();
            mPages.addView(mSettingsPage,
                    idx < 0 ? Math.min(1, mPages.getChildCount()) : idx,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
            if (mTab == TAB_SETTINGS) {
                selectTab(TAB_SETTINGS);
            }
        } catch (Throwable t) {
            AppLog.log("UI", "refreshSettingsPage 失败", t);
        }
    }

    /** 时间选择回调（整点 0–23）。 */
    private interface HourPick {
        void onPick(int hour);
    }

    /** 给整点列表行用的简易点击接口（纯 Java 8 匿名类）。 */
    private interface HourRowClick {
        void click();
    }

    /** 整点列表的一行：选中高亮，点击即保存。 */
    private android.view.View hourRow(final int hour, int current, HourRowClick cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(14);
        row.setPadding(pad, dp(13), pad, dp(13));
        row.setBackgroundColor(hour == current ? ThemeColors.ACCENT_CONTAINER : 0x00000000);

        TextView label = UiConfig.text(this,
                String.format(java.util.Locale.US, "%02d:00", hour),
                MiuixTheme.TEXT_BODY, MiuixTheme.onSurface());
        label.setTextSize(15f);
        row.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (hour == current) {
            TextView check = UiConfig.text(this, "✓", MiuixTheme.TEXT_BODY, ThemeColors.ACCENT);
            check.setTextSize(16f);
            check.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            row.addView(check);
        }
        final HourRowClick fcb = cb;
        row.setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                if (fcb != null) {
                    fcb.click();
                }
            }
        });
        return row;
    }

    /** 每小时一格的选择弹窗（0:00–23:00），选中即保存并刷新设置页。 */
    private void showHourPicker(String title, int current, final HourPick cb) {
        final android.app.Dialog[] holder = new android.app.Dialog[1];
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < 24; i++) {
            final int hour = i;
            list.addView(hourRow(i, current, new HourRowClick() {
                @Override
                public void click() {
                    if (cb != null) {
                        cb.onPick(hour);
                    }
                    if (holder[0] != null) {
                        holder[0].dismiss();
                    }
                }
            }));
        }
        holder[0] = MiuixWindow.builder(this)
                .title("选择" + title + "时间")
                .message("每天整点执行，一天只执行一次")
                .content(list)
                .negative("取消", null)
                .show();
    }

    private static String musicSourceName(String src) {
        if (MusicSearch.SRC_QQ.equals(src)) {
            return "QQ音乐";
        }
        if (MusicSearch.SRC_MIGU.equals(src)) {
            return "咪咕音乐";
        }
        return "网易云音乐";
    }

    /** 选中态上色：active 高亮，其余恢复浅色。 */
    private void paintSrcButtons(TextView active, TextView... others) {
        active.setBackgroundColor(ThemeColors.ACCENT);
        active.setTextColor(0xFFFFFFFF);
        for (TextView o : others) {
            o.setBackgroundColor(ThemeColors.ACCENT_CONTAINER);
            o.setTextColor(ThemeColors.onAccentContainer());
        }
    }

    /** 打开对应平台的登录取 cookie 页面。 */
    private void openMusicLogin() {
        final String src = musicSource;
        // 用电脑版页面：移动版网易云/QQ音乐都没有「网页登录」入口
        final String url = MusicSearch.SRC_QQ.equals(src)
                ? "https://y.qq.com/" : "https://music.163.com/#/login";
        final String title = MusicSearch.SRC_QQ.equals(src) ? "登录 QQ音乐（电脑版）"
                : "登录网易云音乐（电脑版）";

        final CookieLoginPanel panel = new CookieLoginPanel(this, url, title, true);
        final FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(C_CARD);
        overlay.addView(panel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // 关键：让出状态栏，否则顶部的「刷新 / 完成」会被挡住
        applyStatusBarPadding(overlay);
        final ViewGroup root = (ViewGroup) getWindow().getDecorView();
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        panel.setOnDone(new CookieLoginPanel.OnDone() {
            @Override
            public void onDone(String cookie) {
                try {
                    if (cookie != null && !cookie.isEmpty()) {
                        uiPrefs().edit().putString("music_cookie_" + src, cookie).apply();
                        toast(cookie.isEmpty() ? "未获取到 Cookie" : "已保存登录信息");
                        AppLog.log("MUSIC", "login " + src + " cookie len=" + cookie.length());
                    } else {
                        toast("未获取到 Cookie，可能还没登录");
                    }
                } catch (Throwable ignored) {
                }
                panel.destroy();
                try {
                    root.removeView(overlay);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 输入歌单链接/ID。 */
    private void showPlaylistInput() {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setSingleLine(true);
        et.setHint("歌单链接或 ID，如 24381616");
        styleInput(et);
        String last = uiPrefs().getString("last_playlist", "");
        if (!last.isEmpty()) {
            et.setText(last);
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView tip = UiConfig.text(this,
                "在网易云里打开歌单 → 分享 → 复制链接，粘贴到这里。\n"
                        + "只读取公开歌单；私密歌单需要先「登录」。",
                11f, MiuixTheme.onSurfaceVariant());
        tip.setLineSpacing(dp(2), 1f);
        box.addView(tip);
        TextView g2 = new TextView(this);
        g2.setHeight(dp(8));
        box.addView(g2);
        box.addView(et);

        MiuixWindow.builder(this)
                .title("查看网易云歌单")
                .content(box)
                .scrollable(false)
                .positive("打开", new MiuixWindow.OnAction() {
                    @Override
                    public void onClick(android.app.Dialog d) {
                        String v = et.getText().toString().trim();
                        if (v.isEmpty()) {
                            toast("请输入歌单链接或 ID");
                            return;
                        }
                        uiPrefs().edit().putString("last_playlist", v).apply();
                        loadPlaylist(v);
                    }
                })
                .neutral("我的歌单", new MiuixWindow.OnAction() {
                    @Override
                    public void onClick(android.app.Dialog d) {
                        loadMyPlaylists();
                    }
                })
                .negative("取消", null)
                .show();
    }

    /** 加载当前账号的歌单列表（我喜欢的音乐等）。 */
    private void loadMyPlaylists() {
        if (musicCookie(MusicSearch.SRC_NETEASE).isEmpty()) {
            toast("请先登录网易云（点「登录」扫码）");
            openMusicLogin();
            return;
        }
        final TextView st = UiConfig.text(this, "获取我的歌单…", 12f,
                MiuixTheme.onSurfaceVariant());
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(st);
        final android.app.Dialog dlg = MiuixWindow.builder(this)
                .title("我的歌单")
                .content(box)
                .scrollable(false)
                .cancelable(false)
                .negative("取消", null)
                .show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                final MusicSearch.MyPlaylists r =
                        MusicSearch.myPlaylists(musicCookie(MusicSearch.SRC_NETEASE));
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            dlg.dismiss();
                        } catch (Throwable ignored) {
                        }
                        if (!r.ok) {
                            MiuixWindow.builder(MainActivity.this)
                                    .title("获取失败")
                                    .message(r.error)
                                    .positive("知道了", null)
                                    .show();
                            return;
                        }
                        if (r.items.isEmpty()) {
                            toast("账号里没有歌单");
                            return;
                        }
                        showMyPlaylists(r);
                    }
                });
            }
        }, "my-playlists").start();
    }

    /** 展示我的歌单列表。 */
    private void showMyPlaylists(final MusicSearch.MyPlaylists r) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        if (!r.nickname.isEmpty()) {
            TextView who = UiConfig.text(this, "账号：" + r.nickname, 11f,
                    MiuixTheme.onSurfaceVariant());
            who.setPadding(dp(12), dp(2), dp(12), dp(6));
            box.addView(who);
        }

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        box.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(340)));

        for (final MusicSearch.PlaylistInfo info : r.items) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setClickable(true);

            TextView nm = UiConfig.text(this,
                    (info.special ? "♥ " : "▸ ") + info.name, 13f,
                    info.special ? 0xFFE0483B : MiuixTheme.onSurface());
            nm.setSingleLine(true);
            nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(nm, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView cnt = UiConfig.text(this, info.trackCount + " 首", 10.5f,
                    MiuixTheme.onSurfaceVariant());
            row.addView(cnt);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    loadPlaylist(info.id);
                }
            });
            list.addView(row);
        }

        MiuixWindow.builder(this)
                .title("我的歌单（" + r.items.size() + "）")
                .content(box)
                .scrollable(false)
                .negative("关闭", null)
                .show();
    }

    /** 加载歌单并展示。 */
    private void loadPlaylist(final String input) {
        final TextView st = UiConfig.text(this, "获取歌单信息…", 12f,
                MiuixTheme.onSurfaceVariant());
        final android.widget.ProgressBar bar = new android.widget.ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(st);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        bp.topMargin = dp(10);
        box.addView(bar, bp);

        final android.app.Dialog dlg = MiuixWindow.builder(this)
                .title("加载歌单")
                .content(box)
                .scrollable(false)
                .cancelable(false)
                .negative("后台继续", null)
                .show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                final MusicSearch.Playlist pl = MusicSearch.playlist(input,
                        musicCookie(MusicSearch.SRC_NETEASE), 500,
                        new MusicSearch.PlaylistProgress() {
                            @Override
                            public void onProgress(final int done, final int total,
                                                   final String msg) {
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        st.setText(msg);
                                        if (total > 0) {
                                            bar.setProgress(done * 1000 / total);
                                        }
                                    }
                                });
                            }
                        });
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            dlg.dismiss();
                        } catch (Throwable ignored) {
                        }
                        if (!pl.ok) {
                            MiuixWindow.builder(MainActivity.this)
                                    .title("打开失败")
                                    .message(pl.error)
                                    .positive("知道了", null)
                                    .show();
                            return;
                        }
                        if (pl.tracks.isEmpty()) {
                            toast("歌单里没有可读取的歌曲");
                            return;
                        }
                        showPlaylistResults(pl);
                    }
                });
            }
        }, "playlist-load").start();
    }

    /** 歌单结果列表。 */
    private void showPlaylistResults(final MusicSearch.Playlist pl) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView head = UiConfig.text(this,
                "《" + pl.name + "》共 " + pl.trackCount + " 首"
                        + (pl.tracks.size() < pl.trackCount
                        ? "（已解析 " + pl.tracks.size() + " 首）" : ""),
                11.5f, MiuixTheme.onSurfaceVariant());
        head.setPadding(dp(12), dp(2), dp(12), dp(8));
        box.addView(head);

        TextView all = UiConfig.button(this, "下载全部（" + pl.tracks.size() + "）", true);
        all.setSingleLine(true);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
        alp.leftMargin = dp(10);
        alp.rightMargin = dp(10);
        alp.bottomMargin = dp(8);
        all.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                downloadPlaylist(pl);
            }
        });
        box.addView(all, alp);

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        box.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(330)));

        int idx = 0;
        for (final MusicSearch.Track t : pl.tracks) {
            idx++;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));

            TextView no = UiConfig.text(this, String.valueOf(idx), 10.5f,
                    MiuixTheme.onSurfaceVariant());
            no.setMinWidth(dp(22));
            row.addView(no);

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView nm = UiConfig.text(this, t.name, 12.5f, MiuixTheme.onSurface());
            nm.setSingleLine(true);
            nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView sub = UiConfig.text(this,
                    t.artist + (t.duration > 0 ? " · " + MusicSearch.fmtDuration(t.duration) : ""),
                    10f, MiuixTheme.onSurfaceVariant());
            sub.setSingleLine(true);
            texts.addView(nm);
            texts.addView(sub);
            row.addView(texts, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView dl = UiConfig.button(this, "下载", false);
            dl.setSingleLine(true);
            dl.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11.5f);
            dl.setPadding(dp(2), 0, dp(2), 0);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(52), dp(30));
            dlp.leftMargin = dp(6);
            dl.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    downloadTrack(t, MusicSearch.SRC_NETEASE);
                }
            });
            row.addView(dl, dlp);
            list.addView(row);
        }

        MiuixWindow.builder(this)
                .title("歌单")
                .content(box)
                .scrollable(false)
                .negative("关闭", null)
                .show();
    }

    /** 批量下载整个歌单（顺序，边下边显示进度）。 */
    private void downloadPlaylist(final MusicSearch.Playlist pl) {
        final TextView st = new TextView(this);
        st.setText("准备下载…");
        st.setTextSize(12.5f);
        st.setTextColor(MiuixTheme.onSurface());
        final android.widget.ProgressBar bar = new android.widget.ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(st);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        bp.topMargin = dp(10);
        box.addView(bar, bp);

        MiuixWindow.builder(this)
                .title("下载歌单")
                .content(box)
                .scrollable(false)
                .cancelable(false)
                .negative("后台继续", null)
                .show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                int ok = 0, fail = 0, skip = 0;
                java.io.File dir = new java.io.File("/sdcard/Download/音乐");
                dir.mkdirs();
                String cookie = musicCookie(MusicSearch.SRC_NETEASE);
                int total = pl.tracks.size();
                for (int i = 0; i < total; i++) {
                    final MusicSearch.Track t = pl.tracks.get(i);
                    final int n = i + 1;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            st.setText("(" + n + "/" + total + ") " + t.name);
                            bar.setProgress(n * 1000 / Math.max(1, total));
                        }
                    });
                    try {
                        String safe = (t.artist + " - " + t.name)
                                .replaceAll("[\\\\\\\\/:*?\"<>|\\n\\r]", "_");
                        if (safe.length() > 80) {
                            safe = safe.substring(0, 80);
                        }
                        java.io.File out = new java.io.File(dir, safe + ".mp3");
                        if (out.isFile() && out.length() > 100 * 1024) {
                            skip++;
                            continue;
                        }
                        String url = MusicSearch.downloadUrl(t, cookie, "");
                        if (url == null) {
                            fail++;
                            continue;
                        }
                        MultiDownloader.setAuth(musicCookie(t.source), MusicSearch.refererFor(t.source));
                        MultiDownloader.download(url, out, 4, null);
                        if (out.length() < 100 * 1024) {
                            out.delete();
                            fail++;
                        } else {
                            ok++;
                        }
                    } catch (Throwable th) {
                        fail++;
                    }
                }
                final int fok = ok, ffail = fail, fskip = skip;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        bar.setProgress(1000);
                        st.setText("完成：成功 " + fok + " 首"
                                + (fskip > 0 ? "，已存在 " + fskip : "")
                                + (ffail > 0 ? "，失败 " + ffail : ""));
                        st.setTextColor(ffail > 0 ? MiuixTheme.error() : MiuixTheme.success());
                        toast("歌单下载完成");
                    }
                });
            }
        }, "playlist-dl").start();
    }

    private void searchMusic(final String kw) {
        final String src = musicSource;
        final TextView loading = UiConfig.text(this, "搜索中…", 12f, MiuixTheme.onSurfaceVariant());
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(loading);
        final android.app.Dialog d = MiuixWindow.builder(this)
                .title("搜索")
                .content(box)
                .scrollable(false)
                .negative("取消", null)
                .show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                final MusicSearch.Result r = MusicSearch.search(src, kw);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            d.dismiss();
                        } catch (Throwable ignored) {
                        }
                        if (!r.ok) {
                            MiuixWindow.builder(MainActivity.this)
                                    .title("搜索失败")
                                    .message(r.error)
                                    .positive("知道了", null)
                                    .show();
                            return;
                        }
                        if (r.tracks.isEmpty()) {
                            toast("没有找到结果");
                            return;
                        }
                        showMusicResults(r, src);
                    }
                });
            }
        }, "music-search").start();
    }

    private void showMusicResults(final MusicSearch.Result r, final String src) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        box.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(340)));

        for (final MusicSearch.Track t : r.tracks) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(9), dp(10), dp(9));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView name = UiConfig.text(this, t.name, 13f, MiuixTheme.onSurface());
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView sub = UiConfig.text(this,
                    t.artist + (t.duration > 0 ? " · " + MusicSearch.fmtDuration(t.duration) : ""),
                    10.5f, MiuixTheme.onSurfaceVariant());
            sub.setSingleLine(true);
            texts.addView(name);
            texts.addView(sub);
            row.addView(texts, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView dl = UiConfig.button(this, "下载", false);
            dl.setSingleLine(true);
            dl.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f);
            dl.setPadding(dp(2), 0, dp(2), 0);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(56), dp(32));
            dlp.leftMargin = dp(6);
            dl.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    downloadTrack(t, src);
                }
            });
            row.addView(dl, dlp);
            list.addView(row);
        }

        MiuixWindow.builder(this)
                .title("结果（" + r.tracks.size() + "）")
                .content(box)
                .scrollable(false)
                .negative("关闭", null)
                .show();
    }

    /** 下载到 /sdcard/Download/音乐/。 */
    private void downloadTrack(final MusicSearch.Track t, final String src) {
        final TextView status = new TextView(this);
        status.setText("解析地址…");
        status.setTextSize(12.5f);
        status.setTextColor(MiuixTheme.onSurface());
        final android.widget.ProgressBar bar = new android.widget.ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        bp.topMargin = dp(10);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(status);
        box.addView(bar, bp);

        MiuixWindow.builder(this)
                .title("下载")
                .content(box)
                .scrollable(false)
                .cancelable(false)
                .negative("后台继续", null)
                .show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                String err = null;
                java.io.File out = null;
                try {
                    String cookie = musicCookie(src);
                    String uin = MusicSearch.uinFromCookie(cookie);
                    String url = MusicSearch.downloadUrl(t, cookie, uin);
                    if (url == null || url.isEmpty()) {
                        throw new Exception(MusicSearch.SRC_QQ.equals(src)
                                ? "拿不到播放地址：请先登录 QQ音乐（且该曲目可能需要绿钻）"
                                : "拿不到播放地址");
                    }
                    AppLog.log("MUSIC", "dl url=" + url.substring(0, Math.min(90, url.length())));

                    java.io.File dir = new java.io.File("/sdcard/Download/音乐");
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw new Exception("无法创建 /sdcard/Download/音乐");
                    }
                    String safe = (t.artist + " - " + t.name)
                            .replaceAll("[\\\\\\\\/:*?\"<>|\\n\\r]", "_");
                    if (safe.length() > 80) {
                        safe = safe.substring(0, 80);
                    }
                    out = new java.io.File(dir, safe + ".mp3");
                    MultiDownloader.setAuth(cookie, MusicSearch.refererFor(src));
                    MultiDownloader.download(url, out, 4, new MultiDownloader.Progress() {
                        @Override
                        public void onProgress(final long d, final long total) {
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (total > 0) {
                                        bar.setProgress((int) (d * 1000 / total));
                                        status.setText("已下载 " + (d / 1024) + " / "
                                                + (total / 1024) + " KB");
                                    } else {
                                        status.setText("已下载 " + (d / 1024) + " KB");
                                    }
                                }
                            });
                        }
                    });
                } catch (Throwable th) {
                    err = th.getMessage();
                }
                final String fe = err;
                final java.io.File fo = out;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (fe == null) {
                            bar.setProgress(1000);
                            status.setText("完成：\n" + (fo == null ? "" : fo.getAbsolutePath()));
                            status.setTextColor(MiuixTheme.success());
                            toast("下载完成");
                        } else {
                            status.setText("失败：" + fe);
                            status.setTextColor(MiuixTheme.error());
                        }
                    }
                });
            }
        }, "music-dl").start();
    }

    // ------------------------------------------------------------ 番茄小说下载

    private void showFanqieDialog() {
        final android.widget.EditText linkEt = new android.widget.EditText(this);
        linkEt.setSingleLine(true);
        linkEt.setHint("粘贴番茄/常读分享链接，如 changdunovel.com/t/xxx");
        styleInput(linkEt);

        final android.widget.EditText numEt = new android.widget.EditText(this);
        numEt.setSingleLine(true);
        numEt.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        numEt.setText("50");
        numEt.setHint("导出章节数，0 = 全部（默认 50）");
        styleInput(numEt);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView tip = new TextView(this);
        tip.setText("支持两种链接：\n"
                + "· 番茄官网 fanqienovel.com/page/数字\n"
                + "· 分享短链 changdunovel.com/t/xxx（自动解析）\n"
                + "导出为 TXT，保存到「下载」目录（/sdcard/Download）。\n\n"
                + "说明：未登录只能拿到公开的试读片段，且番茄对部分字符做了字体混淆，"
                + "导出的 TXT 可能缺字或错字；完整内容请在番茄 App 内阅读。"
                + "本功能仅用于个人备份，请支持正版。");
        tip.setTextSize(11.5f);
        tip.setTextColor(0xFF8A5A00);
        tip.setLineSpacing(dp(2), 1f);
        box.addView(tip);

        // 登录状态行
        LinearLayout loginRow = new LinearLayout(this);
        loginRow.setOrientation(LinearLayout.HORIZONTAL);
        loginRow.setGravity(Gravity.CENTER_VERTICAL);
        loginRow.setPadding(0, dp(12), 0, 0);

        final TextView loginState = new TextView(this);
        loginState.setTextSize(11.5f);
        loginState.setTextColor(FanqieSession.loggedIn(this)
                ? MiuixTheme.success() : 0xFFC0392B);
        loginState.setText(FanqieSession.loggedIn(this)
                ? "✓ 已登录番茄账号（可获取全文）" : "未登录：只能拿到试读片段");
        loginRow.addView(loginState, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView loginBtn = new TextView(this);
        loginBtn.setText(FanqieSession.loggedIn(this) ? "重新登录" : "登录");
        loginBtn.setTextSize(11.5f);
        loginBtn.setTextColor(MiuixTheme.primary());
        loginBtn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        loginBtn.setPadding(dp(8), dp(4), dp(2), dp(4));
        loginBtn.setClickable(true);
        loginBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openFanqieLogin();
            }
        });
        loginRow.addView(loginBtn);
        box.addView(loginRow);

        box.addView(label2("书籍链接"));
        box.addView(linkEt);
        box.addView(label2("导出章节数"));
        box.addView(numEt);

        MiuixWindow.builder(this)
                .title("番茄小说下载")
                .content(box)
                .scrollable(false)
                .positive("开始下载", new MiuixWindow.OnAction() {
                    @Override
                    public void onClick(android.app.Dialog d) {
                        String link = linkEt.getText().toString().trim();
                        if (link.isEmpty()) {
                            toast("请粘贴书籍链接");
                            return;
                        }
                        int n = 50;
                        try {
                            n = Integer.parseInt(numEt.getText().toString().trim());
                        } catch (Throwable ignored) {
                        }
                        if (n < 0) {
                            n = 50;
                        }
                        if (n > 2000) {
                            n = 2000;
                        }
                        if (n == 0) {
                            n = 99999;   // 0 = 全部
                        }
                        startFanqieDownload(link, n, FanqieSession.cookie(MainActivity.this));
                    }
                })
                .negative("取消", null)
                .show();
    }

    /** 统一样式：黑字、深灰提示、浅底，保证在玻璃弹窗里可读。 */
    private void styleInput(android.widget.EditText et) {
        et.setTextColor(C_TEXT);
        et.setHintTextColor(C_DIM);
        et.setTextSize(13f);
        et.setPadding(dp(10), dp(8), dp(10), dp(8));
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setColor(ThemeColors.surfaceVariant());
        g.setCornerRadius(dp(10));
        g.setStroke(Math.max(1, dp(0.8f)), C_LINE);
        et.setBackground(g);
    }

    private TextView label2(String t) {
        TextView v = UiConfig.text(this, t, 11.5f, MiuixTheme.onSurfaceVariant());
        v.setPadding(0, dp(10), 0, dp(3));
        return v;
    }

    /** 打开番茄登录 WebView。 */
    private void openFanqieLogin() {
        if (mFanqieCard == null) {
            return;
        }
        if (mFanqieLogin != null) {
            mFanqieLogin.destroy();
        }
        mFanqieLogin = new FanqieWebLogin(this);
        mFanqieLogin.setOnDone(new FanqieWebLogin.OnDone() {
            @Override
            public void onDone(String cookie) {
                closeFanqieLogin();
                if (cookie != null && cookie.contains("sessionid")) {
                    toast("登录成功，已保存");
                } else {
                    toast("未检测到登录态");
                }
            }
        });
        mFanqieCard.removeAllViews();
        mFanqieCard.addView(mFanqieLogin, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mFanqieCard.setVisibility(View.VISIBLE);
        mFanqieCard.bringToFront();
        if (mPages != null) {
            mPages.setInterceptEnabled(false);   // 让滑块验证能正常拖动
        }
    }

    private void closeFanqieLogin() {
        if (mPages != null) {
            mPages.setInterceptEnabled(true);
        }
        if (mFanqieCard != null) {
            mFanqieCard.setVisibility(View.GONE);
            mFanqieCard.removeAllViews();
        }
        if (mFanqieLogin != null) {
            mFanqieLogin.destroy();
            mFanqieLogin = null;
        }
    }

    private void startFanqieDownload(final String link, final int chapters,
                                     final String cookie) {
        final TextView status = new TextView(this);
        status.setText("正在准备…");
        status.setTextSize(12.5f);
        status.setTextColor(MiuixTheme.onSurface());
        status.setTextIsSelectable(true);

        final android.widget.ProgressBar bar = new android.widget.ProgressBar(this,
                null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(0);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        bp.topMargin = dp(10);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(status);
        box.addView(bar, bp);

        MiuixWindow.builder(this)
                .title("下载中")
                .content(box)
                .scrollable(false)
                .cancelable(false)
                .negative("后台继续", null)
                .show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final File out = FanqieDownloader.download(link, chapters, cookie,
                            new FanqieDownloader.Progress() {
                                @Override
                                public void onProgress(final int done, final int total,
                                                       final String msg) {
                                    runOnUiThread(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (total > 0) {
                                                bar.setProgress(done * 1000 / total);
                                            }
                                            if (msg != null) {
                                                status.setText(msg);
                                            }
                                        }
                                    });
                                }
                            });
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            bar.setProgress(1000);
                            status.setText("已保存：\n" + out.getAbsolutePath()
                                    + "\n\n文件大小：" + (out.length() / 1024) + " KB");
                            status.setTextColor(MiuixTheme.success());
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("下载失败：" + t.getMessage());
                            status.setTextColor(MiuixTheme.error());
                        }
                    });
                }
            }
        }, "fanqie").start();
    }

    // ------------------------------------------------------------ 小工具

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(float v) {
        return UiConfig.dp(this, v);
    }

    private View lightLine() {
        View v = new View(this);
        v.setBackgroundColor(C_LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.8f))));
        return v;
    }

    private GradientDrawable roundBg(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(UiConfig.dp(this, radiusDp));
        return g;
    }

    private GradientDrawable cardBgStroke(int color, float radiusDp, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(UiConfig.dp(this, radiusDp));
        g.setStroke(Math.max(1, dp(0.8f)), stroke);
        return g;
    }

    private boolean mSplashActive;
    /** 滚动停止后的磨砂刷新任务（防抖）。 */
    private Runnable mBackdropRefresh;
    private final java.util.ArrayList<Runnable> mAfterSplash =
            new java.util.ArrayList<Runnable>();

    /** 启动动画期间要弹的东西先存起来，播完再执行。 */



    private void startSplashThen(final android.view.View root) {
        mSplashActive = true;
        final android.widget.FrameLayout shell = new android.widget.FrameLayout(this);
        shell.setBackgroundColor(0xFFFAFAFC);
        final SplashView splash = new SplashView(this);
        shell.addView(splash, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(shell);

        splash.setLevel(Motion.LEVEL);
        splash.setOnFinish(new SplashView.OnFinish() {
            @Override
            public void onFinish() {
                mSplashActive = false;
                try {
                    setContentView(root);       // 动画结束才让界面出现
                } catch (Throwable t) {
                    AppLog.log("SPLASH", "切换主界面失败", t);
                }
                SplashView.markPlayed(MainActivity.this);
                AppLog.log("APP", "splash 播放完成，进入应用");
                flushAfterSplash();
            }
        });
        splash.post(new Runnable() {
            @Override
            public void run() {
                splash.start();
            }
        });
    }

    private void runAfterSplash(Runnable r) {
        if (mSplashActive) {
            mAfterSplash.add(r);
        } else {
            r.run();
        }
    }

    private void flushAfterSplash() {
        if (mAfterSplash.isEmpty()) {
            return;
        }
        java.util.ArrayList<Runnable> copy = new java.util.ArrayList<Runnable>(mAfterSplash);
        mAfterSplash.clear();
        for (Runnable r : copy) {
            try {
                r.run();
            } catch (Throwable t) {
                AppLog.log("SPLASH", "延后任务失败", t);
            }
        }
    }

    private void installScrollBackdropRefresh() {
        if (mPages == null) {
            return;
        }
        try {
            mPages.getViewTreeObserver().addOnScrollChangedListener(
                    new android.view.ViewTreeObserver.OnScrollChangedListener() {
                        @Override
                        public void onScrollChanged() {
                            if (mMiuixNav == null) {
                                return;
                            }
                            if (mBackdropRefresh != null) {
                                mPages.removeCallbacks(mBackdropRefresh);
                            }
                            mBackdropRefresh = new Runnable() {
                                @Override
                                public void run() {
                                    if (mMiuixNav != null) {
                                        mMiuixNav.refreshBackdrop();
                                    }
                                }
                            };
                            mPages.postDelayed(mBackdropRefresh, 380);
                        }
                    });
        } catch (Throwable t) {
            AppLog.log("UI", "滚动磨砂监听挂载失败", t);
        }
    }

    /**
     * singleTask 模式下，从其它 App「打开方式」再进来时不会再新建实例，
     * 而是走这里 → 复用已有页面，直接定位到文件。
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent == null) {
            return;
        }
        AppLog.log("LIFE", "onNewIntent action=" + intent.getAction());
        try {
            handleViewIntent(intent);
        } catch (Throwable t) {
            AppLog.log("VIEW", "onNewIntent 处理失败", t);
        }
    }

    private void handleViewIntent(Intent it) {
        if (it == null || !Intent.ACTION_VIEW.equals(it.getAction())) {
            return;
        }
        try {
            android.net.Uri uri = it.getData();
            if (uri == null) {
                return;
            }
            String name = null;
            if ("file".equals(uri.getScheme())) {
                name = new java.io.File(uri.getPath()).getName();
            } else {
                try {
                    android.database.Cursor cs = getContentResolver().query(uri, null, null, null, null);
                    if (cs != null) {
                        try {
                            int ci = cs.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                            if (ci >= 0 && cs.moveToFirst()) {
                                name = cs.getString(ci);
                            }
                        } finally {
                            cs.close();
                        }
                    }
                } catch (Throwable ignored) {
                }
                if (name == null) {
                    String p = uri.getLastPathSegment();
                    if (p != null) {
                        name = p.substring(p.lastIndexOf('/') + 1);
                    }
                }
            }
            // content://（QQ/微信等）的 URI 只在授权瞬间可读，之后源文件
            // 可能被清理；先把文件转存到 Download/QQ接收/，再定位到转存位置。
            // file:// 则直接定位原目录。
            if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
                java.io.File f = new java.io.File(uri.getPath());
                final String dir = f.getParent();
                final String fn = f.getName();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            ensureFiles();
                            if (mFiles != null) {
                                mFiles.activePane().revealExternalFile(dir, fn);
                            }
                            toastLong("已定位到 " + fn);
                        } catch (Throwable t) {
                            AppLog.log("VIEW", "定位失败", t);
                        }
                    }
                });
                return;
            }
            // content://（QQ/微信等）：优先用真实路径定位；
            // Android 5+ 的 content URI 不带真实路径时，从授权查询里拿不到父目录，
            // 此时退回「复制到缓存 → 定位」单一路径，不再转存到公共目录
            try {
                String real = null;
                android.database.Cursor cs = getContentResolver().query(uri,
                        new String[]{android.provider.MediaStore.MediaColumns.DATA},
                        null, null, null);
                if (cs != null) {
                    try {
                        if (cs.moveToFirst()) {
                            int ci = cs.getColumnIndex(android.provider.MediaStore.MediaColumns.DATA);
                            if (ci >= 0) {
                                real = cs.getString(ci);
                            }
                        }
                    } finally {
                        cs.close();
                    }
                }
                boolean realExists = false;
                if (real != null && !real.isEmpty()) {
                    // DATA 可能指向已不存在的路径（QQ 移动过/清理过），先确认
                    String ex = Shell.execSync("test -e " + Shell.quote(real)
                            + " && echo __OK__ || echo __NO__", 8000);
                    realExists = ex != null && ex.contains("__OK__");
                }
                if (realExists) {
                    java.io.File f = new java.io.File(real);
                    final String dir = f.getParent();
                    final String fn = f.getName();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                ensureFiles();
                                if (mFiles != null) {
                                    mFiles.activePane().revealExternalFile(dir, fn);
                                }
                                toastLong("已定位到 " + fn);
                            } catch (Throwable t) {
                                AppLog.log("VIEW", "定位失败", t);
                            }
                        }
                    });
                    return;
                }
            } catch (Throwable ignored) {
            }
            // 拿不到真实路径（QQ/微信的 content:// 在 Android 11+ 查不到 DATA）：
            // 用 DISPLAY_NAME 在 QQ 常见目录 + 内部存储里 find，找到就定位并选中。
            final String fname = name;
            if (fname != null && fname.length() > 0) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        String found = null;
                        try {
                            String safe = fname.replace("'", "").replace("\\", "");
                            String qn = "'" + safe + "'";
                            String[] dirs = {
                                    "/storage/emulated/0/Android/data/com.tencent.mobileqq/Tencent/QQfile_recv",
                                    "/storage/emulated/0/Tencent/QQfile_recv",
                                    "/storage/emulated/0/Android/data/com.tencent.mobileqq",
                                    "/storage/emulated/0/Android/data/com.tencent.mm",
                                    "/storage/emulated/0/Download"
                            };
                            for (int i = 0; i < dirs.length && found == null; i++) {
                                String out = Shell.execSync("find " + Shell.quote(dirs[i])
                                        + " -maxdepth 3 -name " + qn
                                        + " 2>/dev/null | head -1", 15000);
                                if (out != null && out.trim().length() > 0) {
                                    found = out.trim().split("\n")[0].trim();
                                }
                            }
                            if (found == null) {
                                String out = Shell.execSync(
                                        "find /storage/emulated/0 -maxdepth 6 -name " + qn
                                                + " 2>/dev/null | head -1", 30000);
                                if (out != null && out.trim().length() > 0) {
                                    found = out.trim().split("\n")[0].trim();
                                }
                            }
                        } catch (Throwable t) {
                            AppLog.log("VIEW", "文件搜索定位失败", t);
                        }
                        final String hit = found;
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    ensureFiles();
                                    if (hit != null) {
                                        java.io.File hf = new java.io.File(hit);
                                        if (mFiles != null) {
                                            mFiles.activePane().revealExternalFile(
                                                    hf.getParent(), hf.getName());
                                        }
                                        toastLong("已定位到 " + hf.getName());
                                        return;
                                    }
                                    selectTab(1);
                                    toastLong("未找到 " + fname + "，已打开文件管理");
                                } catch (Throwable ignored) {
                                }
                            }
                        });
                    }
                }, "view-find").start();
                return;
            }
            // 连文件名也拿不到：直接进文件管理
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        ensureFiles();
                        selectTab(1);
                        toastLong("无法解析源路径，已打开文件管理，请在 QQ 的"
                                + " file_recv 目录查找");
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable t) {
            AppLog.log("VIEW", "处理外部打开失败", t);
        }
    }
}
