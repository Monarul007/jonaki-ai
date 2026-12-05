"""First pass over a scanned/outlined textbook PDF: page pictures, rough text, figure crops.

The NCTB PDFs carry no text layer (the letters are drawn as shapes), so every page is read from a
picture. Tesseract reads printed Bengali prose well but garbles formulas ("KMnO4" -> "104110"), so
this only makes a DRAFT. A person (or Claude, looking at the page picture) then writes the clean page
file in `books/<id>/pages/pNNN.json`; see BOOK-FORMAT.md. Nothing here is shipped as-is.

Usage:
  python -I tools/book/draft_pages.py BOOK.pdf WORK_DIR --pages 22-63 [--offset 5]

Writes into WORK_DIR (keep it outside the repo):
  img/pNNN.png      the page at 300 dpi (NNN = printed page number)
  view/pNNN.png     the same page small, for proofreading by eye
  text/pNNN.txt     Tesseract's text, line by line, with [x0,y0,x1,y1] boxes (300 dpi pixels)
  figs/pNNN_K.png   candidate figure crops (regions with ink but no text lines), with their boxes
                    in figs/pNNN.json
"""
import argparse, csv, json, os, subprocess, sys

import numpy as np
import pymupdf
from PIL import Image

TESS = r"C:\Program Files\Tesseract-OCR\tesseract.exe"
TESSDATA = os.path.join(os.path.expanduser("~"), "tessdata")
DPI = 300


def page_range(spec):
    a, _, b = spec.partition("-")
    return range(int(a), int(b or a) + 1)


def ocr_lines(png):
    """Tesseract TSV -> list of (box, text, conf) per printed line."""
    out = subprocess.run(
        [TESS, png, "stdout", "--tessdata-dir", TESSDATA, "-l", "ben+eng", "--psm", "3", "tsv"],
        capture_output=True, check=True,
    ).stdout.decode("utf-8")
    rows = list(csv.DictReader(out.splitlines(), delimiter="\t", quoting=csv.QUOTE_NONE))
    lines = {}
    for r in rows:
        if r["level"] != "5" or not r["text"].strip():
            continue
        key = (r["block_num"], r["par_num"], r["line_num"])
        x, y, w, h = (int(r[k]) for k in ("left", "top", "width", "height"))
        e = lines.setdefault(key, {"box": [x, y, x + w, y + h], "words": [], "conf": []})
        b = e["box"]
        e["box"] = [min(b[0], x), min(b[1], y), max(b[2], x + w), max(b[3], y + h)]
        e["words"].append(r["text"])
        e["conf"].append(float(r["conf"]))
    res = []
    for e in lines.values():
        conf = sum(e["conf"]) / len(e["conf"])
        res.append((e["box"], " ".join(e["words"]), conf))
    res.sort(key=lambda t: (t[0][1], t[0][0]))
    return res


def figure_boxes(rgb, lines):
    """Bands of the page with coloured or dark ink and no confident text line in them."""
    h, w, _ = rgb.shape
    ink = (rgb.min(axis=2) < 215)  # anything not near-white, pale fills included
    text = np.zeros((h, w), bool)
    for box, txt, conf in lines:
        if conf >= 55 and len(txt) >= 3:
            x0, y0, x1, y1 = box
            text[max(0, y0 - 8):y1 + 8, max(0, x0 - 8):x1 + 8] = True
    # Running head (top band) and the vertical year stamp at the outer edge are page furniture.
    top, bottom = int(h * 0.075), int(h * 0.97)
    rows = (ink & ~text)[:, int(w * 0.06):int(w * 0.94)].mean(axis=1)
    rows[:top] = 0
    rows[bottom:] = 0
    hot = rows > 0.012
    bands, start = [], None
    for y in range(h):
        if hot[y] and start is None:
            start = y
        if (not hot[y] or y == h - 1) and start is not None:
            if y - start > 60:
                bands.append((start, y))
            start = None
    # merge bands separated by small gaps (a drawing with white space inside it)
    merged = []
    for b in bands:
        if merged and b[0] - merged[-1][1] < 45:
            merged[-1] = (merged[-1][0], b[1])
        else:
            merged.append(b)
    boxes = []
    for y0, y1 in merged:
        if y1 - y0 < 120:
            continue
        cols = (ink & ~text)[y0:y1].mean(axis=0)
        xs = np.where(cols > 0.02)[0]
        xs = xs[(xs > w * 0.05) & (xs < w * 0.95)]
        if len(xs) < 40:
            continue
        boxes.append([int(xs[0]) - 10, y0 - 10, int(xs[-1]) + 10, y1 + 10])
    return boxes


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("pdf")
    ap.add_argument("work")
    ap.add_argument("--pages", required=True, help="printed page numbers, e.g. 17-58")
    ap.add_argument("--offset", type=int, default=5, help="PDF page index = printed page + offset")
    a = ap.parse_args()
    for sub in ("img", "view", "text", "figs"):
        os.makedirs(os.path.join(a.work, sub), exist_ok=True)
    doc = pymupdf.open(a.pdf)
    for n in page_range(a.pages):
        name = f"p{n:03d}"
        png = os.path.join(a.work, "img", name + ".png")
        if not os.path.exists(png):
            doc[n + a.offset - 1].get_pixmap(dpi=DPI).save(png)
        img = Image.open(png).convert("RGB")
        img.resize((img.width // 3, img.height // 3)).save(os.path.join(a.work, "view", name + ".png"))
        lines = ocr_lines(png)
        with open(os.path.join(a.work, "text", name + ".txt"), "w", encoding="utf-8") as f:
            for box, txt, conf in lines:
                f.write(f"[{box[0]},{box[1]},{box[2]},{box[3]}] {conf:.0f} {txt}\n")
        rgb = np.asarray(img)
        figs = figure_boxes(rgb, lines)
        for k, b in enumerate(figs, 1):
            img.crop(tuple(b)).save(os.path.join(a.work, "figs", f"{name}_{k}.png"))
        with open(os.path.join(a.work, "figs", name + ".json"), "w", encoding="utf-8") as f:
            json.dump(figs, f)
        print(name, len(lines), "lines,", len(figs), "figure(s)", flush=True)


if __name__ == "__main__":
    sys.exit(main())
