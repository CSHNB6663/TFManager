package com.rootterm.fm;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;

/**
 * 在线识别歌曲、抓专辑封面。
 *
 * <p>文件里没内嵌封面、同目录也没有 cover.jpg 时，用歌名/歌手去网易云搜一下，
 * 拿第一首的 album.picUrl 下载成图片，缓存在 {@code cacheDir/cover/<hash>.jpg}。</p>
 */
public final class CoverFetcher {

    private static final String UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";
    private static final int TIMEOUT = 12000;

    private CoverFetcher() {
    }

    /** 已缓存的封面（不联网）。 */
    public static Bitmap cached(Context ctx, String keyword) {
        try {
            File f = cacheFile(ctx, keyword);
            if (f != null && f.isFile() && f.length() > 0) {
                if (f.length() > 1024 * 1024) {
                    // 早期抓的原图太大（几 MB），删掉重抓小图
                    f.delete();
                    return null;
                }
                return BitmapFactory.decodeFile(f.getAbsolutePath());
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 阻塞：先看缓存，没有就联网搜一首、下载封面、写缓存。 */
    public static Bitmap fetch(Context ctx, String keyword) {
        if (keyword == null || keyword.trim().length() == 0) {
            return null;
        }
        Bitmap b = cached(ctx, keyword);
        if (b != null) {
            return b;
        }
        try {
            String kw = keyword.trim();
            String id = searchId(kw);
            if (id == null) {
                AppLog.log("COVER", "搜不到: " + kw);
                return null;
            }
            String pic = picUrl(id);
            if (pic == null || pic.length() == 0) {
                AppLog.log("COVER", "没封面 url: " + kw + " id=" + id);
                return null;
            }
            if (pic.startsWith("//")) {
                pic = "https:" + pic;
            }
            // 让网易云图片服务缩到 400x400（原图可能 6MB）
            pic = pic + (pic.indexOf('?') >= 0 ? "&" : "?") + "param=400y400";
            byte[] data = getBytes(pic, "https://music.163.com/");
            if (data == null || data.length == 0) {
                return null;
            }
            File f = cacheFile(ctx, keyword);
            if (f != null) {
                try {
                    File dir = f.getParentFile();
                    if (dir != null && !dir.isDirectory()) {
                        dir.mkdirs();
                    }
                    FileOutputStream os = new FileOutputStream(f);
                    os.write(data);
                    os.close();
                } catch (Throwable ignored) {
                }
            }
            AppLog.log("COVER", "已抓封面: " + kw + " (" + data.length + " B)");
            return BitmapFactory.decodeByteArray(data, 0, data.length);
        } catch (Throwable t) {
            AppLog.log("COVER", "抓封面失败: " + keyword, t);
            return null;
        }
    }

    // ------------------------------------------------------------ 网易云

    private static String searchId(String kw) throws Exception {
        String url = "https://music.163.com/api/search/get?s="
                + URLEncoder.encode(kw, "UTF-8") + "&type=1&limit=1";
        String body = getString(url, "https://music.163.com/");
        int si = body.indexOf("\"songs\"");
        if (si < 0) {
            return null;
        }
        int arr = body.indexOf('[', si);
        int obj = arr < 0 ? -1 : body.indexOf('{', arr);
        if (obj < 0) {
            return null;
        }
        // 扫第一个歌曲对象的顶层字段（嵌套对象里的 id 不算）
        int depth = 0;
        for (int i = obj; i < body.length(); i++) {
            char ch = body.charAt(i);
            if (ch == '"') {
                int j = i + 1;
                while (j < body.length()) {
                    char cj = body.charAt(j);
                    if (cj == '\\') {
                        j += 2;
                        continue;
                    }
                    if (cj == '"') {
                        break;
                    }
                    j++;
                }
                if (depth == 1 && "id".equals(body.substring(i + 1, Math.min(j, body.length())))) {
                    int c = body.indexOf(':', j);
                    if (c < 0) {
                        return null;
                    }
                    StringBuilder sb = new StringBuilder();
                    for (int k = c + 1; k < body.length(); k++) {
                        char ck = body.charAt(k);
                        if (ck >= '0' && ck <= '9') {
                            sb.append(ck);
                        } else if (sb.length() > 0) {
                            break;
                        }
                    }
                    return sb.length() == 0 ? null : sb.toString();
                }
                i = j;
                continue;
            }
            if (ch == '{' || ch == '[') {
                depth++;
            } else if (ch == '}' || ch == ']') {
                depth--;
                if (depth <= 0) {
                    break;
                }
            }
        }
        return null;
    }

    private static String picUrl(String id) throws Exception {
        String url = "https://music.163.com/api/song/detail?ids=%5B" + id + "%5D";
        String body = getString(url, "https://music.163.com/");
        // 第一个 picUrl 是艺人头像，专辑封面要用 blurPicUrl
        int i = body.indexOf("\"blurPicUrl\"");
        if (i < 0) {
            i = body.indexOf("\"picUrl\"");
        }
        if (i < 0) {
            return null;
        }
        int q1 = body.indexOf('"', body.indexOf(':', i) + 1);
        if (q1 < 0) {
            return null;
        }
        int q2 = body.indexOf('"', q1 + 1);
        if (q2 < 0) {
            return null;
        }
        return body.substring(q1 + 1, q2).replace("\\/", "/");
    }

    // ------------------------------------------------------------ 缓存

    private static File cacheFile(Context ctx, String keyword) {
        if (ctx == null || keyword == null) {
            return null;
        }
        try {
            File dir = new File(ctx.getCacheDir(), "cover");
            String h = md5(keyword.trim().toLowerCase());
            return new File(dir, h + ".jpg");
        } catch (Throwable t) {
            return null;
        }
    }

    private static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] bs = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < bs.length; i++) {
                sb.append(String.format("%02x", bs[i] & 0xff));
            }
            return sb.toString();
        } catch (Throwable t) {
            return String.valueOf(s.hashCode());
        }
    }

    // ------------------------------------------------------------ HTTP

    private static String getString(String url, String referer) throws Exception {
        return new String(getBytes(url, referer), "UTF-8");
    }

    private static byte[] getBytes(String url, String referer) throws Exception {
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);
            conn.setRequestProperty("User-Agent", UA);
            if (referer != null) {
                conn.setRequestProperty("Referer", referer);
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code);
            }
            in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Throwable ignored) {
            }
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}
