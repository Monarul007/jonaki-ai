#!/usr/bin/env python3
"""
Builds the Jonaki AI knowledge pack from ShikkhaSathi study data.

The pack is side-loaded onto the phone (adb), never bundled in the APK and never
committed: every source folder is marked "personal study only, do not redistribute".

Usage:
  python tools/build_knowledge_pack.py --out knowledge.pack
  python tools/build_knowledge_pack.py --out knowledge.pack --stats
"""

import argparse
import gzip
import html
import json
import math
import os
import re
import sys
from collections import Counter, defaultdict

DATA = r"D:\ShikkhaSathi\data"

# The bdniyog.com scrape (185 job-exam papers) lives beside this project, not in the
# ShikkhaSathi folders. It is an optional fourth source: absent -> today's pack exactly.
BDNIYOG = os.environ.get("JONAKI_BDNIYOG") or r"D:\practice\litert-lm\bdniyog_scrape\data\exams"

CHUNK_MAX = 1100          # characters per passage
CHUNK_MIN = 40
# Per term (highest tf first). Was 64: with 18,903 passages a word like "ক্ষতি" (102 passages)
# lost its short exam questions to long prose with a higher count, so "সিএফসি কী ক্ষতি করে?" found
# its own past question under one word only and the two-word rule dropped it. Keeping every
# posting below MAX_DF_RATIO costs +0.26 MB gzipped.
MAX_POSTINGS = 100000
MAX_DF_RATIO = 0.22       # drop terms in more than this share of chunks

# Lines repeated across pages (site headers in the OCR exports, page rules).
NOISE_RE = re.compile(
    r"^(?:-{2,}|={2,}|\s*)$"
    r"|হাজারো\s*প্রতিযোগী"
    r"|নিয়মিত\s*আপডেট\s*পেতে"
    r"|Andriod\s*App|iOS\s*App|Live\s*Written"
    r"|ফেসবুক\s*পেজ|গ্রুপে\s*জয়েন"
    r"|^Subject\s*Code|^বিষয়\s*কোড|^সময়\s*[:：]|^বিষয়\s*[:：]",
    re.IGNORECASE,
)

BENGALI = re.compile(r"[\u0980-\u09FF]")
TOKEN = re.compile(r"[0-9A-Za-z\u0980-\u09FF]+")
# Bengali suffixes glued to a word: strip a few to widen matching.
SUFFIXES = ("গুলো", "গুলি", "দের", "কে", "ের", "ে", "টি", "রা", "তে", "ের", "য়")

STOP = set("""
a an the is are was were be been being of in on at to for from by with without and or not no
what which who whom whose when where why how does do did done can could should would will
the this that these those it its as if then than so such into over under about after before
""".split())

# Bengali function words: they appear in nearly every question and paper, so they match
# everything and match nothing. Dropping them is what makes the search precise.
STOP |= set("""
না কি কী কে কেন কত কোথায় কখন কোন কোনটি এবং বা ও এর এই সেই একটি একটা এক একই হয় হবে ছিল ছিলো
থেকে জন্য সাথে সাথে করে করা করেন করবেন বলে বলা যায় যাবে পাওয়া পাওয়া যায় থাকে থাকবে তবে কিন্তু
আর তার তারপর পরে আগে উপর নিচে মধ্যে সব সকল অনেক কিছু এটি তা এটা ওটা যার যাকে যেমন তেমন হলে যদি
""".split())


def norm(text):
    return re.sub(r"\s+", " ", text or "").strip()


_TAGS = re.compile(r"<[^>]+>")
_KEY_STRIP = re.compile(r"[\s\u200b-\u200f\"'“”‘’.,;:!?()\[\]{}—–\-।॥/\\]+")


def strip_html(text):
    """Plain text from the site's question/answer HTML fragments."""
    text = re.sub(r"<br\s*/?>", "\n", text or "", flags=re.I)
    text = re.sub(r"</(?:p|div|li|tr|h[1-6])>", " ", text, flags=re.I)
    return html.unescape(_TAGS.sub(" ", text))


def stem_key(text):
    """Cross-source identity of a question: digits folded, punctuation and spacing dropped.

    bdniyog and uttoron both carry the BCS 10th-50th preliminaries. Without this key the
    merged pack would hold the same question twice, once with an explanation and once
    without. The first source to add a stem wins, so the explained copy survives.
    """
    text = ascii_digits(norm(strip_html(text)).lower())
    return _KEY_STRIP.sub("", text)[:180]


