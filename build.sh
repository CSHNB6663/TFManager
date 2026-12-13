#!/usr/bin/env bash
# RootTerm APK 构建脚本（在 Ubuntu 24.04 arm64 proot 上，无 Android SDK/Gradle）
#
# 工具链说明：
#   javac 17（apt openjdk-17-jdk-headless）        编译 Java
#   aapt2 36（build-tools 自带，x86_64 静态+动态混合）经 qemu-x86_64 运行  编译/链接资源
#     └ 本机是 arm64，不能直接跑 x86_64 二进制；用 qemu-user + amd64 glibc sysroot
#       （/opt/x86root，由 tools/setup.sh 准备）
#   aapt1（apt aapt，arm64）                       回退：资源链接（配 API 34 框架 jar）
#   d8（build-tools lib/d8.jar，纯 Java）          生成 classes.dex
#   zipalign（apt）                                APK 对齐
#   apksigner（build-tools lib/apksigner.jar，纯 Java）  v2+v3 签名
#
# 产物：dist/RootTerm-6.4.2.apk（包名 com.rootterm.fm，minSdk 26 / targetSdk 37）
#
# 用法：
#   bash build.sh                 # 构建
#   bash build.sh --out /tmp/x.apk
#   bash build.sh --no-aapt2      # 强制用 aapt1 回退链路（compileSdk 记为 34）
set -euo pipefail

ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
cd -- "$ROOT"

SDK="tools/sdk"
JAR36="$SDK/android.jar"      # API 36：javac / aapt2 用
JAR34="$SDK/android34.jar"    # API 34：aapt1 回退用
OUT="tools/out"
DIST="dist"
APK=""   # 留空则按版本号自动命名
FORCE_AAPT1=""
OBFUSCATE=1

while [ "$#" -gt 0 ]; do
  case "$1" in
    --out) APK="$2"; shift 2 ;;
    --out=*) APK="${1#--out=}"; shift ;;
    --no-aapt2) FORCE_AAPT1=1; shift ;;
    --no-obfuscate) OBFUSCATE=0; shift ;;
    -h|--help) sed -n '2,25p' "$0"; exit 0 ;;
    *) echo "未知参数: $1" >&2; exit 2 ;;
  esac
done

for f in "$JAR36" "$SDK/d8.jar" "$SDK/apksigner.jar"; do
  [ -f "$f" ] || { echo "缺少 $f，请先跑 bash tools/setup.sh" >&2; exit 1; }
done
# ---- 签名密钥选择：优先正式 release 密钥，没有才回退 debug（并告警）----
#   正式密钥路径/密码可用环境变量覆盖：
#     RELEASE_KS=/path/to/ks  RELEASE_KS_PASS=xxxx  RELEASE_KS_ALIAS=rootterm
KS=".signing/release.keystore"
KS_PASS_FILE=".signing/pass.txt"
KS_ALIAS="${RELEASE_KS_ALIAS:-rootterm}"
if [ -n "${RELEASE_KS:-}" ]; then
  KS="$RELEASE_KS"
elif [ ! -f "$KS" ]; then
  KS="tools/debug.keystore"
  KS_ALIAS="androiddebugkey"
fi
if [ -n "${RELEASE_KS_PASS:-}" ]; then
  KS_PASS="$RELEASE_KS_PASS"
elif [ -f "$KS_PASS_FILE" ] && [ "$KS" = ".signing/release.keystore" ]; then
  KS_PASS="$(cat "$KS_PASS_FILE")"
else
  KS_PASS="android"
fi
if [ "$KS" = "tools/debug.keystore" ]; then
  echo "!! 警告：未找到正式密钥 .signing/release.keystore，本次用 debug 证书签名（不可分发）" >&2
  [ -f tools/debug.keystore ] || keytool -genkeypair -keystore tools/debug.keystore \
    -storetype PKCS12 -storepass android -alias androiddebugkey -keypass android \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
else
  [ -f "$KS" ] || { echo "签名密钥不存在: $KS" >&2; exit 1; }
fi
echo "== 签名密钥: $KS (alias=$KS_ALIAS)"

rm -rf "$OUT"; mkdir -p "$OUT/gen/com/rootterm/fm" "$OUT/classes" "$OUT/dex" "$DIST"

