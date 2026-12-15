package com.rootterm.fm;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Locale;

/**
 * 十六进制编辑器面板：读取任意文件并显示 hex dump，
 * 支持按「偏移: 字节序列」格式就地写回字节。
 */
public class HexEditorPanel extends LinearLayout {

    /** dump 文本超过约 200KB 时只保留开头。 */
    private static final int MAX_DUMP_CHARS = 200 * 1024;
    private static final int CMD_TIMEOUT_MS = 30000;

    private final Handler mMain = new Handler(Looper.getMainLooper());

    private final TextView mTitle;
    private final TextView mDump;
    private final EditText mInput;
    private final Button mWrite;

    private String mPath;

    public HexEditorPanel(Context ctx) {
        super(ctx);
        setOrientation(VERTICAL);
        setBackgroundColor(0xFFFFFFFF);
        setPadding(dp(14), dp(10), dp(14), dp(10));

        // 顶部标题：单行，中间省略
        mTitle = new TextView(ctx);
        mTitle.setSingleLine(true);
        mTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        mTitle.setTextSize(14.5f);
        mTitle.setTextColor(0xFF1F2328);
        mTitle.setTypeface(Typeface.MONOSPACE);
        mTitle.setText("尚未打开文件");
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        titleLp.bottomMargin = dp(8);
        addView(mTitle, titleLp);

        // 中部：ScrollView + 等宽 TextView 显示 hex dump（浅灰圆角底）
        ScrollView scroll = new ScrollView(ctx);
        mDump = new TextView(ctx);
        mDump.setTypeface(Typeface.MONOSPACE);
        mDump.setTextSize(11.5f);
        mDump.setTextColor(0xFF24292F);
        mDump.setBackground(round(0xFFF6F7F9, 12));
        mDump.setPadding(dp(10), dp(10), dp(10), dp(10));
        mDump.setTextIsSelectable(true);
        mDump.setText("尚未打开文件");
        scroll.addView(mDump, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        addView(scroll, scrollLp);

        // 底部一行：输入框 + 写入按钮
        LinearLayout bottom = new LinearLayout(ctx);
        bottom.setOrientation(HORIZONTAL);
        bottom.setGravity(android.view.Gravity.CENTER_VERTICAL);

        mInput = new EditText(ctx);
        mInput.setHint("偏移:字节，如 0x10: FF 00 1A");
        mInput.setSingleLine(true);
        mInput.setTextSize(13.5f);
        mInput.setTextColor(0xFF16181C);
        mInput.setHintTextColor(0xFF9AA0A6);
        mInput.setBackground(round(0xFFF2F3F5, 12));
        mInput.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        inputLp.rightMargin = dp(8);
        bottom.addView(mInput, inputLp);

        mWrite = new Button(ctx);
        mWrite.setText("写入");
        mWrite.setAllCaps(false);
        mWrite.setTextSize(13.5f);
        mWrite.setTextColor(0xFFFFFFFF);
        mWrite.setBackground(round(0xFF3482FF, 12));
        mWrite.setPadding(dp(16), dp(9), dp(16), dp(9));
        mWrite.setMinWidth(0);
        mWrite.setMinHeight(0);
        mWrite.setMinimumWidth(0);
        mWrite.setMinimumHeight(0);
        bottom.addView(mWrite, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams bottomLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        bottomLp.topMargin = dp(8);
        addView(bottom, bottomLp);

        mWrite.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                onWriteClicked();
            }
        });
    }

    /** 圆角背景。 */
    private android.graphics.drawable.GradientDrawable round(int color, int radiusDp) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** 后台线程读取文件并渲染 hex dump。 */
    public void open(String path) {
        if (path == null || path.length() == 0) {
            toast("路径为空");
            return;
        }
        mPath = path;
        mTitle.setText(path);
        mDump.setText("读取中…");
        final String p = path;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                final String text = loadDump(p);
                mMain.post(new Runnable() {
                    @Override
                    public void run() {
                        mDump.setText(text);
                    }
                });
            }
        });
        t.setDaemon(true);
        t.start();
    }

    /** 在后台线程执行：优先 head -c 限流版，失败再回退全量 od，最后做截断。 */
    private String loadDump(String path) {
        String out;
        try {
            // 优先限流版：大文件只取前 200000 字节再 od，省内存省时间
            String headCmd = "head -c 200000 " + Shell.quote(path) + " | od -Ax -tx1";
            out = Shell.execSync(headCmd, CMD_TIMEOUT_MS);
            if (isDumpOk(out)) {
                return maybeTruncate(out);
            }
            AppLog.log("HEX", "head 限流读取失败，回退全量 od: " + firstLine(out));

            // 回退全量 od
            String fullCmd = "od -Ax -tx1 " + Shell.quote(path);
            out = Shell.execSync(fullCmd, CMD_TIMEOUT_MS);
            if (isDumpOk(out)) {
                return maybeTruncate(out);
            }
            return "读取失败：" + describeReadFail(out);
        } catch (Throwable t) {
            AppLog.log("HEX", "读取异常", t);
            return "读取失败：" + t.getMessage();
        }
    }

    private boolean isDumpOk(String out) {
        return out != null
                && out.trim().length() > 0
                && !out.contains("[错误]")
                && !out.contains("[超时]");
    }

    private String maybeTruncate(String dump) {
        if (dump == null) {
            return "";
        }
        if (dump.length() > MAX_DUMP_CHARS) {
            return "文件过大，仅显示前 200KB\n\n" + dump.substring(0, MAX_DUMP_CHARS);
        }
        return dump;
    }

    private String describeReadFail(String out) {
        if (out == null || out.trim().length() == 0) {
            return "无输出（文件可能不存在或不可读）";
        }
        String marker = lineContaining(out, "[错误]");
        if (marker != null) {
            return marker;
        }
        marker = lineContaining(out, "[超时]");
        if (marker != null) {
            return marker;
        }
        String first = firstLine(out);
        return first.length() == 0 ? "无输出" : first;
    }

    private void onWriteClicked() {
        final String path = mPath;
        if (path == null || path.length() == 0) {
            toast("请先打开文件");
            return;
        }
        String input = mInput.getText().toString();
        final ParsedWrite pw = parseWrite(input);
        if (pw.error != null) {
            toast(pw.error);
            return;
        }
        final String cmd = buildWriteCommand(path, pw.offset, pw.bytes);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                String out;
                boolean ok;
                try {
                    out = Shell.execSync(cmd, CMD_TIMEOUT_MS);
                    ok = isWriteSuccess(out);
                } catch (Throwable e) {
                    AppLog.log("HEX", "写入异常", e);
                    out = e.getMessage();
                    ok = false;
                }
                final boolean success = ok;
                final String firstLine = firstLine(out);
                mMain.post(new Runnable() {
                    @Override
                    public void run() {
                        if (success) {
                            toast("已写入 " + pw.bytes.size() + " 字节");
                            open(path);
                        } else {
                            toast("写入失败：" + firstLine);
                        }
                    }
                });
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private ParsedWrite parseWrite(String input) {
        if (input == null || input.trim().length() == 0) {
            return ParsedWrite.error("请输入偏移和字节，如 0x10: FF 00 1A");
        }
        int colon = input.indexOf(':');
        if (colon < 0) {
            return ParsedWrite.error("格式应为「偏移: 字节序列」，如 0x10: FF 00 1A");
        }
        String offStr = input.substring(0, colon).trim();
        String bytesStr = input.substring(colon + 1).trim();
        if (offStr.length() == 0) {
            return ParsedWrite.error("偏移为空");
        }
        if (bytesStr.length() == 0) {
            return ParsedWrite.error("未填写字节序列");
        }

        long offset;
        try {
            if (offStr.startsWith("0x") || offStr.startsWith("0X")) {
                offset = Long.parseLong(offStr.substring(2), 16);
            } else {
                offset = Long.parseLong(offStr, 10);
            }
        } catch (NumberFormatException e) {
            return ParsedWrite.error("偏移解析失败：" + offStr + "（支持十进制或 0x 前缀十六进制）");
        }
        if (offset < 0) {
            return ParsedWrite.error("偏移不能为负数");
        }

        ArrayList<Integer> bytes = new ArrayList<Integer>();
        String[] parts = bytesStr.split("\\s+");
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.length() == 0) {
                continue;
            }
            if (part.startsWith("0x") || part.startsWith("0X")) {
                part = part.substring(2);
            }
            int v;
            try {
                v = Integer.parseInt(part, 16);
            } catch (NumberFormatException e) {
                return ParsedWrite.error("字节解析失败：" + part + "（应为十六进制，如 FF）");
            }
            if (v < 0 || v > 255) {
                return ParsedWrite.error("字节超出范围：" + part + "（应为 00–FF）");
            }
            bytes.add(Integer.valueOf(v));
        }
        if (bytes.size() == 0) {
            return ParsedWrite.error("字节序列为空");
        }
        return new ParsedWrite(offset, bytes);
    }

    /** 拼 printf 的 \xNN 字节串 + dd 写回命令。 */
    private String buildWriteCommand(String path, long offset, ArrayList<Integer> bytes) {
        StringBuilder printf = new StringBuilder();
        for (int i = 0; i < bytes.size(); i++) {
            int v = bytes.get(i).intValue();
            String hex = Integer.toHexString(v);
            if (hex.length() < 2) {
                hex = "0" + hex;
            }
            printf.append("\\x").append(hex.toUpperCase(Locale.US));
        }
        return "printf '" + printf.toString() + "' | dd of=" + Shell.quote(path)
                + " bs=1 seek=" + offset + " conv=notrunc 2>&1";
    }

    private boolean isWriteSuccess(String out) {
        if (out == null) {
            return false;
        }
        if (out.contains("[错误]") || out.contains("[超时]")) {
            return false;
        }
        String low = out.toLowerCase(Locale.US);
        if (low.contains("permission denied") || low.contains("operation not permitted")) {
            return false;
        }
        if (low.contains("no such file") || low.contains("cannot open")
                || low.contains("not found") || low.contains("read-only")) {
            return false;
        }
        return true;
    }

    private String firstLine(String s) {
        if (s == null || s.length() == 0) {
            return "";
        }
        int nl = s.indexOf('\n');
        String line = nl < 0 ? s : s.substring(0, nl);
        return line.trim();
    }

    private String lineContaining(String s, String needle) {
        if (s == null) {
            return null;
        }
        int from = 0;
        while (from <= s.length()) {
            int nl = s.indexOf('\n', from);
            String line = nl < 0 ? s.substring(from) : s.substring(from, nl);
            if (line.contains(needle)) {
                return line.trim();
            }
            if (nl < 0) {
                break;
            }
            from = nl + 1;
        }
        return null;
    }

    private void toast(String msg) {
        try {
            Toast.makeText(getContext(), msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** 解析结果：error 非空表示失败；否则 offset 与 bytes 有效。 */
    private static final class ParsedWrite {
        final long offset;
        final ArrayList<Integer> bytes;
        final String error;

        ParsedWrite(long offset, ArrayList<Integer> bytes) {
            this.offset = offset;
            this.bytes = bytes;
            this.error = null;
        }

        ParsedWrite(String error) {
            this.offset = 0L;
            this.bytes = null;
            this.error = error;
        }

        static ParsedWrite error(String msg) {
            return new ParsedWrite(msg);
        }
    }
}
