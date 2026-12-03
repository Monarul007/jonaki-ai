#!/usr/bin/env python3
"""
Builds the Android app's exam pack from the ShikkhaSathi study folders.

The knowledge pack is prose: each MCQ becomes a paragraph ("প্রশ্ন: … ক) … উত্তর: …") so it can
be searched. Exam mode needs the same questions as *structure* - four options, which one is
right, and the subject - so this writes a second, separate pack.

Like knowledge.pack it is built locally and never shipped in the repository, because every
source folder is marked "personal study only, do not redistribute".

Usage:
  python tools/build_exam_pack.py
  python tools/build_exam_pack.py --out app/src/main/assets/exam.pack --stats
"""

import argparse
import gzip
import html
import json
import os
import re
import sys
import unicodedata

DATA = r"D:\ShikkhaSathi\data"
HERE = os.path.dirname(os.path.abspath(__file__))
DEFAULT_OUT = os.path.join(HERE, "..", "app", "src", "main", "assets", "exam.pack")

# The bdniyog.com scrape (185 papers: BCS, NTRCA, primary teacher, ministries, banks) is an
# optional extra source. Absent -> the pack is exactly what it was before.
BDNIYOG = os.environ.get("JONAKI_BDNIYOG") or r"D:\practice\litert-lm\bdniyog_scrape\data\exams"

# The study files record whether a paper deducts marks (negativeMarking) but not how long it
# runs. These are the conventional times for each examination, not scraped values.
MINUTES = {"NTRCA": 60, "BCS": 120}
DEFAULT_MINUTES = 60

CATEGORY = {"NTRCA": "ntrca", "BCS": "bcs"}

# bdniyog's org slugs -> the categories the app shows. Everything that is not BCS, NTRCA or
# a primary-teacher paper is a ministry/directorate/bank job, shown together as "govt".
ORG_CATEGORY = {"bcs": "bcs", "ntrca": "ntrca", "mopme": "primary"}
BDN_CATEGORY = "govt"
BDN_MINUTES = {"bcs": 120, "ntrca": 60, "primary": 80}
BDN_NEGATIVE = {"bcs": 0.5, "primary": 0.25}

BENGALI = re.compile(r"[\u0980-\u09FF]")

_TAGS = re.compile(r"<[^>]+>")
_KEY_STRIP = re.compile(r"[\s\u200b-\u200f\"'“”‘’.,;:!?()\[\]{}—–\-।॥/\\]+")
_LABELS = "কখগঘ"

# Page furniture that the source site's scraper left inside a handful of explanations: the
# academy's promo block, then its analytics and Cloudflare bootstrapping as literal script text.
# Rendered in review mode it is a ~6 KB wall of JavaScript under the answer, so it is cut out.
JUNK = re.compile(
    r"(?:উত্তরণ\s*Book Package|Book Package\s*প্রিলি|Help Branch List|Explore BPSC"
    r"|window\.dataLayer|gtag\(|window\.fbq|cdn-cgi|MathJax\.Hub|\$\(document\)\.ready"
    r"|Copyright\s*©|Concord Tower|Helpline:)",
    re.I,
)


def clean_text(text):
    """Cut scraped page furniture off an explanation."""
    text = norm(text)
    if not text:
        return ""
    cut = JUNK.search(text)
    if cut:
        text = text[: cut.start()]
    return norm(text).rstrip(" ,;:`-*/\\")


def norm(text):
    return re.sub(r"\s+", " ", text or "").strip()


_DIGITS = str.maketrans("০১২৩৪৫৬৭৮৯", "0123456789")


def strip_html(text):
    """Plain text from the site's question/answer HTML fragments."""
    text = re.sub(r"<br\s*/?>", "\n", text or "", flags=re.I)
    text = re.sub(r"</(?:p|div|li|tr|h[1-6])>", " ", text, flags=re.I)
    return html.unescape(_TAGS.sub(" ", text))


