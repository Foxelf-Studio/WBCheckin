"""Generate launcher assets from the icon extracted out of WorkBuddyAI.exe.

Produces:
  mipmap-<density>/ic_launcher.png              legacy square icon (original artwork)
  mipmap-<density>/ic_launcher_round.png        circular icon (round watch screens)
  mipmap-<density>/ic_launcher_foreground.png   adaptive foreground: white line art on
                                                transparent, inside the 72dp safe zone
  values/ic_launcher_background.xml             brand green behind the foreground

Why the foreground is keyed instead of full-bleed: launchers (vivo/OriginOS,
Pixel, Wear) zoom and re-mask the foreground layer. Full-bleed artwork gets
cropped into a meaningless fragment; keeping only the white strokes inside the
safe zone keeps the logo readable on every shape.
"""
import os
from PIL import Image, ImageDraw, ImageFilter

SRC = "icon-src/app-icon.png"
RES = "wear-checkin/app/src/main/res"
DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}

# Brand green sampled from the source icon's field.
BRAND = (10, 199, 143)

# Adaptive icon geometry: 108dp canvas, 72dp guaranteed-visible safe zone.
CANVAS_DP = 108
SAFE_DP = 72


def load_source() -> Image.Image:
    img = Image.open(SRC).convert("RGBA")
    if img.size != (256, 256):
        img = img.resize((256, 256), Image.LANCZOS)
    return img


def keyed_art(src: Image.Image) -> Image.Image:
    """Keep only the white line art, drop the green field.

    The artwork is white strokes on a green gradient: the min channel of a
    stroke is ~235 while the field stays under ~45, so a soft threshold on the
    min channel separates them cleanly.
    """
    px = src.load()
    out = Image.new("RGBA", src.size, (0, 0, 0, 0))
    op = out.load()
    for y in range(src.height):
        for x in range(src.width):
            r, g, b, _ = px[x, y]
            lightness = min(r, g, b)
            alpha = int(max(0.0, min(1.0, (lightness - 55) / 130.0)) * 255)
            if alpha <= 2:
                continue
            op[x, y] = (r, g, b, alpha)
    return out.filter(ImageFilter.GaussianBlur(0.5))


def rounded_square(size: int, radius_ratio: float = 0.22) -> Image.Image:
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        (0, 0, size - 1, size - 1), radius=int(size * radius_ratio), fill=255
    )
    return mask


def circle(size: int) -> Image.Image:
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, size - 1, size - 1), fill=255)
    return mask


def main():
    src = load_source()
    art = keyed_art(src)
    os.makedirs("icon-src", exist_ok=True)
    art.save("icon-src/robot-foreground.png")

    for density, size in DENSITIES.items():
        out_dir = os.path.join(RES, f"mipmap-{density}")
        os.makedirs(out_dir, exist_ok=True)

        square = src.resize((size, size), Image.LANCZOS)
        square.putalpha(rounded_square(size))
        square.save(os.path.join(out_dir, "ic_launcher.webp"), lossless=False, quality=90, method=6)

        round_icon = src.resize((size, size), Image.LANCZOS)
        round_icon.putalpha(circle(size))
        round_icon.save(os.path.join(out_dir, "ic_launcher_round.webp"), lossless=False, quality=90, method=6)

        # Foreground canvas at 108dp; artwork scaled into the 72dp safe zone.
        canvas = int(round(size * CANVAS_DP / 48))
        inner = int(round(canvas * SAFE_DP / CANVAS_DP))
        fg = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
        scaled = art.resize((inner, inner), Image.LANCZOS)
        offset = (canvas - inner) // 2
        fg.paste(scaled, (offset, offset), scaled)
        fg.save(os.path.join(out_dir, "ic_launcher_foreground.webp"), lossless=False, quality=92, method=6)

    values_dir = os.path.join(RES, "values")
    os.makedirs(values_dir, exist_ok=True)
    with open(os.path.join(values_dir, "ic_launcher_background.xml"), "w", encoding="utf-8") as f:
        f.write(
            '<?xml version="1.0" encoding="utf-8"?>\n'
            "<resources>\n"
            f'    <color name="ic_launcher_background">#{BRAND[0]:02X}{BRAND[1]:02X}{BRAND[2]:02X}</color>\n'
            "</resources>\n"
        )
    print("icons written")


if __name__ == "__main__":
    main()
