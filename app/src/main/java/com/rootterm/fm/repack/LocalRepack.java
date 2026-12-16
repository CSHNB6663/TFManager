package com.rootterm.fm.repack;

import android.content.Context;
import android.content.pm.PackageManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.zip.ZipEntry;

/**
 * 本地改包（零第三方依赖，手写 ZIP 结构以精确控制对齐）：
 *   读源 APK → AXML patch manifest → 手写 ZIP（STORED 条目 4 字节对齐）→
 *   ApkSignerV2 v2-only 签名 → 输出新 APK。
 * 证书/私钥预生成 DER 放 assets。minSdk 26+ 只需 v2 即可安装。
 */
public final class LocalRepack {

    private LocalRepack() {
    }

    public static class Result {
        public boolean ok;
        public File apk;
        public String error;
    }

    public static String[] currentIdentity(Context ctx) {
        String pkg = ctx.getPackageName();
        String label = pkg;
        try {
            PackageManager pm = ctx.getPackageManager();
            CharSequence cs = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            if (cs != null && cs.length() > 0) {
                label = String.valueOf(cs);
            }
        } catch (Throwable ignored) {
        }
        return new String[]{pkg, label};
    }

    public static Result repack(Context ctx, File srcApk, String oldPkg, String newPkg,
                                String oldLabel, String newLabel, File out) {
        Result r = new Result();
        try {
            List<String> names = new ArrayList<>();
            List<byte[]> datas = new ArrayList<>();
            List<Integer> methods = new ArrayList<>();
            byte[] manifestPatched = null;
            java.util.zip.ZipFile zf = new java.util.zip.ZipFile(srcApk);
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry ze = en.nextElement();
                InputStream in = zf.getInputStream(ze);
                byte[] data = readAll(in);
                in.close();
                String nm = ze.getName();
                if (nm.equals("AndroidManifest.xml")) {
                    AXML axml = new AXML(data);
                    String[][] patterns;
                    if (oldLabel != null && newLabel != null && oldLabel.length() > 0) {
                        patterns = new String[][]{{oldPkg, newPkg}, {oldLabel, newLabel}};
                    } else {
                        patterns = new String[][]{{oldPkg, newPkg}};
                    }
                    if (!axml.findAndPatch(patterns)) {
                        zf.close();
                        r.error = "manifest 没找到旧包名（可能已改过）";
                        return r;
                    }
                    manifestPatched = axml.getBytes();
                }
                names.add(nm);
                datas.add(data);
                methods.add(ze.getMethod());
            }
            zf.close();
            if (manifestPatched == null) {
                r.error = "源 APK 没有 AndroidManifest.xml";
                return r;
            }

            // ---- 手写 ZIP（对齐 STORED 条目到 4 字节）----
            long timestamp = 1230768000000L
                    - java.util.TimeZone.getDefault().getOffset(1230768000000L);
            long dosTime = dosTime(timestamp);

            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            List<long[]> central = new ArrayList<>(); // {offset, crc, size, nameLen, extraLen, method}

            for (int i = 0; i < names.size(); i++) {
                String nm = names.get(i);
                byte[] d = nm.equals("AndroidManifest.xml") ? manifestPatched : datas.get(i);
                int method = methods.get(i);
                byte[] nameBytes = nm.getBytes("UTF-8");
                java.util.zip.CRC32 crc = new java.util.zip.CRC32();
                crc.update(d, 0, d.length);
                long crcV = crc.getValue();

                int stored = (method == ZipEntry.STORED) ? 1 : 0;
                if (stored == 1) {
                    // 对齐数据起始到 4 字节
                    long dataOff = bo.size() + 30 + nameBytes.length;
                    int pad = (int) ((4 - (dataOff % 4)) % 4);
                    byte[] extra = new byte[pad];

                    ByteBuffer lh = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
                    lh.putInt(0x04034b50);           // local file header sig
                    lh.putShort((short) 20);          // version needed
                    lh.putShort((short) 0);           // flags: 0（无 descriptor）
                    lh.putShort((short) 0);           // method = STORED
                    lh.putShort((short) (dosTime & 0xFFFF));
                    lh.putShort((short) ((dosTime >> 16) & 0xFFFF));
                    lh.putInt((int) crcV);
                    lh.putInt(d.length);              // compressed
                    lh.putInt(d.length);              // uncompressed
                    lh.putShort((short) nameBytes.length);
                    lh.putShort((short) pad);         // extra len
                    bo.write(lh.array());
                    bo.write(nameBytes);
                    bo.write(extra);
                    bo.write(d, 0, d.length);
                    central.add(new long[]{bo.size() - 30 - nameBytes.length - pad
                            - d.length - 0, crcV, d.length, nameBytes.length, pad, 0});
                    // 记录的 offset 简化：重新算 —— 实际 header 起点
                    central.set(central.size() - 1,
                            new long[]{bo.size() - d.length - nameBytes.length - pad - 30,
                                    crcV, d.length, nameBytes.length, pad, 0});
                } else {
                    // DEFLATED：用 java.util.zip.Deflater 压缩
                    java.util.zip.Deflater def = new java.util.zip.Deflater(
                            java.util.zip.Deflater.BEST_COMPRESSION, true);
                    def.setInput(d);
                    def.finish();
                    ByteArrayOutputStream comp = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    while (!def.finished()) {
                        int n = def.deflate(buf);
                        comp.write(buf, 0, n);
                    }
                    def.end();
                    byte[] cd = comp.toByteArray();
                    long dataOff = bo.size() + 30 + nameBytes.length;
                    ByteBuffer lh = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
                    lh.putInt(0x04034b50);
                    lh.putShort((short) 20);
                    lh.putShort((short) 0);
                    lh.putShort((short) 8);           // DEFLATED
                    lh.putShort((short) (dosTime & 0xFFFF));
                    lh.putShort((short) ((dosTime >> 16) & 0xFFFF));
                    lh.putInt((int) crcV);
                    lh.putInt(cd.length);
                    lh.putInt(d.length);
                    lh.putShort((short) nameBytes.length);
                    lh.putShort((short) 0);
                    bo.write(lh.array());
                    bo.write(nameBytes);
                    bo.write(cd, 0, cd.length);
                    central.add(new long[]{dataOff, crcV, d.length, nameBytes.length, 0, 8});
                }
            }

            // ---- central directory ----
            long cdStart = bo.size();
            List<Long> offsets = new ArrayList<>();
            // central 顺序与 local 一致，先收集 offset
            // （central.add 时已经算好，但为保险按顺序重算——直接用上面存的）
            for (int i = 0; i < names.size(); i++) {
                String nm = names.get(i);
                byte[] nameBytes = nm.getBytes("UTF-8");
                long[] c = central.get(i);
                ByteBuffer ch = ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN);
                ch.putInt(0x02014b50);
                ch.putShort((short) 20);          // version made by
                ch.putShort((short) 20);          // version needed
                ch.putShort((short) 0);           // flags
                ch.putShort((short) (int) c[5]);  // method
                ch.putShort((short) (dosTime & 0xFFFF));
                ch.putShort((short) ((dosTime >> 16) & 0xFFFF));
                ch.putInt((int) c[1]);            // crc
                ch.putInt((int) (c[5] == 0 ? c[2] : c[2])); // compressed size
                ch.putInt((int) c[2]);            // uncompressed
                ch.putShort((short) (int) c[3]);  // name len
                ch.putShort((short) (int) c[4]);  // extra len
                ch.putShort((short) 0);           // comment len
                ch.putShort((short) 0);           // disk
                ch.putShort((short) 0);           // internal attrs
                ch.putInt(0);                     // external attrs
                ch.putInt((int) c[0]);            // local header offset
                bo.write(ch.array());
                bo.write(nameBytes);
                // extra（STORED 的 pad）也要在 central 里写一遍
                if (c[4] > 0) {
                    bo.write(new byte[(int) c[4]]);
                }
            }
            long cdSize = bo.size() - cdStart;