def stem_key(text):
    """Cross-source identity of a question (see build_knowledge_pack.stem_key).

    uttoron and bdniyog both carry the BCS preliminaries; the keyed stem is what lets the
    bdniyog questions that already exist be dropped instead of duplicated.
    """
    text = norm(strip_html(text)).translate(_DIGITS).lower()
    return _KEY_STRIP.sub("", text)[:180]


def year_of(date):
    match = re.search(r"(19|20)\d{2}", str(date or ""))
    return int(match.group()) if match else None


def minutes_for(group, count):
    """A paper's running time. NTRCA and BCS have fixed real durations; anything else gets
    a minute per question, which is close to how these tests are set."""
    fixed = MINUTES.get(group)
    if fixed:
        return fixed
    return max(30, min(180, count))


def negative_for(doc):
    """The paper's own rule when it states one, else 0.5 for BCS (the real deduction), else 0."""
    exam = doc.get("exam") or {}
    if exam.get("negativeMarking") is True:
        return 0.5 if (exam.get("group") or "").upper() == "BCS" else 0.25
    if exam.get("negativeMarking") is False:
        return 0.0
    return 0.5 if (exam.get("group") or "").upper() == "BCS" else 0.0


def clean(question):
    """One question in the app's shape, or None when the item cannot be answered."""
    options = question.get("options") or []
    answer = question.get("correctIndex")
    text = norm(question.get("question"))
    if len(options) != 4 or not isinstance(answer, int) or not 0 <= answer < 4:
        return None
    if not text or any(not norm(o) for o in options):
        return None
    return {
        "n": question.get("number"),
        "subject": norm(question.get("subject")) or ("সাধারণ" if BENGALI.search(text) else "General"),
        "text": text,
        "options": [norm(o) for o in options],
        "answer": answer,
        "explain": clean_text(question.get("explanation")) or None,
    }


def load_papers(root, group):
    """Every paper under one study folder, as app-ready structure."""
    out = []
    if not os.path.isdir(root):
        return out
    for name in sorted(os.listdir(root)):
        if not name.endswith(".json") or name == "index.json":
            continue
        try:
            with open(os.path.join(root, name), encoding="utf-8") as fh:
                doc = json.load(fh)
        except (OSError, ValueError) as e:
            print(f"  skip {name}: {e}")
            continue
        exam = doc.get("exam") or {}
        questions = [q for q in (clean(item) for item in doc.get("questions") or []) if q]
        if len(questions) < 5:
            continue
        for i, q in enumerate(questions, 1):
            q["n"] = i
        subjects = {}
        for q in questions:
            subjects[q["subject"]] = subjects.get(q["subject"], 0) + 1
        title = norm(exam.get("title")) or name
        out.append({
            "id": norm(exam.get("id")) or os.path.splitext(name)[0],
            "title": title,
            "titleBn": norm(exam.get("titleBn")) or title,
            "category": CATEGORY.get(group, "other"),
            "group": group,
            "year": exam.get("year"),
            "date": exam.get("date"),
            "organization": group,
            "code": group,
            "grade": "",
            "kind": "mcq",
            "source_file": os.path.splitext(name)[0],
            "durationMinutes": minutes_for(group, len(questions)),
            "negative": negative_for(doc),
            "subjects": [{"name": k, "count": v} for k, v in subjects.items()],
            "questions": questions,
        })
    out.sort(key=lambda p: (-(p.get("year") or 0), p["title"]))
    return out


