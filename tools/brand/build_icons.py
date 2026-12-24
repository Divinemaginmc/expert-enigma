#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (c) 2026 Vexia Zovex authors
"""Generate every Vexia Zovex logo asset from a geometric definition.

Logo: two rounded squares; the gap between them closes into a full-circle U, and a bridge below joins the two, with small fillets where the bridge meets its bottom edge.
To change the logo, edit only the constants here and rerun this script; every output updates together:

  app/src/main/res/drawable/vexia_zovex_launcher_foreground.xml   launcher icon foreground (adaptive icon, also the monochrome layer for themed icons)
  app/src/main/res/values/colors_launcher.xml              launcher icon background color
  app/src/main/res/drawable/ic_notification.xml            notification bar small icon
  app/src/main/res/drawable-nodpi/vexia_zovex_launcher_art.png    in-app logo (capsule, drawer, welcome page, about page)
  docs/media/logo.svg / logo.png                           rounded-square logo used by the README
  companions/vexia_zovex/scripts/vexia_zovex_desk/vexia_zovex-logo.png          icon for the desktop page

PNG output needs Pillow; the vector files do not. Usage: python3 tools/brand/build_icons.py
"""

import math
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

BACKGROUND = "#131317"
MARK = "#F6F4EF"

# logo proportions (relative to the logo total width)
BLOCK_W = 0.426      # block width
BLOCK_H = 0.680      # block height
RADIUS = 0.102       # block corner radius
BRIDGE = 0.22        # bridge thickness, fraction of block height
FILLET = 0.05        # fillet radius at the bridge bottom ends, fraction of block height

# fraction of the canvas width the logo occupies in each context
LAUNCHER_LAYER = 0.41   # adaptive icon 108dp layer; the launcher shows only the middle 72dp, i.e. 61.5% of the visible area
VISIBLE = 0.615         # in-app, README, desktop: the canvas is exactly the visible area
NOTIFICATION = 0.75     # notification icon 24dp canvas


def mark_paths(canvas, width_frac):
    """Outline of the logo centered on a canvas x canvas: each subpath is a sequence of ("L", point) / ("A", center, radius, startAngle, endAngle).
    Angles use screen coordinates (y grows downward); increasing angle is clockwise; every subpath is clockwise, so the nonzero rule takes the union."""
    w = canvas * width_frac
    bw, bh, r = BLOCK_W * w, BLOCK_H * w, RADIUS * w
    x0, y0 = (canvas - w) / 2, (canvas - bh) / 2
    lx1, rx0, x1, y1 = x0 + bw, x0 + w - bw, x0 + w, y0 + bh
    hg = (rx0 - lx1) / 2
    cx = (lx1 + rx0) / 2
    yb = y1 - r                      # bridge bottom edge aligns with where the block corner starts to curve
    yt = yb - BRIDGE * bh
    f = FILLET * bh
    e = min(r, hg) / 2               # the bridge overlaps the blocks slightly to avoid seams

    def rounded(ax, ay, bx, by):
        return [("L", (ax + r, ay)), ("L", (bx - r, ay)), ("A", (bx - r, ay + r), r, -90, 0),
                ("L", (bx, by - r)), ("A", (bx - r, by - r), r, 0, 90),
                ("L", (ax + r, by)), ("A", (ax + r, by - r), r, 90, 180),
                ("L", (ax, ay + r)), ("A", (ax + r, ay + r), r, 180, 270)]

    # fillets at the bridge bottom ends: tangent to both the bridge bottom and the block corner
    reach = math.sqrt(r * r + 2 * r * f)
    rc, lc = (rx0 + r, yb), (lx1 - r, yb)              # centers of the inner bottom corners of the two blocks
    rf, lf = (rx0 + r - reach, yb + f), (lx1 - r + reach, yb + f)
    ra = math.degrees(math.atan2(rc[1] - rf[1], rc[0] - rf[0]))
    la = math.degrees(math.atan2(lc[1] - lf[1], lc[0] - lf[0]))
    bridge = [("L", (lx1 - e, yt - hg)), ("L", (lx1, yt - hg)),
              ("A", (cx, yt - hg), hg, 180, 0),
              ("L", (rx0 + e, yt - hg)), ("L", (rx0 + e, yb)),
              ("L", _pt(rf, f, ra)), ("A", rf, f, ra, -90),
              ("L", (lf[0], yb)),
              ("A", lf, f, -90, la - 360 if la > 0 else la),
              ("L", (lx1 - e, yb))]
    return [rounded(x0, y0, lx1, y1), rounded(rx0, y0, x1, y1), bridge]


def _pt(c, rad, a):
    return c[0] + rad * math.cos(math.radians(a)), c[1] + rad * math.sin(math.radians(a))


