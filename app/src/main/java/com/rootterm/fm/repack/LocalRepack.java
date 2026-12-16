package com.rootterm.fm.repack;

import android.content.Context;
import android.content.pm.PackageManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;

/**
 * 本地改包（HideAPK 思路精简版，零第三方依赖）：
 *   读源 APK → AXML patch manifest（包名/应用名）→ 重写 ZIP（对齐）→
 *   ApkSignerV2 做 v2-only 签名 → 输出新 APK。
 * 证书与私钥来自 assets（预生成 DER），minSdk 26+ 只需 v2 签名即可安装。
 */
public final class LocalRepack {

    private LocalRepack() {
    }

    public static class Result {
        public boolean ok;
        public File apk;
        public String error;
    }

    /** 取本应用的包名与应用名。 */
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

    /**
     * 把 srcApk 的包名（与应用名，如果 manifest 里能找到）patch 成新的，
     * 重写 ZIP 并做 v2 签名，输出到 out。
     */
    public static Result repack(Context ctx, File srcApk, String oldPkg, String newPkg,
                                String oldLabel, String newLabel, File out) {
        Result r = new Result();
        try {
            List<ZipEntry> entries = new ArrayList<>();
            List<byte[]> datas = new ArrayList<>();
            byte[] manifestPatched = null;
            java.util.zip.ZipInputStream zin = new java.util.zip.ZipInputStream(
                    new FileInputStream(srcApk));
            java.util.zip.ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (e.getName().equals("AndroidManifest.xml")) {
                    AXML axml = new AXML(data);
                    String[][] patterns;
                    if (oldLabel != null && newLabel != null && oldLabel.length() > 0) {
                        patterns = new String[][]{{oldPkg, newPkg}, {oldLabel, newLabel}};
                    } else {
                        patterns = new String[][]{{oldPkg, newPkg}};
                    }
                    if (!axml.findAndPatch(patterns)) {
                        zin.close();
                        r.error = "manifest 没找到旧包名（可能已改过）";
                        return r;
                    }
                    manifestPatched = axml.getBytes();
                    e = new ZipEntry(e.getName()); // 重建 entry，避免复用旧属性
                }
                entries.add(e);
                datas.add(data);
            }
            zin.close();
            if (manifestPatched == null) {
                r.error = "源 APK 没有 AndroidManifest.xml";
                return r;
            }

            // 重新打包（对齐： uncompressed 资源 4 字节对齐简化处理——统一 DEFLATED 简单可靠）
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            java.util.zip.ZipOutputStream zout = new java.util.zip.ZipOutputStream(bo);
            for (int i = 0; i < entries.size(); i++) {
                ZipEntry ne = entries.get(i);
                ZipEntry w = new ZipEntry(ne.getName());
                w.setMethod(ZipEntry.DEFLATED);
                zout.putNextEntry(w);
                zout.write(datas.get(i), 0, datas.get(i).length);
                zout.closeEntry();
            }
            zout.close();

            // v2 签名（密钥来自 assets 预生成 DER）
            X509Certificate cert = loadCert(ctx);
            PrivateKey key = loadKey(ctx);
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(bo.toByteArray());
            ApkSignerV2.SignerConfig sc = new ApkSignerV2.SignerConfig();
            sc.privateKey = key;
            sc.certificates = java.util.Collections.singletonList(cert);
            sc.signatureAlgorithms =
                    java.util.Collections.singletonList(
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
        byte[] der = bo.toByteArray();
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(der);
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
