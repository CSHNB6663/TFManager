package com.rootterm.fm.repack;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/**
 * 二进制 AndroidManifest.xml（AXML）字符串池 patch —— 移植自 HideAPK 的 AXML.kt。
 * 用于把 manifest 里的旧包名/旧应用名替换成新的（等长 UTF-16 替换会自动扩池）。
 */
public final class AXML {

    private static final int CHUNK_SIZE_OFF = 4;
    private static final int STRING_INDICES_OFF = 7 * 4;
    private static final Charset UTF_16LE = Charset.forName("UTF-16LE");

    private byte[] bytes;

    public AXML(byte[] b) {
        this.bytes = b;
    }

    public byte[] getBytes() {
        return bytes;
    }

    /** patterns: 每项 [0]=要找的旧串子串, [1]=替换后的新串 */
    public boolean findAndPatch(String[][] patterns) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);

        int start = -1;
        int off = 8;
        while (off < bytes.length && off + 8 <= bytes.length) {
            int type;
            int chunkSize;
            try {
                type = buffer.getInt(off);
                chunkSize = buffer.getInt(off + CHUNK_SIZE_OFF);
            } catch (Throwable t) {
                break;
            }
            if (type == 0x1C0001) {
                start = off;
                break;
            }
            if (chunkSize <= 0) {
                break;
            }
            off += chunkSize;
        }
        if (start < 0) {
            return false;
        }

        buffer.position(start + 4);
        IntBufferView ib = new IntBufferView(buffer);
        int size = ib.get();
        int count = ib.get();
        ib.get(); // styles
        ib.get(); // flags
        int dataOff = start + ib.get();
        ib.get(); // styleOff

        List<String> strings = new ArrayList<String>(count);
        boolean patch = false;
        for (int i = 0; i < count; i++) {
            int strOff = dataOff + ib.get();
            if (strOff + 2 > bytes.length) {
                return false;
            }
            int len = buffer.getShort(strOff) & 0xFFFF;
            String str;
            try {
                str = new String(bytes, strOff + 2, len * 2, UTF_16LE);
            } catch (Throwable t) {
                strings.add("");
                continue;
            }
            boolean replaced = false;
            for (int p = 0; p < patterns.length; p++) {
                String from = patterns[p][0];
                String to = patterns[p][1];
                if (from != null && from.length() > 0 && str.contains(from)) {
                    strings.add(str.replace(from, to));
                    patch = true;
                    replaced = true;
                    break;
                }
            }
            if (!replaced) {
                strings.add(str);
            }
        }
        if (!patch) {
            return false;
        }

        RawByteStream baos = new RawByteStream();
        baos.write(bytes, 0, dataOff);
        int[] strList = new int[count];
        for (int i = 0; i < count; i++) {
            strList[i] = baos.size() - dataOff;
            String str = strings.get(i);
            byte[] sb = shortBytes(str.length());
            baos.write(sb, 0, sb.length);
            byte[] ub = str.getBytes(UTF_16LE);
            baos.write(ub, 0, ub.length);
            baos.write(0);
            baos.write(0);
        }
        baos.align(4);

        int sizeDiff = baos.size() - start - size;
        ByteBuffer nb = ByteBuffer.wrap(baos.buf()).order(ByteOrder.LITTLE_ENDIAN);
        nb.putInt(CHUNK_SIZE_OFF, buffer.getInt(CHUNK_SIZE_OFF) + sizeDiff);
        nb.putInt(start + CHUNK_SIZE_OFF, size + sizeDiff);
        nb.position(start + STRING_INDICES_OFF);
        for (int i = 0; i < count; i++) {
            nb.putInt(strList[i]);
        }
        int nextOff = start + size;
        baos.write(bytes, nextOff, bytes.length - nextOff);
        bytes = baos.toByteArray();
        return true;
    }

    private static byte[] shortBytes(int v) {
        ByteBuffer b = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) v);
        return b.array();
    }

    /** 顺序读取 IntBuffer（Kotlin 里用的是 buffer.asIntBuffer()）。 */
    private static final class IntBufferView {
        private final ByteBuffer b;
        IntBufferView(ByteBuffer b) {
            this.b = b;
        }
        int get() {
            int v = b.getInt();
            return v;
        }
    }

    private static final class RawByteStream extends ByteArrayOutputStream {
        byte[] buf() {
            return buf;
        }
        void align(int a) {
            int nc = (count + a - 1) / a * a;
            for (int i = count; i < nc; i++) {
                write(0);
            }
        }
    }
}
