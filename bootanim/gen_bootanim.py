#!/usr/bin/env python3
# 小米 / 红米 开机第二屏「自检日志」动画 · 快速滚动版（按分辨率生成）
# 参数已瘦身：24fps / 72 帧 / 12 循环帧 / 16 色，保持日志飞速滚动观感
import os, zipfile, shutil, random
from PIL import Image, ImageDraw, ImageFont

MONO = "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf"
CJK = "/system/fonts/NotoSansCJK-Regular.ttc"

BG = (0, 0, 0)
ACCENT = (77, 163, 255)
OKC = (66, 214, 107)
TEXT = (201, 209, 217)
DIM = (110, 118, 126)
WARN = (255, 196, 0)

OUT = "/sdcard/Download/DSH-Go/开机自检动画-全机型"

# ---- 日志内容（确定性随机） ----
ITEMS = [
    ("cpu", "Snapdragon 8 Gen 3 · 8 cores @ 3.30 GHz", "0.0031"),
    ("cpu", "core 0-3 online · big.LITTLE sched ok", "0.0044"),
    ("gpu", "Adreno 750 · 903 MHz · pm init", "0.0059"),
    ("ddr", "12288 MB LPDDR5X · 8533 MT/s", "0.0072"),
    ("ufs", "UFS 4.0 · 512 GB · f2fs mounted", "0.0088"),
    ("pmic", "pm8350b · buck / ldo rails ok", "0.0103"),
    ("display", "1220 × 2712 · 120 Hz · 12-bit", "0.0121"),
    ("touch", "touch panel probe ok · 240 Hz", "0.0134"),
    ("wlan", "Wi-Fi 7 · band 6G / 5G ok", "0.0150"),
    ("bt", "Bluetooth 5.4 · hci0 up", "0.0166"),
    ("audio", "codec · 2 × speaker · amp ok", "0.0180"),
    ("nfc", "nfc-nci probe ok", "0.0196"),
    ("gnss", "GNSS L1 + L5 · locked", "0.0211"),
    ("sensor", "gyro · accel · light · hall ok", "0.0228"),
    ("fingerprint", "ultrasonic fp · calibration ok", "0.0245"),
    ("camera", "50 MP + 50 MP + 64 MP · csid ok", "0.0262"),
    ("thermal", "zones online · policies loaded", "0.0279"),
    ("battery", "5400 mAh · 90 W · fuel gauge ok", "0.0296"),
    ("usb", "typec · pd 90W negociate ok", "0.0314"),
    ("secure", "TEE ready · verified boot ok", "0.0330"),
    ("trustzone", "qseecom · qseecom_init ok", "0.0347"),
    ("modem", "modem · wcd9395 · mproc start", "0.0362"),
    ("selinux", "policy load · enforcing", "0.0378"),
    ("mount", "/system /vendor /product ok", "0.0394"),
    ("mount", "/data · f2fs · decrypt ok", "0.0410"),
    ("init", "second stage init · selinux ok", "0.0426"),
    ("service", "servicemanager · hwservicemanager up", "0.0443"),
    ("service", "surfaceflinger · display hwc ok", "0.0458"),
    ("service", "zygote64 · 3 threads started", "0.0474"),
    ("power", "battery 38% · charging · 4200 mA", "0.0490"),
    ("thermal", "skin 31.2°C · soc 38.6°C · ok", "0.0507"),
    ("net", "eth0 / wlan0 up · dhcp ok", "0.0524"),
    ("storage", "media provider · 24168 files", "0.0541"),
    ("display", "LTPO 1-120Hz · dsi panel ok", "0.0557"),
    ("gpu", "kgsl · 8 iommu ctx ok", "0.0573"),
    ("input", "gpio keys · volume / power ok", "0.0589"),
    ("logd", "logd started · 32 MB buffer", "0.0605"),
    ("service", "audioserver · audioflinger ok", "0.0621"),
    ("service", "cameraserver · 3 camera ok", "0.0638"),
    ("service", "mediaserver · codec2 ok", "0.0654"),
    ("packages", "scanning packages 168 apps", "0.0670"),
    ("packages", "system apps · 121 · dex2oat ok", "0.0686"),
    ("core", "ART runtime · boot image ok", "0.0702"),
    ("systemui", "SystemUI start · handler ok", "0.0718"),
    ("launcher", "launcher preload ok", "0.0734"),
    ("wifi", "ip 192.168.1.42 · gw ok", "0.0750"),
    ("bluetooth", "bt stack up · le scanning", "0.0766"),
    ("update", "verify update · pass", "0.0781"),
    ("boot", "boot_completed broadcast sent", "0.0796"),
    ("boot", "boot finished · 3.21s", "0.0809"),
]


