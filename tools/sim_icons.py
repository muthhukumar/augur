"""The real icons of the simulator's stub apps, fetched once into build/sim/icons/<package>.png.

An app checked out under AUGUR_APPS_DIR (root of the app repos) gives its own launcher icon, any other its
Google Play picture. An app that is only on Samsung phones gets the closest one there is (CLOSEST).
"""
import concurrent.futures, os, re, subprocess, urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

APPS_DIR = os.environ.get("AUGUR_APPS_DIR")

MINE = {
    "com.muthukumar.northstar": "northstar/android", "com.muthukumar.parcel": "parcel", "com.muthukumar.seal": "seal/android",
    "com.muthukumar.atlas": "atlas/android", "app.tide.finance": "Tide",
}
CLOSEST = {
    "com.samsung.android.dialer": "com.google.android.dialer", "com.sec.android.app.camera": "com.google.android.GoogleCamera",
    "com.sec.android.gallery3d": "com.google.android.apps.photos",
}
DIRECT = {"com.android.vending": "https://www.gstatic.com/images/branding/product/2x/play_prism_96dp.png"}

A = "{http://schemas.android.com/apk/res/android}"
AAPT = "{http://schemas.android.com/aapt}"


def get(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"}), timeout=20).read()


def color(value):
    """#AARRGGBB as (#RRGGBB, opacity)."""
    h = value.lstrip("#")
    if len(h) in (3, 4):
        h = "".join(c * 2 for c in h)
    return ("#" + h[-6:], int(h[:2], 16) / 255 if len(h) == 8 else 1)


def svg(foreground, background):
    """An adaptive icon as an SVG of the part a launcher shows: the middle 72 of its 108 dp."""
    defs, n = [], [0]

    def paint(path, what):
        inline = next((a for a in path.findall(AAPT + "attr") if a.get("name") == f"android:{what}Color"), None)
        if inline is not None:
            g, n[0] = inline[0], n[0] + 1
            at = [g.get(A + k) for k in ("startX", "startY", "endX", "endY")]
            stops = "".join('<stop offset="%s" stop-color="%s" stop-opacity="%.3f"/>' % (i.get(A + "offset"), *color(i.get(A + "color"))) for i in g)
            defs.append('<linearGradient id="g%d" gradientUnits="userSpaceOnUse" x1="%s" y1="%s" x2="%s" y2="%s">%s</linearGradient>' % (n[0], *at, stops))
            return f'{what}="url(#g{n[0]})"'
        value = path.get(A + f"{what}Color")
        if not value:
            return f'{what}="none"'
        rgb, opacity = color(value)
        return '%s="%s" %s-opacity="%.3f"' % (what, rgb, what, opacity * float(path.get(A + f"{what}Alpha", 1)))

    def draw(node):
        out = ""
        for e in node:
            if e.tag == "group":
                x, y, sx, sy, px, py, r = (float(e.get(A + k, d)) for k, d in (
                    ("translateX", 0), ("translateY", 0), ("scaleX", 1), ("scaleY", 1), ("pivotX", 0), ("pivotY", 0), ("rotation", 0)))
                out += f'<g transform="translate({x + px} {y + py}) rotate({r}) scale({sx} {sy}) translate({-px} {-py})">{draw(e)}</g>'
            elif e.tag == "path":
                line = "".join(f' {name}="{e.get(A + k)}"' for k, name in (
                    ("strokeWidth", "stroke-width"), ("strokeLineCap", "stroke-linecap"), ("strokeLineJoin", "stroke-linejoin")) if e.get(A + k))
                rule = ' fill-rule="evenodd"' if e.get(A + "fillType") == "evenOdd" else ""
                out += f'<path d="{e.get(A + "pathData")}" {paint(e, "fill")} {paint(e, "stroke")}{line}{rule}/>'
        return out

    body = draw(ET.parse(foreground).getroot())
    return ('<svg xmlns="http://www.w3.org/2000/svg" width="288" height="288" viewBox="18 18 72 72">'
            f'<defs>{"".join(defs)}</defs><rect width="108" height="108" fill="{background}"/>{body}</svg>')


def mine(pkg, png):
    res = Path(APPS_DIR) / MINE[pkg] / "app/src/main/res"
    sources = [*res.glob("values/*.xml"), *res.glob("drawable/ic_launcher_background.xml")]
    found = re.search(r'ic_launcher_background">(#\w+)<|<solid android:color="(#\w+)"', "\n".join(p.read_text() for p in sources))
    picture = png.with_suffix(".svg")
    picture.write_text(svg(res / "drawable/ic_launcher_foreground.xml", color(found[1] or found[2])[0]))
    subprocess.run(["sips", "-s", "format", "png", picture, "--out", png], check=True, stdout=subprocess.DEVNULL)
    picture.unlink()


def play(pkg, png):
    page = get(f"https://play.google.com/store/apps/details?id={CLOSEST.get(pkg, pkg)}&hl=en").decode("utf8", "ignore")
    png.write_bytes(get(re.search(r'property="og:image" content="([^"=]+)', page)[1] + "=s288"))


def fetch(packages, folder):
    """Gets the icons that aren't there yet. One that can't be had is reported and left out."""
    folder.mkdir(parents=True, exist_ok=True)

    def one(pkg):
        png = folder / f"{pkg}.png"
        if png.exists():
            return
        try:
            if pkg in MINE and APPS_DIR and (Path(APPS_DIR) / MINE[pkg]).is_dir():
                mine(pkg, png)
            elif pkg in DIRECT:
                png.write_bytes(get(DIRECT[pkg]))
            else:
                play(pkg, png)
        except Exception as e:
            print(f"no icon for {pkg}: {e}")

    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        list(pool.map(one, packages))
