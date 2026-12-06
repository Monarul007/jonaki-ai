"""Second pass: turn draft_pages.py's OCR lines into a rough page source, ready for proofreading.

It only guesses the layout: running head and page furniture dropped, lines joined into paragraphs,
numbered section lines made headings, bullet lines made lists, figure bands from figs/pNNN.json made
"fig" blocks (with a loose "area"), and a caption line put on the figure above it. Every page it writes
carries "draft": true; proofreading (see fixpage.py) removes that mark. It never overwrites a page
that is already in src/.

Usage:
  python -I -X utf8 tools/book/autodraft.py WORK_DIR --pages 1-16 --chapter 1
"""
import argparse, json, os, re, statistics

BN_DIGITS = "০১২৩৪৫৬৭৮৯"
SECTION = re.compile(r"^\s*([০-৯0-9]+)\s*[.।]\s*([০-৯0-9]+)(\s*[.।]\s*([০-৯0-9]+))?\s")
BULLET = re.compile(r"^\s*(•|●|০ |e |© |® |\* |- )")
LINE = re.compile(r"^\[(\d+),(\d+),(\d+),(\d+)\] (\d+) (.*)$")


# Letter shapes Tesseract keeps misreading in these books (pure OCR slips, not wording choices).
OCR_SLIPS = [("আ্যা", "অ্যা"), ("আ্য", "অ্য"), ("অন্দ", "অব্দ"), ("তেরি", "তৈরি"), ("শত্তি", "শক্তি"),
             ("বাধ্প", "বাষ্প"), ("বাষ্ণ", "বাষ্প"), ("ক্রুম", "ক্রম"), ("০C", "°C"),
             ("যন্দ্র", "যন্ত্র"), ("ন্দ্রণ", "ন্ত্রণ"), ("শক্তিসতর", "শক্তিস্তর"), ("তেজক্ষিয়", "তেজস্ক্রিয়"),
             ("তেজক্কিয়", "তেজস্ক্রিয়"), ("গুঁকোজ", "গ্লুকোজ"), ("স্হ", "স্থ"), ("অক্স্সাইড", "অক্সাইড"),
             ("অকস্সাইড", "অক্সাইড"), ("ত্রটি", "ত্রুটি"), ("TUPAC", "IUPAC"), ("পর্যায়ক্কমে", "পর্যায়ক্রমে"), ("এঁ ", "ঐ "), ("গ্রপ", "গ্রুপ"), ("শতক্তিসতর", "শক্তিস্তর"), ("শতক্তিস্তর", "শক্তিস্তর"), ("খণাত্মক", "ঋণাত্মক"), ("হ্য়", "হয়"), ("নিষ্কিয়", "নিষ্ক্রিয়"), ("হাস পা", "হ্রাস পা"), ("বদ্ধি", "বৃদ্ধি"), ("আসন্তি", "আসক্তি"), ("শঙ্তি", "শক্তি"), ("অক্সীাইড", "অক্সাইড"), ("অক্সীইড", "অক্সাইড"), ("শনাস্ত", "শনাক্ত"), ("যেমন-_", "যেমন–"), ("সমযোদজী", "সমযোজী"), ("পরির্বতন", "পরিবর্তন"), ("নিষ্ষিয়", "নিষ্ক্রিয়"), ("নিষ্ক্িয়", "নিষ্ক্রিয়"), ("অসক্সাইড", "অক্সাইড"), ("উভযমুখী", "উভমুখী"), ("ফ্লাক্কে", "ফ্লাস্কে"), ("যুক্তু", "যুক্ত"), ("ব্রিক্রিয়", "বিক্রিয়"), ("বাঝ্প", "বাষ্প"), ("পশ্চাৎ্মুখী", "পশ্চাৎমুখী"), ("সম্মুখবততী", "সম্মুখবর্তী"), ("সম্মুখবতী", "সম্মুখবর্তী"), ("হাস ক", "হ্রাস ক"), ("অস্সাইড", "অক্সাইড"), ("অসক্সিজেন", "অক্সিজেন"), ("তেতুল", "তেঁতুল"), ("সক্ষার", "ক্ষার"), ("দুষিত", "দূষিত"), ("যুত্ত", "যুক্ত"), ("অতিরিস্ত", "অতিরিক্ত"), ("দুষণ", "দূষণ"), ("দুষক", "দূষক"), ("যুক্তু", "যুক্ত"), ("ভূতাত্তিক", "ভূতাত্ত্বিক"), ("শত্ত ", "শক্ত "), ("চুর্ণ", "চূর্ণ"), ("বিচুর্ণ", "বিচূর্ণ"), ("ভষ্মীকরণ", "ভস্মীকরণ"), ("গলনাঙ্ক্কের", "গলনাঙ্কের"), ("গলনাঙ্ককের", "গলনাঙ্কের"), ("পরিত্যন্ত", "পরিত্যক্ত"), ("স্ফুটনাঙ্ড", "স্ফুটনাঙ্ক"), ("গলনাঙ্ড", "গলনাঙ্ক"), ("পারম্যাঙ্জানেট", "পারম্যাঙ্গানেট"), ("অসম্পৃন্ত", "অসম্পৃক্ত"), ("অসম্পৃষ্ত", "অসম্পৃক্ত"), ("বিষান্ত", "বিষাক্ত"), ("অ্যালড়িহাইড", "অ্যালডিহাইড"), ("হাইপোক্বোরাইট", "হাইপোক্লোরাইট"), ("সম্পৃষ্ত", "সম্পৃক্ত"), ("সম্পৃন্ত", "সম্পৃক্ত"), ("দীড়ি", "দাঁড়ি"), ("বীধা", "বাঁধা"), ("ভূ-তত্ত্রে", "ভূ-তত্ত্বে"), ("বিত্ঞান", "বিজ্ঞান"), ("সৃূত্র", "সূত্র"), ("পূর্ণাঙজ", "পূর্ণাঙ্গ"), ("যজ্ত্র", "যন্ত্র"), ("সৃক্ষ", "সূক্ষ্ম"), ("ভোত ", "ভৌত "), ("চেত্র", "(চিত্র"), ("উর্ধ্বসমুখী", "ঊর্ধ্বমুখী"), ("শ্রোডিঙ্জার", "শ্রোডিঞ্জার"), ("সূত্রুটি", "সূত্রটি"), ("ব্রম্মাণ্ড", "ব্রহ্মাণ্ড"), ("ব্রম্মান্ড", "ব্রহ্মাণ্ড"), ("ব্রন্মাণন্ড", "ব্রহ্মাণ্ড"), ("ব্রন্মাণ্ড", "ব্রহ্মাণ্ড"), ("তাত্তিক", "তাত্ত্বিক"), ("তেজক্কবিয়", "তেজস্ক্রিয়"), ("উদ্বাটন", "উদ্ঘাটন"), ("থিরে", "ঘিরে"), ("পার্থকো্যে", "পার্থক্যে"), ("আযাম্পিয়ার", "অ্যাম্পিয়ার"), ("ত্যাম্পিয়ার", "অ্যাম্পিয়ার"), ("অ্যাস্পিয়ার", "অ্যাম্পিয়ার"), ("খ্রুব", "ধ্রুব"), ("ইঞথ্চি", "ইঞ্চি"), ("সূক্ষন", "সূক্ষ্ম"), ("ক্কোয়্যার", "স্কোয়্যার"), ("ব্যালেঙ্গ", "ব্যালেন্স"), ("সেঙ্গর", "সেন্সর"), ("চিত্রুটি", "চিত্রটি"), ("নিষ্তি", "নিক্তি"), ("ধুবক", "ধ্রুবক"), ("নির্ভুূল", "নির্ভুল"), ("সুক্মন", "সূক্ষ্ম"), ("কিন্ছু", "কিন্তু"), ("চক্কেলার", "স্কেলার"), ("সুনির্দি্ট", "সুনির্দিষ্ট"), ("ক্কেলার", "স্কেলার"), ("ভেষ্টর", "ভেক্টর"), ("অভিক্রম", "অতিক্রম"), ("অভিক্রান্ত", "অতিক্রান্ত"), ("দ্রৃতি", "দ্রুতি"), ("খৃণাত্বক", "ঋণাত্মক"), ("সমত্ববরণ", "সমত্বরণ"), ("মাথধ্যাকর্ষণ", "মাধ্যাকর্ষণ"), ("ত্বরাশ্বিত", "ত্বরান্বিত"), ("উপাত্গুলো", "উপাত্তগুলো"), ("উপাতগুলো", "উপাত্তগুলো"), ("সুূক্ষন", "সূক্ষ্ম"), ("শস্তি", "শক্তি"), ("শতক্তি", "শক্তি"), ("ম্থিতি", "স্থিতি"), ("ঘ্বর্ষণ", "ঘর্ষণ"), ("লঝ্ধি", "লব্ধি"), ("লক্ধি", "লব্ধি"), ("সৌভাগ্যক্কমে", "সৌভাগ্যক্রমে"), ("রাজ্তা", "রাস্তা"), ("উল্লঙ্ব", "উল্লম্ব"), ("উল্ল্ব", "উল্লম্ব"), ("ভেষক্টর", "ভেক্টর"), ("চৌষ্বক", "চৌম্বক"), ("অব্সথা", "অবস্থা"), ("প্রক্বিয়া", "প্রক্রিয়া"), ("যন্ত্রুটি", "যন্ত্রটি"), ("সূত্ৰর", "সূত্র"), ("ক্ষতিগ্রসত", "ক্ষতিগ্রস্ত"), ("শ্লরিং", "স্প্রিং"), ("স্প্রিটা", "স্প্রিংটা"), ("স্রিংয়ের", "স্প্রিংয়ের"), ("শ্ল্রিং", "স্প্রিং"), ("সশ্প্রিং", "স্প্রিং"), ("ব্যাবহার", "ব্যবহার"), ("শতন্তি", "শক্তি"), ("শকস্তি", "শক্তি"), ("স্তস্তের", "স্তম্ভের"), ("স্তস্ত", "স্তম্ভ"), ("গতিতন্ত্ব", "গতিতত্ত্ব"), ("প্রশ্বীস", "প্রশ্বাস"), ("তরঙ্জ", "তরঙ্গ"), ("স্ল্রিং", "স্প্রিং"), ("শ্প্রিং", "স্প্রিং"), ("তরঙ্গা প্রবাহিত", "তরঙ্গ প্রবাহিত")]


