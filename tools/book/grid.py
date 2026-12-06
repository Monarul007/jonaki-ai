"""grid.py WORK PAGE x0 y0 x1 y1: crop of the 300-dpi page with a 100-px grid, labelled, to read exact coordinates."""
import os, sys
from PIL import Image, ImageDraw
w, n, x0, y0, x1, y1 = sys.argv[1], int(sys.argv[2]), *map(int, sys.argv[3:7])
img = Image.open(f"{w}/img/p{n:03d}.png").convert("RGB").crop((x0, y0, x1, y1))
d = ImageDraw.Draw(img)
for x in range((x0 // 100 + 1) * 100, x1, 100):
    d.line([(x - x0, 0), (x - x0, y1 - y0)], fill=(255, 0, 0) if x % 500 == 0 else (255, 150, 150)); d.text((x - x0 + 2, 2), str(x), fill="red")
for y in range((y0 // 100 + 1) * 100, y1, 100):
    d.line([(0, y - y0), (x1 - x0, y - y0)], fill=(0, 0, 255) if y % 500 == 0 else (150, 150, 255)); d.text((2, y - y0 + 2), str(y), fill="blue")
img.thumbnail((1000, 1000)); img.save(os.path.join(os.environ.get("BOOK_OUT", "."), "grid.png"))