def _n(v):
    s = f"{v:.2f}".rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def path_data(paths):
    """pathData shared by SVG and Android vector drawables."""
    out = []
    for sub in paths:
        first = True
        for seg in sub:
            if seg[0] == "L":
                out.append(("M" if first else "L") + f"{_n(seg[1][0])},{_n(seg[1][1])}")
            else:
                _, c, rad, a0, a1 = seg
                if first:
                    x, y = _pt(c, rad, a0)
                    out.append(f"M{_n(x)},{_n(y)}")
                x, y = _pt(c, rad, a1)
                out.append(f"A{_n(rad)},{_n(rad)} 0 0,{1 if a1 > a0 else 0} {_n(x)},{_n(y)}")
            first = False
        out.append("Z")
    return "".join(out)


def polygons(paths, scale=1.0, steps=24):
    """For rasterization: sample an arc into short segments."""
    polys = []
    for sub in paths:
        pts = []
        for seg in sub:
            if seg[0] == "L":
                pts.append(seg[1])
            else:
                _, c, rad, a0, a1 = seg
                for i in range(steps + 1):
                    pts.append(_pt(c, rad, a0 + (a1 - a0) * i / steps))
        polys.append([(x * scale, y * scale) for x, y in pts])
    return polys


def vector_xml(comment, size_dp, viewport, data, color):
    return (f'<?xml version="1.0" encoding="utf-8"?>\n<!-- {comment}generated by tools/brand/build_icons.py; do not edit by hand -->\n'
            f'<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{size_dp}dp"\n    android:height="{size_dp}dp"\n'
            f'    android:viewportWidth="{viewport}"\n    android:viewportHeight="{viewport}">\n'
            f'    <path\n        android:fillColor="{color}"\n        android:pathData="{data}" />\n</vector>\n')


def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def raster(px, width_frac, rounded_corner=None, ss=4):
    from PIL import Image, ImageDraw
    n = px * ss
    mask = Image.new("L", (n, n), 0)
    d = ImageDraw.Draw(mask)
    for poly in polygons(mark_paths(px, width_frac), scale=ss):
        d.polygon(poly, fill=255)
    im = Image.new("RGBA", (n, n), rgb(BACKGROUND) + (255,))
    im.paste(Image.new("RGBA", (n, n), rgb(MARK) + (255,)), (0, 0), mask)
    if rounded_corner is not None:
        shape = Image.new("L", (n, n), 0)
        ImageDraw.Draw(shape).rounded_rectangle((0, 0, n - 1, n - 1), rounded_corner * n, fill=255)
        im.putalpha(shape)
    im = im.resize((px, px), Image.LANCZOS)
    return im if rounded_corner is not None else im.convert("RGB")


def write(rel, text):
    p = ROOT / rel
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(text, encoding="utf-8")
    print("wrote", rel)


def main():
    write("app/src/main/res/drawable/vexia_zovex_launcher_foreground.xml",
          vector_xml("Launcher icon foreground (108dp adaptive layer), also the monochrome layer for Android 13+ themed icons.", 108, 108,
                     path_data(mark_paths(108, LAUNCHER_LAYER)), MARK.replace("#", "#FF")))
    write("app/src/main/res/values/colors_launcher.xml",
          '<?xml version="1.0" encoding="utf-8"?>\n<!-- launcher icon background; generated by tools/brand/build_icons.py -->\n'
          f'<resources>\n    <color name="vexia_zovex_launcher_background">{BACKGROUND}</color>\n</resources>\n')
    write("app/src/main/res/drawable/ic_notification.xml",
          vector_xml("Notification small icon: the Vexia Zovex logo; the status bar shows only the shape, color decided by the system.", 24, 24,
                     path_data(mark_paths(24, NOTIFICATION)), "#FFFFFFFF"))
    corner = 0.225
    write("docs/media/logo.svg",
          '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512">\n'
          f'  <rect width="512" height="512" rx="{_n(512 * corner)}" fill="{BACKGROUND}"/>\n'
          f'  <path fill="{MARK}" d="{path_data(mark_paths(512, VISIBLE))}"/>\n</svg>\n')
    try:
        import PIL  # noqa: F401
    except ImportError:
        print("Pillow not installed; skipping PNG")
        return
    for rel, im in [("app/src/main/res/drawable-nodpi/vexia_zovex_launcher_art.png", raster(512, VISIBLE)),
                    ("docs/media/logo.png", raster(512, VISIBLE, rounded_corner=corner)),
                    ("companions/vexia_zovex/scripts/vexia_zovex_desk/vexia_zovex-logo.png", raster(108, VISIBLE))]:
        im.save(ROOT / rel, optimize=True)
        print("wrote", rel)


if __name__ == "__main__":
    main()
