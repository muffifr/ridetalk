"""Draw the RideTalk logo (a helmet wearing an intercom boom mic) into the app's vector drawables.

   pip install skia-pathops fonttools
   python tools/make_logo.py

The logo is drawn below in the 108x108 adaptive-icon grid, then merged into ONE white shape: the helmet with
the intercom unit and boom cut free of it by a thin gap, plus the mic at the mouth. One shape means the
launcher icon, the themed (monochrome) icon and the in-app logo are always the same drawing. Writes:
  app/src/main/res/drawable/ic_launcher_foreground.xml  (white on the orange background layer)
  app/src/main/res/drawable/ic_launcher_monochrome.xml  (Android 13+ themed icon)
  app/src/main/res/drawable/ic_logo.xml                 (orange circle with the logo, for the app bar)
"""
from pathlib import Path

import pathops
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.svgLib.path import parse_path

ROOT = Path(__file__).resolve().parent.parent
DRAWABLE = ROOT / "app" / "src" / "main" / "res" / "drawable"

# Helmet facing right (full face, visor opening at the front), in its own coordinates.
HELMET = ("M28,76 C22,70 20,61 20,52 C20,36 33,25 49,25 C63,25 74,32 77,42 "
          "L56,42 C52,42 49,45.5 49,49.5 C49,53.5 52,56 56,56 L78,56 "
          "L78,62 C78,72 72,79 63,79 L52,79 C47,79 44,75 39,75 C35,75 32,76 28,76 Z")
UNIT = "M33,56 H43 A5,5 0 0 1 43,66 H33 A5,5 0 0 1 33,56 Z"  # intercom unit on the side of the helmet
BOOM = "M46,62 C58,64 72,67 84,63.5"                          # boom arm from the unit to the mouth
MIC = "M81.5,63.5 A5,5 0 1 0 91.5,63.5 A5,5 0 1 0 81.5,63.5 Z"  # mic at the end of the boom
BOOM_WIDTH, GAP = 3.2, 2.4

# Place it in the 108 grid: scale 0.72, centred on (54, 54) inside the 66 dp safe zone.
SCALE = 0.72
TX = 54 - (20 * SCALE + 91.5 * SCALE) / 2
TY = 54 - (25 + 79) / 2 * SCALE


def path(d):
    p = pathops.Path()
    parse_path(d, p.getPen())
    return p


def stroked(d, width):
    p = path(d)
    p.stroke(width, pathops.LineCap.ROUND_CAP, pathops.LineJoin.ROUND_JOIN, 4)
    p.convertConicsToQuads()
    return p


def union(*paths):
    out = paths[0]
    for p in paths[1:]:
        out = pathops.op(out, p, pathops.PathOp.UNION)
    return out


def logo():
    unit_gap = stroked(UNIT, 2 * GAP)
    gaps = union(unit_gap, path(UNIT), stroked(BOOM, BOOM_WIDTH + 2 * GAP))
    helmet = pathops.op(path(HELMET), gaps, pathops.PathOp.DIFFERENCE)
    shape = union(helmet, path(UNIT), stroked(BOOM, BOOM_WIDTH), path(MIC))
    shape = shape.transform(SCALE, 0, 0, SCALE, TX, TY)
    pen = SVGPathPen(None, ntos=lambda n: f"{n:.2f}".rstrip("0").rstrip("."))
    shape.draw(pen)
    return pen.getCommands()


def vector(comment, size, body):
    return (f'<?xml version="1.0" encoding="utf-8"?>\n<!-- {comment} Drawn by tools/make_logo.py. -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{size}dp" android:height="{size}dp" android:viewportWidth="108" android:viewportHeight="108">\n'
            f"{body}</vector>\n")


if __name__ == "__main__":
    d = logo()
    shape = f'    <path android:fillColor="#FFFFFF" android:pathData="{d}" />\n'
    (DRAWABLE / "ic_launcher_foreground.xml").write_text(vector(
        "RideTalk logo: a helmet wearing an intercom boom mic.", 108, shape), encoding="utf-8")
    (DRAWABLE / "ic_launcher_monochrome.xml").write_text(vector(
        "Themed (Android 13+) icon: the same helmet shape in one colour.", 108, shape), encoding="utf-8")
    (DRAWABLE / "ic_logo.xml").write_text(vector(
        "The logo inside the app: the launcher icon as a circle.", 48,
        '    <path android:fillColor="@color/logo_orange" android:pathData="M54,0 A54,54 0 1 1 53.99,0 Z" />\n'
        '    <group android:pivotX="54" android:pivotY="54" android:scaleX="1.3" android:scaleY="1.3">\n'
        f'    {shape}    </group>\n'), encoding="utf-8")
    print(f"Wrote 3 drawables ({len(d)} characters of path data).")