def load_bdniyog_papers(root, seen_stems):
    """Every answerable MCQ in the scrape, minus the ones the earlier sources already carry.

    A paper is skipped whole when most of it is already present (the uttoron/biddabari BCS
    overlap); a paper with a minority of duplicates keeps only its new questions. The counts
    are printed so the merge can be judged rather than trusted.
    """
    out = []
    if not root or not os.path.isdir(root):
        return out
    skipped, dropped = 0, 0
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
            title = norm(exam.get("title")) or name
            slug = norm(exam.get("slug")) or os.path.splitext(name)[0]
            # The BCS papers are filed under several org slugs (bcs, bpsc), so the title and
            # slug are the reliable signal, not the folder.
            if org in ORG_CATEGORY:
                category = ORG_CATEGORY[org]
            elif "bcs" in slug.lower() or "বিসিএস" in title:
                category = "bcs"
            else:
                category = BDN_CATEGORY
            fresh, overlap, local = [], 0, set()
            for q in doc.get("questions") or []:
                item = clean_bdniyog(q)
                if not item:
                    continue
                key = stem_key(item["text"])
                if key in seen_stems or key in local:
                    overlap += 1
                else:
                    local.add(key)
                    fresh.append((key, item))
            total = len(fresh) + overlap
            if not total:
                continue
            if overlap and overlap * 5 >= total * 3:   # 60% or more already present
                skipped += 1
                continue
            dropped += overlap
            if len(fresh) < 5:
                continue
            for key, _item in fresh:
                seen_stems.add(key)
            items = [item for _key, item in fresh]
            for i, q in enumerate(items, 1):
                q["n"] = i
            subjects = {}
            for q in items:
                subjects[q["subject"]] = subjects.get(q["subject"], 0) + 1
            count = len(items)
            out.append({
                "id": f"bdn-{org}-{slug}",
                "title": title,
                "titleBn": title,
                "category": category,
                "group": category.upper(),
                "year": year_of(exam.get("date")),
                "date": exam.get("date"),
                "organization": norm(exam.get("org_name")) or org,
                "code": org.upper(),
                "grade": norm(exam.get("grade")),
                "kind": norm(exam.get("type")) or "mcq",
                "source_file": slug,
                "durationMinutes": BDN_MINUTES.get(category) or max(30, min(180, count)),
                "negative": BDN_NEGATIVE.get(category, 0.0),
                "subjects": [{"name": k, "count": v} for k, v in subjects.items()],
                "questions": items,
            })
    print(f"  bdniyog: {len(out)} papers kept, {skipped} skipped as duplicates, "
          f"{dropped} duplicate questions dropped")
    return out


def clean_bdniyog(question):
    """One scraped MCQ in the app's shape, or None when it cannot be answered."""
    if question.get("is_written"):
        return None
    options = [norm(strip_html(o.get("text") or o.get("text_html")))
               for o in (question.get("options") or [])]
    if len(options) != 4 or any(not o for o in options):
        return None
    correct = norm(question.get("correct_option"))
    if correct not in _LABELS:
        return None
    text = norm(strip_html(question.get("question_text") or question.get("question_html")))
    if not text:
        return None
    subject = norm(question.get("subject_name")) or ("সাধারণ" if BENGALI.search(text) else "General")
    return {
        "subject": subject,
        "text": text,
        "options": options,
        "answer": _LABELS.index(correct),
        "explain": clean_text(strip_html(question.get("explanation_html"))) or None,
    }


def disambiguate(papers):
    """Two files can carry the same title - the 48th BCS is split into general, medical and
    dental parts, all titled "48th BCS". In a list that reads as the same exam three times,
    so the differing tail of the file name is appended to each repeated title."""
    counts = {}
    for p in papers:
        counts[p["title"]] = counts.get(p["title"], 0) + 1
    for p in papers:
        if counts[p["title"]] < 2:
            continue
        tail = re.sub(r"^.*?(?:bcs|ntrca)[-_]*", "", p["source_file"], flags=re.I)
        tail = re.sub(r"^(?:\d+(?:st|nd|rd|th)?[-_]?)?", "", tail, flags=re.I)
        tail = norm(tail.replace("-", " ").replace("_", " "))
        if not tail:
            continue
        label = tail.title() if tail.isascii() else tail
        p["title"] = f"{p['title']} - {label}"
        if p["titleBn"] == p["title"].split(" - ")[0]:
            p["titleBn"] = f"{p['titleBn']} - {label}"


# The same subject under two spellings splits the browser's subject filter in half: uttoron says
# "বাংলাদেশ বিষয়াবলী", bdniyog "বাংলাদেশ বিষয়াবস্তু". One name per subject, the commoner one.
SUBJECT_ALIASES = {
    "বাংলাদেশ বিষয়াবস্তু": "বাংলাদেশ বিষয়াবলী",
    "আন্তর্জাতিক বিষয়াবস্তু": "আন্তর্জাতিক বিষয়াবলী",
    "Bangla": "বাংলা",
}
SUBJECT_ALIASES = {unicodedata.normalize("NFC", k): unicodedata.normalize("NFC", v) for k, v in SUBJECT_ALIASES.items()}

