#!/usr/bin/env python3
# 小米 / 红米 充电动画 · BIOS 自检日志飞速滚动 + 电量递增（按分辨率生成）
# 风格沿用 gen_bootanim.py：黑底 + 等宽字体，32 色 PNG，desc.txt，zip STORE 不压缩。
# 注意：本脚本只生成动画 zip，需在 main 区显式调用 build()；不会像 gen_bootanim.py
# 那样 import 即写整批分辨率，方便单分辨率验证与小脚本复用。
import os, zipfile, shutil, random, re
from PIL import Image, ImageDraw, ImageFont

MONO = "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf"
CJK = "/system/fonts/NotoSansCJK-Regular.ttc"

BG = (0, 0, 0)
ACCENT = (77, 163, 255)   # 保留开机风格的蓝色作为模块名高亮
GREEN = (66, 214, 107)    # 充电绿
YELLOW = (255, 196, 0)    # 快充黄
TEXT = (201, 209, 217)
DIM = (110, 118, 126)
WARN = (255, 196, 0)

OUT = "/tmp/charge_anim"

# ---- 底部充电日志（确定性随机，电流/电压/温度） ----
ITEMS = [
    ("usb", "typec pd · 90 W contract negotiated", "0.0021"),
    ("charger", "bq25980 · charge pump on · 90 W", "0.0038"),
    ("battery", "fuel gauge ok · 5400 mAh · 4.48 V", "0.0054"),
    ("power", "charging current 6420 mA · 9.0 V", "0.0071"),
    ("thermal", "skin 31.2°C · soc 36.8°C · ok", "0.0088"),
    ("usb", "cc1 56k · cc2 open · orientation normal", "0.0104"),
    ("charger", "buck average · duty 74% · 1.2 MHz", "0.0121"),
    ("battery", "soc 38% · soh 98% · cycles 127", "0.0137"),
    ("thermal", "hwmon zone 7 · 32.6°C · limit 45°C", "0.0154"),
    ("power", "vbatt 4.21 V · ibatt 5950 mA", "0.0170"),
    ("usb", "pd object 5V/9V/12V · selected 9V", "0.0187"),
    ("charger", "reverse boost off · otg disabled", "0.0203"),
    ("battery", "flex battery · coulomb counter ok", "0.0220"),
    ("thermal", "fast charge curve · target 42°C", "0.0236"),
    ("power", "input power 86.4 W · efficiency 94%", "0.0253"),
    ("usb", "typec alt mode · displayport idle", "0.0269"),
    ("charger", "并联充电 · 双电芯串联 3S", "0.0286"),
    ("battery", "charging stage · constant current", "0.0302"),
]


def make_lines():
    """把 ITEMS 拼成滚动的充电日志行，带 [ OK ] 和少量 [WARN]。"""
    out = []
    for i, (k, v, t) in enumerate(ITEMS):
        tag, col = "[ OK ]", GREEN
        if i in (8, 14):     # 两条温度提示，看着更像真货
            tag, col = "[WARN]", YELLOW
        out.append((tag, col, t, k, v))
    rnd = random.Random(90210)
    # 每条模板自带参数生成函数，避免误判 %% 等字面量
    extra = [
        ("thermal", "zone %d · %d.%d°C · no throttle",
         lambda: (rnd.randint(1, 12), rnd.randint(28, 42), rnd.randint(0, 9))),
        ("power", "charging %d mA · %d.%02d V",
         lambda: (rnd.randint(1000, 6500), rnd.randint(4, 4), rnd.randint(5, 80))),
        ("power", "input %d.%d W · eff %d%%",
         lambda: (rnd.randint(40, 90), rnd.randint(0, 9), rnd.randint(88, 97))),
        ("battery", "soc %d%% · voltage %d.%02d V",
         lambda: (rnd.randint(5, 95), rnd.randint(3, 4), rnd.randint(60, 99))),
        ("usb", "cc %d.%02d V · pd ok",
         lambda: (rnd.randint(0, 3), rnd.randint(20, 98))),
        ("charger", "pump phase %d · %d kHz",
         lambda: (rnd.randint(1, 8), rnd.randint(800, 1400))),
    ]
    for i in range(34):
        k, fmt, gen = extra[i % len(extra)]
        out.append(("[ OK ]", GREEN, "%.4f" % (0.032 + i * 0.0012), k, fmt % gen()))
    return out


