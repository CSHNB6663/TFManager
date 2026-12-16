#!/usr/bin/env python3
# 小米 / 红米 关机动画 · BIOS 自检日志飞速滚动 + 逐行停服务（按分辨率生成）
# 风格沿用 gen_bootanim.py：黑底 + 等宽字体，32 色 PNG，desc.txt，zip STORE 不压缩。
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
POWEROFF = (240, 244, 248)

OUT = "/tmp/shutdown_anim"

# ---- 关机服务列表（停止服务日志） ----
SERVICES = [
    "surfaceflinger · display hwc",
    "zygote64 · app processes",
    "systemui · statusbar",
    "launcher · workspace",
    "audioserver · audioflinger",
    "cameraserver · camera hal",
    "mediaserver · codec2",
    "wifi · supplicant",
    "bluetooth · hci0",
    "nfc · nci daemon",
    "gnss · location",
    "telephony · ril",
    "network · dhcpcd",
    "vold · storage unmount",
    "installd · dexopt",
    "logd · buffer",
    "thermal · policy",
    "fingerprint · hal",
    "sensors · hub",
    "input · keys",
    "usb · adb",
    "powermgr · wakelock",
    "activitymgr · tasks",
    "pkginfo · scan",
    "appops · perms",
    "keystore · key",
    "gatekeeper · secure",
    "trustzone · qsee",
    "modem · mproc",
    "bootanim · client",
    "init · services",
    "vendor · hw manager",
]


def make_lines():
    """关机日志：[ OK ] stopping service ... + 少量 [ WARN ] + 最终 Power off. """
    rnd = random.Random(404)
    out = []
    for i, s in enumerate(SERVICES):
        tag, col = "[ OK ]", OKC
        if i in (9, 21):
            tag, col = "[ WARN ]", WARN
        out.append((tag, col, "%.4f" % (0.0009 + i * 0.0016),
                    "stopping service", s))
    # 追加一些系统级日志，让滚动时间更长
    extras = [
        ("unmounting", "/storage/emulated"),
        ("unmounting", "/data · f2fs · sync"),
        ("flushing", "journal · ext4 / f2fs"),
        ("releasing", "wakelock · partial"),
        ("saving", "battery stats · 0.31%"),
        ("kernel", "suspend · freeze processes"),
        ("power", "pmic · disabling rails"),
        ("display", "blank · panel off"),
    ]
    for i, (k, v) in enumerate(extras):
        out.append(("[ OK ]", OKC, "%.4f" % (0.053 + i * 0.0021), k, v))
    # 最后定格提示（用特殊 flag 在 frame 里渲染）
    out.append(("FINAL", POWEROFF, "%.4f" % 0.073, "halt", "Power off."))
    return out


def build(W, H, tag, outdir):
    FS = max(24, int(W * 0.0305))            # 正文字号
    LH = int(FS * 1.42)                      # 行高
    TFS = max(30, int(W * 0.042))            # 标题字号
    SFS = max(18, int(W * 0.0205))           # 小字号
    PFS = max(70, int(W * 0.095))            # 最终 Power off. 字号
    MX = int(W * 0.065)                      # 左右边距
    fM = ImageFont.truetype(MONO, FS)
    fT = ImageFont.truetype(MONO, TFS)
    fS = ImageFont.truetype(MONO, SFS)
    fP = ImageFont.truetype(MONO, PFS)

    lines = make_lines()
    # 最后一行 Power off. 只在 part1 定格显示，不参与滚动
    log_lines = [ln for ln in lines if ln[0] != "FINAL"]
    y_top = int(H * 0.135)                   # 日志区顶
    y_bot = int(H * 0.580)                   # 日志区底（减少每帧彩色像素）
    vis = (y_bot - y_top) // LH
    y_final = int(H * 0.700)                 # Power off. 定格位置（part1）

    SCROLL = 1.15
    FRAMES = 44                             # 控制包体：<6 MB
    tail = 14                               # 关机定格不需要长循环

    srcp = "/tmp/ba_src_shutdown_" + tag
    if os.path.isdir(srcp):
        shutil.rmtree(srcp)
    os.makedirs(srcp + "/part0")
    os.makedirs(srcp + "/part1")

    cwS0 = fS.getlength("M")
    cw0 = fM.getlength("M")
    x_time = MX
    x_tag = MX + int(9 * cwS0)               # [ WARN ] 也放得下
    x_name = x_tag + int(10 * cwS0)          # "[ OK ] " 之后留一列间距
    # kk 用主字体最宽 16 字符（"stopping service"），再留 2 列给 vv
    x_val = x_name + int(19 * cw0)

    def base(d):
        d.text((MX, int(H * 0.048)), "XIAOMI / REDMI  SHUTTING DOWN",
               font=fT, fill=ACCENT)
        d.line([MX, int(H * 0.098), W - MX, int(H * 0.098)], fill=(58, 66, 74),
               width=max(2, H // 700))

    def frame(i, loop):
        im = Image.new("RGB", (W, H), BG)
        d = ImageDraw.Draw(im)
        base(d)
        # part0：从头到尾滚动整段日志（末尾回绕，保证全程有内容）
        off = i * SCROLL
        first = int(off) % max(1, len(log_lines) - vis)
        frac = off - int(off)
        # part1：最后几帧保持末尾日志，再定格 Power off.
        if loop:
            first = max(0, len(log_lines) - vis - 1)
            frac = 0.0
        for k in range(vis + 1):
            idx = first + k
            if idx >= len(log_lines):
                break
            t, col, ts, kk, vv = log_lines[idx]
            y = y_top + int((k - frac) * LH)
            if y < y_top - LH or y > y_bot:
                continue
            d.text((x_time, y), ts, font=fS, fill=DIM)
            d.text((x_tag, y), t, font=fS, fill=col)
            d.text((x_name, y), kk + " ...", font=fM, fill=ACCENT)
            d.text((x_val, y), vv, font=fM, fill=TEXT)
        # part1 末尾定格 Power off.
        done = loop and i >= tail - 6
        if done:
            label = "Power off."
            tw = fP.getlength(label)
            d.text(((W - tw) / 2, y_final), label, font=fP, fill=POWEROFF)
        return im

    for i in range(FRAMES):
        frame(i, False).convert("P", palette=Image.ADAPTIVE, colors=32).save(
            srcp + "/part0/%05d.png" % i, optimize=True)
    for i in range(tail):
        frame(i, True).convert("P", palette=Image.ADAPTIVE, colors=32).save(
            srcp + "/part1/%05d.png" % i, optimize=True)

    with open(srcp + "/desc.txt", "w") as f:
        f.write("%d %d 30\n" % (W, H))
        f.write("p 1 0 part0\n")
        f.write("p 0 0 part1\n")

    zpath = outdir + "/shutdownanimation-%dx%d.zip" % (W, H)
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_STORED) as z:
        z.write(srcp + "/desc.txt", "desc.txt")
        for part in ("part0", "part1"):
            for fn in sorted(os.listdir(srcp + "/" + part)):
                z.write(srcp + "/" + part + "/" + fn, part + "/" + fn)
    frame(FRAMES // 2, False).save(outdir + "/预览-滚动-%dx%d.png" % (W, H))
    frame(FRAMES - 1, False).save(outdir + "/预览-关机-%dx%d.png" % (W, H))
    print("built", zpath, round(os.path.getsize(zpath) / 1024 / 1024, 2), "MB")
    shutil.rmtree(srcp)
    return zpath


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    build(1080, 2400, "phone", OUT)
