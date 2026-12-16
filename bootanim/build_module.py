#!/usr/bin/env python3
# 把 bootanimation-<W>x<H>.zip 打成 Magisk / KernelSU 模块 zip
#   python3 build_module.py bootanimation-1440x3200.zip TF-BootAnim-1440x3200-magisk.zip
import sys, zipfile, os

SH = ("#!/system/bin/sh\n"
      "MODDIR=${0%/*}\n"
      "Z=$MODDIR/system/media/bootanimation.zip\n"
      "[ -f \"$Z\" ] || Z=$MODDIR/bootanimation.zip\n"
      "[ -f \"$Z\" ] || exit 0\n"
      "chmod 644 \"$Z\" 2>/dev/null\n"
      "for p in /product/media/bootanimation.zip /system/media/bootanimation.zip; do\n"
      "  if [ -f \"$p\" ]; then mount --bind \"$Z\" \"$p\" 2>/dev/null; fi\n"
      "done\n")

PROP = ("id=tf_bootanim\n"
        "name=TF 开机动画（自检日志）\n"
        "version=v1.4\n"
        "versionCode=5\n"
        "author=云中语\n"
        "description=开机第二屏自检日志动画（飞速滚动）\n")


def zi(name, mode):
    i = zipfile.ZipInfo(name)
    i.external_attr = (mode & 0xFFFF) << 16      # 关键：不设就是 0600，bootanim 读不到
    i.compress_type = zipfile.ZIP_STORED
    return i


def main(src, out):
    blob = open(src, "rb").read()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_STORED) as z:
        z.writestr(zi("module.prop", 0o644), PROP)
        z.writestr(zi("post-fs-data.sh", 0o755), SH)
        z.writestr(zi("system/media/bootanimation.zip", 0o644), blob)
    print(out, round(os.path.getsize(out) / 1024 / 1024, 1), "MB")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
