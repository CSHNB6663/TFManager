package com.rootterm.fm;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.Enumeration;

/**
 * 极简局域网 HTTP 文件服务器（纯 Java socket，无第三方依赖）。
 *
 * <p>电脑浏览器访问 {@code http://<wifiIp()>:<port>/} 浏览 / 下载 rootDir 下的文件，
 * 用 {@code curl -T 文件 http://<ip>:<port>/<文件名>} 上传（PUT）。</p>
 *
 * <p>安全：所有路径先规范化，目标必须在 rootDir 之下，否则 403；
 * 仅 GET / PUT 两个方法；每个连接一个 daemon 线程处理完即关。</p>
 */
public final class LanFileServer {

    /** 默认监听端口。 */
    public static final int DEFAULT_PORT = 8080;
    /** 传输缓冲大小。 */
    private static final int BUF_SIZE = 8192;
    /** 单个连接读超时（毫秒），避免残缺请求永久占线程。 */
    private static final int SOCKET_TIMEOUT_MS = 30000;

    private final int port;
    private final String rootPath;   // rootDir 的规范化绝对路径
    private volatile ServerSocket server;
    private volatile boolean running;
    private Thread acceptThread;

    private LanFileServer(int port, String rootDir) {
        this.port = port;
        this.rootPath = normalizeRoot(rootDir);
    }

    // ------------------------------------------------------------ 快捷设置磁贴用的全局实例

    private static LanFileServer sShared;

    public static synchronized boolean isSharedRunning() {
        return sShared != null && sShared.isRunning();
    }

    public static synchronized String sharedUrl() {
        if (sShared == null) {
            return null;
        }
        String ip = wifiIp();
        return ip == null ? null : ("http://" + ip + ":" + sShared.getPort());
    }

    /** 磁贴一键开启：共享 /sdcard，端口 8080 起找空位。 */
    public static synchronized boolean startShared() {
        if (isSharedRunning()) {
            return true;
        }
        if (wifiIp() == null) {
            return false;
        }
        for (int p = DEFAULT_PORT; p < DEFAULT_PORT + 10; p++) {
            LanFileServer s = start(p, "/sdcard");
            if (s != null) {
                sShared = s;
                return true;
            }
        }
        return false;
    }

    public static synchronized void stopShared() {
        if (sShared != null) {
            try {
                sShared.stop();
            } catch (Throwable ignored) {
            }
            sShared = null;
        }
    }

    // ------------------------------------------------------------ 静态工具

