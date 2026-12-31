#!/usr/bin/env python3
"""生成 DramaLearn 应用图标全套资源（位图 + VectorDrawable）。

设计：字幕气泡 + 播放键（纯几何自绘，不含任何第三方图像素材）
  - 青绿渐变实心底（深青 #104E4A -> 亮青 #0D9488 对角渐变）。
      可见区亮度夹在上下限之间：桌面深灰底 (48,51,60) 上图标中调 >= 3:1；
      白色字标压在最亮色 #0D9488 上对比度约 3.7:1（WCAG 1.4.11 图形阈值 3:1）。
  - 白色圆角气泡描边 + 左下对话尖角，环内嵌向右播放三角：
      「气泡」= 字幕 / 对白，「播放三角」= 美剧 / 影视；合起来是「看剧学英语」。
  - 所有形状按几何参数自绘（圆角矩形 + 等腰三角），不依赖系统字体，跨平台一致。
  - 字标收在自适应图标 66dp 安全区内，被系统裁成圆形 / 圆角方形也不缺边。
  - 16px 等超小尺寸只保留实心播放三角（圆角矩形环会糊成一团）。

用法:
  py scripts/gen_app_icon.py --preview   只输出预览图到 build/icon-preview/
  py scripts/gen_app_icon.py             写入 app/src/**/res/
"""

import argparse
import os
import time

from PIL import Image, ImageDraw

GRAD_A = (0x10, 0x4E, 0x4A)   # 左上 深青
GRAD_B = (0x0D, 0x94, 0x88)   # 右下 亮青
GRAD_A_HEX = "#104E4A"
GRAD_B_HEX = "#0D9488"
WHITE = (255, 255, 255, 255)
HOLE = (0, 0, 0, 0)

SS = 4          # 超采样倍率，先大图绘制再降采样得到干净边缘
VIEWPORT = 512  # VectorDrawable 视口边长

# 渐变内缩比例：各种外形会裁掉画布对角的两端，若渐变端点落在被裁区域，
# 可见部分就只剩中段而退化成近似平色。按每种外形沿主对角线的真实可见
# 范围内缩端点，使【可见区】正好跨满 GRAD_A -> GRAD_B 的完整色域。
GRAD_INSET_ADAPTIVE = 1.0 / 6.0
GRAD_INSET_CIRCLE = 0.1464
GRAD_INSET_ROUNDED = 0.0644
GRAD_INSET_SQUARE = 0.0

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# 气泡几何，全部以「画面尺寸 S」与总填充比 fill 表示：
#   气泡宽 = S*fill*BUBBLE_W，气泡高 = S*fill*BUBBLE_H
BUBBLE_W = 1.18       # 气泡宽 / (S*fill)
BUBBLE_H = 0.86       # 气泡高 / (S*fill)
BUBBLE_T = 0.145      # 气泡环厚 / (S*fill)
BUBBLE_RAISE = 0.03   # 整体上移比例，给底部尖角留位
BUBBLE_RADIUS = 0.30  # 圆角半径 / 气泡高
TAIL_START = 0.22     # 尾巴起点 x / 气泡宽
TAIL_WIDTH = 0.16     # 尾巴根宽 / 气泡宽
TAIL_DROP = 0.20      # 尾巴下伸高度 / 气泡高
PLAY_HALF = 0.34      # 播放三角半高 / 气泡内腔高

# 各承载场景的填充比
FILL_SAFE = 0.50    # 自适应图标 108dp 画布（中央 66dp 安全区内）
FILL_LEGACY = 0.62  # 传统位图图标：满版更醒目
FILL_CIRCLE = 0.56  # 圆形裁切：圆比方窄，要收进内接正方形
FILL_NOTIFY = 0.82  # 通知小图标：白色剪影无底色，铺满 24dp 并留边
FILL_BADGE = 0.64   # 超小尺寸降级后的实心播放三角总高 / 画面

