package com.rootterm.fm;

import java.util.ArrayList;
import java.util.List;

/**
 * GitHub 加速镜像。
 *
 * <p>{@code api.github.com} 与 {@code github.com/*.apk} 在国内经常超时或
 * 被重置，导致「检查更新」「下载更新」直接失败。这里把原始地址包装成
 * 若干个镜像地址，按顺序尝试，任一成功即用。</p>
 *
 * <p>镜像只是 HTTPS 反向代理，不改变内容；下载完成后仍会校验 APK 签名，
 * 所以即便某个镜像不可信也不会装上被篡改的包。</p>
 */
public final class Mirrors {

    /** 前缀式代理：把完整原始 URL 拼在后面。 */
    private static final String[] PROXIES = {
            "https://ghfast.top/",
            "https://gh-proxy.com/",
            "https://ghproxy.net/",
            "https://hub.gitmirror.com/",
    };

    private Mirrors() {
    }

    /** 是否是需要加速的 GitHub 地址。 */
    public static boolean needed(String url) {
        if (url == null) {
            return false;
        }
        return url.startsWith("https://api.github.com/")
                || url.startsWith("https://github.com/")
                || url.startsWith("https://raw.githubusercontent.com/")
                || url.startsWith("https://objects.githubusercontent.com/");
    }

    /**
     * 生成候选地址：原始地址在最前，后面依次是各镜像。
     * 非 GitHub 地址原样返回单元素列表。
     */
    public static List<String> variants(String url) {
        List<String> out = new ArrayList<String>();
        if (url == null || url.trim().isEmpty()) {
            return out;
        }
        String u = url.trim();
        out.add(u);
        if (!needed(u)) {
            return out;
        }
        // api.github.com 有专门的 API 反代：前缀代理多数只反代网页/下载，
        // 对 REST API 不一定生效，所以单独放一个「同路径换域名」的候选
        if (u.startsWith("https://api.github.com/")) {
            out.add("https://api.kkgithub.com/" + u.substring("https://api.github.com/".length()));
        }
        for (String p : PROXIES) {
            out.add(p + u);
        }
        return out;
    }

    /** 给下载地址生成带镜像的重试顺序（供下载器串联尝试）。 */
    public static String[] downloadOrder(String url) {
        List<String> v = variants(url);
        return v.toArray(new String[0]);
    }
}
