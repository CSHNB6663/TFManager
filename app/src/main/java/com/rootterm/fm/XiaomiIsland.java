package com.rootterm.fm;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Bundle;

/**
 * 小米澎湃OS「超级岛 / 焦点通知」接入。
 *
 * <p>做法参考同机实测的第三方实现：通知 extras 里塞
 * {@code miui.focus.param}（岛的 JSON 描述）和 {@code miui.focus.pics}
 * （图标 Bundle，键 {@code miui.focus.pic_icon} → Icon），
 * 再把 {@code android.requestPromotedOngoing=true}。系统识别到就会把
 * 这条通知提升到超级岛。</p>
 */
public final class XiaomiIsland {

    private static final String CHANNEL_ID = "tf_island";
    private static final int NOTIF_ID = 0x7F02;
    private static final String KEY_PARAM = "miui.focus.param";
    private static final String KEY_PICS = "miui.focus.pics";
    private static final String PIC_KEY = "miui.focus.pic_icon";

    /** 当前岛上显示的内容属于谁（多个来源共用一条岛，只有 owner 能关）。 */
    private static String sOwner = null;
    /** 最近一次 show 的时间（给「电量上岛」让路：别人正在用岛就别抢）。 */
    private static long sLastShowAt = 0L;

    private XiaomiIsland() {
    }

    /** 显示/更新超级岛（无 owner 归属）。 */
    public static void show(Context ctx, String title, String content) {
        show(ctx, "default", title, content);
    }

    /** 显示/更新超级岛（无进度条）。 */
    public static void show(Context ctx, String owner, String title, String content) {
        show(ctx, owner, title, content, -1);
    }