            // ---- EOCD ----
            ByteBuffer eocd = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
            eocd.putInt(0x06054b50);
            eocd.putShort((short) 0);
            eocd.putShort((short) 0);
            eocd.putShort((short) names.size());
            eocd.putShort((short) names.size());
            eocd.putInt((int) cdSize);
            eocd.putInt((int) cdStart);
            eocd.putShort((short) 0);
            bo.write(eocd.array());

            // ---- v2 签名 ----
            X509Certificate cert = loadCert(ctx);
            PrivateKey key = loadKey(ctx);
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(bo.toByteArray());
            ApkSignerV2.SignerConfig sc = new ApkSignerV2.SignerConfig();
            sc.privateKey = key;
            sc.certificates = java.util.Collections.singletonList(cert);
            sc.signatureAlgorithms = java.util.Collections.singletonList(
                    ApkSignerV2.SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256);
            java.nio.ByteBuffer[] chunks =
                    ApkSignerV2.sign(buf, java.util.Collections.singletonList(sc));

            FileOutputStream fo = new FileOutputStream(out);
            for (java.nio.ByteBuffer ch : chunks) {
                fo.write(ch.array(), ch.arrayOffset() + ch.position(), ch.remaining());
                ch.position(ch.limit());
            }
            fo.close();

            r.ok = true;
            r.apk = out;
            return r;
        } catch (Throwable t) {
            r.error = (t.getMessage() == null ? t.toString() : t.getMessage());
            return r;
        }
    }

    /** MS-DOS 时间戳（分钟精度，按 2 秒粒度）。 */
    private static long dosTime(long epochMs) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(epochMs);
        int year = c.get(Calendar.YEAR) - 1980;
        int month = c.get(Calendar.MONTH) + 1;
        int day = c.get(Calendar.DAY_OF_MONTH);
        int hour = c.get(Calendar.HOUR_OF_DAY);
        int min = c.get(Calendar.MINUTE);
        int sec = c.get(Calendar.SECOND) / 2;
        return ((year & 0x7F) << 9) | ((month & 0xF) << 5) | (day & 0x1F)
                | ((hour & 0x1F) << 11) | ((min & 0x3F) << 5) | (sec & 0x1F);
    }

    private static X509Certificate loadCert(Context ctx) throws Exception {
        InputStream in = ctx.getAssets().open("repack_cert.der");
        X509Certificate c = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(in);
        in.close();
        return c;
    }

    private static PrivateKey loadKey(Context ctx) throws Exception {
        InputStream in = ctx.getAssets().open("repack_key.der");
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[4096];
        int r;
        while ((r = in.read(b)) > 0) bo.write(b, 0, r);
        in.close();
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(bo.toByteArray());
        return KeyFactory.getInstance("RSA").generatePrivate(spec);
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int r;
        while ((r = in.read(b)) > 0) bo.write(b, 0, r);
        in.close();
        return bo.toByteArray();
    }
}
