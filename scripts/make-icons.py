"""Generates the launcher icons: webOS's icons and splash screen into
assets/icons/, and the Android wrapper's launcher icons and Android TV
banner into android/app/src/main/res/.

Run from the project root:  python3 scripts/make-icons.py   (or: npm run icons)
Needs Pillow, and npm install (the banner uses the app's display font).

Source: assets/icons/source/stash-logo.jpg, the Stash project's logo
(https://avatars.githubusercontent.com/u/24867479?s=400&v=4, 400x400 on
black). It belongs to the Stash project; check their terms before
publishing builds that use it.

The Android icons need the box without its black square, so the logo is
cut out by brightness: the brown box (and its white "Stash" lettering) is
kept, the black around it becomes transparent.
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

SOURCE = Path("assets/icons/source/stash-logo.jpg")
OUT = Path("assets/icons")
ANDROID_RES = Path("android/app/src/main/res")
# Bricolage Grotesque Bold, as on the app's sidebar (WOFF, which Pillow reads).
BANNER_FONT = Path("node_modules/@fontsource/bricolage-grotesque/files/bricolage-grotesque-latin-700-normal.woff")
# Android launcher icon sizes per screen density.
ANDROID_ICON_SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
BG = (0, 0, 0)             # the logo's own background, so edges blend in (webOS)
APP_BG = (29, 21, 38)      # --bg in src/styles/app.css (Android icon and banner)
CREAM = (244, 237, 228)    # --text
# Brightness (0-255) below which a logo pixel counts as background. The JPEG
# has some noise around the box, so this is a little above black.
CUTOFF = 28
# Brightness above which a pixel is the white lettering (cut out of the
# one-colour themed icon, so the word still shows).
LETTERING = 170


def icon(size):
    """The logo scaled to a square launcher icon (webOS)."""
    return Image.open(SOURCE).convert("RGB").resize((size, size), Image.LANCZOS)


def splash():
    """Full-screen splash: the logo centred on its own black background (webOS)."""
    im = Image.new("RGB", (1920, 1080), BG)
    logo = icon(400)
    im.paste(logo, ((1920 - 400) // 2, (1080 - 400) // 2))
    return im


def _soft_mask(gray, low, high):
    """0 below `low`, 255 above `high`, a ramp between (antialiased edges)."""
    span = max(1, high - low)
    return gray.point(lambda v: 0 if v <= low else 255 if v >= high else (v - low) * 255 // span)


def box_cutout():
    """The logo's box on a transparent square, at the source's 400×400."""
    logo = Image.open(SOURCE).convert("RGB")
    gray = logo.convert("L")
    out = logo.convert("RGBA")
    out.putalpha(_soft_mask(gray, CUTOFF - 12, CUTOFF + 12))
    return out


def box_silhouette():
    """One-colour box for the themed icon: white box, lettering cut out."""
    gray = Image.open(SOURCE).convert("L")
    box = _soft_mask(gray, CUTOFF - 12, CUTOFF + 12)
    lettering = _soft_mask(gray, LETTERING - 20, LETTERING + 20)
    # Keep the box where it isn't lettering.
    alpha = Image.eval(lettering, lambda v: 255 - v)
    alpha = Image.composite(alpha, Image.new("L", gray.size, 0), box)
    out = Image.new("RGBA", gray.size, (255, 255, 255, 0))
    out.putalpha(alpha)
    return out


def _centred(mark, canvas, inner):
    """`mark` scaled to `inner` px, centred on a transparent `canvas` px square."""
    im = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    im.alpha_composite(mark.resize((inner, inner), Image.LANCZOS), ((canvas - inner) // 2, (canvas - inner) // 2))
    return im


def banner():
    """Android TV launcher banner (320×180 at xhdpi): the box and the name."""
    w, h = 320, 180
    im = Image.new("RGBA", (w * 2, h * 2), APP_BG + (255,))
    im.alpha_composite(box_cutout().resize((240, 240), Image.LANCZOS), (30, (h * 2 - 240) // 2))
    d = ImageDraw.Draw(im)
    font = ImageFont.truetype(str(BANNER_FONT), 92)
    left, top, right, bottom = d.textbbox((0, 0), "Stash", font=font)
    d.text((286, (h * 2 - (bottom - top)) // 2 - top), "Stash", font=font, fill=CREAM)
    return im.convert("RGB").resize((w, h), Image.LANCZOS)


def legacy_icon(size):
    """Launcher icon for Android 7 and older: the box on a rounded square, with a margin."""
    s = size * 8
    im = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    margin = int(s * 0.06)
    ImageDraw.Draw(im).rounded_rectangle([margin, margin, s - margin, s - margin], radius=int(s * 0.18), fill=APP_BG + (255,))
    pad = int(s * 0.1)
    im.alpha_composite(box_cutout().resize((s - 2 * pad, s - 2 * pad), Image.LANCZOS), (pad, pad))
    return im.resize((size, size), Image.LANCZOS)


def adaptive_foreground(size):
    """Foreground of the adaptive icon (Android 8+): 108dp, the box in the 66dp safe zone.
    The background is @color/background (the app's purple)."""
    return _centred(box_cutout(), round(size * 108 / 48), round(size * 66 / 48))


def monochrome_foreground(size):
    """Themed icon (Android 13+): the box in one colour, the lettering cut out."""
    return _centred(box_silhouette(), round(size * 108 / 48), round(size * 66 / 48))


def android_icons():
    """Launcher icons for each density (legacy and adaptive), and the TV banner."""
    for density, size in ANDROID_ICON_SIZES.items():
        folder = ANDROID_RES / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        legacy_icon(size).save(folder / "ic_launcher.png", optimize=True)
        adaptive_foreground(size).save(folder / "ic_launcher_foreground.png", optimize=True)
        monochrome_foreground(size).save(folder / "ic_launcher_monochrome.png", optimize=True)
    folder = ANDROID_RES / "drawable-xhdpi"
    folder.mkdir(parents=True, exist_ok=True)
    banner().save(folder / "banner.png", optimize=True)


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    icon(80).save(OUT / "icon.png", optimize=True)
    icon(130).save(OUT / "largeIcon.png", optimize=True)
    splash().save(OUT / "splash.png", optimize=True)
    android_icons()
    print("icons written to", OUT, "and", ANDROID_RES)
