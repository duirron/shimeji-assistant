"""Turns the sheets made with PROMPTS-ANIMACOES.md (2 x 2 frames on green) into the Aizen's pictures.

python integrations/arte/cortar.py      reads arte/novas/<name>.*, writes img/Aizen/gestos/<name>1..4.png
Needs Pillow and numpy. Prints the ImageAnchor of each one, to use in img/Aizen/conf/actions.xml.
"""
import glob, os, sys
import numpy as np
from PIL import Image

# Size in the original pictures (shime1.png standing, shime11.png sitting): the new ones have to match
HAIR = 53
STANDING, SITTING = 117, 104      # from the top of the hair to the feet
SITS = {"acordar", "cha", "ler", "meditar", "notebook"}
ONLY_HAIR = {"comemorar", "dormir", "receber-arquivo", "servidor", "triste"}  # poses the originals do not have
AIR = {"comemorar", "correr"}  # frames with the feet off the ground: keep the height of the sheet


def cut_green(rgb):
    """RGBA (premultiplied, 0..1) without the green background."""
    a = rgb.astype(np.float32) / 255
    r, g, b = a[..., 0], a[..., 1], a[..., 2]
    spill = np.clip(g - np.maximum(r, b), 0, 1)
    alpha = np.clip(1 - (spill - 0.06) / 0.80, 0, 1)
    alpha[spill < 0.06] = 1
    alpha[alpha < 0.12] = 0
    g = np.minimum(g, np.maximum(r, b))
    return np.dstack([np.minimum(r, alpha), np.minimum(g, alpha), np.minimum(b, alpha), alpha])


def clean(frame):
    """Drops specks of JPEG noise: rows and columns are kept only if something solid is there."""
    solid = frame[..., 3] > 0.5
    frame = frame.copy()
    frame[:, solid.sum(0) == 0] = 0
    frame[solid.sum(1) == 0] = 0
    return frame


def hair(frame):
    r, g, b, a = (frame[..., i] for i in range(4))
    mask = (a > .9) & (r > .35) & (r < .68) & (g > .2) & (g < .48) & (b < .34) & (r - b > .18)
    mask[int(frame.shape[0] * .62):] = False
    cols, rows = mask.sum(0), mask.sum(1)
    xs, ys = np.where(cols > 12)[0], np.where(rows > 12)[0]
    return (xs[0], xs[-1], ys[0]) if len(xs) else None


def shrink(frame, scale):
    h, w = frame.shape[:2]
    size = (round(w * scale), round(h * scale))
    return np.dstack([np.asarray(Image.fromarray(frame[..., i]).resize(size, Image.BOX if scale < .2 else Image.LANCZOS)) for i in range(4)])


def feet(frame):
    ys = np.where((frame[..., 3] > .5).sum(1) >= 2)[0]
    return int(ys[-1]) + 1


def shift_x(first, other):
    """How far the other frame is moved sideways, comparing the lower part of the body."""
    h = first.shape[0]
    top, a, best = int(h * .62), first, (9e9, 0)
    for dx in range(-22, 23):
        moved = np.roll(other, dx, 1)
        error = np.abs(a[top:] - moved[top:]).sum() + abs(dx) * .5
        best = min(best, (error, dx))
    return best[1]


def main():
    os.makedirs("img/Aizen/gestos", exist_ok=True)
    for path in sorted(glob.glob("arte/novas/*.*")):
        name = os.path.splitext(os.path.basename(path))[0]
        if not path.lower().endswith((".png", ".jpg", ".jpeg", ".webp")):
            continue
        sheet = cut_green(np.asarray(Image.open(path).convert("RGB")))
        half = sheet.shape[0] // 2
        cells = [clean(sheet[y:y + half, x:x + half]) for y in (0, half) for x in (0, half)]
        widths = [h[1] - h[0] for h in map(hair, cells) if h]
        # The narrowest: in the others something golden or brown may be touching the hair
        scale = HAIR / float(min(widths))
        if name not in ONLY_HAIR:
            tall = feet(cells[0]) - hair(cells[0])[2]
            scale = (scale * (SITTING if name in SITS else STANDING) / tall) ** .5
        small = [shrink(c, scale) for c in cells]
        found = hair(cells[0])
        center = (found[0] + found[1]) / 2 * scale
        size = small[0].shape[0]
        ground = max(feet(f) for f in small)
        placed = []
        for f in small:
            dx = 0 if name == "correr" else shift_x(small[0], f)
            dy = (ground if name in AIR else feet(f))
            wide = np.zeros((200, 400, 4), np.float32)
            x0, y0 = round(200 - center) + dx, 200 - dy
            for y in range(size):
                if 0 <= y + y0 < 200:
                    wide[y + y0, x0:x0 + size] = f[y]
            placed.append(wide)
        solid = np.max([p[..., 3] for p in placed], 0) > .1
        xs, ys = np.where(solid.any(0))[0], np.where(solid.any(1))[0]
        reach = max(64, 200 - xs[0] + 1, xs[-1] - 200 + 2)
        tall = max(128, 200 - ys[0] + 1)
        for i, p in enumerate(placed):
            q = np.clip(p[200 - tall:, 200 - reach:200 + reach], 0, 1)
            a = np.where(q[..., 3] > .97, 1, np.where(q[..., 3] < .06, 0, q[..., 3]))
            rgb = np.where(a[..., None] > 0, q[..., :3] / np.maximum(q[..., 3:], 1e-3), 0)
            out = (np.clip(np.dstack([rgb, a]), 0, 1) * 255).round().astype(np.uint8)
            Image.fromarray(out, "RGBA").save(f"img/Aizen/gestos/{name}{i + 1}.png", optimize=True)
        print(f"{name:16} ImageAnchor={reach},{tall} scale={scale:.4f} hair={[int(w) for w in widths]}")


main()