# 小尺寸降级：低于此像素数就丢掉气泡环、只留实心播放三角。
# 16px 下气泡环厚度不足 1px，抗锯齿后是一团灰；只留三角仍能读出「播放」。
WORDMARK_MIN_PX = 32


def bubble_geom(size, fill):
    """返回气泡外形参数 (x0, y0, w, h, t, r)。"""
    w = size * fill * BUBBLE_W
    h = size * fill * BUBBLE_H
    t = size * fill * BUBBLE_T
    x0 = (size - w) / 2
    y0 = (size - h) / 2 - size * fill * BUBBLE_RAISE
    r = h * BUBBLE_RADIUS
    return x0, y0, w, h, t, r


def tail_points(size, fill):
    """左下对话尖角三角形顶点。"""
    x0, y0, w, h, _t, _r = bubble_geom(size, fill)
    tx = x0 + w * TAIL_START
    ty = y0 + h - 1
    return [
        (tx, ty - h * 0.02),
        (tx + w * TAIL_WIDTH, ty - h * 0.02),
        (tx + w * 0.02, ty + h * TAIL_DROP),
    ]


def play_triangle(cx, cy, r):
    """播放三角：等腰、尖端朝右，光学对齐内腔圆心（左竖边光学偏重）。"""
    return [(cx - r * 0.55, cy - r), (cx - r * 0.55, cy + r), (cx + r * 0.95, cy)]


def play_geom(size, fill):
    """返回播放三角 (cx, cy, 半高 r)。"""
    x0, y0, w, h, t, _r = bubble_geom(size, fill)
    cx = x0 + w / 2
    cy = y0 + h / 2
    r = (h - 2 * t) * PLAY_HALF
    return cx, cy, r


# --- 位图绘制 ----------------------------------------------------------------
def make_gradient(size, inset=0.0):
    """左上 -> 右下对角线性渐变。沿对角线投影插值，符合线性渐变观感。

    inset: 渐变端点沿对角线内缩的比例。可见区落在 [inset, 1-inset] 内，
    该区间被重映射到完整色域，两端超出的部分钳制到端点色。
    """
    grad = Image.new("RGB", (size, size))
    px = grad.load()
    denom = 2.0 * (size - 1)
    span = max(1e-6, 1.0 - 2.0 * inset)
    for y in range(size):
        for x in range(size):
            t = (x + y) / denom
            t = min(1.0, max(0.0, (t - inset) / span))
            px[x, y] = (
                round(GRAD_A[0] + (GRAD_B[0] - GRAD_A[0]) * t),
                round(GRAD_A[1] + (GRAD_B[1] - GRAD_A[1]) * t),
                round(GRAD_A[2] + (GRAD_B[2] - GRAD_A[2]) * t),
            )
    return grad.convert("RGBA")


def draw_bubble_layer(size, fill):
    """把「气泡环 + 尾巴 + 播放三角」画成一张 RGBA 图层。"""
    layer = Image.new("RGBA", (size, size), HOLE)
    d = ImageDraw.Draw(layer)
    x0, y0, w, h, t, r = bubble_geom(size, fill)

    # 外气泡（圆角矩形）+ 左下尾巴
    d.rounded_rectangle([x0, y0, x0 + w, y0 + h], radius=r, fill=WHITE)
    d.polygon(tail_points(size, fill), fill=WHITE)
    # 内腔挖空，露出底色
    d.rounded_rectangle([x0 + t, y0 + t, x0 + w - t, y0 + h - t],
                        radius=max(1.0, r - t * 0.55), fill=HOLE)
    # 内腔播放三角
    cx, cy, pr = play_geom(size, fill)
    d.polygon(play_triangle(cx, cy, pr), fill=WHITE)
    return layer


def draw_badge_layer(size):
    """只画实心播放三角，用于会糊掉气泡环的超小尺寸。"""
    layer = Image.new("RGBA", (size, size), HOLE)
    r = size * FILL_BADGE / 2
    ImageDraw.Draw(layer).polygon(play_triangle(size / 2, size / 2, r), fill=WHITE)
    return layer


