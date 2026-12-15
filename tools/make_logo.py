"""Draw the RideTalk logo (an off-road helmet with goggles, talking) into the app's vector drawables.

   python -m pip install shapely
   python tools/make_logo.py

The helmet is drawn below facing right, in its own coordinates. Shapely cuts the gap under the peak,
clips the strap to the shell and builds the one-colour themed icon. The result is placed in the
108x108 adaptive-icon grid inside the 66 dp safe zone. Writes:
  app/src/main/res/drawable/ic_launcher_background.xml  (solid lime)
  app/src/main/res/drawable/ic_launcher_foreground.xml  (ink helmet, lime goggle frame, strap and vents, pale lens)
  app/src/main/res/drawable/ic_launcher_monochrome.xml  (Android 13+ themed icon: one colour, holes cut with even-odd)
  app/src/main/res/drawable/ic_logo.xml                 (lime circle with the logo, for the app bar)
"""
import math
import re
from pathlib import Path

from shapely.geometry import Polygon, MultiPolygon
from shapely.ops import unary_union

ROOT = Path(__file__).resolve().parent.parent
DRAWABLE = ROOT / "app" / "src" / "main" / "res" / "drawable"

INK, LENS = "#121412", "#EEF8D6"
LIME = "@color/logo_lime"

# Shell and peak: the motocross helmet as first drawn. The peak sits on top with a thin gap around it.
SHELL = ("M20 66 C14 44 26 21 50 20 C62 19.5 72 23.5 78 30 L82 38 L86 55 L97 67 C99 69.5 98.5 73.5 95 75 "
         "L72 84.5 C64 86.5 57 84 51 80.5 C43 77 33 76.5 26 73 C23 71.5 21 69 20 66 Z")
PEAK = ("M44 23 C56 18.5 69 18.5 77 23.5 L99 24.5 C101.2 24.7 101.6 27.8 99.6 28.8 L81 37 "
        "C72 33.5 61 31.5 51 30.5 C47.5 28.5 45.3 26 44 23 Z")
PEAK_GAP = 1.1
FRAME_RIM = 1.2
# Goggles: a lime frame standing a little proud of the face, a pale lens, and a strap that wraps round the back.
FRAME = ("M56.5 39 L80.8 37.6 C82.3 37.5 83.5 38.4 83.8 39.8 L87.6 56 C87.9 57.5 86.9 58.8 85.4 59 "
         "L60.5 61.2 C56.1 61.6 53.3 58.5 53.6 54.5 L54.1 42.6 C54.3 40.6 55.1 39.2 56.5 39 Z")
LENS_SHAPE = "M59 42.4 L79.6 41.2 L82.7 55.3 L61 57.2 C58.6 57.4 57.1 55.8 57.3 53.6 L57.7 44.5 C57.9 43.3 58.3 42.5 59 42.4 Z"
STRAP = "M55 43.2 C42 43.6 30 45.2 14 48.2 L14 57 C30 54.1 42 52.8 54.4 53 Z"
STRAP_EDGE = 1.6  # the themed icon keeps this much shell round the strap hole
VENTS = ("M75.8 66.4 L83.9 70.8 C85.1 71.5 84.9 73.2 83.6 73.6 L82.9 73.8 C82.3 74 81.7 73.9 81.2 73.6 "
         "L73.9 69.2 C72.6 68.4 72.9 66.5 74.4 66.3 Z "
         "M67.8 70.6 L75.6 74.8 C76.8 75.5 76.6 77.2 75.3 77.6 L74.6 77.8 C74 78 73.4 77.9 72.9 77.6 "
         "L65.9 73.4 C64.6 72.6 64.9 70.7 66.4 70.5 Z")
WAVE_CENTRE = (99, 71.3)


def wave(r, half=38, w=4.4, cx=WAVE_CENTRE[0], cy=WAVE_CENTRE[1]):
    """A sound wave: an arc of width w with round ends, centred on the chin tip."""
    a0, a1 = math.radians(-half), math.radians(half)
    ro, ri, c = r + w / 2, r - w / 2, w / 2
    p = lambda rr, a: f"{cx + rr * math.cos(a):.2f} {cy + rr * math.sin(a):.2f}"
    return (f"M{p(ro, a0)} A{ro} {ro} 0 0 1 {p(ro, a1)} A{c} {c} 0 0 1 {p(ri, a1)} "
            f"A{ri} {ri} 0 0 0 {p(ri, a0)} A{c} {c} 0 0 1 {p(ro, a0)} Z")


WAVES = wave(8.5) + " " + wave(16.5)


# ---- geometry helpers: turn absolute M/L/C/A/Z paths into shapely polygons and back ----

def _arc(x0, y0, r, large, sweep, x1, y1, n=24):
    """Points along a circular SVG arc (all arcs in this file are circles)."""
    mx, my = (x0 + x1) / 2, (y0 + y1) / 2
    dx, dy = x1 - x0, y1 - y0
    d = math.hypot(dx, dy)
    r = max(r, d / 2)
    h = math.sqrt(max(r * r - (d / 2) ** 2, 0))
    sign = 1 if large != sweep else -1
    cx, cy = mx - sign * h * dy / d, my + sign * h * dx / d
    a0 = math.atan2(y0 - cy, x0 - cx)
    da = math.atan2(y1 - cy, x1 - cx) - a0
    if sweep and da < 0:
        da += 2 * math.pi
    if not sweep and da > 0:
        da -= 2 * math.pi
    return [(cx + r * math.cos(a0 + da * i / n), cy + r * math.sin(a0 + da * i / n)) for i in range(1, n + 1)]


