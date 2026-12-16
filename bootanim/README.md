# 开机第二屏「自检日志」动画

小米 / 红米（2023–2027）开机动画素材 + 生成脚本。

## 文件

| 文件 | 说明 |
|---|---|
| `gen_bootanim.py` | 生成器：`python3 gen_bootanim.py`，产出各分辨率的 `bootanimation-<W>x<H>.zip` |
| `build_module.py` | 把某个 zip 打成 Magisk / KernelSU 模块：`python3 build_module.py bootanimation-1440x3200.zip out.zip` |

动画成品（按分辨率）挂在 Release：**bootanim-v1**

| 分辨率 | 机型 |
|---|---|
| 1080×2400 | 20:9 的小米 / 红米手机（Note 13/14、K70E 等） |
| 1200×2670 | 小米 14 / 15 |
| 1220×2712 | Note 13 Pro、K70E、Turbo 3 |
| 1260×2800 | Redmi 2K 新机型 |
| 1440×3200 | 2K 屏（K70 / K80 系列、13/14 Ultra） |
| 1800×2880 | 平板竖屏（Pad 6 Pro） |
| 2560×1600 | 小尺寸平板（Redmi Pad 等） |
| 3000×2120 | Pad 7 系列 |
| 3048×2032 | Pad 6S Pro |
| 2880×1800 | 平板横屏（Pad 6 Max 等） |

同比例（20:9）的其它分辨率会自动等比缩放，直接挑 1080×2400 那份也能用。
模块 zip 也在同一个 release 里：`TF-BootAnim-<W>x<H>-magisk.zip`

## 动画本身

- 黑底 + 等宽字体，BIOS POST 风格的自检日志**飞速往下滚**（30 多行/秒）
- 顶部 `XIAOMI / REDMI  BOOT SELF-CHECK  v2.0`，底部进度条 `Loading system image [####......] 63%`
- `desc.txt`: `W H 30` + `p 1 0 part0`（滚完一遍）+ `p 0 0 part1`（`booting...` 循环等启动完成）
- 帧是 32 色调色板 PNG（黑底文字看不出差别，体积小 3 倍）
- zip 必须 **STORE 不压缩**

## 装到机器上

App 里：**工具 → 开机动画 → 下载适配动画**（按当前屏幕分辨率自动挑）→ 重启。
或刷 `TF-BootAnim-<W>x<H>-magisk.zip`（Magisk / KernelSU 通用）→ 重启。

模块里做了两件事：

1. `system/media/bootanimation.zip` —— KernelSU / Magisk 的 overlay 会盖 `/system`
2. `post-fs-data.sh` —— 开机时 `mount --bind` 到 `/product/media/bootanimation.zip`
   （KernelSU 的 overlay 只盖 `/system`，`/product` 得自己 bind；HyperOS 的动画在 `/product/media`）

## 踩过的坑

- 模块里文件权限必须是 **644**（zip 条目的 external_attr）。Python zipfile 默认写 0600，
  KernelSU 解出来还是 0600，bootanim 读不到 → 系统回退到 AOSP 的「android」原生动画。
- 平板（Pad 6 Pro）开机画面是**竖屏 1800×2880**（面板原生方向），给 2880×1800 会转 90°。
- KernelSU overlay 不盖 `/product` —— 得 `mount --bind`。