# ---- 版本号唯一来源：AppVersion.java（自动注入 Manifest，避免两处不同步）----
VCODE="$(sed -n 's/.*CODE = \([0-9]\+\);.*/\1/p' app/src/main/java/com/rootterm/fm/AppVersion.java | head -1)"
VNAME="$(sed -n 's/.*NAME = "\(.*\)";.*/\1/p' app/src/main/java/com/rootterm/fm/AppVersion.java | head -1)"
[ -n "$VCODE" ] && [ -n "$VNAME" ] || { echo "无法从 AppVersion.java 解析版本号" >&2; exit 1; }
sed -e "s/android:versionCode=\"[0-9]*\"/android:versionCode=\"$VCODE\"/" \
    -e "s/android:versionName=\"[^\"]*\"/android:versionName=\"$VNAME\"/" \
    app/src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"
MANIFEST="$OUT/AndroidManifest.xml"
echo "== 版本: $VNAME ($VCODE)（来自 AppVersion.java）"
[ -n "$APK" ] || APK="$DIST/RootTerm-$VNAME.apk"

# ---- 证书指纹（用于运行时签名校验，防重打包）----
CERT_SHA256="$(keytool -exportcert -keystore "$KS" -storepass "$KS_PASS" \
  -alias "$KS_ALIAS" 2>/dev/null | sha256sum | cut -d' ' -f1)"
[ -n "$CERT_SHA256" ] || CERT_SHA256="unknown"
cat > "$OUT/gen/com/rootterm/fm/BuildCert.java" <<EOF
package com.rootterm.fm;

/** 由构建脚本生成：签名证书 SHA-256 指纹。请勿手改。 */
public final class BuildCert {
    public static final String SHA256 = "$CERT_SHA256";
    private BuildCert() {
    }
}
EOF
echo "== 证书指纹: $CERT_SHA256"

QEMU="/usr/bin/qemu-x86_64-static"
SYSPREFIX="/opt/x86root"
AAPT2="$SDK/aapt2"
MODE=""
if [ -z "$FORCE_AAPT1" ] && [ -x "$QEMU" ] && [ -f "$AAPT2" ] && [ -d "$SYSPREFIX/usr/lib/x86_64-linux-gnu" ] \
   && "$QEMU" -L "$SYSPREFIX" "$AAPT2" version >/dev/null 2>&1; then
  MODE="aapt2"
else
  MODE="aapt1"
fi
echo "== 构建模式: $MODE（$([ "$MODE" = aapt2 ] && echo 'compileSdk 36 / aapt2+qemu' || echo 'compileSdk 34 / aapt1 回退')）"

# ---------------------------------------------------------------- 1. 资源
if [ "$MODE" = "aapt2" ]; then
  echo "== [1/7] aapt2 compile + link（API 36 框架 jar）"
  "$QEMU" -L "$SYSPREFIX" "$AAPT2" compile --dir app/src/main/res -o "$OUT/res.zip"
  "$QEMU" -L "$SYSPREFIX" "$AAPT2" link \
    -o "$OUT/base.apk" -I "$JAR36" \
    -A app/src/main/assets \
    --manifest "$MANIFEST" \
    --java "$OUT/gen" --min-sdk-version 26 --target-sdk-version 37 \
    "$OUT/res.zip"
  AAPT_LINK_JAR="$JAR36"
else
  echo "== [1/7] aapt1 package（API 34 框架 jar）"
  [ -f "$JAR34" ] || { echo "缺少 $JAR34（aapt1 回退需要 API 34 框架 jar）" >&2; exit 1; }
  aapt package -f -m -J "$OUT/gen" -M "$MANIFEST" -S app/src/main/res \
    -A app/src/main/assets \
    -I "$JAR34" -F "$OUT/base.apk" --min-sdk-version 26 --target-sdk-version 37
  AAPT_LINK_JAR="$JAR34"
fi

# ---------------------------------------------------------------- 2. Java
echo "== [2/7] 加固预处理（字符串加密 + assets 哈希）"
rm -rf "$OUT/src"
cp -r app/src/main/java "$OUT/src"
# 构建可复现：默认用版本号做随机种子（BUILD_SEED=random 可恢复每次随机）
if [ "${BUILD_SEED:-}" = "random" ]; then
  unset BUILD_SEED || true
  echo "   BuildKey 种子: 随机（不可复现）"
elif [ -z "${BUILD_SEED:-}" ]; then
  BUILD_SEED="tfmanager-$(sed -n 's/.*NAME = "\(.*\)";.*/\1/p' app/src/main/java/com/rootterm/fm/AppVersion.java | head -1)"
  export BUILD_SEED
  echo "   BuildKey 种子: $BUILD_SEED（可复现；BUILD_SEED=random 可关闭）"
else
  export BUILD_SEED
  echo "   BuildKey 种子: $BUILD_SEED（外部指定）"
