"""preview.py WORK PAGE...: one sheet with every figure crop of these pages (tightened like finalize)."""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from PIL import Image, ImageDraw
import finalize
work, pages = sys.argv[1], [int(x) for x in sys.argv[2:]]
thumbs = []
for n in pages:
    page = json.load(open(f"{work}/src/p{n:03d}.json", encoding="utf-8"))
    img = Image.open(f"{work}/img/p{n:03d}.png").convert("RGB")
    def walk(bs):
        for b in bs:
            if b["t"] == "fig":
                c = b.get("crop") or finalize.tight(img, b["area"], "p")
                t = img.crop(c); t.thumbnail((420, 300)); thumbs.append((f"p{n} {c}", t))
            if b["t"] == "box": walk(b["blocks"])
    walk(page["blocks"])
cols = 3; rows = (len(thumbs) + cols - 1) // cols
sheet = Image.new("RGB", (cols * 430, max(1, rows) * 325), "white"); d = ImageDraw.Draw(sheet)
for i, (lab, t) in enumerate(thumbs):
    x, y = (i % cols) * 430, (i // cols) * 325
    sheet.paste(t, (x + 5, y + 20)); d.rectangle([x + 4, y + 19, x + 6 + t.width, y + 21 + t.height], outline="red"); d.text((x + 5, y + 3), lab, fill="blue")
sheet.save(os.path.join(os.environ.get("BOOK_OUT", "."), "prev.png")); print(len(thumbs))