def _mask(size, shape, radius_ratio=0.0):
    m = Image.new("L", (size, size), 0)
    md = ImageDraw.Draw(m)
    if shape == "circle":
        md.ellipse([0, 0, size - 1, size - 1], fill=255)
    elif shape == "rounded":
        md.rounded_rectangle([0, 0, size - 1, size - 1],
                             radius=size * radius_ratio, fill=255)
    else:
        md.rectangle([0, 0, size - 1, size - 1], fill=255)
    return m


def render(size, shape="rounded", fill=FILL_LEGACY, radius_ratio=0.22,
           inset=None, badge=None):
    """渲染完整图标（渐变底 + 气泡字标 + 外形裁切）。

    inset 默认按外形自动选取，使裁切后的可见区跨满完整色域。
    badge 默认按目标像素数自动降级：小于 WORDMARK_MIN_PX 时改画实心播放
    三角，该尺寸下气泡环细到读不出环形。
    """
    if inset is None:
        inset = {"circle": GRAD_INSET_CIRCLE,
                 "rounded": GRAD_INSET_ROUNDED}.get(shape, GRAD_INSET_SQUARE)
    if badge is None:
        badge = size < WORDMARK_MIN_PX
    big = size * SS
    img = make_gradient(big, inset)
    layer = (draw_badge_layer(big) if badge
             else draw_bubble_layer(big, fill))
    img.alpha_composite(layer)
    if shape != "square":
        img.putalpha(_mask(big, shape, radius_ratio))
    return img.resize((size, size), Image.LANCZOS)


def render_notification(size):
    """通知栏小图标：纯白剪影 + 全透明底，无渐变。

    Android 5.0+ 只取 alpha 通道、丢弃颜色，自行按系统主题重染，
    所以这里必须是白色剪影。若沿用带渐变底的图标，整个方块都是非零
    alpha，重染后会变成一个纯色实心方块。
    """
    big = size * SS
    layer = draw_bubble_layer(big, FILL_NOTIFY)
    return layer.resize((size, size), Image.LANCZOS)


# --- VectorDrawable ----------------------------------------------------------
def _p(v):
    return f"{v:.2f}".rstrip("0").rstrip(".")


def rounded_rect_path(x, y, w, h, r):
    """圆角矩形闭合路径（顺时针）。"""
    r = min(r, w / 2, h / 2)
    return (
        f"M{_p(x + r)},{_p(y)}"
        f"L{_p(x + w - r)},{_p(y)}"
        f"A{_p(r)},{_p(r)} 0 0,1 {_p(x + w)},{_p(y + r)}"
        f"L{_p(x + w)},{_p(y + h - r)}"
        f"A{_p(r)},{_p(r)} 0 0,1 {_p(x + w - r)},{_p(y + h)}"
        f"L{_p(x + r)},{_p(y + h)}"
        f"A{_p(r)},{_p(r)} 0 0,1 {_p(x)},{_p(y + h - r)}"
        f"L{_p(x)},{_p(y + r)}"
        f"A{_p(r)},{_p(r)} 0 0,1 {_p(x + r)},{_p(y)}z"
    )


def poly_path(points):
    return "M" + " ".join(f"{_p(px)},{_p(py)}" for px, py in points) + "z"


def vector_bubble(fill, color="#FFFFFF", size_dp=108):
    """生成纯白气泡字标的 VectorDrawable（自适应前景 / 单色图标 / 通知小图标）。"""
    x0, y0, w, h, t, r = bubble_geom(VIEWPORT, fill)
    outer = rounded_rect_path(x0, y0, w, h, r)
    inner = rounded_rect_path(x0 + t, y0 + t, w - 2 * t, h - 2 * t,
                              max(0.0, r - t * 0.55))
    tail = poly_path(tail_points(VIEWPORT, fill))
    cx, cy, pr = play_geom(VIEWPORT, fill)
    play = poly_path(play_triangle(cx, cy, pr))
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- 由 scripts/gen_app_icon.py 生成，请勿手工编辑 -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{size_dp}dp"
    android:height="{size_dp}dp"
    android:viewportWidth="{VIEWPORT}"
    android:viewportHeight="{VIEWPORT}">
    <path
        android:fillColor="{color}"
        android:fillType="evenOdd"
        android:pathData="{outer}{inner}" />
    <path
        android:fillColor="{color}"
        android:pathData="{tail}" />
    <path
        android:fillColor="{color}"
        android:pathData="{play}" />
