"""Frames of a Custom Tab closing: fails when a frame is nearly all one dark, flat colour.

The hand-off screen behind a Custom Tab has a dark, opaque window. When it shows between the tab
leaving and the app behind it coming back, a frame is almost entirely that colour. This counts,
per frame, the share of pixels that are dark (each channel below 0x50) and grey (channels within
12 of each other); a frame where that share is above 90 % is a blank dark screen.

Usage: python close-frames.py <frame-dir>   (JPEG or PNG frames, named in time order)
Prints one summary line; exit 1 when any frame is a blank dark screen, 2 when there are no frames.
"""
import os
import sys

import numpy as np
from PIL import Image

LIMIT = 0.90


def dark_share(path):
    img = np.asarray(Image.open(path).convert("RGB"), dtype=np.int16)[::4, ::4]
    # The status and navigation bars are left out: they can be dark in any app.
    h = img.shape[0]
    img = img[int(h * 0.06): int(h * 0.92)]
    hi = img.max(axis=2)
    lo = img.min(axis=2)
    dark = (hi < 0x50) & ((hi - lo) <= 12)
    return float(dark.mean())


def main():
    folder = sys.argv[1]
    names = sorted(n for n in os.listdir(folder) if n.lower().endswith((".jpg", ".png")))
    if not names:
        print("no frames in " + folder)
        return 2
    shares = [(n, dark_share(os.path.join(folder, n))) for n in names]
    with open(os.path.join(folder, "dark-share.tsv"), "w") as f:
        f.write("frame\tdark_share\n")
        for n, s in shares:
            f.write(f"{n}\t{s:.3f}\n")
    blank = [n for n, s in shares if s > LIMIT]
    top = max(s for _, s in shares)
    if blank:
        print(f"{len(blank)} of {len(shares)} frames are a blank dark screen (largest dark share {top:.2f}, first {blank[0]})")
        return 1
    print(f"no blank dark frame in {len(shares)} frames (largest dark share {top:.2f})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