def bn_number(text, chapter=None):
    """A section number is Bengali and starts with its chapter's number; Tesseract reads "৪" as "8"."""
    m = re.match(r"^\s*([0-9০-৯]+(?:\s*[.।]\s*[0-9০-৯]+)+)\s*", text)
    if not m:
        return text
    parts = re.split(r"\s*[.।]\s*", m.group(1).strip())
    parts = [p.replace("8", "৪").translate(str.maketrans("0123456789", BN_DIGITS)) for p in parts]
    if chapter:
        parts[0] = str(chapter).translate(str.maketrans("0123456789", BN_DIGITS))
    return ".".join(parts) + " " + text[m.end():]


def tidy(s):
    for a, b in OCR_SLIPS:
        s = s.replace(a, b)
    s = re.sub(r"(?<=[ঀ-৿])\s+[1|I]\s*(?=\s|$)", "।", s)   # danda read as 1 or |
    s = re.sub(r"(?<=[ঀ-৿\)])\s*[|৷]", "।", s)
    s = re.sub(r"(?<=°C)\s+1(?=\s|$)", "।", s)
    s = s.replace("৷", "।")
    s = re.sub(r"\s+", " ", s)
    s = re.sub(r" ([।,;:?])", r"\1", s)
    return s.strip()


def letters(s):
    return sum(1 for c in s if c.isalnum())