def polys(d, n=20):
    toks = re.findall(r"[MLCAZ]|-?\d*\.?\d+", d)
    out, ring, i, cmd = [], [], 0, None
    x = y = 0.0
    while i < len(toks):
        t = toks[i]
        if t in "MLCAZ":
            cmd = t
            i += 1
            if cmd == "Z":
                if len(ring) > 2:
                    out.append(Polygon(ring).buffer(0))
                ring = []
            continue
        v = lambda k: float(toks[i + k])
        if cmd == "M":
            x, y = v(0), v(1)
            ring = [(x, y)]
            i += 2
            cmd = "L"
        elif cmd == "L":
            x, y = v(0), v(1)
            ring.append((x, y))
            i += 2
        elif cmd == "C":
            p0, p1, p2, p3 = (x, y), (v(0), v(1)), (v(2), v(3)), (v(4), v(5))
            for k in range(1, n + 1):
                s = k / n
                ring.append(tuple((1 - s) ** 3 * a + 3 * (1 - s) ** 2 * s * b + 3 * (1 - s) * s * s * c + s ** 3 * e
                                  for a, b, c, e in zip(p0, p1, p2, p3)))
            x, y = p3
            i += 6
        elif cmd == "A":
            ring.extend(_arc(x, y, v(0), int(v(3)), int(v(4)), v(5), v(6)))
            x, y = v(5), v(6)
            i += 7
    return unary_union(out)


def to_path(g):
    g = g.simplify(0.03)
    parts = list(g.geoms) if isinstance(g, MultiPolygon) else [g]
    rings = []
    for p in parts:
        for r in [p.exterior, *p.interiors]:
            pts = list(r.coords)[:-1]
            rings.append("M" + " L".join(f"{a:.2f} {b:.2f}" for a, b in pts) + " Z")
    return " ".join(rings)


SHELL_G, PEAK_G = polys(SHELL), polys(PEAK)
FRAME_G, LENS_G, VENTS_G, WAVES_G = polys(FRAME), polys(LENS_SHAPE), polys(VENTS), polys(WAVES)
# The goggle frame gets a thin ink rim where it stands proud of the face, so it reads against the lime.
SHELL_CUT = unary_union([SHELL_G, FRAME_G.buffer(FRAME_RIM)]).difference(PEAK_G.buffer(PEAK_GAP))
STRAP_G = polys(STRAP).intersection(SHELL_CUT).difference(FRAME_G)
STRAP_HOLE = polys(STRAP).intersection(SHELL_G.buffer(-STRAP_EDGE)).difference(FRAME_G)
MONO = unary_union([SHELL_CUT.difference(unary_union([FRAME_G, STRAP_HOLE, VENTS_G])), LENS_G, PEAK_G, WAVES_G])

# Place it: centred on the drawing, scaled so every point sits inside the 33 dp safe-zone circle.
ALL = unary_union([SHELL_CUT, PEAK_G, WAVES_G])
_minx, _miny, _maxx, _maxy = ALL.bounds
CX, CY = (_minx + _maxx) / 2, (_miny + _maxy) / 2
FAR = max(math.hypot(a - CX, b - CY) for g in getattr(ALL, "geoms", [ALL]) for a, b in g.exterior.coords)
SCALE = round(min(0.62, 32.6 / FAR), 3)
TX = round(54 - CX * SCALE, 3)
TY = round(54 - CY * SCALE, 3)


def path(d, fill, even_odd=False):
    rule = ' android:fillType="evenOdd"' if even_odd else ""
    return f'        <path android:fillColor="{fill}"{rule} android:pathData="{d}" />\n'


def vector(comment, size, body, before=""):
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            f"<!-- {comment} Drawn by tools/make_logo.py. -->\n"
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{size}dp" android:height="{size}dp" android:viewportWidth="108" android:viewportHeight="108">\n'
            f"{before}"
            f'    <group android:translateX="{TX}" android:translateY="{TY}" android:scaleX="{SCALE}" android:scaleY="{SCALE}">\n'
            f"{body}    </group>\n</vector>\n")


def colour_layers():
    return (path(to_path(SHELL_CUT), INK, even_odd=True) + path(PEAK, INK) + path(to_path(STRAP_G), LIME)
            + path(FRAME, LIME) + path(LENS_SHAPE, LENS) + path(VENTS, LIME) + path(WAVES, INK))


def mono_layers():
    return path(to_path(MONO), "#FFFFFF", even_odd=True)


def main():
    (DRAWABLE / "ic_launcher_background.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n'
        f'    <path android:fillColor="{LIME}" android:pathData="M0,0 H108 V108 H0 Z" />\n</vector>\n')
    (DRAWABLE / "ic_launcher_foreground.xml").write_text(vector(
        "RideTalk logo: an off-road helmet with goggles, talking.", 108, colour_layers()))
    (DRAWABLE / "ic_launcher_monochrome.xml").write_text(vector(
        "RideTalk themed icon: the same helmet in one colour.", 108, mono_layers()))
    (DRAWABLE / "ic_logo.xml").write_text(vector(
        "The logo inside the app: the launcher icon as a circle.", 48, colour_layers(),
        before=f'    <path android:fillColor="{LIME}" android:pathData="M54,0 A54,54 0 1 1 53.99,0 Z" />\n'))
    print(f"scale {SCALE}, furthest point {FAR * SCALE:.2f} dp from centre (safe zone 33)")


if __name__ == "__main__":
    main()