def build(W, H, tag, outdir):
    FS = max(24, int(W * 0.0305))            # 正文字号
    LH = int(FS * 1.42)                      # 行高
    TFS = max(30, int(W * 0.042))            # 标题字号
    SFS = max(18, int(W * 0.0205))           # 小字号
    PFS = max(96, int(W * 0.185))            # 中间大电量数字
    MX = int(W * 0.065)                      # 左右边距
    fM = ImageFont.truetype(MONO, FS)
    fT = ImageFont.truetype(MONO, TFS)
    fS = ImageFont.truetype(MONO, SFS)
    fP = ImageFont.truetype(MONO, PFS)

    lines = make_lines()
    y_top = int(H * 0.565)                   # 日志区顶（大字下方）
    y_bot = int(H * 0.865)                   # 日志区底
    vis = (y_bot - y_top) // LH
    y_pct = int(H * 0.205)                   # 大号电量百分比
    y_sub = int(H * 0.395)                   # 大字下方状态行

    SCROLL = 1.15
    FRAMES = 96
    tail = 22

    srcp = "/tmp/ba_src_charge_" + tag
    if os.path.isdir(srcp):
        shutil.rmtree(srcp)
    os.makedirs(srcp + "/part0")
    os.makedirs(srcp + "/part1")

    cwS0 = fS.getlength("M")
    cw0 = fM.getlength("M")
    x_time = MX
    x_tag = MX + int(8 * cwS0)
    x_name = x_tag + int(7 * cwS0)
    x_val = x_name + int(9 * cw0)

    def base(d):
        d.text((MX, int(H * 0.048)), "XIAOMI / REDMI  FAST CHARGING",
               font=fT, fill=GREEN)
        d.line([MX, int(H * 0.098), W - MX, int(H * 0.098)], fill=(58, 66, 74),
               width=max(2, H // 700))

    def frame(i, loop):
        im = Image.new("RGB", (W, H), BG)
        d = ImageDraw.Draw(im)
        base(d)
        # 中间大字：当前电量从 0→100 递增；part1 保持 100% FULL
        pct = 100 if loop else min(100, i * 100 // (FRAMES - 1))
        label = "%d%%" % pct
        # 居中绘制大数字
        tw = fP.getlength(label)
        d.text(((W - tw) / 2, y_pct), label, font=fP, fill=YELLOW)
        sub = "90W HYPERCHARGE  ·  %s" % ("CHARGING" if not loop else "FULL")
        tw2 = fS.getlength(sub)
        d.text(((W - tw2) / 2, y_sub), sub, font=fS, fill=GREEN)
        # 滚动日志（part1 循环继续往下滚）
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

    zpath = outdir + "/chargeanimation-%dx%d.zip" % (W, H)
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_STORED) as z:
        z.write(srcp + "/desc.txt", "desc.txt")
        for part in ("part0", "part1"):
            for fn in sorted(os.listdir(srcp + "/" + part)):
                z.write(srcp + "/" + part + "/" + fn, part + "/" + fn)
    frame(30, False).save(outdir + "/预览-滚动-%dx%d.png" % (W, H))
    frame(FRAMES - 1, False).save(outdir + "/预览-满电-%dx%d.png" % (W, H))
    print("built", zpath, round(os.path.getsize(zpath) / 1024 / 1024, 2), "MB")
    shutil.rmtree(srcp)
    return zpath


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    build(1080, 2400, "phone", OUT)