def read_lines(path):
    out = []
    for raw in open(path, encoding="utf-8"):
        m = LINE.match(raw.rstrip("\n"))
        if not m:
            continue
        x0, y0, x1, y1, conf = (int(m.group(i)) for i in range(1, 6))
        out.append({"box": [x0, y0, x1, y1], "conf": conf, "text": m.group(6)})
    return out


def inside(box, area, slack=10):
    x0, y0, x1, y1 = box
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    return area[0] - slack <= cx <= area[2] + slack and area[1] - slack <= cy <= area[3] + slack


def draft(work, n, chapter):
    name = f"p{n:03d}"
    lines = read_lines(os.path.join(work, "text", name + ".txt"))
    figs_path = os.path.join(work, "figs", name + ".json")
    figs = json.load(open(figs_path)) if os.path.exists(figs_path) else []
    # A confident text line at the edge of a figure band is body text the band swallowed: shrink the band.
    for f in figs:
        for ln in lines:
            x0, y0, x1, y1 = ln["box"]
            if ln["conf"] >= 80 and letters(ln["text"]) >= 8 and inside(ln["box"], f):
                if (y0 + y1) / 2 - f[1] < 110:
                    f[1] = y1 + 6
                elif f[3] - (y0 + y1) / 2 < 110 and not ln["text"].lstrip().startswith("চিত্র"):
                    f[3] = y0 - 6
    keep = []
    for ln in lines:
        x0, y0, x1, y1 = ln["box"]
        if y0 < 240:                      # running head
            continue
        if y0 > 2560 and ("ফর্মা" in ln["text"] or letters(ln["text"]) < 8):  # footer / page stamp
            continue
        if (y1 - y0) > 1.3 * (x1 - x0) or letters(ln["text"]) == 0:  # upright side stamp, stray marks
            continue
        if ln["conf"] < 50 and letters(ln["text"]) < 15:
            continue
        if any(inside(ln["box"], f) for f in figs):
            if not ln["text"].lstrip().startswith("চিত্র"):
                continue
        keep.append(ln)
    if not keep and not figs:
        return {"page": n, "chapter": chapter, "draft": True, "blocks": []}
    heights = [l["box"][3] - l["box"][1] for l in keep] or [55]
    h_med = statistics.median(heights)
    right = max((l["box"][2] for l in keep), default=1950)
    left = min((l["box"][0] for l in keep), default=220)
    items = [("line", l["box"][1], l) for l in keep] + [("fig", f[1], f) for f in figs]
    items.sort(key=lambda t: t[1])
    blocks, cur, prev = [], None, None

    def close():
        nonlocal cur
        if cur:
            if cur["t"] == "list":
                cur["items"] = [tidy(i) for i in cur["items"]]
            else:
                cur["text"] = tidy(cur["text"])
            blocks.append(cur)
        cur = None

    for kind, _, it in items:
        if kind == "fig":
            close()
            blocks.append({"t": "fig", "area": it, "caption": "", "w": round(min(1.0, (it[2] - it[0]) / (right - left)), 2)})
            prev = None
            continue
        x0, y0, x1, y1 = it["box"]
        text = it["text"].strip()
        if text.startswith("চিত্র") and letters(text) < 80:
            close()
            fig = next((b for b in reversed(blocks) if b["t"] == "fig" and not b["caption"]), None)
            if fig is not None:
                fig["caption"] = tidy(text)
            else:
                blocks.append({"t": "fig", "area": [left, max(0, y0 - 600), right, y0 - 10], "caption": tidy(text), "w": 0.8})
            prev = None
            continue
        m = SECTION.match(text)
        tall = (y1 - y0) > h_med * 1.25
        short = (x1 - x0) < (right - left) * 0.7
        if (m and len(text) < 90) or (tall and short):
            close()
            level = "h3" if (m and m.group(3)) or (not m) else "h2"
            blocks.append({"t": level, "text": bn_number(tidy(text), chapter)})
            prev = None
            continue
        b = BULLET.match(text)
        if b:
            body = text[b.end():]
            if cur is None or cur["t"] != "list":
                close()
                cur = {"t": "list", "items": []}
            cur["items"].append(body)
            prev = it
            continue
        new_par = (
            cur is None or prev is None
            or y0 - prev["box"][3] > h_med * 0.9
            or prev["box"][2] < right - 220
            or (cur["t"] == "list" and x0 < prev["box"][0] - 30)
        )
        if cur is not None and cur["t"] == "list" and not new_par:
            cur["items"][-1] += " " + text
        elif new_par:
            close()
            cur = {"t": "p", "text": text}
        else:
            cur["text"] += " " + text
        prev = it
    close()
    return {"page": n, "chapter": chapter, "draft": True, "blocks": blocks}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("work")
    ap.add_argument("--pages")
    ap.add_argument("--chapter", type=int)
    ap.add_argument("--retidy", action="store_true", help="only re-apply OCR_SLIPS to draft pages")
    a = ap.parse_args()
    if a.retidy:
        return retidy(a.work)
    first, _, last = a.pages.partition("-")
    os.makedirs(os.path.join(a.work, "src"), exist_ok=True)
    for n in range(int(first), int(last or first) + 1):
        out = os.path.join(a.work, "src", f"p{n:03d}.json")
        if os.path.exists(out):
            print(f"p{n:03d}: kept (already in src)")
            continue
        page = draft(a.work, n, a.chapter)
        with open(out, "w", encoding="utf-8") as f:
            f.write(dump(page))
        print(f"p{n:03d}: {len(page['blocks'])} blocks")


