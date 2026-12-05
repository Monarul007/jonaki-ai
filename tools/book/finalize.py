"""Turn proofread page sources into the book files the app ships.

Input (in the work folder, outside the repo):
  src/pNNN.json      a proofread page; figure blocks carry "crop": [x0, y0, x1, y1] in pixels of
                     img/pNNN.png (300 dpi), instead of "src" -- or "area": a loose box around the
                     picture (no body text inside), which is tightened to the drawn marks
  img/pNNN.png       the page pictures made by draft_pages.py
  chapters.json      the book's chapters: [{"n", "title", "titleEn", "pages": [first, last], "ready"}]

Output (in the app):  explainer/src/main/assets/books/<book>/
  book.json          chapters + topics (every h2/h3 heading, in page order)
  pages/pNNN.json    the page, with figures as "fig/pNNN_K.webp"
  fig/pNNN_K.webp    the cropped figures, at most 1000 px wide

Checks: each page says the right page and chapter, every block type is known, every crop lies inside
its page. Anything wrong stops the run with the page named; nothing half-written is left behind.

Usage:
  python -I tools/book/finalize.py WORK_DIR BOOK_ID [--contact SHEET.png]
"""
import argparse, json, os, shutil, sys, tempfile

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "..", "explainer", "src", "main", "assets", "books")
BLOCKS = {"h1", "h2", "h3", "p", "list", "ol", "box", "fig", "table", "eq"}
MAX_W = 1000


def fail(msg):
    sys.exit("finalize: " + msg)


def tight(img, area, where, margin=14):
    """The smallest box inside `area` that holds every drawn mark, plus a margin.

    `area` is a loose box drawn around one picture: it may take in white space but no body text.
    Light pink (the book's box borders and bands) does not count as a mark.
    """
    x0, y0, x1, y1 = area
    if not (0 <= x0 < x1 <= img.width and 0 <= y0 < y1 <= img.height):
        fail(f"{where}: area {area} is outside the page ({img.width}x{img.height})")
    px = img.crop((x0, y0, x1, y1)).load()
    w, h = x1 - x0, y1 - y0
    rows, cols = [0] * h, [0] * w
    for y in range(h):
        for x in range(w):
            r, g, b = px[x, y]
            gray = (r + g + b) / 3
            pink = r - g > 25 and b - g > 10 and gray > 150
            if gray < 215 and not pink:
                rows[y] += 1
                cols[x] += 1
    ys = [i for i, n in enumerate(rows) if n >= 3]
    xs = [i for i, n in enumerate(cols) if n >= 3]
    if not ys or not xs:
        fail(f"{where}: area {area} holds no picture")
    return [max(x0, x0 + xs[0] - margin), max(y0, y0 + ys[0] - margin),
            min(x1, x0 + xs[-1] + margin + 1), min(y1, y0 + ys[-1] + margin + 1)]