    /**
     * 返回第一个非回环的 site-local IPv4 地址（如 192.168.x.x / 10.x / 172.16-31.x），
     * 失败返回 null。不用 WifiManager。
     */
    public static String wifiIp() {
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            while (nis != null && nis.hasMoreElements()) {
                NetworkInterface ni = nis.nextElement();
                if (ni.isLoopback() || !ni.isUp()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Throwable t) {
            AppLog.log("LAN", "wifiIp 失败", t);
        }
        return null;
    }

    /** 规范化根目录：确保存在，记录 canonical 绝对路径（失败用绝对路径兜底）。 */
    private static String normalizeRoot(String rootDir) {
        File root = new File(rootDir);
        try {
            root.mkdirs();
            return root.getCanonicalPath();
        } catch (Throwable t) {
            try {
                return root.getAbsolutePath();
            } catch (Throwable t2) {
                return rootDir;
            }
        }
    }

    /** 启动服务；绑定失败返回 null（调用方自行换端口重试）。 */
    public static LanFileServer start(int port, String rootDir) {
        LanFileServer s = new LanFileServer(port, rootDir);
        try {
            ServerSocket ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(port));
            s.server = ss;
            s.running = true;
            s.acceptThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    s.acceptLoop();
                }
            }, "lan-file-server");
            s.acceptThread.setDaemon(true);
            s.acceptThread.start();
            return s;
        } catch (Throwable t) {
            AppLog.log("LAN", "start 失败", t);
            return null;
        }
    }

    // ------------------------------------------------------------ 生命周期

    public void stop() {
        running = false;
        try {
            if (server != null) {
                server.close();
            }
        } catch (Throwable t) {
            AppLog.log("LAN", "stop 关闭 socket 失败", t);
        }
        try {
            if (acceptThread != null) {
                acceptThread.join(500);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public boolean isRunning() {
        return running && server != null && !server.isClosed();
    }

    public int getPort() {
        return port;
    }

    // ------------------------------------------------------------ 主循环

    private void acceptLoop() {
        while (running) {
            try {
                final Socket client = server.accept();
                Thread t = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        handle(client);
                    }
                }, "lan-file-conn");
                t.setDaemon(true);
                t.start();
            } catch (Throwable t) {
                // stop() 关闭 server 后 accept 抛异常属正常退出，不记日志
                if (running) {
                    AppLog.log("LAN", "accept 异常", t);
                }
            }
        }
    }

    // ------------------------------------------------------------ 连接处理

    private void handle(Socket client) {
        InputStream in = null;
        OutputStream out = null;
        try {
            client.setSoTimeout(SOCKET_TIMEOUT_MS);
            in = client.getInputStream();
            out = client.getOutputStream();

            String requestLine = readLine(in);
            if (requestLine == null || requestLine.trim().isEmpty()) {
                writeError(out, 400, "Bad Request");
                return;
            }
            requestLine = requestLine.trim();
            int sp1 = requestLine.indexOf(' ');
            if (sp1 < 0) {
                writeError(out, 400, "Bad Request");
                return;
            }
            String method = requestLine.substring(0, sp1).trim();
            int sp2 = requestLine.indexOf(' ', sp1 + 1);
            String target = (sp2 >= 0)
                    ? requestLine.substring(sp1 + 1, sp2).trim()
                    : requestLine.substring(sp1 + 1).trim();

            // 去掉查询串，再 URL 解码
            int q = target.indexOf('?');
            if (q >= 0) {
                target = target.substring(0, q);
            }
            String path;
            try {
                path = URLDecoder.decode(target, "UTF-8");
            } catch (Throwable t) {
                path = target;
            }

            if ("GET".equalsIgnoreCase(method)) {
                handleGet(in, out, path);
            } else if ("PUT".equalsIgnoreCase(method)) {
                handlePut(in, out, path);
            } else {
                writeError(out, 405, "Method Not Allowed");
            }
        } catch (Throwable t) {
            AppLog.log("LAN", "处理连接异常", t);
        } finally {
            closeQuietly(in);
            closeQuietly(out);
            try {
                client.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 逐字节读一行（到 \n 为止，去掉 \r）。用于请求行与头部，请求体不经过这里。 */
    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(128);
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                bos.write(b);
            }
        }
        return bos.toString("UTF-8");
    }

    // ------------------------------------------------------------ GET

    private void handleGet(InputStream in, OutputStream out, String path) throws IOException {
        File target = resolve(path);
        if (target == null) {
            writeError(out, 403, "Forbidden");
            return;
        }
        if (!target.exists()) {
            writeError(out, 404, "Not Found");
            return;
        }
        if (target.isDirectory()) {
            writeDirListing(out, target, path);
        } else {
            writeFile(out, target);
        }
    }

    /** 目录：UTF-8 HTML 列表，文件 / 目录链接 + 上传说明。 */
    private void writeDirListing(OutputStream out, File dir, String path) throws IOException {
        String display = path;
        if (!display.startsWith("/")) {
            display = "/" + display;
        }
        if (!display.endsWith("/")) {
            display = display + "/";
        }

        StringBuilder html = new StringBuilder(2048);
        html.append("<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\">")
                .append("<title>").append(escapeHtml(display)).append("</title></head><body>\n");
        html.append("<h2>").append(escapeHtml(display)).append("</h2>\n");
        html.append("<p>上传（PUT）：<code>curl -T 文件 http://IP:")
                .append(port).append("/文件名</code> 或 <code>curl -X PUT --data-binary @文件 http://IP:")
                .append(port).append("/文件名</code></p>\n");
        html.append("<ul>\n");
        if (!"/".equals(path)) {
            html.append("<li><a href=\"../\">[上级目录]</a></li>\n");
        }
        File[] kids = dir.listFiles();
        if (kids != null) {
            java.util.Arrays.sort(kids, new java.util.Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    boolean ad = a.isDirectory();
                    boolean bd = b.isDirectory();
                    if (ad && !bd) {
                        return -1;
                    }
                    if (!ad && bd) {
                        return 1;
                    }
                    return a.getName().compareToIgnoreCase(b.getName());
                }
            });
            for (File k : kids) {
                String enc;
                try {
                    enc = URLEncoder.encode(k.getName(), "UTF-8").replace("+", "%20");
                } catch (Throwable t) {
                    enc = k.getName();
                }
                html.append("<li>");
                if (k.isDirectory()) {
                    html.append("<a href=\"").append(display).append(enc).append("/\">")
                            .append(escapeHtml(k.getName())).append("/</a>");
                } else {
                    html.append("<a href=\"").append(display).append(enc).append("\">")
                            .append(escapeHtml(k.getName())).append("</a> <small>(")
                            .append(k.length()).append(" B)</small>");
                }
                html.append("</li>\n");
            }
        }
        html.append("</ul>\n</body></html>\n");

        byte[] body = html.toString().getBytes("UTF-8");
        writeHead(out, 200, "text/html; charset=utf-8", body.length);
        out.write(body);
        out.flush();
    }

    /** 文件：二进制流 + Content-Length。 */
    private void writeFile(OutputStream out, File f) throws IOException {
        writeHead(out, 200, "application/octet-stream", f.length());
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(f);
            copy(fis, out);
        } finally {
            closeQuietly(fis);
        }
    }

    // ------------------------------------------------------------ PUT

    /** PUT：跳过头部直到空行，按 Content-Length 读请求体写文件。 */
    private void handlePut(InputStream in, OutputStream out, String path) throws IOException {
        File target = resolve(path);
        if (target == null) {
            writeError(out, 403, "Forbidden");
            return;
        }

        long contentLength = -1L;
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int c = line.indexOf(':');
            if (c <= 0) {
                continue;
            }
            String name = line.substring(0, c).trim();
            if ("Content-Length".equalsIgnoreCase(name)) {
                try {
                    contentLength = Long.parseLong(line.substring(c + 1).trim());
                } catch (NumberFormatException nfe) {
                    contentLength = -1L;
                }
            }
        }
        if (contentLength < 0L) {
            writeError(out, 400, "Bad Request: missing Content-Length");
            return;
        }

        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }

        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(target);
            byte[] buf = new byte[BUF_SIZE];
            long remaining = contentLength;
            while (remaining > 0L) {
                int n = in.read(buf, 0, (int) Math.min((long) buf.length, remaining));
                if (n < 0) {
                    break;
                }
                fos.write(buf, 0, n);
                remaining -= n;
            }
        } finally {
            closeQuietly(fos);
        }

        byte[] ok = "OK".getBytes("UTF-8");
        writeHead(out, 200, "text/plain; charset=utf-8", ok.length);
        out.write(ok);
        out.flush();
    }

    // ------------------------------------------------------------ 路径安全

    /** 把请求路径解析到 rootDir 下的真实文件；越界返回 null。 */
    private File resolve(String path) {
        try {
            String rel = (path == null) ? "" : path;
            while (rel.startsWith("/")) {
                rel = rel.substring(1);
            }
            File f = rel.isEmpty() ? new File(rootPath) : new File(rootPath, rel);
            String canon = f.getCanonicalPath();
            if (!withinRoot(canon)) {
                AppLog.log("LAN", "拒绝越界路径: " + path);
                return null;
            }
            return f;
        } catch (Throwable t) {
            AppLog.log("LAN", "解析路径失败: " + path, t);
            return null;
        }
    }

    private boolean withinRoot(String canon) {
        if (canon.equals(rootPath)) {
            return true;
        }
        if (rootPath.endsWith(File.separator)) {
            return canon.startsWith(rootPath);
        }
        return canon.startsWith(rootPath + File.separator);
    }

    // ------------------------------------------------------------ 响应 / 流工具

    private static void writeError(OutputStream out, int code, String msg) {
        try {
            byte[] body = (code + " " + msg).getBytes("UTF-8");
            writeHead(out, code, "text/plain; charset=utf-8", body.length);
            out.write(body);
            out.flush();
        } catch (Throwable t) {
            AppLog.log("LAN", "写错误响应失败", t);
        }
    }

    private static void writeHead(OutputStream out, int code, String contentType, long len)
            throws IOException {
        String status;
        switch (code) {
            case 200:
                status = "200 OK";
                break;
            case 400:
                status = "400 Bad Request";
                break;
            case 403:
                status = "403 Forbidden";
                break;
            case 404:
                status = "404 Not Found";
                break;
            case 405:
                status = "405 Method Not Allowed";
                break;
            default:
                status = "500 Internal Server Error";
                break;
        }
        StringBuilder sb = new StringBuilder(128);
        sb.append("HTTP/1.1 ").append(status).append("\r\n");
        sb.append("Content-Type: ").append(contentType).append("\r\n");
        if (len >= 0L) {
            sb.append("Content-Length: ").append(len).append("\r\n");
        }
        sb.append("Connection: close\r\n");
        sb.append("\r\n");
        out.write(sb.toString().getBytes("ISO-8859-1"));
        out.flush();
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[BUF_SIZE];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        out.flush();
    }

    private static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void closeQuietly(OutputStream out) {
        if (out != null) {
            try {
                out.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String escapeHtml(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