# Organisations filed under another body's code. The 18th BCS sits under BPSC (who set it) on the
# site; for a student it is a BCS paper like every other one.
_BN_DIGITS = "০১২৩৪৫৬৭৮৯"


def _ordinal(n):
    n = int(n)
    if 10 <= n % 100 <= 20:
        return f"{n}th"
    return f"{n}{ {1: 'st', 2: 'nd', 3: 'rd'}.get(n % 10, 'th') }".replace(" ", "")


# Download-page wording left in the coaching site's titles: "… প্রশ্ন সমাধান পড়ুন ও PDF ডাউনলোড করুন।"
_TITLE_JUNK = re.compile(r"\s*(?:পড়ুন\s*ও\s*)?(?:PDF|পিডিএফ)(?:\s*ডাউনলোড(?:\s*করুন)?)?\s*[।.]?", re.I)


_MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]


def _fix_title(title):
    # "11st BCS", "12nd BCS", "13rd BCS": English ordinals built by rule, wrong for 11-13.
    title = re.sub(r"\b(\d+)(st|nd|rd|th)\b", lambda m: _ordinal(m.group(1)), title)
    title = _TITLE_JUNK.sub(" ", title)
    title = re.sub(r"\s+সালের\s+প্রশ্ন", " প্রশ্ন", title)
    return norm(title).rstrip(" -–")


def _title_year(*texts):
    """A plausible exam year written in a title or file name ("২০১৪", "-2014-"), else None."""
    for text in texts:
        t = (text or "").translate(_DIGITS)
        for m in re.finditer(r"(?<!\d)(19[89]\d|20[0-3]\d)(?!\d)", t):
            return int(m.group(1))
    return None