def walk(blocks, where, fn):
    for i, b in enumerate(blocks):
        t = b.get("t")
        if t not in BLOCKS:
            fail(f"{where} block {i + 1}: unknown type {t!r}")
        fn(b, f"{where} block {i + 1}")
        if t == "box":
            walk(b.get("blocks", []), f"{where} box {i + 1}", fn)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("work")
    ap.add_argument("book")
    ap.add_argument("--contact", help="also save every figure on one sheet, to check the crops by eye")
    ap.add_argument("--partial", action="store_true", help="while proofreading: allow missing pages (not for shipping)")
    a = ap.parse_args()
    chapters = json.load(open(os.path.join(a.work, "chapters.json"), encoding="utf-8-sig"))
    out_tmp = tempfile.mkdtemp(prefix="book_")
    os.makedirs(os.path.join(out_tmp, "pages"))
    os.makedirs(os.path.join(out_tmp, "fig"))
    figs_made = []
    book_chapters = []
    for ch in chapters:
        first, last = ch["pages"]
        topics = []
        ready = bool(ch.get("ready"))
        for n in range(first, last + 1):
            src = os.path.join(a.work, "src", f"p{n:03d}.json")
            if not os.path.exists(src):
                if ready and not a.partial:
                    fail(f"chapter {ch['n']} is marked ready but page {n} has no source")
                continue
            where = f"p{n:03d}"
            page = json.load(open(src, encoding="utf-8-sig"))
            if page.get("page") != n:
                fail(f"{where}: says page {page.get('page')}")
            if page.pop("draft", False):
                if ready and not a.partial:
                    fail(f"{where}: still a draft (chapter {ch['n']} is marked ready)")
                continue
            if page.get("chapter") != ch["n"]:
                fail(f"{where}: says chapter {page.get('chapter')}, expected {ch['n']}")
            img_path = os.path.join(a.work, "img", f"p{n:03d}.png")
            img = Image.open(img_path).convert("RGB")
            counter = [0]

            def fix(b, w):
                if b["t"] == "fig":
                    crop = b.pop("crop", None)
                    area = b.pop("area", None)
                    if crop is None and area is not None:
                        crop = tight(img, area, w)
                    if crop is None:
                        fail(f"{w}: a figure needs 'crop' or 'area'")
                    x0, y0, x1, y1 = crop
                    if not (0 <= x0 < x1 <= img.width and 0 <= y0 < y1 <= img.height):
                        fail(f"{w}: crop {crop} is outside the page ({img.width}x{img.height})")
                    counter[0] += 1
                    name = f"p{n:03d}_{counter[0]}.webp"
                    pic = img.crop((x0, y0, x1, y1))
                    if pic.width > MAX_W:
                        pic = pic.resize((MAX_W, round(pic.height * MAX_W / pic.width)), Image.LANCZOS)
                    pic.save(os.path.join(out_tmp, "fig", name), "WEBP", quality=82, method=6)
                    figs_made.append((name, pic))
                    b["src"] = "fig/" + name

            walk(page["blocks"], where, fix)
            # top-level headings become the chapter's topics (h2 = section, h3 = sub-section)
            for i, b in enumerate(page["blocks"]):
                if b["t"] in ("h2", "h3"):
                    topics.append({"title": b["text"], "page": n, "block": i, "level": 1 if b["t"] == "h2" else 2})
            with open(os.path.join(out_tmp, "pages", f"p{n:03d}.json"), "w", encoding="utf-8") as f:
                json.dump(page, f, ensure_ascii=False, separators=(",", ":"))
        book_chapters.append({
            "n": ch["n"], "title": ch["title"], "titleEn": ch.get("titleEn", ""),
            "pages": [first, last], "ready": ready, "topics": topics,
        })
    book = {"version": 1, "id": a.book, "chapters": book_chapters}
    with open(os.path.join(out_tmp, "book.json"), "w", encoding="utf-8") as f:
        json.dump(book, f, ensure_ascii=False, indent=1)
    dest = os.path.join(ASSETS, a.book)
    keep = {"cover.webp"}
    os.makedirs(dest, exist_ok=True)
    for sub in ("pages", "fig"):
        shutil.rmtree(os.path.join(dest, sub), ignore_errors=True)
    for name in os.listdir(out_tmp):
        shutil.move(os.path.join(out_tmp, name), os.path.join(dest, name))
    shutil.rmtree(out_tmp, ignore_errors=True)
    if a.contact and figs_made:
        thumbs = []
        for name, pic in figs_made:
            t = pic.copy()
            t.thumbnail((360, 260))
            thumbs.append(t)
        cols = 4
        rows = (len(thumbs) + cols - 1) // cols
        sheet = Image.new("RGB", (cols * 370, rows * 270), "white")
        for i, t in enumerate(thumbs):
            sheet.paste(t, ((i % cols) * 370 + 5, (i // cols) * 270 + 5))
        sheet.save(a.contact)
    total = sum(os.path.getsize(os.path.join(dp, f)) for dp, _, fs in os.walk(dest) for f in fs if f not in keep)
    print(f"{a.book}: {len(book_chapters)} chapters, {sum(len(c['topics']) for c in book_chapters)} topics, "
          f"{len(figs_made)} figures, {total / 1e6:.2f} MB")


if __name__ == "__main__":
    main()
