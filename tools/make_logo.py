"""Draw the RideTalk logo (an off-road helmet with goggles, talking) into the app's vector drawables.

   python tools/make_logo.py

No packages needed. The helmet is drawn below facing right, in its own coordinates, then placed in the
108x108 adaptive-icon grid inside the 66 dp safe zone. Writes:
  app/src/main/res/drawable/ic_launcher_background.xml  (solid lime)
  app/src/main/res/drawable/ic_launcher_foreground.xml  (ink helmet, lime goggle frame, strap and vents, pale lens)
  app/src/main/res/drawable/ic_launcher_monochrome.xml  (Android 13+ themed icon: one colour, holes cut with even-odd)
  app/src/main/res/drawable/ic_logo.xml                 (lime circle with the logo, for the app bar)
"""
import math
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DRAWABLE = ROOT / "app" / "src" / "main" / "res" / "drawable"

INK, LENS = "#121412", "#EEF8D6"
LIME = "@color/logo_lime"

# Shell: back and crown sit under the peak with an even gap, then forehead, goggle front and the long chin.
SHELL = ("M21 65 C17.5 45 26.5 29.5 45.5 26 C55.5 24.4 65.5 25.2 73.4 28.6 "
         "C77.8 30.4 81.4 32.8 84.3 35.8 L88.5 55.5 L99.5 67.5 C101.6 70 101 73.8 97.6 75.4 "
         "L74 85.4 C66 87.8 58 85.6 52 82 C44 78.2 35 77.6 28 74.4 C24.5 72.6 22.2 69.6 21 65 Z")
PEAK = ("M47 18.5 C58 13.5 72 13.8 82 20.5 L103 22.2 C105.8 22.4 106.4 26 103.9 27.3 "
        "L86.5 33.2 C83 29.6 79 27.2 74.5 25.6 C66 22.2 56.5 21.4 48.6 23.2 C47.4 21.8 46.9 20.2 47 18.5 Z")
FRAME = ("M57.5 36.5 L84 34.8 C85.6 34.7 86.9 35.7 87.2 37.2 L90.6 54.6 C90.9 56.2 89.8 57.6 88.2 57.8 "
         "L61.5 60.2 C56.8 60.6 53.8 57.3 54.1 53 L54.9 40.2 C55.1 38.1 56 36.7 57.5 36.5 Z")
LENS_SHAPE = "M60.2 40 L82.6 38.6 L85.6 53.8 L62.2 55.9 C59.6 56.1 58 54.4 58.2 52 L58.8 42.2 C59 40.9 59.4 40.1 60.2 40 Z"
STRAP = "M55 41.2 C43 41.6 32 43 22.4 45.6 L21.8 53.6 C32 51.3 43 50.4 54.4 50.8 Z"
# The themed icon cuts the strap as a hole, so it stops just short of the back edge.
STRAP_HOLE = "M55 41.2 C43 41.6 32.5 43 24.4 45.2 L23.9 53.1 C32.5 51.1 43 50.4 54.4 50.8 Z"
VENTS = ("M78.5 66.2 L86.6 70.6 C87.8 71.3 87.6 73 86.3 73.4 L85.6 73.6 C85 73.8 84.4 73.7 83.9 73.4 "
         "L76.6 69 C75.3 68.2 75.6 66.3 77.1 66.1 Z "
         "M70.5 70.4 L78.3 74.6 C79.5 75.3 79.3 77 78 77.4 L77.3 77.6 C76.7 77.8 76.1 77.7 75.6 77.4 "
         "L68.6 73.2 C67.3 72.4 67.6 70.5 69.1 70.3 Z")


def wave(r, half=38, w=4.4, cx=101.5, cy=71.5):
    """A sound wave: an arc of width w with round ends, centred on the chin tip."""
    a0, a1 = math.radians(-half), math.radians(half)
    ro, ri, c = r + w / 2, r - w / 2, w / 2
    p = lambda rr, a: f"{cx + rr * math.cos(a):.2f} {cy + rr * math.sin(a):.2f}"
    return (f"M{p(ro, a0)} A{ro} {ro} 0 0 1 {p(ro, a1)} A{c} {c} 0 0 1 {p(ri, a1)} "
            f"A{ri} {ri} 0 0 0 {p(ri, a0)} A{c} {c} 0 0 1 {p(ro, a0)} Z")


WAVES = wave(8.5) + " " + wave(16.5)

# Place it: scale 0.6, centred on (54, 54).
SCALE = 0.6
BBOX = (21, 18.5, 120, 87.8)
TX = round(54 - (BBOX[0] + BBOX[2]) / 2 * SCALE, 3)
TY = round(54 - (BBOX[1] + BBOX[3]) / 2 * SCALE, 3)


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
    return (path(SHELL, INK) + path(PEAK, INK) + path(STRAP, LIME) + path(FRAME, LIME)
            + path(LENS_SHAPE, LENS) + path(VENTS, LIME) + path(WAVES, INK))


def mono_layers():
    return (path(f"{SHELL} {FRAME} {STRAP_HOLE} {VENTS}", "#FFFFFF", even_odd=True)
            + path(LENS_SHAPE, "#FFFFFF") + path(PEAK, "#FFFFFF") + path(WAVES, "#FFFFFF"))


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


if __name__ == "__main__":
    main()