def polish(papers):
    """Fixes that make the archive read right, applied to built and re-packed papers alike.

    Measured on the 1.0.32 pack: 81 of 217 papers had no year (every uttoron BCS and biddabari
    NTRCA paper), so the browser's year filter could never show them; the NTRCA papers carried the
    scrape day (2025-06-25) as their exam date; "11st/12nd/13rd BCS" titles; one "১০১৪" for 2014;
    two spellings of the same subject; 23 questions repeated inside their own paper.
    """
    fixed = {"titles": 0, "years": 0, "dates": 0, "subjects": 0, "dups": 0, "codes": 0}
    for p in papers:
        for k in ("title", "titleBn"):
            new = _fix_title(p.get(k) or "")
            if new != p.get(k):
                p[k] = new
                fixed["titles"] += 1
        # The 10th NTRCA was held in 2014; its title says "১০১৪".
        if "১০১৪" in p.get("titleBn", "") and "2014" in p["id"]:
            p["titleBn"] = p["titleBn"].replace("১০১৪", "২০১৪")
            p["title"] = p["title"].replace("১০১৪", "২০১৪")
            fixed["titles"] += 1
        # A date shared by a whole folder is the day it was scraped, not an exam date.
        if p.get("group") == "NTRCA" and not p["id"].startswith("bdn-") and str(p.get("date") or "").startswith("2025-06-25"):
            p["date"] = ""
            fixed["dates"] += 1
        date = str(p.get("date") or "")
        if re.match(r"^2(\d{4}-\d\d-\d\d)$", date):   # "22021-02-06"
            p["date"] = date[1:]
            fixed["dates"] += 1
        if not p.get("year"):
            y = year_of(p.get("date")) or _title_year(p["id"], p.get("titleBn"), p.get("title"))
            if y:
                p["year"] = y
                fixed["years"] += 1
        if not p.get("date") and p.get("year"):
            p["date"] = str(p["year"])
        # One date style on the cards: uttoron's "2026-01-30" read beside bdniyog's "18 Apr, 2026".
        iso = re.match(r"^(\d{4})-(\d\d)-(\d\d)$", str(p.get("date") or ""))
        if iso:
            y, mo, dd = iso.groups()
            # "1989-01-01" is a year the source padded to a date, not 1 January.
            p["date"] = y if (mo, dd) == ("01", "01") else f"{dd} {_MONTHS[int(mo) - 1]}, {y}"
            fixed["dates"] += 1
        # uttoron marks BCS papers negativeMarking=true without a group, which negative_for read as
        # 0.25; the BCS preliminary deducts 0.5 (the bdniyog copies of the same papers say so).
        if p.get("category") == "bcs" and p.get("negative") == 0.25:
            p["negative"] = 0.5
            fixed["negative"] = fixed.get("negative", 0) + 1
        if p.get("category") == "bcs" and p.get("code") in ("BPSC", "", None):
            p["code"] = "BCS"
            fixed["codes"] += 1
        # Old sources name the organisation by its code; the browser shows the full name.
        if p.get("organization") in ("BCS", None, ""):
            if p.get("category") == "bcs":
                p["organization"] = "বিসিএস প্রিলিমিনারি ও লিখিত পরীক্ষা"
        if p.get("organization") == "NTRCA":
            p["organization"] = "বেসরকারি শিক্ষক নিবন্ধন ও প্রত্যয়ন কর্তৃপক্ষ"
        seen, kept = set(), []
        for q in p["questions"]:
            # "য়" is typed two ways in the sources (U+09DF, or য + nukta): "বাংলাদেশ বিষয়াবলী" became
            # two subjects in the filter. NFC gives every Bengali letter one spelling.
            for k in ("subject", "text", "explain"):
                if isinstance(q.get(k), str):
                    nfc = unicodedata.normalize("NFC", q[k])
                    if k == "subject" and nfc != q[k]:
                        fixed["subjects"] += 1
                    q[k] = nfc
            q["options"] = [unicodedata.normalize("NFC", o) if isinstance(o, str) else o for o in q.get("options", [])]
            if q.get("subject") in SUBJECT_ALIASES:
                q["subject"] = SUBJECT_ALIASES[q["subject"]]
                fixed["subjects"] += 1
            key = stem_key(q["text"]) + "|" + "|".join(stem_key(o) for o in q["options"])
            if key in seen:
                fixed["dups"] += 1
                continue
            seen.add(key)
            kept.append(q)
        for i, q in enumerate(kept, 1):
            q["n"] = i
        p["questions"] = kept
        subjects = {}
        for q in kept:
            subjects[q["subject"]] = subjects.get(q["subject"], 0) + 1
        p["subjects"] = [{"name": k, "count": v} for k, v in subjects.items()]
    # A round with no year in its own title takes it from a sibling paper of the same round
    # ("১৭তম শিক্ষক নিবন্ধন (স্কুল)" from "১৭তম শিক্ষক নিবন্ধন (প্রভাষক) ২০২২").
    def round_of(p):
        m = re.match(r"^\s*([০-৯\d]+)", (p.get("titleBn") or "").translate(_DIGITS))
        return (p.get("category"), m.group(1)) if m else None
    years = {}
    for p in papers:
        r = round_of(p)
        if r and p.get("year"):
            years.setdefault(r, p["year"])
    for p in papers:
        r = round_of(p)
        if not p.get("year") and r in years:
            p["year"] = years[r]
            p["date"] = p.get("date") or str(years[r])
            fixed["years"] += 1
    print("  polish: " + ", ".join(f"{k} {v}" for k, v in fixed.items()))
    return papers