fi
if [ "$OBFUSCATE" = "1" ]; then
  python3 tools/encstrings.py "$OUT/src" "$OUT/gen" app/src/main/assets
else
  # 不混淆时仍生成 BuildKey/BuildAssets，保证能编译
  python3 tools/encstrings.py "$OUT/src" "$OUT/gen" app/src/main/assets
fi

echo "== [2/7] javac（API 36 类库，-source 8 -target 8）"
javac -source 8 -target 8 -bootclasspath "$JAR36" -encoding UTF-8 -proc:none -nowarn -Xlint:none \
  -g:none \
  -d "$OUT/classes" $(find "$OUT/src" "$OUT/gen" -name '*.java')

# ---------------------------------------------------------------- 3. dex
if [ "$OBFUSCATE" = "1" ]; then
  echo "== [3/7] R8（混淆 + 压缩 + 去调试信息）"
  if ! java -cp "$SDK/d8.jar" com.android.tools.r8.R8 --release --min-api 26 \
      --lib "$JAR36" --output "$OUT/dex" --pg-conf proguard-rules.pro \
      $(find "$OUT/classes" -name '*.class') 2>"$OUT/r8.log"; then
    echo "  R8 失败，回退 d8（不混淆）。日志：$OUT/r8.log"
    tail -20 "$OUT/r8.log" || true
    rm -rf "$OUT/dex"; mkdir -p "$OUT/dex"
    java -cp "$SDK/d8.jar" com.android.tools.r8.D8 --min-api 26 --lib "$JAR36" \
      --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
  fi
else
  echo "== [3/7] d8（--no-obfuscate：不混淆）"
  java -cp "$SDK/d8.jar" com.android.tools.r8.D8 --min-api 26 --lib "$JAR36" \
    --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
fi

# ---------------------------------------------------------------- 4. 打包 dex
echo "== [4/7] 写入 classes.dex"
python3 - "$OUT/base.apk" "$OUT/dex/classes.dex" "$OUT/unsigned.apk" <<'PY'
import sys, zipfile, shutil
src, dex, dst = sys.argv[1], sys.argv[2], sys.argv[3]
shutil.copyfile(src, dst)
with zipfile.ZipFile(dst, 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(dex, 'classes.dex')
print('  classes.dex ->', dst)
PY

# ---------------------------------------------------------------- 5. 对齐
echo "== [5/7] zipalign"
zipalign -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

# ---------------------------------------------------------------- 6. 签名
echo "== [6/7] apksigner（v2+v3）"
java -cp "$SDK/apksigner.jar" com.android.apksigner.ApkSignerTool sign \
  --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" --ks-key-alias "$KS_ALIAS" \
  --min-sdk-version 26 --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$APK" "$OUT/aligned.apk"

# ---------------------------------------------------------------- 7. 校验
echo "== [7/7] 校验"
java -cp "$SDK/apksigner.jar" com.android.apksigner.ApkSignerTool verify --min-sdk-version 26 -v "$APK" \
  | grep -E "Verifies|scheme" || true
BADGING="$(aapt dump badging "$APK")"
echo "$BADGING" | grep -E "^package:|sdkVersion|targetSdkVersion|application-label:|launchable-activity" | head -6
echo "$BADGING" | grep -q "sdkVersion:'26'" || { echo "验收失败: minSdk != 26" >&2; exit 1; }
echo "$BADGING" | grep -q "targetSdkVersion:'37'" || { echo "验收失败: targetSdk != 37" >&2; exit 1; }
ls -l "$APK"
echo "BUILD OK: $ROOT/$APK"

# ---- 自动清理旧版本产物：dist/ 与手机下载目录只保留当前版本 ----
# 产物文件名形如 RootTerm-<版本>.apk / TF管理终端-<版本>.apk / TFManager-<版本>.apk
CUR_VER="$VNAME"
cleanup_old() {
  local dir="$1" prefix="$2"
  [ -d "$dir" ] || return 0
  for f in "$dir"/${prefix}-*.apk "$dir"/${prefix}-*.apk.idsig; do
    [ -f "$f" ] || continue
    case "$(basename "$f")" in
      *-"$CUR_VER".apk|*-"$CUR_VER".apk.idsig) continue ;;   # 当前版本保留
    esac
    rm -f -- "$f"
    echo "  已清理旧版: $f"
  done
}
cleanup_old "$DIST" "RootTerm"
cleanup_old "$DIST" "TFManager"
cleanup_old "/sdcard/Download" "TF管理终端"
cleanup_old "/sdcard/Download" "TFManager"