</vector>
"""


def vector_background():
    """自适应图标背景：对角线性渐变铺满 108dp 视口（端点按可见区内缩）。"""
    lo = VIEWPORT * GRAD_INSET_ADAPTIVE
    hi = VIEWPORT - lo
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- 由 scripts/gen_app_icon.py 生成，请勿手工编辑 -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="{VIEWPORT}"
    android:viewportHeight="{VIEWPORT}">
    <path android:pathData="M0,0h{VIEWPORT}v{VIEWPORT}h-{VIEWPORT}z">
        <aapt:attr xmlns:aapt="http://schemas.android.com/aapt"
            name="android:fillColor">
            <gradient
                android:startX="{_p(lo)}"
                android:startY="{_p(lo)}"
                android:endX="{_p(hi)}"
                android:endY="{_p(hi)}"
                android:type="linear"
                android:tileMode="clamp">
                <item android:offset="0" android:color="{GRAD_A_HEX}" />
                <item android:offset="1" android:color="{GRAD_B_HEX}" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
"""


ADAPTIVE_XML = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
"""


# --- 输出清单 ----------------------------------------------------------------
DENSITIES = [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96),
             ("xxhdpi", 144), ("xxxhdpi", 192)]
# 通知小图标：24dp 基准，仓库里到 xxhdpi 为止（无 xxxhdpi 档）
NOTIFY_DENSITIES = [("mdpi", 24), ("hdpi", 36), ("xhdpi", 48), ("xxhdpi", 72)]
LOGO_PX = 600      # 应用内标题栏 logo
FAVICON_SIZES = [16, 32, 48]
MAIN_RES = "app/src/main/res"


def save_img(img, rel, **kw):
    path = os.path.join(REPO, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    # Windows 上 Gradle 文件监视器/杀软会瞬时占用 res/ 里的文件，
    # 导致写入随机抛 OSError(EINVAL)。重试几次即可，不是路径问题。
    for attempt in range(8):
        try:
            img.save(path, **kw)
            break
        except OSError:
            if attempt == 7:
                raise
            time.sleep(0.25)
    print(f"  {rel:62s} {img.size[0]}x{img.size[1]}")


def save_text(text, rel):
    path = os.path.join(REPO, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    print(f"  {rel}")


def do_preview():
    out = "build/icon-preview"
    print(f"[preview] -> {out}/")
    save_img(render(512, "rounded"), f"{out}/rounded_512.png")
    save_img(render(512, "circle", fill=FILL_CIRCLE), f"{out}/circle_512.png")
    save_img(render(512, "square"), f"{out}/square_512.png")
    save_img(render(48, "rounded"), f"{out}/rounded_48.png")
    save_img(render(72, "rounded"), f"{out}/rounded_72.png")
    save_img(render(96, "rounded"), f"{out}/rounded_96.png")
    # 自适应图标被系统裁成圆形/圆角方形时的实际观感
    save_img(render(432, "circle", fill=FILL_SAFE), f"{out}/adaptive_circle.png")
    save_img(render(432, "rounded", fill=FILL_SAFE, radius_ratio=0.30),
             f"{out}/adaptive_squircle.png")
    # 单色主题图标预览（白字铺黑底）
    mono = Image.new("RGBA", (432, 432), (0x1F, 0x1F, 0x1F, 255))
    mono.alpha_composite(draw_bubble_layer(432, FILL_SAFE))
    save_img(mono, f"{out}/monochrome.png")
    # 应用内 logo 与 favicon
    save_img(render(LOGO_PX, "circle", fill=FILL_CIRCLE), f"{out}/logo.png")
    for px in FAVICON_SIZES:
        save_img(render(px, "circle", fill=FILL_CIRCLE).resize(
            (px * 8, px * 8), Image.NEAREST), f"{out}/favicon_{px}.png")
    # 通知小图标：白色剪影铺深色状态栏底，并放大到 8 倍看真实像素
    for px in (24, 36, 48, 72):
        bar = Image.new("RGBA", (px, px), (0x20, 0x21, 0x24, 255))
        bar.alpha_composite(render_notification(px))
        save_img(bar.resize((px * 8, px * 8), Image.NEAREST),
                 f"{out}/notification_{px}.png")


def do_write():
    print("[vector drawables]")
    save_text(vector_background(), f"{MAIN_RES}/drawable/ic_launcher_background.xml")
    save_text(vector_bubble(FILL_SAFE), f"{MAIN_RES}/drawable/ic_launcher_foreground.xml")
    # 单色主题图标（Android 13+）：系统会自行取色重染并铺背景，因此这里
    # 与 foreground 共用同一套几何、同为白色即可，由系统 tint 决定最终颜色。
    save_text(vector_bubble(FILL_SAFE),
              f"{MAIN_RES}/drawable/ic_launcher_monochrome.xml")
    save_text(ADAPTIVE_XML, f"{MAIN_RES}/mipmap-anydpi-v26/ic_launcher.xml")
    save_text(ADAPTIVE_XML, f"{MAIN_RES}/mipmap-anydpi-v26/ic_launcher_round.xml")

    print("[legacy launcher bitmaps]")
    for name, base in DENSITIES:
        # 传统图标沿用仓库既有的偏大尺寸规格（mdpi 128 起）
        px = {"mdpi": 128, "hdpi": 192, "xhdpi": 256,
              "xxhdpi": 384, "xxxhdpi": 512}[name]
        save_img(render(px, "rounded"), f"{MAIN_RES}/mipmap-{name}/ic_launcher.png",
                 format="PNG")
        save_img(render(base, "circle", fill=FILL_CIRCLE),
                 f"{MAIN_RES}/mipmap-{name}/ic_launcher_round.webp",
                 format="WEBP", lossless=True, quality=100)

    print("[play store]")
    save_img(render(512, "square"), "app/src/main/ic_launcher-playstore.png",
             format="PNG")

    print("[in-app logo]")
    # 圆形而非圆角方形：ImgUtil.logo() 对远端 logo 做了 circleCrop()，
    # 本地兜底图必须同为圆形，否则配置里带 logo 时形状会跳变。
    save_img(render(LOGO_PX, "circle", fill=FILL_CIRCLE),
             f"{MAIN_RES}/drawable-nodpi/ic_logo.png", format="PNG")

    print("[notification]")
    # anydpi 矢量供 API 21+ 使用，位图兜底一并更新以免留下新旧混杂。
    save_text(vector_bubble(FILL_NOTIFY, size_dp=24),
              f"{MAIN_RES}/drawable-anydpi/ic_notification.xml")
    for name, px in NOTIFY_DENSITIES:
        save_img(render_notification(px),
                 f"{MAIN_RES}/drawable-{name}/ic_notification.png", format="PNG")

    print("[web favicon]")
    # 逐帧原生渲染后全部传进去，因此不会有降采样帧。
    # 必须升序、最大帧作为主图像。
    sizes = sorted(FAVICON_SIZES)
    frames = [render(px, "circle", fill=FILL_CIRCLE) for px in sizes]
    save_img(frames[-1], "app/src/main/assets/favicon.ico", format="ICO",
             sizes=[(px, px) for px in sizes],
             append_images=frames[:-1])
    print("\nDone.")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--preview", action="store_true",
                    help="只输出预览图到 build/icon-preview/，不改 res/")
    args = ap.parse_args()
    do_preview() if args.preview else do_write()


if __name__ == "__main__":
    main()