def load_existing(pack_path):
    """An already-built exam.pack (+ exam_meta.json beside it) as papers, for --repack.

    The source folders live on the machine that first built the pack; repacking applies
    [polish] to a pack copied off the phone without them.
    """
    with gzip.open(pack_path, "rb") as fh:
        doc = json.loads(fh.read().decode("utf-8"))
    meta_path = os.path.join(os.path.dirname(os.path.abspath(pack_path)), "exam_meta.json")
    metas = {}
    if os.path.isfile(meta_path):
        with open(meta_path, encoding="utf-8") as fh:
            metas = json.load(fh).get("papers", {})
    papers = []
    for e in doc["exams"]:
        m = metas.get(e["id"], {})
        p = dict(e)
        p.update({
            "organization": m.get("o", ""), "code": m.get("c", ""), "grade": m.get("g", ""),
            "kind": m.get("k", "mcq"), "date": m.get("d", ""), "source_file": e["id"],
            "questions": doc["questions"].get(e["id"], []),
        })
        papers.append(p)
    return papers


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=DEFAULT_OUT)
    ap.add_argument("--data", default=DATA)
    ap.add_argument("--bdniyog", default=BDNIYOG,
                    help="bdniyog scrape data/exams dir (empty string disables it)")
    ap.add_argument("--stats", action="store_true")
    ap.add_argument("--repack", metavar="PACK",
                    help="re-polish an existing exam.pack (e.g. one pulled off the phone) instead of building")
    args = ap.parse_args()

    if args.repack:
        papers = load_existing(args.repack)
    else:
        papers = []
        papers += load_papers(os.path.join(args.data, "personal-study", "biddabari"), "NTRCA")
        papers += load_papers(os.path.join(args.data, "personal-study", "uttoron"), "BCS")
        if args.bdniyog:
            seen = {stem_key(q["text"]) for p in papers for q in p["questions"]}
            papers += load_bdniyog_papers(args.bdniyog, seen)
        disambiguate(papers)
    polish(papers)
    papers.sort(key=lambda p: (-(p.get("year") or 0), p["title"]))

    # Exam ids must be unique: the two folders have separate naming, but a clash would make
    # one paper unopenable, so a duplicate is suffixed rather than silently dropped.
    seen = {}
    for p in papers:
        base = p["id"]
        if base in seen:
            seen[base] += 1
            p["id"] = f"{base}-{seen[base]}"
        else:
            seen[base] = 1

    index = [{
        "id": p["id"],
        "title": p["title"],
        "titleBn": p["titleBn"],
        "category": p["category"],
        "group": p["group"],
        "year": p["year"],
        "durationMinutes": p["durationMinutes"],
        "negative": p["negative"],
        "count": len(p["questions"]),
        "subjects": p["subjects"],
    } for p in papers]

    doc = {
        "version": 1,
        "personalUseOnly": True,
        "exams": index,
        "questions": {p["id"]: p["questions"] for p in papers},
    }
    raw = json.dumps(doc, ensure_ascii=False, separators=(",", ":")).encode("utf-8")

    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with gzip.open(args.out, "wb", compresslevel=9) as fh:
        fh.write(raw)

    # The browser screen filters by organisation, grade, date and type, which the compact pack
    # index does not carry. A separate small asset keeps the pack format unchanged (no re-import
    # needed) and the app ignores it when it is missing.
    meta = {
        "version": 1,
        "papers": {p["id"]: {
            "o": p.get("organization", ""), "c": p.get("code", ""), "g": p.get("grade", ""),
            "k": p.get("kind", "mcq"), "d": p.get("date") or "",
        } for p in papers},
    }
    meta_path = os.path.join(os.path.dirname(os.path.abspath(args.out)), "exam_meta.json")
    with open(meta_path, "w", encoding="utf-8") as fh:
        json.dump(meta, fh, ensure_ascii=False, separators=(",", ":"))

    total = sum(len(p["questions"]) for p in papers)
    explained = sum(1 for p in papers for q in p["questions"] if q["explain"])
    print(f"papers   {len(papers)}")
    print(f"questions {total}")
    print(f"explained {explained} ({100.0 * explained / max(total, 1):.0f}%)")
    print(f"meta     {len(meta['papers'])} papers -> {os.path.basename(meta_path)}")
    print(f"json     {len(raw) / 1e6:.2f} MB")
    print(f"pack     {os.path.getsize(args.out) / 1e6:.2f} MB  -> {args.out}")
    if args.stats:
        for p in papers:
            print(f"  {p['category']:6} {p['id'][:52]:52} {len(p['questions']):4} q  {p['durationMinutes']}m")
    return 0


if __name__ == "__main__":
    sys.exit(main())