def dump(page):
    """One block per line, like the hand-made pages, so a page reads and diffs easily."""
    head = {k: v for k, v in page.items() if k != "blocks"}
    lines = [json.dumps(b, ensure_ascii=False) for b in page["blocks"]]
    start = json.dumps(head, ensure_ascii=False)[:-1] + ', "blocks": [\n'
    return start + ",\n".join(lines) + "\n]}\n"


def retidy(work):
    """Apply today's OCR_SLIPS to every page that is still a draft."""
    for name in sorted(os.listdir(os.path.join(work, "src"))):
        path = os.path.join(work, "src", name)
        page = json.load(open(path, encoding="utf-8"))
        if not page.get("draft"):
            continue
        def fix(v):
            if isinstance(v, dict):
                return {k: (fix(x) if k not in ("t", "kind", "area", "crop") else x) for k, x in v.items()}
            if isinstance(v, list):
                return [fix(x) for x in v]
            return tidy(v) if isinstance(v, str) else v
        page["blocks"] = fix(page["blocks"])
        for b in page["blocks"]:
            if b["t"] in ("h2", "h3"):
                b["text"] = bn_number(b["text"], page.get("chapter"))
        open(path, "w", encoding="utf-8").write(dump(page))


if __name__ == "__main__":
    main()