    /**
     * 显示/更新超级岛，可带进度条。
     *
     * @param progress 0~100 视作进度；-1 表示不显示进度条
     */
    public static void show(Context ctx, String owner, String title, String content,
                            int progress) {
        if (ctx == null || title == null || title.length() == 0) {
            return;
        }
        if (progress > 100) {
            progress = 100;
        }
        sOwner = owner;
        sLastShowAt = System.currentTimeMillis();
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "实时活动",
                    NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("在超级岛显示当前实时状态");
            ch.setSound(null, null);
            ch.enableVibration(false);
            ch.setShowBadge(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);

            Icon icon = Icon.createWithResource(ctx, R.drawable.ic_notify);

            Notification.Builder b = new Notification.Builder(ctx, CHANNEL_ID);
            b.setSmallIcon(R.drawable.ic_notify)
                    .setContentTitle(title)
                    .setContentText(content == null ? "" : content)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setColor(0xFF3482FF)
                    // ColorOS / AOSP 的 Live Updates 用 category 区分「进度」和「状态」
                    .setCategory(progress >= 0
                            ? Notification.CATEGORY_PROGRESS
                            : Notification.CATEGORY_STATUS);

            if (progress >= 0) {
                b.setProgress(100, progress, false);
                applyProgressStyle(b, progress);
            }

            // Android 16 的短关键文本（系统提升到超级岛时用于角标文案）
            try {
                java.lang.reflect.Method m = Notification.Builder.class
                        .getMethod("setShortCriticalText", CharSequence.class);
                String st = title.length() > 6 ? title.substring(0, 6) : title;
                m.invoke(b, st);
            } catch (Throwable ignored) {
            }

            // 标准 Live Updates（Android 16+）：有 setRequestPromotedOngoing 就直接调
            //  —— ColorOS 16 / 一加等跟 AOSP 的机器走的就是这一套
            try {
                java.lang.reflect.Method m = Notification.Builder.class
                        .getMethod("setRequestPromotedOngoing", boolean.class);
                m.invoke(b, Boolean.TRUE);
            } catch (Throwable ignored) {
            }

            // 小米专属的超级岛 extras（miui.focus.param / pics）
            b.addExtras(extrasFor(ctx, title, content));

            // 记录系统的「实时动态」授权状态，便于排查
            try {
                java.lang.reflect.Method m = NotificationManager.class
                        .getMethod("canPostPromotedNotifications");
                Object ok = m.invoke(nm);
                String prom = "";
                try {
                    Notification nn = b.build();
                    java.lang.reflect.Method hm = Notification.class
                            .getMethod("hasPromotableCharacteristics");
                    prom = " promotable=" + hm.invoke(nn);
                } catch (Throwable ignored) {
                }
                AppLog.log("ISLAND", "rom=" + romName() + " canPostPromotedNotifications="
                        + ok + prom);
            } catch (Throwable ignored) {
            }

            nm.notify(NOTIF_ID, b.build());
        } catch (Throwable t) {
            AppLog.log("ISLAND", "超级岛通知失败", t);
        }
    }

    /** Android 16 的 Notification.ProgressStyle（岛上的进度条），用反射避免旧系统校验失败。 */
    private static void applyProgressStyle(Notification.Builder b, int progress) {
        try {
            Class<?> psCls = Class.forName("android.app.Notification$ProgressStyle");
            Object ps = psCls.getConstructor().newInstance();
            psCls.getMethod("setProgress", int.class).invoke(ps, progress);
            psCls.getMethod("setProgressIndeterminate", boolean.class).invoke(ps, false);
            psCls.getMethod("setStyledByProgress", boolean.class).invoke(ps, true);

            Class<?> segCls = Class.forName("android.app.Notification$ProgressStyle$Segment");
            Object seg = segCls.getConstructor(int.class).newInstance(100);
            segCls.getMethod("setColor", int.class).invoke(seg, 0xFF3482FF);

            java.util.List<Object> segs = java.util.Collections.singletonList(seg);
            psCls.getMethod("setProgressSegments", java.util.List.class).invoke(ps, segs);

            Notification.Builder.class.getMethod("setStyle", Notification.Style.class)
                    .invoke(b, ps);
        } catch (Throwable ignored) {
        }
    }

    /** 当前 ROM：xiaomi / coloros / other。 */
    static String romName() {
        try {
            String miui = prop("ro.miui.ui.version.name");
            String mi = prop("ro.mi.os.version.name");
            if (miui.length() > 0 || mi.length() > 0) {
                return "xiaomi";
            }
            String oplus = prop("ro.build.version.oplusrom");
            String oppo = prop("ro.build.version.opporom");
            String realme = prop("ro.build.version.realmeui");
            if (oplus.length() > 0 || oppo.length() > 0 || realme.length() > 0) {
                return "coloros";
            }
        } catch (Throwable ignored) {
        }
        return "other";
    }

    private static String prop(String key) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Object v = c.getMethod("get", String.class).invoke(null, key);
            return v == null ? "" : String.valueOf(v);
        } catch (Throwable t) {
            return "";
        }
    }

    /** 构造「实时活动」需要的 extras（也供媒体通知复用）。
     *
     * <p>{@code android.requestPromotedOngoing} 是 AOSP Live Updates 的标准键，
     * 所有 ROM 都带；{@code miui.focus.param / miui.focus.pics} 只给小米澎湃OS 用
     * （ColorOS 16/17 走标准那一套，不认识 miui 字段，就不给它们塞了）。</p>
     */
    public static Bundle extrasFor(Context ctx, String title, String content) {
        return extrasFor(ctx, title, content, null);
    }

    /** 同上，可带一张图片（如专辑封面）作为岛上的图标。 */
    public static Bundle extrasFor(Context ctx, String title, String content,
                                   android.graphics.Bitmap pic) {
        Bundle extra = new Bundle();
        extra.putBoolean("android.requestPromotedOngoing", true);
        if ("xiaomi".equals(romName())) {
            extra.putString(KEY_PARAM, buildParam(ctx, title, content));
            Bundle pics = new Bundle();
            try {
                Icon icon = null;
                if (pic != null) {
                    try {
                        icon = Icon.createWithBitmap(pic);
                    } catch (Throwable ignored) {
                    }
                }
                if (icon == null) {
                    icon = Icon.createWithResource(ctx, R.drawable.ic_notify);
                }
                pics.putParcelable(PIC_KEY, icon);
            } catch (Throwable ignored) {
            }
            extra.putBundle(KEY_PICS, pics);
        }
        return extra;
    }

    /** 短时间里别的来源正在用岛吗？（电量这种常驻内容就让一让） */
    public static boolean isBusy() {
        return sOwner != null && !"battery".equals(sOwner)
                && System.currentTimeMillis() - sLastShowAt < 15000L;
    }

    /** 关掉超级岛（无 owner 归属）。 */
    public static void hide(Context ctx) {
        hide(ctx, "default");
    }

    /** 关掉超级岛；只有当前 owner 匹配才关，避免误关别的来源。 */
    public static void hide(Context ctx, String owner) {
        if (owner != null && sOwner != null && !owner.equals(sOwner)) {
            return;
        }
        sOwner = null;
        if (ctx == null) {
            return;
        }
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(NOTIF_ID);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 按同机实测的结构拼 param_v2 JSON。 */
    private static String buildParam(Context ctx, String title, String content) {
        String c = content == null ? "" : content;
        // 岛里的小标题（AOD / bigIsland 上的短标题）：取标题前 6 个字
        String shortTitle = title.length() > 6 ? title.substring(0, 6) + "…" : title;
        String ticker = shortTitle + " · " + title;

        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"param_v2\":{");
        sb.append("\"protocol\":1,");
        sb.append("\"business\":\"tf_manager_live\",");
        sb.append("\"updatable\":true,");
        sb.append("\"enableFloat\":false,");
        sb.append("\"ticker\":").append(js(ticker)).append(",");
        sb.append("\"aodTitle\":").append(js(shortTitle)).append(",");
        sb.append("\"param_island\":{");
        sb.append("\"islandProperty\":1,");
        sb.append("\"bigIslandArea\":{\"imageTextInfoLeft\":{");
        sb.append("\"type\":1,");
        sb.append("\"picInfo\":{\"type\":1,\"pic\":\"miui.focus.pic_icon\"},");
        sb.append("\"textInfo\":{\"title\":").append(js(shortTitle)).append("}}},");
        sb.append("\"smallIslandArea\":{\"picInfo\":{\"type\":1,\"pic\":\"miui.focus.pic_icon\"}}");
        sb.append("},");
        sb.append("\"baseInfo\":{\"type\":2,\"title\":").append(js(title))
                .append(",\"content\":").append(js(c)).append("}");
        sb.append("}}");
        return sb.toString();
    }

    /** 极简 JSON 字符串转义。 */
    private static String js(String s) {
        if (s == null) {
            return "\"\"";
        }
        StringBuilder sb = new StringBuilder(s.length() + 16);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (ch < 0x20) {
                        sb.append(String.format("\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