# The packs mix Bengali and ASCII digits ("৩৫তম" vs "35th"). Indexing both forms as ASCII
# is what lets a Bengali numeral query find an English-numbered paper.
DIGITS = str.maketrans("০১২৩৪৫৬৭৮৯", "0123456789")


def ascii_digits(text):
    return text.translate(DIGITS)


def tokens(text):
    out = []
    for raw in TOKEN.findall(ascii_digits(text.lower())):
        if raw in STOP or len(raw) < 2:
            continue
        out.append(raw)
        # "35তম" -> also "35", so a question with only the number still matches the paper.
        m = re.match(r"^(\d+)\D+$", raw)
        if m:
            out.append(m.group(1))
        # Bengali: also index the stem so "পর্যায়ের" matches "পর্যায়"
        if BENGALI.match(raw):
            for suf in SUFFIXES:
                if len(raw) > len(suf) + 3 and raw.endswith(suf):
                    out.append(raw[: -len(suf)])
                    break
    return out


class Pack:
    def __init__(self):
        self.chunks = []
        self.sources = Counter()
        self.seen_keys = set()

    def add(self, source, title, text, key=None, meta=None):
        text = norm(text)
        if len(text) < CHUNK_MIN:
            return
        if key:
            if key in self.seen_keys:
                return
            self.seen_keys.add(key)
        chunk = {"s": source, "t": norm(title)[:160], "x": text[:CHUNK_MAX]}
        if meta:
            chunk["m"] = meta
        self.chunks.append(chunk)
        self.sources[source] += 1

    def claim(self, key):
        """Reserve a question's stem without dropping the passage.

        The existing sources must keep every passage (a question repeated across two papers
        belongs to both, and that is what they have always produced), but bdniyog's copy of
        the same question should be skipped later.
        """
        if key:
            self.seen_keys.add(key)


# ---------------------------------------------------------------- sources

def load_biddabari(pack):
    root = os.path.join(DATA, "personal-study", "biddabari")
    for name in sorted(os.listdir(root)):
        if not name.endswith(".json") or name == "index.json":
            continue
        path = os.path.join(root, name)
        try:
            doc = json.load(open(path, encoding="utf-8"))
        except Exception as e:
            print(f"  skip {name}: {e}")
            continue
        exam = doc.get("exam") or {}
        paper = exam.get("title") or name
        for q in doc.get("questions", []):
            opts = q.get("options") or []
            lines = [f"প্রশ্ন: {norm(q.get('question'))}"]
            if len(opts) == 4:
                lines.append("  ".join(f"{k}) {norm(v)}" for k, v in zip("কখগঘ", opts)))
            ans = q.get("answerText")
            if ans and q.get("correctIndex") is not None:
                lines.append(f"উত্তর: {norm(ans)}")
            pack.add("biddabari", paper, "\n".join(lines))
            pack.claim(stem_key(q.get("question")))


def load_uttoron(pack):
    root = os.path.join(DATA, "personal-study", "uttoron")
    for name in sorted(os.listdir(root)):
        if not name.endswith(".json") or name == "index.json":
            continue
        try:
            doc = json.load(open(os.path.join(root, name), encoding="utf-8"))
        except Exception as e:
            print(f"  skip {name}: {e}")
            continue
        exam = doc.get("exam") or {}
        paper = exam.get("title") or name
        for q in doc.get("questions", []):
            opts = q.get("options") or []
            lines = [f"প্রশ্ন: {norm(q.get('question'))}"]
            if len(opts) == 4:
                lines.append("  ".join(f"{k}) {norm(v)}" for k, v in zip("কখগঘ", opts)))
            idx = q.get("correctIndex")
            if isinstance(idx, int) and 0 <= idx < len(opts):
                lines.append(f"উত্তর: {norm(opts[idx])}")
            exp = norm(q.get("explanation"))
            if exp:
                lines.append(f"ব্যাখ্যা: {exp[:420]}")
            pack.add("uttoron", paper, "\n".join(lines))
            pack.claim(stem_key(q.get("question")))


LABELS = "কখগঘ"