def make_lines():
    """把 ITEMS 拼成滚动的日志行，带序号和一些 WARN。"""
    out = []
    for i, (k, v, t) in enumerate(ITEMS):
        tag = "[ OK ]"
        col = OKC
        if i in (11, 27, 36):     # 几条 WARN，看着更像真货
            tag = "[WARN]"
            col = WARN
        out.append((tag, col, t, k, v))
    # 再补一批动态行，让滚动更久
    rnd = random.Random(77)
    extra = [
        ("thermal", "hwmon update · zone %d · %d.%d°C"),
        ("power", "charging current %d mA · %d.%dV"),
        ("net", "rx %d KB · tx %d KB"),
        ("gpu", "clock %d MHz · load %d%%"),
        ("cpu", "load %d.%d%% · %d kHz"),
        ("ddr", "bw %d MB/s · temp %d°C"),
    ]
    for i in range(40):
        k, fmt = extra[i % len(extra)]
        import re as _re
        n = len(_re.findall(r"%[ds]", fmt))
        args = tuple(rnd.randint(1, 99) for _ in range(n))
        out.append(("[ OK ]", OKC, "%.4f" % (0.09 + i * 0.0013), k, fmt % args))
    return out


def build(W, H, tag, outdir):
    FS = max(24, int(W * 0.0305))            # 正文字号
    LH = int(FS * 1.42)                      # 行高
    TFS = max(30, int(W * 0.042))            # 标题字号
    SFS = max(18, int(W * 0.0205))           # 小字号
    MX = int(W * 0.065)                      # 左右边距
    fM = ImageFont.truetype(MONO, FS)
    fT = ImageFont.truetype(MONO, TFS)
    fS = ImageFont.truetype(MONO, SFS)

    lines = make_lines()
    y_top = int(H * 0.105)                   # 日志区顶
    y_bot = int(H * 0.845)                   # 日志区底
    vis = (y_bot - y_top) // LH
    y_prog = int(H * 0.875)

    # 每帧滚 1.6 行 —— 帧数少了但速度更快，飞滚观感不变（甚至更顺）
    SCROLL = 1.6
    FRAMES = 72
    tail = 12

    srcp = "/tmp/ba_src_" + tag
    if os.path.isdir(srcp):
        shutil.rmtree(srcp)
    os.makedirs(srcp + "/part0")
    os.makedirs(srcp + "/part1")

    cwS0 = fS.getlength("M")
    cw0 = fM.getlength("M")
    x_time = MX
    x_tag = MX + int(8 * cwS0)
    x_name = x_tag + int(7 * cwS0)
    x_val = x_name + int(12 * cw0)

    def base(d):
        d.text((MX, int(H * 0.048)), "XIAOMI / REDMI  BOOT SELF-CHECK  v2.0",
               font=fT, fill=ACCENT)
        d.line([MX, int(H * 0.098), W - MX, int(H * 0.098)], fill=(58, 66, 74),
               width=max(2, H // 700))

    cw = d_textlen = None

    def frame(i, loop):
        im = Image.new("RGB", (W, H), BG)
        d = ImageDraw.Draw(im)
        base(d)
        off = i * SCROLL if not loop else (FRAMES + i) * SCROLL
        first = int(off)
        frac = off - first
        for k in range(vis + 1):
            idx = first + k
            if idx >= len(lines):
                break
            t, col, ts, kk, vv = lines[idx]
            y = y_top + int((k - frac) * LH)
            if y < y_top - LH or y > y_bot:
                continue
            d.text((x_time, y), ts, font=fS, fill=DIM)
            d.text((x_tag, y), t, font=fS, fill=col)
            d.text((x_name, y), kk + ":", font=fM, fill=ACCENT)
            d.text((x_val, y), vv, font=fM, fill=TEXT)
        # 进度条
        pct = 100.0 if loop else min(100.0, 12 + i * 100.0 / FRAMES)
        slots = 20
        f = int(round(pct / 100.0 * slots))
        s = "Loading system image [" + "#" * f + "." * (slots - f) + "] %3d%%" % int(pct)
        d.text((MX, y_prog), s, font=fM, fill=TEXT)
        if loop:
            dots = "." * (i % 4)
            d.text((MX, y_prog + int(H * 0.055)), "booting" + dots.ljust(3),
                   font=fM, fill=ACCENT)
        return im

    COLORS = 16
    for i in range(FRAMES):
        frame(i, False).convert("P", palette=Image.ADAPTIVE, colors=COLORS).save(
            srcp + "/part0/%05d.png" % i, optimize=True)
    for i in range(tail):
        frame(i, True).convert("P", palette=Image.ADAPTIVE, colors=COLORS).save(
            srcp + "/part1/%05d.png" % i, optimize=True)

    with open(srcp + "/desc.txt", "w") as f:
        f.write("%d %d 24\n" % (W, H))
        f.write("p 1 0 part0\n")
        f.write("p 0 0 part1\n")

    zpath = outdir + "/bootanimation-%dx%d.zip" % (W, H)
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_STORED) as z:
        z.write(srcp + "/desc.txt", "desc.txt")
        for part in ("part0", "part1"):
            for fn in sorted(os.listdir(srcp + "/" + part)):
                z.write(srcp + "/" + part + "/" + fn, part + "/" + fn)
    frame(26, False).save(outdir + "/预览-%dx%d.png" % (W, H))
    print("built", zpath, round(os.path.getsize(zpath) / 1024 / 1024, 2), "MB")
    shutil.rmtree(srcp)


if os.path.isdir(OUT):
    shutil.rmtree(OUT)
os.makedirs(OUT)

# 手机（20:9，2023-2027 小米/红米主流）与平板（16:10 / 竖屏），共 10 个分辨率
SIZES = [
    (1080, 2400, "phone"),   # 20:9 主流：Note 13/14、K70E 等
    (1200, 2670, "phone"),   # 小米 14 / 15
    (1220, 2712, "phone"),   # Note 13 Pro、K70E、Turbo 3
    (1260, 2800, "phone"),   # Redmi 2K 新机型
    (1440, 3200, "phone"),   # 2K：K70 / K80、13/14 Ultra
    (1800, 2880, "phone"),   # Pad 6 Pro 竖屏（面板原生方向）
    (2560, 1600, "pad"),     # 小尺寸平板（Redmi Pad 等）
    (2880, 1800, "pad"),     # 平板横屏（Pad 6 Max 等）
    (3000, 2120, "pad"),     # Pad 7 系列
    (3048, 2032, "pad"),     # Pad 6S Pro
]
for W, H, tag in SIZES:
    build(W, H, tag, OUT)

with open(OUT + "/说明.txt", "w", encoding="utf-8") as f:
    f.write("""小米 / 红米 开机第二屏「自检日志」动画 · 飞速滚动版
====================================================

文件
----
bootanimation-1080x2400.zip   手机用（20:9：小米 13/14/15、Redmi K70/K80、Note 13/14 …）
bootanimation-2880x1800.zip   平板用（16:10：小米 Pad 6 / 6 Pro / 6 Max / 7 系列 …）
预览-*.png                     静态预览（看效果）

为什么两个就够
--------------
· Android 12 以上（本机 HyperOS 都是）开机动画会按屏幕等比缩放；
  同一宽高比（20:9）的手机用 1080x2400 这一份就会自动放大到 1220x2712 / 1440x3200 等。
· 平板 16:10 用 2880x1800 这一份，Pad 6/7 系列通用。
· 如果某台机型的 BootAnimation 不缩放：临时用同分辨率的版本即可
  （在「TF管理终端 → 工具 → 开机动画」面板里可以看到当前屏幕分辨率）。

怎么应用（推荐）
----------------
1. 把对应分辨率的 zip 复制到 手机 /sdcard/Download/bootanimation.zip
2. 打开 TF管理终端 → 首页 → 工具 → 「开机动画」
3. 点「应用开机动画」→ 重启

它做的事：把 zip 写进 /data/adb/modules/tf_bootanim/（Magisk / KernelSU 模块目录），
同时放到 system/media 和 product/media 两个路径 —— 重启生效，不用 remount。

怎么恢复
--------
同一个面板里点「恢复原版」（删除模块目录）→ 重启。

注意
----
· bootanimation.zip 必须 STORE（不压缩）存储，本包已是，别用「压缩」工具重打包
· desc.txt 第一行 = 宽 高 帧率（24fps）
""")
print("done →", OUT)
