#!/usr/bin/env bash
# 服务器自动同步：从 GitHub Releases 拉最新 APK 与开机动画到本机 Nginx 目录
# 在服务器上：cp 到 /opt/tfm-sync/sync.sh，crontab 加：
#   */10 * * * * /opt/tfm-sync/sync.sh >> /var/log/tfm-sync.log 2>&1
set -euo pipefail
ROOT=/opt/tfm-download
REPO=CSHNB6663/TFManager
API="https://api.github.com/repos/$REPO"
HOST=http://124.223.16.224
mkdir -p "$ROOT/apk" "$ROOT/bootanim"

latest=$(curl -s --max-time 30 "$API/releases/latest")
ver=$(printf '%s' "$latest" | grep -o '"tag_name"[^,]*' | head -1 | grep -o 'v[0-9][0-9.]*' | tr -d 'v')
if [ -n "$ver" ]; then
  # 从 assets 里找当前版本的 apk 下载地址
  url=$(printf '%s' "$latest" | grep -o "https://github.com/$REPO/releases/download/v$ver/TFManager-$ver.apk" | head -1)
  if [ -n "$url" ] && [ ! -f "$ROOT/apk/TFManager-$ver.apk" ]; then
    curl -sL --max-time 240 "$url" -o "$ROOT/apk/TFManager-$ver.apk"
    chmod 644 "$ROOT/apk/TFManager-$ver.apk"
    code=$(echo "$ver" | awk -F. '{printf "%d", $1*10000+$2*100+$3}')
    cat > "$ROOT/update.json" <<EOF
{"versionCode":$code,"versionName":"$ver","url":"$HOST/apk/TFManager-$ver.apk","notes":"自动同步自 GitHub Releases"}
EOF
    chmod 644 "$ROOT/update.json"
    echo "$(date '+%F %T') APK -> $ver (code $code)"
    # 只留最近 3 个 APK
    ls -t "$ROOT/apk"/*.apk 2>/dev/null | tail -n +4 | xargs -r rm -f
  fi
fi

# bootanim-v1 素材（缺的才下）
ba=$(curl -s --max-time 30 "$API/releases/tags/bootanim-v1")
printf '%s' "$ba" | grep -o "https://github.com/$REPO/releases/download/bootanim-v1/[^\"]*\.zip" | sort -u | while read -r url; do
  n=$(basename "$url")
  if [ ! -f "$ROOT/bootanim/$n" ]; then
    curl -sL --max-time 240 "$url" -o "$ROOT/bootanim/$n"
    chmod 644 "$ROOT/bootanim/$n"
    echo "$(date '+%F %T') bootanim -> $n"
  fi
done