def load_analysis(root):
    """id -> the site's analysis record (importance, difficulty, exam sources), from this scrape."""
    path = os.path.join(os.path.dirname(os.path.normpath(root)), "analysis.jsonl")
    out = {}
    if not os.path.isfile(path):
        return out
    with open(path, encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if not line:
                continue
            try:
                rec = json.loads(line)
            except ValueError:
                continue
            if rec.get("ok") and rec.get("analysis"):
                out[int(rec["id"])] = rec["analysis"]
    return out


_BN = str.maketrans("0123456789", "০১২৩৪৫৬৭৮৯")

# Of the site's analysis, only what was measured on THIS question is kept. Checked against the
# scrape (13,459 records): "total_exams" counts 1 real paper plus up to six "অনুরূপ প্রশ্ন"
# (similar-question) papers, so 12,061 questions asked once read "appeared in 7 exams"; the accuracy
# is a constant per difficulty band (medium 64%, easy 85%, hard 38%) with a fixed advice line; and
# 98.8% of questions carry the same "🔥 অতি গুরুত্বপূর্ণ হট টপিক" label. None of those tell a
# student anything true about the question in front of them, so they are left out.
REAL_MATCH = ("direct", "exact")


def bdn_meta(analysis):
    """The per-question facts shown under an answer: where THIS question was asked, and its band.

    `exams` lists the papers where the same question appeared (the site's "মূল পরীক্ষা" and
    "হুবহু পুনরাবৃত্তি" matches), `tot` is their count, `rep` = asked in more than one paper.
    """
    if not analysis:
        return None
    dif = analysis.get("difficulty") or {}
    exams = []
    for kind in REAL_MATCH:
        for s in analysis.get("exam_sources") or []:
            t = norm(s.get("title"))
            if s.get("match_type") == kind and t and t not in exams:
                exams.append(t)
    meta = {
        "dif": norm(dif.get("label")),
        "tot": str(len(exams)).translate(_BN) if exams else "",
        "rep": 1 if len(exams) > 1 else 0,
        "exams": exams[:6],
    }
    return {k: v for k, v in meta.items() if v not in (None, "", [])}


_Q = re.compile(r"^প্রশ্ন:\s*(.*?)(?:\s+ক\)\s|\s+উত্তর:|\s+ব্যাখ্যা:|$)", re.S)


def refacts(path, root):
    """Rewrites the facts of every bdniyog passage in an existing pack from the scrape's analysis.

    Passages and the search index are untouched (facts are not searched), so a pack copied off the
    phone can be corrected without the other source folders.
    """
    with gzip.open(path, "rb") as fh:
        doc = json.loads(fh.read().decode("utf-8"))
    analyses = load_analysis(root)
    by_stem = {}
    # The passage text is built from each question's own HTML (formulas included), so the key is
    # made the same way from the scrape's question list and mapped to the analysis by question id;
    # the analysis' plain "text" field differs for every LaTeX question.
    listing = os.path.join(os.path.dirname(os.path.normpath(root)), "all_questions.jsonl")
    if os.path.isfile(listing):
        with open(listing, encoding="utf-8") as fh:
            for line in fh:
                try:
                    q = json.loads(line)
                except ValueError:
                    continue
                a = analyses.get(int(q.get("id") or -1))
                text = norm(strip_html(q.get("question_text") or q.get("question_html")))
                if a and text:
                    by_stem.setdefault(stem_key(text), a)
    for a in analyses.values():
        if a.get("text"):
            by_stem.setdefault(stem_key(a["text"]), a)
    matched = cleared = 0
    for c in doc["chunks"]:
        if c.get("s") != "bdniyog":
            continue
        m = _Q.match(c.get("x", ""))
        a = by_stem.get(stem_key(m.group(1))) if m else None
        meta = bdn_meta(a)
        if meta:
            c["m"] = meta
            matched += 1
        elif "m" in c:
            del c["m"]
            cleared += 1
    # The index is rebuilt too, so a pack built with the old posting cap is brought up to date.
    kept, avgdl = build_index(doc["chunks"])
    doc["index"] = encode(kept)
    doc["avgdl"] = round(avgdl, 2)
    raw = json.dumps(doc, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    with gzip.open(path, "wb", compresslevel=9) as fh:
        fh.write(raw)
    print(f"refacts: {matched} passages with facts, {cleared} cleared, "
          f"{sum(1 for c in doc['chunks'] if c.get('m', {}).get('rep'))} asked in 2+ papers")


def load_bdniyog(pack, root, analyses=None):
    """The bdniyog.com scrape: every paper under <root>/<org>/<slug>.json.

    MCQs carry four labelled options and a key letter; written items carry a model answer
    instead. Both become passages, so the same corpus serves chat search and exam mode.
    Questions already present from uttoron/biddabari are skipped by stem key.
    """
    analyses = analyses or {}
    if not root or not os.path.isdir(root):
        return
    for org in sorted(os.listdir(root)):
        od = os.path.join(root, org)
        if not os.path.isdir(od):
            continue
        for name in sorted(os.listdir(od)):
            if not name.endswith(".json"):
                continue
            try:
                with open(os.path.join(od, name), encoding="utf-8") as fh:
                    doc = json.load(fh)
            except (OSError, ValueError) as e:
                print(f"  skip {org}/{name}: {e}")
                continue
            exam = doc.get("exam") or {}
            paper = norm(exam.get("title")) or name
            for q in doc.get("questions") or []:
                text = norm(strip_html(q.get("question_text") or q.get("question_html")))
                if not text:
                    continue
                opts = [norm(strip_html(o.get("text") or o.get("text_html")))
                        for o in (q.get("options") or [])]
                lines = [f"প্রশ্ন: {text}"]
                if len(opts) == 4:
                    lines.append("  ".join(f"{k}) {v}" for k, v in zip(LABELS, opts)))
                if q.get("is_written"):
                    answer = norm(strip_html(q.get("written_answer_html")))
                else:
                    correct = norm(q.get("correct_option"))
                    answer = opts[LABELS.index(correct)] if correct in LABELS and len(opts) == 4 else ""
                if answer:
                    lines.append(f"উত্তর: {answer}")
                exp = norm(strip_html(q.get("explanation_html")))
                if exp:
                    lines.append(f"ব্যাখ্যা: {exp[:420]}")
                try:
                    qid = int(q.get("id"))
                except (TypeError, ValueError):
                    qid = 0
                pack.add("bdniyog", paper, "\n".join(lines), key=stem_key(text),
                         meta=bdn_meta(analyses.get(qid)))


SUBJECT_BN = {
    "bangla": "বাংলা",
    "bangladesh_affairs": "বাংলাদেশ বিষয়াবলি",
    "english": "ইংরেজি",
    "general_science": "সাধারণ বিজ্ঞান",
    "international_affairs": "আন্তর্জাতিক বিষয়াবলি",
    "math": "গণিত",
}


def paper_title_bn(name):
    """`35th-bangla-ocr` -> `৩৫তম বিসিএস · বাংলা` (the file names are all Latin)."""
    m = re.match(r"(\d+)(?:st|nd|rd|th)-(.+?)(?:-ocr)?$", os.path.splitext(name)[0])
    if not m:
        return name
    num, subj = m.group(1), m.group(2)
    subject = SUBJECT_BN.get(subj, subj.replace("_", " "))
    return f"{ascii_digits(num)}তম বিসিএস · {subject}"


def load_bpsc(pack):
    root = os.path.join(DATA, "personal-study", "bpsc-written")
    for dirpath, _dirs, files in os.walk(root):
        for name in sorted(files):
            if not name.endswith(".txt"):
                continue
            path = os.path.join(dirpath, name)
            try:
                text = open(path, encoding="utf-8", errors="replace").read()
            except Exception as e:
                print(f"  skip {name}: {e}")
                continue
            paper = paper_title_bn(name)
            for page in re.split(r"=====\s*PAGE\s+\d+\s*=====", text):
                keep = [ln for ln in page.splitlines() if not NOISE_RE.search(ln.strip())]
                body = norm("\n".join(keep))
                if len(body) < 120:
                    continue
                for i in range(0, len(body), CHUNK_MAX):
                    pack.add("bpsc-written", paper, body[i : i + CHUNK_MAX])


def load_chemistry(pack):
    path = os.path.join(
        DATA, "personal-study", "nctb-chemistry-9-10", "ocr", "book.normalized.ascii.txt"
    )
    text = open(path, encoding="utf-8", errors="replace").read()
    for n, page in enumerate(re.split(r"=====\s*PAGE\s+\d+\s*=====", text), 1):
        keep = [ln for ln in page.splitlines() if not NOISE_RE.search(ln.strip())]
        body = norm("\n".join(keep))
        if len(body) < 120:
            continue
        for i in range(0, len(body), CHUNK_MAX):
            pack.add("nctb-chemistry", f"রসায়ন ৯-১০ · পৃষ্ঠা {n}", body[i : i + CHUNK_MAX])


# ---------------------------------------------------------------- index

def build_index(chunks):
    postings = defaultdict(list)
    # A passage's own subject words (title) count extra, so "35th BCS Bangla" prefers the
    # paper it names over an unrelated MCQ that happens to contain the word "বাংলা".
    for i, c in enumerate(chunks):
        body = Counter(tokens(c["x"]))
        head = Counter(tokens(c["t"]))
        for term, tf in body.items():
            postings[term].append((i, tf + head.get(term, 0) * 3))

    n = len(chunks)
    max_df = int(n * MAX_DF_RATIO)
    kept = {}
    for term, plist in postings.items():
        if len(plist) > max_df:
            continue
        plist.sort(key=lambda p: -p[1])
        kept[term] = plist[:MAX_POSTINGS]

    avgdl = sum(len(tokens(c["x"])) for c in chunks) / max(n, 1)
    return kept, avgdl


def encode(kept):
    """term -> "doc:tf,doc:tf" in base36, the most compact readable form."""
    out = {}
    for term, plist in kept.items():
        out[term] = ",".join(f"{d:x}:{tf:x}" for d, tf in plist)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="knowledge.pack")
    ap.add_argument("--bdniyog", default=BDNIYOG,
                    help="bdniyog scrape data/exams dir (empty string disables it)")
    ap.add_argument("--stats", action="store_true")
    ap.add_argument("--refacts", metavar="PACK",
                    help="only rewrite the question facts of an existing pack from the scrape's analysis")
    args = ap.parse_args()

    if args.refacts:
        refacts(args.refacts, args.bdniyog)
        return 0

    pack = Pack()
    for fn, label in (
        (load_biddabari, "biddabari"),
        (load_uttoron, "uttoron"),
        (load_bpsc, "bpsc-written"),
        (load_chemistry, "nctb-chemistry"),
    ):
        before = len(pack.chunks)
        fn(pack)
        print(f"{label:16} +{len(pack.chunks) - before:5} chunks")

    if args.bdniyog:
        before = len(pack.chunks)
        analyses = load_analysis(args.bdniyog)
        print(f"{'analysis':16} {len(analyses):5} records")
        load_bdniyog(pack, args.bdniyog, analyses)
        print(f"{'bdniyog':16} +{len(pack.chunks) - before:5} chunks")

    # Identical passages (papers re-scraped, repeated headers) carry no extra value.
    seen, unique = set(), []
    for c in pack.chunks:
        key = (c["s"], c["x"][:200])
        if key in seen:
            continue
        seen.add(key)
        unique.append(c)
    print(f"deduped {len(pack.chunks) - len(unique)} duplicate chunks")
    pack.chunks = unique

    kept, avgdl = build_index(pack.chunks)
    index = encode(kept)
    doc = {
        "version": 1,
        "avgdl": round(avgdl, 2),
        "n": len(pack.chunks),
        "sources": sorted({c["s"] for c in pack.chunks}),
        "chunks": pack.chunks,
        "index": index,
    }
    raw = json.dumps(doc, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    with gzip.open(args.out, "wb", compresslevel=9) as f:
        f.write(raw)

    text_bytes = sum(len(c["x"]) for c in pack.chunks)
    print()
    print(f"chunks   {len(pack.chunks)}")
    print(f"facts    {sum(1 for c in pack.chunks if c.get('m'))}")
    print(f"terms    {len(index)}")
    print(f"postings {sum(len(v) for v in index.values())}")
    print(f"text     {text_bytes / 1e6:.2f} M chars")
    print(f"json     {len(raw) / 1e6:.2f} MB")
    print(f"pack     {os.path.getsize(args.out) / 1e6:.2f} MB  -> {args.out}")
    if args.stats:
        for s in doc["sources"]:
            print(f"  {s:16} {pack.sources[s]:5} chunks")


if __name__ == "__main__":
    sys.exit(main())
